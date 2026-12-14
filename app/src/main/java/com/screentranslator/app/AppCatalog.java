package com.screentranslator.app;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The phone's own list of apps (everything that has an icon in the app drawer). */
public final class AppCatalog {

    private static volatile AppMatcher matcher;
    private static volatile long loadedAt;
    private static volatile boolean loading;

    private AppCatalog() { }

    public static AppMatcher get(Context c) {
        AppMatcher m = matcher;
        return m != null ? m : reload(c);
    }

    public static long ageMs() { return matcher == null ? Long.MAX_VALUE : SystemClock.elapsedRealtime() - loadedAt; }

    public static int count() {
        AppMatcher m = matcher;
        if (m == null) return 0;
        Set<String> pk = new HashSet<String>();
        for (AppMatcher.App a : m.apps()) pk.add(a.pkg + "/" + a.cls);
        return pk.size();
    }

    public static synchronized AppMatcher reload(Context c) {
        PackageManager pm = c.getPackageManager();
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> found;
        try {
            found = pm.queryIntentActivities(i, 0);
        } catch (Exception e) {
            found = new ArrayList<ResolveInfo>();
        }
        List<AppMatcher.App> list = new ArrayList<AppMatcher.App>();
        Set<String> seen = new HashSet<String>();
        String me = c.getPackageName();
        for (ResolveInfo r : found) {
            if (r.activityInfo == null) continue;
            String pkg = r.activityInfo.packageName, cls = r.activityInfo.name;
            if (me.equals(pkg)) continue;
            String label = safe(r.loadLabel(pm));
            if (label.length() > 0 && seen.add(pkg + "/" + cls + "/" + label)) list.add(new AppMatcher.App(label, pkg, cls));
            String appLabel = r.activityInfo.applicationInfo == null ? "" : safe(r.activityInfo.applicationInfo.loadLabel(pm));
            if (appLabel.length() > 0 && seen.add(pkg + "/" + cls + "/" + appLabel)) list.add(new AppMatcher.App(appLabel, pkg, cls));
        }
        matcher = new AppMatcher(list);
        loadedAt = SystemClock.elapsedRealtime();
        return matcher;
    }

    /** Refreshes in the background when the list is older than maxAgeMs (new installs). */
    public static void refreshSoon(final Context c, long maxAgeMs) {
        if (loading || ageMs() < maxAgeMs) return;
        loading = true;
        final Context app = c.getApplicationContext();
        new Thread(new Runnable() {
            @Override public void run() {
                try { reload(app); } catch (Throwable ignored) { } finally { loading = false; }
            }
        }, "app-list").start();
    }

    public static Intent launchIntent(AppMatcher.App a) {
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        i.setClassName(a.pkg, a.cls);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        return i;
    }

    private static String safe(CharSequence s) {
        return s == null ? "" : s.toString().replaceAll("\\s+", " ").trim();
    }
}
