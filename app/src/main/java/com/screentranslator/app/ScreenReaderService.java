package com.screentranslator.app;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Reads the text that is on screen (only when the user presses "बोलो") and shows the
 * floating circle.
 */
public class ScreenReaderService extends AccessibilityService
        implements ReaderEngine.Listener, OverlayController.Callbacks {

    private static ScreenReaderService instance;

    private final Handler main = new Handler(Looper.getMainLooper());
    private ReaderEngine engine;
    private OverlayController overlay;
    private Assistant assistant;
    private final Runnable clearStatus = new Runnable() {
        @Override public void run() { if (overlay != null) overlay.setStatus(null); }
    };

    public static ScreenReaderService get() { return instance; }

    /** True if the user has switched this service on in Accessibility settings. */
    public static boolean isEnabled(Context c) {
        if (instance != null) return true;
        String list = Settings.Secure.getString(c.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (list == null) return false;
        String me = c.getPackageName() + "/" + ScreenReaderService.class.getName();
        String meShort = c.getPackageName() + "/." + ScreenReaderService.class.getSimpleName();
        TextUtils.SimpleStringSplitter s = new TextUtils.SimpleStringSplitter(':');
        s.setString(list);
        while (s.hasNext()) {
            String item = s.next();
            if (item.equalsIgnoreCase(me) || item.equalsIgnoreCase(meShort)) return true;
        }
        return false;
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        engine = new ReaderEngine(this, this);
        assistant = new Assistant(this, this, new Assistant.Host() {
            @Override public void say(String hindi) { if (engine != null) engine.sayShort(hindi); }
            @Override public void status(String text) {
                if (overlay == null) return;
                overlay.setStatus(text);
                main.removeCallbacks(clearStatus);
                main.postDelayed(clearStatus, 5000);
            }
            @Override public void readScreen() { onSpeak(); }
            @Override public void stopSpeaking() { if (engine != null) engine.stop(); }
            @Override public boolean replay() { return engine != null && engine.replay(); }
            @Override public String lastText() {
                String t = engine != null ? engine.lastText() : "";
                if (t.isEmpty()) {
                    History.Item i = History.latest(ScreenReaderService.this);
                    if (i != null) t = i.text;
                }
                return t;
            }
        });
        AppCatalog.refreshSoon(this, 0);
        overlay = new OverlayController(this,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, this);
        // Nothing heavy is loaded here: the translator and voice load on the first "बोलो"
        // and are freed again after a minute and a half of rest.
        if (Langs.isOn(this)) overlay.show();
        MainActivity.notifyChanged();
    }

    // ------------------------------------------------------------ public controls

    public void showCircle() {
        Langs.setOn(this, true);
        if (overlay != null) overlay.show();
        MainActivity.notifyChanged();
    }

    public void hideCircle() {
        Langs.setOn(this, false);
        if (engine != null) {
            engine.stop();
            engine.coolDown();
        }
        if (overlay != null) overlay.remove();
        MainActivity.notifyChanged();
    }

    public Assistant assistant() { return assistant; }

    /** Opens the listening card. */
    public void startVoice() {
        if (engine != null) engine.stop();
        try {
            Intent i = new Intent(this, VoiceActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            startActivity(i);
        } catch (Exception ignored) { }
    }

    public boolean isCircleShown() { return overlay != null && overlay.isShown(); }

    public void testVoice(String text) {
        if (engine != null) engine.say(text);
    }

    public void voiceChanged() {
        if (engine != null) {
            engine.stop();
            engine.applyVoice();
        }
    }

    public void languageChanged() {
        if (engine != null) {
            engine.stop();
            engine.applyVoice();
        }
        if (overlay != null) overlay.refreshChip();
    }

    // ------------------------------------------------------------ overlay callbacks

    @Override public void onSpeak() {
        // let the menu close first so it isn't part of the screen we read
        main.postDelayed(new Runnable() {
            @Override public void run() {
                if (engine == null) return;
                if (overlay != null) overlay.setStatus(getString(R.string.status_reading));
                engine.read(collectScreenText());
            }
        }, 150);
    }

    @Override public void onPauseToggle() {
        if (engine == null) return;
        ReaderEngine.State s = engine.getState();
        if (s == ReaderEngine.State.PAUSED) engine.resume();
        else if (s == ReaderEngine.State.SPEAKING || s == ReaderEngine.State.WORKING) engine.pause();
        else engine.replay();
    }

    @Override public void onLanguagePicked(String code) {
        Langs.setTarget(this, code);
        languageChanged();
        MainActivity.notifyChanged();
    }

    @Override public void onCloseRequested() { hideCircle(); }

    @Override public void onMic() { startVoice(); }

    @Override public void onStateChanged(ReaderEngine.State state) {
        if (overlay != null) overlay.setState(state);
    }

    @Override public void onStatus(String message) {
        if (overlay != null) overlay.setStatus(message);
    }

    // ------------------------------------------------------------ reading the screen

    private List<String> collectScreenText() {
        List<String> out = new ArrayList<String>();
        Set<String> seen = new HashSet<String>();
        List<AccessibilityNodeInfo> roots = new ArrayList<AccessibilityNodeInfo>();

        try {
            List<AccessibilityWindowInfo> windows = getWindows();
            // app windows first, then system windows such as the notification shade
            for (int pass = 0; pass < 2; pass++) {
                for (AccessibilityWindowInfo w : windows) {
                    int t = w.getType();
                    boolean app = t == AccessibilityWindowInfo.TYPE_APPLICATION;
                    boolean sys = t == AccessibilityWindowInfo.TYPE_SYSTEM;
                    if ((pass == 0 && app) || (pass == 1 && sys)) {
                        AccessibilityNodeInfo r = w.getRoot();
                        if (r != null && !getPackageName().contentEquals(
                                r.getPackageName() == null ? "" : r.getPackageName())) {
                            roots.add(r);
                        }
                    }
                }
            }
        } catch (Exception ignored) { }
        if (roots.isEmpty()) {
            AccessibilityNodeInfo r = getRootInActiveWindow();
            if (r != null) roots.add(r);
        }

        for (AccessibilityNodeInfo r : roots) walk(r, out, seen, 0);
        return out;
    }

    private void walk(AccessibilityNodeInfo node, List<String> out, Set<String> seen, int depth) {
        if (node == null || depth > 60 || out.size() > 400) return;
        if (node.isVisibleToUser()) {
            CharSequence text = node.getText();
            boolean hint = Build.VERSION.SDK_INT >= 26 && node.isShowingHintText();
            String s = null;
            if (!TextUtils.isEmpty(text) && !hint && !node.isPassword()) {
                s = text.toString();
            } else if (node.getChildCount() == 0) {
                CharSequence d = node.getContentDescription();
                if (!TextUtils.isEmpty(d) && d.length() >= 12) s = d.toString();
            }
            if (s != null) {
                s = s.replaceAll("\\s+", " ").trim();
                if (worthReading(s) && seen.add(s)) out.add(s);
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) walk(child, out, seen, depth + 1);
        }
    }

    private static boolean worthReading(String s) {
        int letters = 0;
        for (int i = 0; i < s.length(); i++) if (Character.isLetter(s.charAt(i))) letters++;
        return letters >= 2;
    }

    // ------------------------------------------------------------ lifecycle

    @Override public void onAccessibilityEvent(AccessibilityEvent event) { }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        // The phone is short of memory: give back the translator and the voice model.
        if (level >= TRIM_MEMORY_RUNNING_LOW && engine != null) engine.trimMemory();
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        if (engine != null) engine.trimMemory();
    }

    @Override public void onInterrupt() { }

    @Override
    public void onDestroy() {
        instance = null;
        if (overlay != null) overlay.remove();
        if (engine != null) engine.shutdown();
        MainActivity.notifyChanged();
        super.onDestroy();
    }
}
