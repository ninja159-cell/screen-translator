package com.screentranslator.app;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * The last few things the app translated and read out. Kept only on the phone,
 * in the app's private storage; nothing is sent anywhere.
 */
public final class History {

    public static final int MAX = 30;
    private static final String FILE = "history.json";
    private static final int MAX_CHARS = 4000;

    public static final class Item {
        public final long time;
        public final String lang, text;
        Item(long time, String lang, String text) { this.time = time; this.lang = lang; this.text = text; }
    }

    private History() { }

    private static final Object LOCK = new Object();

    /** Adds a reading. Any thread; the file write happens off the main thread. */
    public static void add(final Context c, final String lang, String text) {
        if (text == null) return;
        text = text.trim();
        if (text.isEmpty()) return;
        if (text.length() > MAX_CHARS) text = text.substring(0, MAX_CHARS) + "…";
        final String t = text;
        final Context app = c.getApplicationContext();
        new Thread(new Runnable() {
            @Override public void run() {
                synchronized (LOCK) {
                    List<Item> list = readLocked(app);
                    if (!list.isEmpty() && list.get(0).text.equals(t)) return;   // same screen read twice
                    list.add(0, new Item(System.currentTimeMillis(), lang, t));
                    while (list.size() > MAX) list.remove(list.size() - 1);
                    writeLocked(app, list);
                }
            }
        }, "history").start();
    }

    public static List<Item> list(Context c) {
        synchronized (LOCK) { return readLocked(c.getApplicationContext()); }
    }

    public static Item latest(Context c) {
        List<Item> l = list(c);
        return l.isEmpty() ? null : l.get(0);
    }

    public static void clear(Context c) {
        synchronized (LOCK) { new File(c.getApplicationContext().getFilesDir(), FILE).delete(); }
    }

    private static List<Item> readLocked(Context c) {
        List<Item> out = new ArrayList<Item>();
        File f = new File(c.getFilesDir(), FILE);
        if (!f.exists()) return out;
        try {
            FileInputStream in = new FileInputStream(f);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            JSONArray a = new JSONArray(new String(bo.toByteArray(), "UTF-8"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                out.add(new Item(o.optLong("t"), o.optString("l", "hi"), o.optString("x", "")));
            }
        } catch (Exception ignored) { }
        return out;
    }

    private static void writeLocked(Context c, List<Item> list) {
        try {
            JSONArray a = new JSONArray();
            for (Item i : list) {
                JSONObject o = new JSONObject();
                o.put("t", i.time);
                o.put("l", i.lang);
                o.put("x", i.text);
                a.put(o);
            }
            File tmp = new File(c.getFilesDir(), FILE + ".tmp");
            FileOutputStream out = new FileOutputStream(tmp);
            out.write(a.toString().getBytes("UTF-8"));
            out.close();
            tmp.renameTo(new File(c.getFilesDir(), FILE));
        } catch (Exception ignored) { }
    }
}
