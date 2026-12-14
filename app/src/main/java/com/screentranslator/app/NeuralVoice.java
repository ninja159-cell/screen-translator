package com.screentranslator.app;

import android.content.Context;
import android.content.res.AssetFileDescriptor;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * The app's natural-sounding voice: the Kokoro neural voice model, packed in the app and
 * run on the phone (no internet). Phonemes come from the app's eSpeak NG.
 *
 * Pieces of text are turned into audio on a background thread, so the next piece is
 * usually ready while the current one plays.
 */
public class NeuralVoice {

    private static final String DIR = "kokoro";
    private static final int PIECE_CHARS = 180;

    private final Context ctx;
    private final AppVoice espeak;
    private final ExecutorService synthThread = Executors.newSingleThreadExecutor();
    private final Map<String, float[]> voices = new HashMap<String, float[]>();
    private final Map<String, Future<float[]>> cache = new LinkedHashMap<String, Future<float[]>>() {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Future<float[]>> e) {
            return size() > 40;
        }
    };
    private volatile KokoroCore core;
    private volatile boolean failed = false;
    private MappedByteBuffer mapped;   // kept so the model memory stays valid

    public NeuralVoice(Context c, AppVoice phonemizer) {
        ctx = c.getApplicationContext();
        espeak = phonemizer;
    }

    /** Languages the natural voice can speak. */
    public static boolean supports(String code) {
        if (!Flavor.NATURAL) return false;
        return espeakVoice(code) != null;
    }

    private static String espeakVoice(String code) {
        switch (Langs.base(code)) {
            case "hi": return "hi";
            case "en": return "en-us";
            case "es": return "es";
            case "fr": return "fr";
            default: return null;
        }
    }

    private static String voiceFile(String code, boolean female) {
        switch (Langs.base(code)) {
            case "hi": return female ? "hf_alpha" : "hm_omega";
            case "en": return female ? "af_heart" : "am_michael";
            case "es": return female ? "ef_dora" : "em_alex";
            case "fr": return "ff_siwis";
            default: return null;
        }
    }

    public boolean isReady() { return core != null; }

    public boolean hasFailed() { return failed; }

    /** Loads the model in the background (when the circle appears). */
    public void warmUp() {
        if (core != null || failed) return;
        synthThread.execute(new Runnable() {
            @Override public void run() { load(); }
        });
    }

    /** Frees the model's memory (when the circle is hidden). */
    public void release() {
        synthThread.execute(new Runnable() {
            @Override public void run() {
                KokoroCore c = core;
                core = null;
                if (c != null) c.close();
                mapped = null;
                synchronized (cache) { cache.clear(); }
                synchronized (voices) { voices.clear(); }
            }
        });
    }

    /** Synth thread only. */
    private boolean load() {
        if (core != null) return true;
        if (failed) return false;
        try {
            // Two threads keep the phone cool; the next line is still made while one plays.
            int threads = Math.min(2, Math.max(1, Runtime.getRuntime().availableProcessors()));
            ByteBuffer model = null;
            String path = null;
            try {
                AssetFileDescriptor afd = ctx.getAssets().openFd(DIR + "/model.onnx");
                FileInputStream fis = afd.createInputStream();
                FileChannel ch = fis.getChannel();
                mapped = ch.map(FileChannel.MapMode.READ_ONLY, afd.getStartOffset(), afd.getDeclaredLength());
                model = mapped;
            } catch (Exception notStored) {
                // The model was compressed inside the APK: copy it out once.
                File f = new File(ctx.getFilesDir(), "kokoro-model.onnx");
                if (!f.exists() || f.length() < 1000000) copy(ctx.getAssets().open(DIR + "/model.onnx"), f);
                path = f.getAbsolutePath();
            }
            core = new KokoroCore(model, path, ctx.getAssets().open(DIR + "/vocab.txt"), threads);
            return true;
        } catch (Throwable t) {
            failed = true;
            core = null;
            return false;
        }
    }

    private float[] voice(String name) throws Exception {
        synchronized (voices) {
            float[] v = voices.get(name);
            if (v == null) {
                v = KokoroCore.readVoice(ctx.getAssets().open(DIR + "/voices/" + name + ".bin"));
                voices.put(name, v);
            }
            return v;
        }
    }

    /** The pieces a line is spoken in. */
    public static List<String> pieces(String text) {
        return KokoroCore.splitText(text, PIECE_CHARS);
    }

    /** Starts making audio for a piece (or returns the one already started). */
    public Future<float[]> request(final String piece, final String code, final boolean female) {
        final float speed = Langs.speed(ctx);
        final String key = code + "|" + female + "|" + speed + "|" + piece;
        synchronized (cache) {
            Future<float[]> f = cache.get(key);
            if (f != null && !f.isCancelled()) return f;
            f = synthThread.submit(new Callable<float[]>() {
                @Override public float[] call() throws Exception {
                    return make(piece, code, female, speed);
                }
            });
            cache.put(key, f);
            return f;
        }
    }

    /** Forgets audio made for text that won't be spoken now. */
    public void cancelAll() {
        synchronized (cache) {
            for (Future<float[]> f : cache.values()) f.cancel(false);
            cache.clear();
        }
    }

    /** Synth thread only. Returns 24 kHz audio, or throws when the voice can't speak. */
    private float[] make(String piece, String code, boolean female, float speed) throws Exception {
        if (!load()) throw new IllegalStateException("voice model not available");
        String ev = espeakVoice(code);
        String vf = voiceFile(code, female);
        if (ev == null || vf == null) throw new IllegalStateException("language not supported");
        List<String> lines = espeak.ipa(piece, ev);
        if (lines == null) throw new IllegalStateException("phonemes failed");
        String ps = KokoroCore.fixPhonemes(piece, lines);
        if (ps.trim().isEmpty()) return new float[0];
        if (ps.length() > KokoroCore.MAX_PHONEMES) ps = ps.substring(0, KokoroCore.MAX_PHONEMES);
        try {
            return core.synth(ps, voice(vf), speed);
        } catch (Throwable t) {
            failed = true;
            throw new IllegalStateException(t);
        }
    }

    private static void copy(InputStream in, File dest) throws Exception {
        File tmp = new File(dest.getPath() + ".part");
        try {
            OutputStream out = new FileOutputStream(tmp);
            try {
                byte[] buf = new byte[1 << 16];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            } finally {
                out.close();
            }
        } finally {
            in.close();
        }
        if (!tmp.renameTo(dest)) throw new Exception("rename failed");
    }
}
