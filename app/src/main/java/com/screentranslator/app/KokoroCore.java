package com.screentranslator.app;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.LongBuffer;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;

/**
 * The natural-sounding neural voice (Kokoro-82M, Apache-2.0), run on the phone with ONNX Runtime.
 * Plain Java with no Android classes, so it can also be checked on a computer.
 *
 * Input is phonemes (IPA, from eSpeak NG), output is 24 kHz mono audio as floats.
 */
public class KokoroCore {

    public static final int SAMPLE_RATE = 24000;
    private static final int STYLE_DIM = 256;
    private static final int MAX_TOKENS = 510;          // without the two padding tokens
    public static final int MAX_PHONEMES = 400;         // what we feed per piece, with room to spare

    private final OrtEnvironment env;
    private final OrtSession session;
    private final Map<Integer, Integer> vocab;
    private final String idsName, styleName, speedName;
    private final boolean idsAreInt32;

    /** model: a direct ByteBuffer, or null to use modelPath. */
    public KokoroCore(ByteBuffer model, String modelPath, InputStream vocabTxt, int threads) throws Exception {
        vocab = readVocab(vocabTxt);
        env = OrtEnvironment.getEnvironment();
        try { env.setTelemetry(false); } catch (Throwable ignored) { }
        OrtSession.SessionOptions so = new OrtSession.SessionOptions();
        so.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
        so.setIntraOpNumThreads(Math.max(1, threads));
        // Keep the phone cool and the memory small: no busy-waiting worker threads, and
        // memory is handed back after each line instead of being kept in a growing arena.
        try { so.setInterOpNumThreads(1); } catch (Throwable ignored) { }
        try { so.addConfigEntry("session.intra_op.allow_spinning", "0"); } catch (Throwable ignored) { }
        try { so.addConfigEntry("session.inter_op.allow_spinning", "0"); } catch (Throwable ignored) { }
        try { so.setCPUArenaAllocator(false); } catch (Throwable ignored) { }
        try { so.setMemoryPatternOptimization(false); } catch (Throwable ignored) { }
        session = model != null ? env.createSession(model, so) : env.createSession(modelPath, so);
        String ids = null, style = null, speed = null;
        for (String n : session.getInputNames()) {
            String l = n.toLowerCase();
            if (l.contains("style")) style = n;
            else if (l.contains("speed")) speed = n;
            else if (l.contains("id") || l.contains("token")) ids = n;
        }
        if (ids == null || style == null || speed == null) {
            throw new IllegalStateException("Unexpected voice model inputs: " + session.getInputNames());
        }
        idsName = ids; styleName = style; speedName = speed;
        String t = String.valueOf(session.getInputInfo().get(ids).getInfo());
        idsAreInt32 = t.contains("INT32");
    }

    /** Reads a voice file: 510 x 256 little-endian floats. */
    public static float[] readVoice(InputStream in) throws Exception {
        byte[] all = readAll(in);
        FloatBuffer fb = ByteBuffer.wrap(all).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer();
        float[] v = new float[fb.remaining()];
        fb.get(v);
        if (v.length < STYLE_DIM) throw new IllegalStateException("bad voice file");
        return v;
    }

    /** Turns phonemes into model tokens; unknown symbols are dropped. */
    public long[] tokens(String phonemes) {
        List<Long> out = new ArrayList<Long>();
        out.add(0L);
        int i = 0;
        while (i < phonemes.length() && out.size() <= MAX_TOKENS) {
            int cp = phonemes.codePointAt(i);
            i += Character.charCount(cp);
            Integer id = vocab.get(cp);
            if (id != null) out.add((long) id);
        }
        out.add(0L);
        long[] a = new long[out.size()];
        for (int k = 0; k < a.length; k++) a[k] = out.get(k);
        return a;
    }

    /** Speaks one piece of phonemes with a voice. Returns 24 kHz audio. */
    public synchronized float[] synth(String phonemes, float[] voice, float speed) throws OrtException {
        long[] ids = tokens(phonemes);
        int n = ids.length - 2;
        if (n <= 0) return new float[0];
        int maxRow = voice.length / STYLE_DIM - 1;
        int row = Math.min(n, maxRow);
        float[] style = new float[STYLE_DIM];
        System.arraycopy(voice, row * STYLE_DIM, style, 0, STYLE_DIM);

        OnnxTensor tIds = null, tStyle = null, tSpeed = null;
        OrtSession.Result r = null;
        try {
            if (idsAreInt32) {
                int[] i32 = new int[ids.length];
                for (int k = 0; k < ids.length; k++) i32[k] = (int) ids[k];
                tIds = OnnxTensor.createTensor(env, java.nio.IntBuffer.wrap(i32), new long[]{1, ids.length});
            } else {
                tIds = OnnxTensor.createTensor(env, LongBuffer.wrap(ids), new long[]{1, ids.length});
            }
            tStyle = OnnxTensor.createTensor(env, FloatBuffer.wrap(style), new long[]{1, STYLE_DIM});
            tSpeed = OnnxTensor.createTensor(env, FloatBuffer.wrap(new float[]{speed}), new long[]{1});
            Map<String, OnnxTensor> in = new HashMap<String, OnnxTensor>();
            in.put(idsName, tIds);
            in.put(styleName, tStyle);
            in.put(speedName, tSpeed);
            r = session.run(in);
            OnnxTensor out = (OnnxTensor) r.get(0);
            FloatBuffer fb = out.getFloatBuffer();
            float[] audio = new float[fb.remaining()];
            fb.get(audio);
            return audio;
        } finally {
            if (r != null) r.close();
            if (tIds != null) tIds.close();
            if (tStyle != null) tStyle.close();
            if (tSpeed != null) tSpeed.close();
        }
    }

