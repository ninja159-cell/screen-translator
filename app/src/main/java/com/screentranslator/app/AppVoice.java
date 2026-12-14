package com.screentranslator.app;

import android.content.Context;
import android.content.res.AssetManager;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.Future;

/**
 * The app's own offline voices, packed inside the app, so they speak without the internet
 * and without the phone's Text-to-speech:
 * - the natural voice (Kokoro neural model, see NeuralVoice) for Hindi, English, Spanish, French;
 * - the light voice (eSpeak NG) for the other languages, and as a backup.
 */
public class AppVoice {

    /** Bump when the packed voice files change, so they are copied again. */
    private static final int DATA_VERSION = 2;
    private static final String LIB = "libespeak.so";

    private final Context ctx;
    private volatile boolean dataReady = false;
    private volatile AudioTrack track;
    private volatile Process proc;
    private volatile int stopGen = 0;
    /** Run once when sound next starts (used to clear a "getting ready" message). */
    public volatile Runnable onNextSound;
    private volatile boolean naturalFailNotice = false;
    private final NeuralVoice natural;

    public AppVoice(Context c) {
        ctx = c.getApplicationContext();
        natural = new NeuralVoice(ctx, this);
    }

    /** Whether the natural voice will be tried for this language. */
    public boolean naturalWorksFor(String code) {
        return NeuralVoice.supports(code) && !natural.hasFailed() && isInstalled();
    }

    public boolean naturalReady() { return natural.isReady(); }

    /** Loads the natural voice in the background. */
    public void warmUpNatural() { natural.warmUp(); }

    /** Frees the natural voice's memory. */
    public void releaseNatural() { natural.release(); }

    /** True once after the natural voice failed and the light voice took over. */
    public boolean takeNaturalFailNotice() {
        boolean b = naturalFailNotice;
        naturalFailNotice = false;
        return b;
    }

    /** Starts making the natural voice's audio for a line that will be spoken next. */
    public void prefetch(String text, String code, boolean female) {
        if (!naturalWorksFor(code)) return;
        for (String p : NeuralVoice.pieces(text)) natural.request(p, code, female);
    }

    /** eSpeak voice name for a language, or null when the app voice can't speak it well. */
    public static String voiceFor(String code) {
        switch (Langs.base(code)) {
            case "hi": return "hi";
            case "en": return "en-us";
            case "bn": return "bn";
            case "mr": return "mr";
            case "gu": return "gu";
            case "pa": return "pa";
            case "ta": return "ta";
            case "te": return "te";
            case "kn": return "kn";
            case "ml": return "ml";
            case "ur": return "ur";
            case "ne": return "ne";
            case "es": return "es";
            case "fr": return "fr";
            case "de": return "de";
            case "ar": return "ar";
            case "ru": return "ru";
            default: return null;
        }
    }

    public boolean isInstalled() {
        return new File(ctx.getApplicationInfo().nativeLibraryDir, LIB).exists();
    }

    /** Copies the voice files out of the app once. Call from a worker thread. */
    public synchronized boolean prepare() {
        if (dataReady) return true;
        File root = new File(ctx.getFilesDir(), "espeak-ng-data");
        File stamp = new File(root, ".version" + DATA_VERSION);
        if (stamp.exists()) {
            dataReady = true;
            return true;
        }
        try {
            deleteTree(root);
            copyAssetDir(ctx.getAssets(), "espeak-ng-data", root);
            new FileOutputStream(stamp).close();
            dataReady = true;
        } catch (Exception e) {
            dataReady = false;
        }
        return dataReady;
    }

    /**
     * Speaks one line and returns when it has finished or was stopped.
     * Returns false when the app voice couldn't speak. Call from a worker thread.
     */
    public boolean speakBlocking(String text, String code, boolean female, boolean useNatural, int rateWpm) {
        if (useNatural && naturalWorksFor(code)) {
            int r = speakNatural(text, code, female);
            if (r >= 0) return true;
            naturalFailNotice = true;      // fall back to the light voice below
        }
        return speakLight(text, code, female, rateWpm);
    }

    /** 1 = spoken, 0 = stopped, -1 = the natural voice failed. */
    private int speakNatural(String text, String code, boolean female) {
        final int gen = stopGen;
        List<String> pieces = NeuralVoice.pieces(text);
        List<Future<float[]>> parts = new ArrayList<Future<float[]>>();
        for (String p : pieces) parts.add(natural.request(p, code, female));
        for (Future<float[]> f : parts) {
            float[] audio;
            try {
                audio = f.get();
            } catch (CancellationException stopped) {
                return 0;
            } catch (InterruptedException ie) {
                return 0;
            } catch (Exception e) {
                if (gen != stopGen) return 0;
                return -1;
            }
            if (gen != stopGen) return 0;
            if (audio == null || audio.length == 0) continue;
            byte[] pcm = new byte[audio.length * 2];
            for (int i = 0; i < audio.length; i++) {
                float v = audio[i] * 32767f;
                int s = v > 32767f ? 32767 : (v < -32768f ? -32768 : (int) v);
                pcm[2 * i] = (byte) s;
                pcm[2 * i + 1] = (byte) (s >> 8);
            }
            if (!playPcm(pcm, 0, pcm.length, KokoroCore.SAMPLE_RATE)) return -1;
            if (gen != stopGen) return 0;
        }
        return 1;
    }

    private boolean speakLight(String text, String code, boolean female, int rateWpm) {
        String voice = voiceFor(code);
        if (voice == null || !isInstalled() || !prepare()) return false;
        byte[] wav = synth(text, voice + (female ? "+f3" : ""), rateWpm);
        if (wav == null || wav.length <= 44) return false;
        return play(wav);
    }

