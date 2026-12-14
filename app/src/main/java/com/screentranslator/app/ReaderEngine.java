package com.screentranslator.app;

import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Takes the text found on screen, translates it into the chosen language and speaks it,
 * a few lines at a time. Supports pause / resume / replay / stop.
 *
 * English to Hindi is translated on the phone itself (no internet). The voice is the app's
 * own offline voice, or the phone's Text-to-speech if the user picks that.
 */
public class ReaderEngine {

    public enum State { IDLE, WORKING, SPEAKING, PAUSED }

    public interface Listener {
        void onStateChanged(State state);
        void onStatus(String message);
    }

    private static final int BATCH_LINES = 12;
    private static final int BATCH_CHARS = 1200;
    private static final int APP_VOICE_WPM = 150;

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ExecutorService voiceThread = Executors.newSingleThreadExecutor();
    private final Listener listener;
    private final AppVoice appVoice;
    private final OfflineTranslator offline;
    private TextToSpeech tts;
    private boolean ttsReady = false;

    private volatile int generation = 0;
    private final List<String> spoken = Collections.synchronizedList(new ArrayList<String>());
    private volatile int currentIndex = 0;
    private volatile boolean allTranslated = false;
    private volatile boolean paused = false;
    private volatile boolean appVoiceBroken = false;
    private int appLoopGen = -1;          // main thread only
    private boolean useApp = true;        // decided at the start of each reading
    private volatile State state = State.IDLE;
    private String lastNote = null;       // main thread only

    public ReaderEngine(Context context, Listener l) {
        ctx = context.getApplicationContext();
        listener = l;
        appVoice = new AppVoice(ctx);
        offline = new OfflineTranslator(ctx);
        tts = new TextToSpeech(ctx, new TextToSpeech.OnInitListener() {
            @Override public void onInit(int status) {
                ttsReady = status == TextToSpeech.SUCCESS;
                if (ttsReady) {
                    tts.setOnUtteranceProgressListener(progress);
                    applyPhoneVoice();
                }
            }
        });
        worker.execute(new Runnable() {
            @Override public void run() { appVoice.prepare(); }
        });
    }

    public State getState() { return state; }

    /** Loads the offline translator so the first reading is quick. Main thread. */
    public void warmUp() {
        offline.start();
        if (natural()) appVoice.warmUpNatural();
    }

    /** Frees the offline translator's memory. Main thread. */
    public void coolDown() {
        offline.stop();
        appVoice.releaseNatural();
    }

    /** Called when the language or voice setting changes. */
    public void applyVoice() {
        applyPhoneVoice();
        // the model loads when it is next needed; free it now if it won't be
        if (!natural()) appVoice.releaseNatural();
    }

    /** Shows "getting the voice ready" until the natural voice makes its first sound. */
    private void showLoadingVoice(final String after) {
        status(ctx.getString(R.string.status_loading_voice));
        appVoice.onNextSound = new Runnable() {
            @Override public void run() {
                main.post(new Runnable() {
                    @Override public void run() {
                        status(after);
                    }
                });
            }
        };
    }

    private void applyPhoneVoice() {
        if (!ttsReady || tts == null) return;
        tts.setLanguage(Langs.locale(Langs.getTarget(ctx)));
        tts.setSpeechRate(0.95f * Langs.speed(ctx));
    }

    /** Whether the app's own voice will be used for the current language. */
    private boolean wantAppVoice() {
        if (appVoiceBroken) return false;
        String v = Langs.getVoice(ctx);
        if (Langs.VOICE_PHONE.equals(v)) return false;
        String target = Langs.getTarget(ctx);
        if (Langs.isNatural(v) && appVoice.naturalWorksFor(target)) return true;
        return AppVoice.voiceFor(target) != null && appVoice.isInstalled();
    }

    private int wpm() { return Math.round(APP_VOICE_WPM * Langs.speed(ctx)); }

    private boolean female() {
        return Langs.isFemale(Langs.getVoice(ctx));
    }