    public synchronized void close() {
        try { session.close(); } catch (Exception ignored) { }
    }

    // ---------- phonemes ----------

    private static final String CLAUSE_END = ",.!?;:।॥…";

    /**
     * Joins eSpeak's IPA output (one line per clause, punctuation dropped) back with the
     * punctuation of the original text, and maps symbols the way Kokoro was trained (misaki).
     */
    public static String fixPhonemes(String text, List<String> lines) {
        List<Character> punct = new ArrayList<Character>();
        boolean afterPunct = true;   // ignore punctuation before any words
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (CLAUSE_END.indexOf(c) >= 0) {
                if (!afterPunct) punct.add(mapPunct(c));
                afterPunct = true;
            } else if (Character.isLetterOrDigit(c)) {
                afterPunct = false;
            }
        }
        List<String> clean = new ArrayList<String>();
        for (String l : lines) {
            String s = l.trim();
            if (!s.isEmpty()) clean.add(s);
        }
        StringBuilder b = new StringBuilder();
        boolean zip = clean.size() == punct.size() || clean.size() == punct.size() + 1;
        for (int i = 0; i < clean.size(); i++) {
            if (b.length() > 0) b.append(' ');
            b.append(clean.get(i));
            if (zip && i < punct.size()) b.append(punct.get(i));
        }
        if (!zip && !punct.isEmpty()) b.append(punct.get(punct.size() - 1));
        String ps = b.toString();
        String[][] e2m = {
                {"a^ɪ", "I"}, {"a^ʊ", "W"}, {"d^z", "ʣ"}, {"d^ʒ", "ʤ"}, {"e^ɪ", "A"},
                {"o^ʊ", "O"}, {"ə^ʊ", "Q"}, {"s^s", "S"}, {"t^s", "ʦ"}, {"t^ʃ", "ʧ"}, {"ɔ^ɪ", "Y"},
        };
        for (String[] m : e2m) ps = ps.replace(m[0], m[1]);
        ps = ps.replace("^", "").replace("-", "");
        return ps;
    }

    private static char mapPunct(char c) {
        if (c == '।' || c == '॥') return '.';
        return c;
    }

    /** Splits a long text into pieces at sentence ends, then commas, then spaces. */
    public static List<String> splitText(String text, int maxChars) {
        List<String> out = new ArrayList<String>();
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            cur.append(c);
            boolean end = c == '.' || c == '!' || c == '?' || c == '।' || c == '॥' || c == '\n';
            if (end && cur.toString().trim().length() > 0) {
                out.add(cur.toString().trim());
                cur.setLength(0);
            }
        }
        if (cur.toString().trim().length() > 0) out.add(cur.toString().trim());
        List<String> fin = new ArrayList<String>();
        for (String s : out) splitLong(s, maxChars, fin);
        return fin;
    }

    private static void splitLong(String s, int max, List<String> into) {
        while (s.length() > max) {
            int cut = -1;
            for (int i = max; i > max / 3; i--) {
                char c = s.charAt(i);
                if (c == ',' || c == ';' || c == ':') { cut = i + 1; break; }
            }
            if (cut < 0) {
                for (int i = max; i > max / 3; i--) {
                    if (s.charAt(i) == ' ') { cut = i; break; }
                }
            }
            if (cut < 0) cut = max;
            into.add(s.substring(0, cut).trim());
            s = s.substring(cut).trim();
        }
        if (s.length() > 0) into.add(s);
    }

    // ---------- helpers ----------

    private static Map<Integer, Integer> readVocab(InputStream in) throws Exception {
        Map<Integer, Integer> m = new HashMap<Integer, Integer>();
        BufferedReader r = new BufferedReader(new InputStreamReader(in, Charset.forName("UTF-8")));
        try {
            String line;
            while ((line = r.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) continue;
                String[] p = line.split(" ");
                m.put(Integer.parseInt(p[0], 16), Integer.parseInt(p[1]));
            }
        } finally {
            r.close();
        }
        if (m.size() < 50) throw new IllegalStateException("bad vocab");
        return Collections.unmodifiableMap(m);
    }

    static byte[] readAll(InputStream in) throws Exception {
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream(1 << 20);
        byte[] buf = new byte[1 << 16];
        int n;
        try {
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        } finally {
            in.close();
        }
        return bo.toByteArray();
    }

    /** For callers that want the vocabulary symbols (tests). */
    public Set<Integer> symbols() { return vocab.keySet(); }
}