    /** Stops whatever is being spoken right now. Any thread. */
    public void stopNow() {
        stopGen++;
        natural.cancelAll();
        Process p = proc;
        if (p != null) p.destroy();
        AudioTrack t = track;
        if (t != null) {
            try {
                t.pause();
                t.flush();
                t.stop();
            } catch (Exception ignored) { }
        }
    }

    /**
     * Phonemes (IPA) for a text, one line per clause, from the app's eSpeak NG.
     * Used by the natural voice. Returns null on failure.
     */
    public List<String> ipa(String text, String voice) {
        if (!isInstalled() || !prepare()) return null;
        File bin = new File(ctx.getApplicationInfo().nativeLibraryDir, LIB);
        try {
            ProcessBuilder pb = new ProcessBuilder(bin.getAbsolutePath(),
                    "--path=" + ctx.getFilesDir().getAbsolutePath(),
                    "-q", "--ipa", "--tie=^", "-v", voice, "--stdin");
            pb.environment().clear();
            Process p = pb.start();
            OutputStream os = p.getOutputStream();
            os.write(text.getBytes(Charset.forName("UTF-8")));
            os.close();
            ByteArrayOutputStream out = new ByteArrayOutputStream(4096);
            InputStream in = p.getInputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            p.getErrorStream().close();
            p.waitFor();
            List<String> lines = new ArrayList<String>();
            for (String l : new String(out.toByteArray(), "UTF-8").split("\n")) lines.add(l);
            return lines;
        } catch (Exception e) {
            return null;
        }
    }

    private byte[] synth(String text, String voice, int rate) {
        File bin = new File(ctx.getApplicationInfo().nativeLibraryDir, LIB);
        try {
            ProcessBuilder pb = new ProcessBuilder(bin.getAbsolutePath(),
                    "--path=" + ctx.getFilesDir().getAbsolutePath(),
                    "-v", voice, "-s", String.valueOf(rate), "-b", "1",
                    "--stdin", "--stdout");
            pb.environment().clear();
            Process p = pb.start();
            proc = p;
            OutputStream os = p.getOutputStream();
            os.write(text.getBytes(Charset.forName("UTF-8")));
            os.close();
            ByteArrayOutputStream out = new ByteArrayOutputStream(64 * 1024);
            InputStream in = p.getInputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            p.getErrorStream().close();
            p.waitFor();
            return out.toByteArray();
        } catch (Exception e) {
            return null;
        } finally {
            proc = null;
        }
    }

    private boolean play(byte[] wav) {
        int rate = (wav[24] & 0xff) | (wav[25] & 0xff) << 8 | (wav[26] & 0xff) << 16 | (wav[27] & 0xff) << 24;
        if (rate < 8000 || rate > 48000) rate = 22050;
        int len = (wav.length - 44) & ~1;
        if (len <= 0) return true;
        return playPcm(wav, 44, len, rate);
    }

    /** Plays 16-bit mono PCM and returns when done or stopped. */
    private boolean playPcm(byte[] wav, int start, int len, int rate) {
        int min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioTrack t;
        try {
            t = new AudioTrack(
                    new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build(),
                    new AudioFormat.Builder()
                            .setSampleRate(rate)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build(),
                    Math.max(min, 8192) * 2, AudioTrack.MODE_STREAM, 0);
        } catch (Exception e) {
            return false;
        }
        track = t;
        try {
            t.play();
            Runnable r = onNextSound;
            onNextSound = null;
            if (r != null) r.run();
            int off = start;
            int end = start + len;
            while (off < end) {
                int w = t.write(wav, off, Math.min(8192, end - off));
                if (w <= 0) break;
                off += w;
                if (track != t || t.getPlayState() != AudioTrack.PLAYSTATE_PLAYING) break;
            }
            if (t.getPlayState() == AudioTrack.PLAYSTATE_PLAYING) {
                // Wait for the last buffer to finish playing.
                int frames = len / 2;
                long deadline = System.currentTimeMillis() + 3000;
                while (t.getPlaybackHeadPosition() < frames
                        && t.getPlayState() == AudioTrack.PLAYSTATE_PLAYING
                        && System.currentTimeMillis() < deadline) {
                    try { Thread.sleep(20); } catch (InterruptedException ie) { break; }
                }
            }
        } catch (Exception ignored) {
        } finally {
            track = null;
            try { t.stop(); } catch (Exception ignored) { }
            t.release();
        }
        return true;
    }

    private static void copyAssetDir(AssetManager am, String path, File dest) throws Exception {
        String[] kids = am.list(path);
        if (kids == null || kids.length == 0) {
            copyAsset(am, path, dest);
            return;
        }
        // The variants folder is stored as "variants"; eSpeak looks for "!v".
        if (dest.getName().equals("variants") && dest.getParentFile() != null
                && dest.getParentFile().getName().equals("voices")) {
            dest = new File(dest.getParentFile(), "!v");
        }
        if (!dest.isDirectory() && !dest.mkdirs()) throw new Exception("mkdir " + dest);
        for (String k : kids) copyAssetDir(am, path + "/" + k, new File(dest, k));
    }

    private static void copyAsset(AssetManager am, String path, File dest) throws Exception {
        InputStream in = am.open(path);
        try {
            OutputStream out = new FileOutputStream(dest);
            try {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            } finally {
                out.close();
            }
        } finally {
            in.close();
        }
    }

    private static void deleteTree(File f) {
        if (f == null || !f.exists()) return;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteTree(k);
        f.delete();
    }
}
