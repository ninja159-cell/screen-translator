package com.screentranslator.app;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * App names the user taught the assistant: when it asked "क्या आपका मतलब X?" and the
 * user said yes, the spoken name opens X straight away next time. Stored on the phone only.
 */
public final class Learned {

    private static final String PREFS = "learned_names";

    private Learned() { }

    private static String key(String spoken) {
        return AppMatcher.norm(AppMatcher.stripFillers(spoken == null ? "" : spoken)).trim();
    }

    public static void put(Context c, String spoken, AppMatcher.App app) {
        String k = key(spoken);
        if (k.isEmpty() || app == null) return;
        prefs(c).edit().putString(k, app.pkg + "/" + app.cls).apply();
    }

    /** The taught app for this name, if it is still installed. */
    public static AppMatcher.App find(Context c, AppMatcher m, String spoken) {
        String v = prefs(c).getString(key(spoken), null);
        if (v == null) return null;
        int slash = v.indexOf('/');
        String pkg = slash > 0 ? v.substring(0, slash) : v;
        String cls = slash > 0 ? v.substring(slash + 1) : "";
        AppMatcher.App samePkg = null;
        for (AppMatcher.App a : m.apps()) {
            if (!a.pkg.equals(pkg)) continue;
            if (a.cls.equals(cls)) return a;
            if (samePkg == null) samePkg = a;
        }
        return samePkg;
    }

    public static void clear(Context c) { prefs(c).edit().clear().apply(); }

    public static int count(Context c) { return prefs(c).getAll().size(); }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