    private boolean natural() {
        return Langs.isNatural(Langs.getVoice(ctx));
    }

    /** Tells the user once when the natural voice could not run and the light voice is used. */
    private void checkNaturalFailed() {
        if (appVoice.takeNaturalFailNotice()) {
            main.post(new Runnable() {
                @Override public void run() { status(ctx.getString(R.string.err_natural_voice)); }
            });
        }
    }

    /** Speaks a sentence directly (used for the voice test). */
    public void say(final String text) { sayIn(text, Langs.getTarget(ctx)); }

    /** Speaks a sentence in the given language (the assistant always answers in Hindi). */
    public void sayIn(final String text, final String code) { sayIn(text, code, true); }

    /**
     * Short assistant answers. Uses the light voice (or the phone's) so the big natural-voice
     * model is not loaded into memory just to say "यूट्यूब खोल रहा हूँ".
     */
    public void sayShort(final String text) {
        sayIn(text, "hi", appVoice.naturalReady());
    }

    private void sayIn(final String text, final String code, boolean allowNatural) {
        stop();
        useApp = wantAppVoice();
        if (useApp) {
            final int gen = generation;
            final String target = code;
            final boolean f = female();
            final boolean nat = natural() && allowNatural;
            if (nat && appVoice.naturalWorksFor(target) && !appVoice.naturalReady()) {
                showLoadingVoice(null);
            }
            voiceThread.execute(new Runnable() {
                @Override public void run() {
                    if (gen != generation) return;
                    boolean ok = appVoice.speakBlocking(text, target, f, nat, wpm());
                    checkNaturalFailed();
                    if (!ok && gen == generation) {
                        appVoiceBroken = true;
                        main.post(new Runnable() {
                            @Override public void run() {
                                status(ctx.getString(R.string.err_app_voice));
                                sayWithPhone(text, target);
                            }
                        });
                    }
                }
            });
        } else {
            sayWithPhone(text, code);
        }
    }

