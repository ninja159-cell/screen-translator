package com.screentranslator.app;

import android.accessibilityservice.AccessibilityService;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.os.BatteryManager;
import android.os.Build;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.Calendar;
import java.util.List;

/**
 * Carries out what the user said. Opening apps works on its own; anything on the screen
 * of another app needs the accessibility service. It never sends, deletes, pays or calls
 * without a clear "हाँ भेजो" (or a press of the confirm button).
 */
public final class Assistant {

    public interface Host {
        void say(String hindi);
        void status(String text);
        void readScreen();
        void stopSpeaking();
        boolean replay();
        String lastText();
    }

    /** What the listening card should do next. */
    public static final class Result {
        public String message;          // shown on the card (and the circle)
        public boolean confirm;         // ask for "हाँ भेजो"
        public boolean askYes;          // ask a plain yes / no
        public boolean retry;           // offer "फिर से बोलें"
        public boolean keepOpen;        // card stays (message is an error or a question)
    }

    private static final long ACT_DELAY = 450;      // after the listening card has closed
    private static final long PENDING_MS = 45000;

    private final Context ctx;
    private final AccessibilityService svc;          // null when screen control is off
    private final ScreenActions screen;
    private final Host host;
    private final Handler main = new Handler(Looper.getMainLooper());

    private AccessibilityNodeInfo pendingNode;
    private String pendingLabel, pendingSpoken;
    private long pendingAt;
    private AppMatcher.App suggestion;
    private String suggestionSpoken;
    private long suggestionAt;

    public Assistant(Context c, AccessibilityService svc, Host host) {
        ctx = c.getApplicationContext();
        this.svc = svc;
        this.host = host;
        screen = svc == null ? null : new ScreenActions(svc);
    }

    public boolean waitingForConfirm() {
        return pendingLabel != null && SystemClock.elapsedRealtime() - pendingAt < PENDING_MS;
    }

    public boolean waitingForYes() {
        return suggestion != null && SystemClock.elapsedRealtime() - suggestionAt < PENDING_MS;
    }

    public String pendingLabel() { return pendingLabel; }

    public void cancelPending() {
        pendingNode = null;
        pendingLabel = null;
        suggestion = null;
    }

    // ------------------------------------------------------------ main entry

    /** Main thread, while the listening card is still on screen. */
    public Result handle(List<String> heard, Activity from) {
        AppCatalog.refreshSoon(ctx, 30000);
        boolean conf = waitingForConfirm(), yes = waitingForYes();
        CommandParser.Command cmd = null;
        for (String h : heard) {
            CommandParser.Command c = CommandParser.parse(h, conf, yes);
            if (c.type != CommandParser.Type.UNKNOWN) { cmd = c; break; }
        }
        if (cmd == null) {
            Result r = new Result();
            r.message = heard.isEmpty() ? s(R.string.as_not_heard) : s(R.string.as_not_understood, heard.get(0));
            r.retry = true;
            r.keepOpen = true;
            return r;
        }
        // for app names, the other things the phone heard may spell the name better
        if (cmd.type == CommandParser.Type.OPEN) {
            AppMatcher m = AppCatalog.get(ctx);
            double best = score(m, cmd.target);
            for (String h : heard) {
                CommandParser.Command c = CommandParser.parse(h, conf, yes);
                if (c.type != CommandParser.Type.OPEN) continue;
                double sc = score(m, c.target);
                if (sc > best + 0.05) { best = sc; cmd = c; }
            }
        }
        return run(cmd, from);
    }

    private static double score(AppMatcher m, String target) {
        AppMatcher.Match b = m.best(target);
        return b == null ? 0 : b.score;
    }