    private void sayWithPhone(String text, String code) {
        if (!ttsReady || tts == null) {
            status(ctx.getString(R.string.err_tts));
            return;
        }
        applyPhoneVoice();
        try { tts.setLanguage(Langs.locale(code)); } catch (Exception ignored) { }
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "test");
    }

    // ---------------------------------------------------------------- reading

    public void read(List<String> pieces) {
        stopInternal();
        final int gen = ++generation;
        if (pieces.isEmpty()) {
            status(ctx.getString(R.string.status_no_text));
            setState(State.IDLE);
            return;
        }
        main.removeCallbacks(idleRelease);
        final String target = Langs.getTarget(ctx);
        // Load the engines only now that something is read; they are freed again when idle.
        if ("hi".equals(target)) offline.start();
        useApp = wantAppVoice();
        if (useApp && natural()) appVoice.warmUpNatural();
        applyPhoneVoice();
        setState(State.WORKING);
        final boolean online = Langs.allowOnline(ctx);
        status(ctx.getString("hi".equals(target) && !offline.isReady()
                ? R.string.status_loading_model : R.string.status_translating));

        final List<List<String>> batches = group(pieces);
        worker.execute(new Runnable() {
            @Override public void run() {
                Outcome total = new Outcome();
                for (List<String> batch : batches) {
                    if (gen != generation) return;
                    final List<String> out = translateBatch(batch, target, online, total);
                    main.post(new Runnable() {
                        @Override public void run() {
                            for (String line : out) addPiece(gen, line);
                        }
                    });
                }
                final Outcome t = total;
                main.post(new Runnable() {
                    @Override public void run() {
                        if (gen != generation) return;
                        allTranslated = true;
                        String note = t.note(ctx);
                        if (spoken.isEmpty()) {
                            status(note != null ? note : ctx.getString(R.string.status_no_text));
                            setState(State.IDLE);
                            return;
                        }
                        lastNote = note;
                        if (note != null) status(note);
                        History.add(ctx, target, lastText());
                        maybeFinish();
                    }
                });
            }
        });
    }

    /** What went wrong while translating, to tell the user once at the end. */
    private static final class Outcome {
        boolean needInternet, netFailed, offlineFailed;

        String note(Context c) {
            if (offlineFailed) return c.getString(R.string.err_offline_engine);
            if (needInternet) return c.getString(R.string.note_need_online);
            if (netFailed) return c.getString(R.string.err_net);
            return null;
        }
    }

    /**
     * Translates one batch of screen lines. Lines that can't be translated are left out,
     * so the user never hears English read in a Hindi voice.
     */
    private List<String> translateBatch(List<String> lines, String target, boolean online, Outcome o) {
        String[] out = new String[lines.size()];
        List<Integer> todo = new ArrayList<Integer>();
        String base = Langs.base(target);
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            boolean latin = isMostlyLatin(line);
            boolean already = "en".equals(base) ? latin : ("hi".equals(base) && isMostlyDevanagari(line));
            if (already) out[i] = line; else todo.add(i);
        }
        if (!todo.isEmpty()) {
            List<String> src = new ArrayList<String>();
            for (int i : todo) src.add(lines.get(i));
            List<String> res = null;

            // 1. On the phone: English to Hindi.
            if ("hi".equals(base)) {
                List<Integer> eng = new ArrayList<Integer>();
                List<String> engSrc = new ArrayList<String>();
                for (int k = 0; k < todo.size(); k++) {
                    if (isMostlyLatin(src.get(k))) {
                        eng.add(k);
                        engSrc.add(src.get(k));
                    }
                }
                if (!engSrc.isEmpty()) {
                    List<String> t = offline.translate(engSrc);
                    if (t == null) {
                        o.offlineFailed = true;
                    } else {
                        res = new ArrayList<String>(Collections.nCopies(src.size(), (String) null));
                        for (int k = 0; k < eng.size(); k++) res.set(eng.get(k), t.get(k));
                    }
                }
            }

            // 2. Everything else, only if the user allowed the internet.
            List<Integer> left = new ArrayList<Integer>();
            for (int k = 0; k < src.size(); k++) if (res == null || res.get(k) == null) left.add(k);
            if (!left.isEmpty()) {
                if (online) {
                    List<String> leftSrc = new ArrayList<String>();
                    for (int k : left) leftSrc.add(src.get(k));
                    List<String> t = onlineTranslate(leftSrc, target);
                    if (t == null) {
                        o.netFailed = true;
                    } else {
                        if (res == null) res = new ArrayList<String>(Collections.nCopies(src.size(), (String) null));
                        for (int k = 0; k < left.size(); k++) res.set(left.get(k), t.get(k));
                        o.offlineFailed = false;
                    }
                } else {
                    o.needInternet = true;
                }
            }
            if (res != null) {
                for (int k = 0; k < todo.size(); k++) out[todo.get(k)] = res.get(k);
            }
        }
        List<String> result = new ArrayList<String>();
        for (String s : out) if (s != null && !s.trim().isEmpty()) result.add(s.trim());
        return result;
    }

    private static List<String> onlineTranslate(List<String> lines, String target) {
        StringBuilder sb = new StringBuilder();
        for (String l : lines) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(l);
        }
        try {
            String[] parts = WebTranslator.translate(sb.toString(), target).text.split("\n");
            if (parts.length == lines.size()) {
                List<String> out = new ArrayList<String>();
                for (String p : parts) out.add(p);
                return out;
            }
            List<String> out = new ArrayList<String>();
            for (String l : lines) out.add(WebTranslator.translate(l, target).text);
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean isMostlyLatin(String s) {
        int letters = 0, latin = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!Character.isLetter(c)) continue;
            letters++;
            if (c < 0x250) latin++;
        }
        return letters > 0 && latin * 10 >= letters * 6;
    }

    private static boolean isMostlyDevanagari(String s) {
        int letters = 0, dev = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!Character.isLetter(c) && Character.getType(c) != Character.NON_SPACING_MARK
                    && Character.getType(c) != Character.COMBINING_SPACING_MARK) continue;
            letters++;
            if (c >= 0x900 && c <= 0x97F) dev++;
        }
        return letters > 0 && dev * 10 >= letters * 6;
    }

    private void addPiece(int gen, String text) {
        if (gen != generation || text == null || text.trim().isEmpty()) return;
        spoken.add(text.trim());
        if (!paused) speakFrom(spoken.size() - 1, gen, true);
    }

    /** Starts speaking at index. For the phone voice, onlyOne queues just that line. */
    private void speakFrom(int index, int gen, boolean onlyOne) {
        if (state != State.SPEAKING) {
            setState(State.SPEAKING);
            status(ctx.getString(R.string.status_speaking));
        }
        if (useApp) {
            pumpAppVoice();
            return;
        }
        if (!ttsReady || tts == null) {
            status(ctx.getString(R.string.err_tts));
            return;
        }
        int end = onlyOne ? index + 1 : spoken.size();
        for (int i = index; i < end; i++) {
            tts.speak(spoken.get(i), TextToSpeech.QUEUE_ADD, new Bundle(), gen + ":" + i);
        }
    }

    /** Plays lines one after another with the app's own voice. Main thread. */
    private void pumpAppVoice() {
        if (paused || appLoopGen == generation) return;
        final int gen = generation;
        appLoopGen = gen;
        final String target = Langs.getTarget(ctx);
        final boolean f = female();
        final boolean nat = natural();
        if (nat && appVoice.naturalWorksFor(target) && !appVoice.naturalReady()) {
            showLoadingVoice(ctx.getString(R.string.status_speaking));
        }
        voiceThread.execute(new Runnable() {
            @Override public void run() {
                boolean broken = false;
                while (gen == generation && !paused) {
                    int i = currentIndex;
                    String line;
                    try {
                        if (i >= spoken.size()) break;
                        line = spoken.get(i);
                    } catch (IndexOutOfBoundsException e) {
                        break;
                    }
                    if (nat) {
                        try {
                            if (i + 1 < spoken.size()) appVoice.prefetch(spoken.get(i + 1), target, f);
                        } catch (IndexOutOfBoundsException ignored) { }
                    }
                    boolean ok = appVoice.speakBlocking(line, target, f, nat, wpm());
                    checkNaturalFailed();
                    if (gen != generation || paused) break;
                    if (!ok) {
                        broken = true;
                        break;
                    }
                    currentIndex = i + 1;
                }
                final boolean switchToPhone = broken;
                main.post(new Runnable() {
                    @Override public void run() {
                        if (appLoopGen == gen) appLoopGen = -1;
                        if (gen != generation || paused) return;
                        if (switchToPhone) {
                            appVoiceBroken = true;
                            useApp = false;
                            status(ctx.getString(R.string.err_app_voice));
                            if (currentIndex < spoken.size()) speakFrom(currentIndex, gen, false);
                            return;
                        }
                        if (currentIndex < spoken.size()) pumpAppVoice();
                        else maybeFinish();
                    }
                });
            }
        });
    }

    // ---------------------------------------------------------------- controls

    /** What was read out last, one line per piece. */
    public String lastText() {
        StringBuilder sb = new StringBuilder();
        synchronized (spoken) {
            for (String p : spoken) {
                if (sb.length() > 0) sb.append('\n');
                sb.append(p);
            }
        }
        return sb.toString();
    }

    // ---------------------------------------------------------------- memory

    /** How long the translator and voice model stay loaded after the last use. */
    private static final long IDLE_RELEASE_MS = 90000;

    private final Runnable idleRelease = new Runnable() {
        @Override public void run() {
            if (state == State.IDLE) coolDown();
        }
    };

    /** Frees memory now if nothing is being read (the phone asked for memory). */
    public void trimMemory() {
        if (state == State.IDLE) {
            main.removeCallbacks(idleRelease);
            coolDown();
        }
    }

    public void pause() {
        if (state != State.SPEAKING && state != State.WORKING) return;
        paused = true;
        if (tts != null) tts.stop();
        appVoice.stopNow();
        setState(State.PAUSED);
        status(ctx.getString(R.string.status_paused));
    }

    public void resume() {
        if (!paused) return;
        paused = false;
        if (currentIndex >= spoken.size()) {
            if (allTranslated) finish(); else setState(State.WORKING);
            return;
        }
        speakFrom(currentIndex, generation, false);
    }

    /** Reads the last result again from the beginning. */
    public boolean replay() {
        if (spoken.isEmpty() || state == State.WORKING) return false;
        if (tts != null) tts.stop();
        appVoice.stopNow();
        paused = false;
        currentIndex = 0;
        int gen = ++generation;
        allTranslated = true;
        useApp = wantAppVoice();
        applyPhoneVoice();
        speakFrom(0, gen, false);
        return true;
    }

    public void stop() {
        generation++;
        stopInternal();
        setState(State.IDLE);
        status(null);
    }

    private void stopInternal() {
        lastNote = null;
        if (tts != null) tts.stop();
        appVoice.stopNow();
        spoken.clear();
        currentIndex = 0;
        allTranslated = false;
        paused = false;
    }

    public void shutdown() {
        generation++;
        appVoice.stopNow();
        offline.stop();
        worker.shutdownNow();
        voiceThread.shutdownNow();
        if (tts != null) {
            tts.stop();
            tts.shutdown();
            tts = null;
        }
    }

    private void maybeFinish() {
        if (allTranslated && !paused && currentIndex >= spoken.size()) finish();
    }

    private void finish() {
        setState(State.IDLE);
        status(lastNote);
    }

    private final UtteranceProgressListener progress = new UtteranceProgressListener() {
        @Override public void onStart(final String id) {
            main.post(new Runnable() {
                @Override public void run() {
                    int[] p = parse(id);
                    if (p != null && p[0] == generation) currentIndex = p[1];
                }
            });
        }

        @Override public void onDone(final String id) {
            main.post(new Runnable() {
                @Override public void run() {
                    int[] p = parse(id);
                    if (p == null || p[0] != generation || paused) return;
                    currentIndex = p[1] + 1;
                    maybeFinish();
                }
            });
        }

        @Override public void onError(String id) { onDone(id); }
    };

    private static int[] parse(String id) {
        if (id == null) return null;
        try {
            String[] s = id.split(":");
            return new int[]{Integer.parseInt(s[0]), Integer.parseInt(s[1])};
        } catch (Exception e) {
            return null;
        }
    }

    /** Packs screen lines into small batches, so speaking can start early. */
    private static List<List<String>> group(List<String> pieces) {
        List<List<String>> out = new ArrayList<List<String>>();
        List<String> cur = new ArrayList<String>();
        int chars = 0;
        for (String p : pieces) {
            String line = p.replace('\n', ' ').trim();
            if (line.isEmpty()) continue;
            if (!cur.isEmpty() && (cur.size() >= BATCH_LINES || chars + line.length() > BATCH_CHARS)) {
                out.add(cur);
                cur = new ArrayList<String>();
                chars = 0;
            }
            cur.add(line);
            chars += line.length();
        }
        if (!cur.isEmpty()) out.add(cur);
        // The first batch is kept short, so the voice starts quickly.
        if (!out.isEmpty() && out.get(0).size() > 3) {
            List<String> first = out.remove(0);
            out.add(0, new ArrayList<String>(first.subList(3, first.size())));
            out.add(0, new ArrayList<String>(first.subList(0, 3)));
        }
        return out;
    }

    private void setState(final State s) {
        if (s == State.IDLE) {
            main.removeCallbacks(idleRelease);
            main.postDelayed(idleRelease, IDLE_RELEASE_MS);
        } else {
            main.removeCallbacks(idleRelease);
        }
        if (state == s) return;
        state = s;
        main.post(new Runnable() {
            @Override public void run() { listener.onStateChanged(s); }
        });
    }

    private void status(final String msg) {
        main.post(new Runnable() {
            @Override public void run() { listener.onStatus(msg); }
        });
    }
}