    private Result run(final CommandParser.Command cmd, Activity from) {
        Result r = new Result();
        switch (cmd.type) {
            case CONFIRM: return confirm(r);
            case CANCEL:
                cancelPending();
                r.message = s(R.string.as_cancelled);
                return r;
            case YES:
                if (waitingForConfirm()) {
                    r.message = s(R.string.as_say_clear_yes, pendingLabel);
                    r.confirm = true;
                    r.keepOpen = true;
                    return r;
                }
                if (waitingForYes()) {
                    AppMatcher.App a = suggestion;
                    suggestion = null;
                    Learned.put(ctx, suggestionSpoken, a);   // next time this name opens it directly
                    return launch(a, from, r);
                }
                r.message = s(R.string.as_nothing_pending);
                return r;
            case OPEN: return open(cmd, from, r);
            case OPEN_ITEM: return openItem(cmd, from, r);
            case TAP: return tap(cmd.target, cmd.heard, r);
            case TYPE:
                if (!needScreen(r)) return r;
                later(new Runnable() {
                    @Override public void run() {
                        if (screen.type(cmd.target)) {
                            report(s(R.string.as_typed, cmd.target), true);
                        } else {
                            report(s(R.string.as_no_box), true);
                        }
                    }
                });
                r.message = s(R.string.as_typing);
                return r;
            case READ:
                if (!needScreen(r)) return r;
                later(new Runnable() { @Override public void run() { host.readScreen(); } });
                r.message = s(R.string.status_reading);
                return r;
            case STOP:
                host.stopSpeaking();
                r.message = s(R.string.as_stopped);
                return r;
            case BACK: return global(AccessibilityService.GLOBAL_ACTION_BACK, R.string.as_back, r);
            case HOME: return global(AccessibilityService.GLOBAL_ACTION_HOME, R.string.as_home, r);
            case RECENTS: return global(AccessibilityService.GLOBAL_ACTION_RECENTS, R.string.as_recents, r);
            case NOTIFICATIONS: return global(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS, R.string.as_notifications, r);
            case SCROLL_DOWN:
            case SCROLL_UP:
                if (!needScreen(r)) return r;
                final boolean down = cmd.type == CommandParser.Type.SCROLL_DOWN;
                later(new Runnable() { @Override public void run() { screen.scroll(down); } });
                r.message = s(down ? R.string.as_scroll_down : R.string.as_scroll_up);
                return r;
            case TORCH_ON:
            case TORCH_OFF:
                boolean on = cmd.type == CommandParser.Type.TORCH_ON;
                r.message = torch(on) ? s(on ? R.string.as_torch_on : R.string.as_torch_off) : s(R.string.as_torch_fail);
                return r;
            case TIME: return answer(timeNow(), r);
            case DATE: return answer(dateNow(), r);
            case BATTERY: return answer(battery(), r);
            case VOLUME_UP:
            case VOLUME_DOWN:
                return answer(volume(cmd.type == CommandParser.Type.VOLUME_UP), r);
            case SLOWER:
            case FASTER: {
                int i = Langs.speedIndex(ctx) + (cmd.type == CommandParser.Type.FASTER ? 1 : -1);
                Langs.setSpeedIndex(ctx, i);
                String name = ctx.getResources().getStringArray(R.array.speed_names)[Langs.speedIndex(ctx)];
                return answer(s(R.string.as_speed, name), r);
            }
            case REPEAT:
                if (host.replay()) {
                    r.message = s(R.string.as_repeat);
                } else {
                    r.message = s(R.string.as_nothing_to_repeat);
                    r.keepOpen = true;
                }
                return r;
            case COPY: {
                String t = host.lastText();
                if (t == null || t.isEmpty()) {
                    r.message = s(R.string.as_nothing_to_copy);
                    r.keepOpen = true;
                    return r;
                }
                ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
                cm.setPrimaryClip(ClipData.newPlainText(s(R.string.app_name), t));
                return answer(s(R.string.as_copied), r);
            }
            case SHARE: {
                String t = host.lastText();
                if (t == null || t.isEmpty()) {
                    r.message = s(R.string.as_nothing_to_copy);
                    r.keepOpen = true;
                    return r;
                }
                Intent send = new Intent(Intent.ACTION_SEND);
                send.setType("text/plain");
                send.putExtra(Intent.EXTRA_TEXT, t);
                Intent chooser = Intent.createChooser(send, s(R.string.share_title));
                chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    if (from != null) from.startActivity(chooser); else ctx.startActivity(chooser);
                    r.message = s(R.string.as_share);
                } catch (Exception e) {
                    r.message = s(R.string.as_share_failed);
                    r.keepOpen = true;
                }
                return r;
            }
            case SCREENSHOT:
                if (Build.VERSION.SDK_INT < 28) return answer(s(R.string.as_not_on_this_phone), r);
                if (!needScreen(r)) return r;
                // wait until the listening card has gone so it isn't in the picture
                main.postDelayed(new Runnable() {
                    @Override public void run() { svc.performGlobalAction(9 /* TAKE_SCREENSHOT */); }
                }, 900);
                r.message = s(R.string.as_screenshot);
                return r;
            case LOCK:
                if (Build.VERSION.SDK_INT < 28) return answer(s(R.string.as_not_on_this_phone), r);
                if (!needScreen(r)) return r;
                later(new Runnable() {
                    @Override public void run() { svc.performGlobalAction(8 /* LOCK_SCREEN */); }
                });
                r.message = s(R.string.as_lock);
                return r;
            case HELP:
                r.message = s(R.string.as_help);
                r.keepOpen = true;
                return r;
            default:
                r.message = s(R.string.as_not_understood, cmd.heard);
                r.retry = true;
                r.keepOpen = true;
                return r;
        }
    }

    // ------------------------------------------------------------ apps

    private Result open(final CommandParser.Command cmd, Activity from, Result r) {
        AppMatcher m = AppCatalog.get(ctx);
        AppMatcher.App taught = Learned.find(ctx, m, cmd.target);
        if (taught != null) return launch(taught, from, r);
        List<AppMatcher.Match> rank = m.rank(cmd.target);
        if (!strong(rank) && AppCatalog.ageMs() > 10000) {          // maybe a new app was installed
            m = AppCatalog.reload(ctx);
            rank = m.rank(cmd.target);
        }
        AppMatcher.Match best = rank.isEmpty() ? null : rank.get(0);
        boolean isStrong = strong(rank) && (!cmd.bareName || best.score >= 0.85);
        if (isStrong) return launch(best.app, from, r);

        // not an app: maybe something on the screen ("राहुल खोलो", "Wi-Fi खोलो")
        if (screen != null) {
            ScreenActions.Found f = screen.find(cmd.target, cmd.bareName ? 0.85 : 0.7);
            if (f != null) return pressFound(f, cmd.heard, r);
        }
        if (best != null && best.score >= 0.45 && !cmd.bareName) {
            suggestion = best.app;
            suggestionSpoken = cmd.target;
            suggestionAt = SystemClock.elapsedRealtime();
            r.message = s(R.string.as_did_you_mean, best.app.label);
            r.askYes = true;
            r.keepOpen = true;
            return r;
        }
        r.message = cmd.bareName ? s(R.string.as_not_understood, cmd.heard) : s(R.string.as_app_not_found, cmd.target);
        r.retry = true;
        r.keepOpen = true;
        return r;
    }

    /** Sure enough to open without asking. */
    private static boolean strong(List<AppMatcher.Match> rank) {
        if (rank.isEmpty()) return false;
        AppMatcher.Match a = rank.get(0);
        if (a.score >= 0.8) return true;
        double second = 0;
        for (int i = 1; i < rank.size(); i++) {
            if (!rank.get(i).app.pkg.equals(a.app.pkg)) { second = rank.get(i).score; break; }
        }
        return a.score >= 0.62 && a.score - second >= 0.08;
    }

    private Result launch(AppMatcher.App a, Activity from, Result r) {
        try {
            if (from != null) from.startActivity(AppCatalog.launchIntent(a));
            else ctx.startActivity(AppCatalog.launchIntent(a));
            r.message = s(R.string.as_opening, a.label);
            host.status(r.message);
            host.say(s(R.string.as_opening_say, a.label));
        } catch (Exception e) {
            r.message = s(R.string.as_open_failed, a.label);
            r.keepOpen = true;
        }
        return r;
    }

    // ------------------------------------------------------------ screen

    private boolean needScreen(Result r) {
        if (screen != null) return true;
        r.message = s(R.string.as_need_a11y);
        r.keepOpen = true;
        return false;
    }

    private Result openItem(final CommandParser.Command cmd, Activity from, Result r) {
        if (!needScreen(r)) return r;
        long wait = ACT_DELAY;
        if (!cmd.inApp.isEmpty()) {
            List<AppMatcher.Match> rank = AppCatalog.get(ctx).rank(cmd.inApp);
            if (!strong(rank)) {
                r.message = s(R.string.as_app_not_found, cmd.inApp);
                r.retry = true;
                r.keepOpen = true;
                return r;
            }
            launch(rank.get(0).app, from, r);
            wait = 2200;                                 // let the app open
        } else {
            r.message = cmd.ordinal != 0 ? s(R.string.as_opening_item_n) : s(R.string.as_finding, cmd.target);
        }
        final int[] tries = {0};
        main.postDelayed(new Runnable() {
            @Override public void run() {
                boolean done = openItemNow(cmd);
                if (!done && ++tries[0] < 3) { main.postDelayed(this, 900); return; }
                if (!done) {
                    report(cmd.ordinal != 0 ? s(R.string.as_no_list) : s(R.string.as_not_on_screen, cmd.target), true);
                } else if (cmd.readAfter) {
                    main.postDelayed(new Runnable() { @Override public void run() { host.readScreen(); } }, 1800);
                }
            }
        }, wait);
        return r;
    }

    private boolean openItemNow(CommandParser.Command cmd) {
        if (cmd.ordinal != 0) {
            List<AccessibilityNodeInfo> rows = screen.listRows();
            if (rows.isEmpty()) return false;
            int i = cmd.ordinal > 0 ? cmd.ordinal - 1 : rows.size() - 1;
            if (i >= rows.size()) return false;
            AccessibilityNodeInfo row = rows.get(i);
            if (!screen.press(row)) return false;
            host.status(s(R.string.as_opened, shortText(ScreenActions.textOf(row))));
            return true;
        }
        ScreenActions.Found f = screen.find(cmd.target, 0.62);
        if (f == null) return false;
        // a short label like "Send" or "Pay" is a button, not a chat or mail: never pressed here
        if (f.label.trim().split("\\s+").length <= 3 && ScreenActions.risky(f.node, cmd.target)) {
            report(s(R.string.as_risky_item, f.label), true);
            return true;
        }
        if (!screen.press(f.node)) return false;
        host.status(s(R.string.as_opened, shortText(f.label)));
        return true;
    }

    private Result tap(String target, String heard, Result r) {
        if (!needScreen(r)) return r;
        ScreenActions.Found f = screen.find(target, 0.62);
        if (f == null) {
            r.message = s(R.string.as_not_on_screen, target);
            r.retry = true;
            r.keepOpen = true;
            return r;
        }
        return pressFound(f, heard, r);
    }

    private Result pressFound(final ScreenActions.Found f, String heard, Result r) {
        if (ScreenActions.risky(f.node, heard)) {
            pendingNode = f.node;
            pendingLabel = shortText(f.label);
            pendingSpoken = heard;
            pendingAt = SystemClock.elapsedRealtime();
            r.message = s(R.string.as_confirm_q, pendingLabel);
            r.confirm = true;
            r.keepOpen = true;
            return r;
        }
        later(new Runnable() {
            @Override public void run() {
                if (!screen.press(f.node)) report(s(R.string.as_press_failed, shortText(f.label)), true);
            }
        });
        r.message = s(R.string.as_pressing, shortText(f.label));
        return r;
    }

    /** "हाँ भेजो" said, or the confirm button pressed. */
    public Result confirm(Result r) {
        if (r == null) r = new Result();
        if (!waitingForConfirm() || screen == null) {
            cancelPending();
            r.message = s(R.string.as_nothing_pending);
            return r;
        }
        final AccessibilityNodeInfo node = pendingNode;
        final String label = pendingLabel;
        cancelPending();
        later(new Runnable() {
            @Override public void run() {
                AccessibilityNodeInfo n = node;
                if (n == null || !n.refresh() || !n.isVisibleToUser()) {
                    ScreenActions.Found again = screen.find(label, 0.62);
                    n = again == null ? null : again.node;
                }
                if (n == null || !screen.press(n)) report(s(R.string.as_press_failed, label), true);
                else host.status(s(R.string.as_pressed, label));
            }
        });
        r.message = s(R.string.as_pressing, label);
        return r;
    }

    private Result global(final int action, int msg, Result r) {
        if (!needScreen(r)) return r;
        later(new Runnable() { @Override public void run() { svc.performGlobalAction(action); } });
        r.message = s(msg);
        return r;
    }

    private boolean torch(boolean on) {
        try {
            CameraManager cm = (CameraManager) ctx.getSystemService(Context.CAMERA_SERVICE);
            for (String id : cm.getCameraIdList()) {
                Boolean flash = cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                if (flash != null && flash) {
                    cm.setTorchMode(id, on);
                    return true;
                }
            }
        } catch (Exception ignored) { }
        return false;
    }

    // ------------------------------------------------------------ quick answers

    /** Shows the answer and also says it (short answers only). */
    private Result answer(String text, Result r) {
        r.message = text;
        host.status(text);
        host.say(text);
        return r;
    }

    private static final String[] DAYS = {"रविवार", "सोमवार", "मंगलवार", "बुधवार", "गुरुवार", "शुक्रवार", "शनिवार"};
    private static final String[] MONTHS = {"जनवरी", "फ़रवरी", "मार्च", "अप्रैल", "मई", "जून", "जुलाई", "अगस्त",
            "सितंबर", "अक्टूबर", "नवंबर", "दिसंबर"};

    private String timeNow() {
        Calendar c = Calendar.getInstance();
        int h = c.get(Calendar.HOUR_OF_DAY), m = c.get(Calendar.MINUTE);
        String part = h < 4 ? "रात" : h < 12 ? "सुबह" : h < 16 ? "दोपहर" : h < 20 ? "शाम" : "रात";
        int h12 = h % 12 == 0 ? 12 : h % 12;
        return m == 0 ? s(R.string.as_time_exact, part, h12) : s(R.string.as_time, part, h12, m);
    }

    private String dateNow() {
        Calendar c = Calendar.getInstance();
        return s(R.string.as_date, DAYS[c.get(Calendar.DAY_OF_WEEK) - 1], c.get(Calendar.DAY_OF_MONTH),
                MONTHS[c.get(Calendar.MONTH)], c.get(Calendar.YEAR));
    }

    private String battery() {
        try {
            BatteryManager bm = (BatteryManager) ctx.getSystemService(Context.BATTERY_SERVICE);
            int pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
            if (pct <= 0 || pct > 100) return s(R.string.as_battery_unknown);
            boolean charging = Build.VERSION.SDK_INT >= 23 && bm.isCharging();
            return s(charging ? R.string.as_battery_charging : R.string.as_battery, pct);
        } catch (Exception e) {
            return s(R.string.as_battery_unknown);
        }
    }

    private String volume(boolean up) {
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            for (int i = 0; i < 2; i++) {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                        up ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER, i == 0 ? AudioManager.FLAG_SHOW_UI : 0);
            }
            int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            int now = am.getStreamVolume(AudioManager.STREAM_MUSIC);
            int pct = max > 0 ? Math.round(now * 100f / max) : 0;
            return s(up ? R.string.as_volume_up : R.string.as_volume_down, pct);
        } catch (Exception e) {
            return s(R.string.as_volume_fail);
        }
    }

    // ------------------------------------------------------------ helpers

    private void later(Runnable r) { main.postDelayed(r, ACT_DELAY); }

    private void report(String msg, boolean speak) {
        host.status(msg);
        if (speak) host.say(msg);
    }

    private static String shortText(String s) {
        if (s == null) return "";
        s = s.replaceAll("\\s+", " ").trim();
        return s.length() > 40 ? s.substring(0, 40) + "…" : s;
    }

    private String s(int id, Object... args) { return ctx.getString(id, args); }
}
