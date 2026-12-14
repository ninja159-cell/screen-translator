package com.screentranslator.app;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;

/**
 * Online translation. Uses Google Translate's public web endpoint (auto-detects the
 * source language), with MyMemory as a fallback. Must be called off the main thread.
 */
public final class WebTranslator {
    private WebTranslator() {}

    public static final class Result {
        public final String text;
        public final String detectedLang;   // may be null
        Result(String text, String detectedLang) {
            this.text = text;
            this.detectedLang = detectedLang;
        }
    }

    public static Result translate(String text, String target) throws IOException {
        try {
            return google(text, target);
        } catch (Exception first) {
            try {
                return myMemory(text, target);
            } catch (Exception second) {
                throw new IOException("translation failed", first);
            }
        }
    }

    private static Result google(String text, String target) throws Exception {
        String url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl="
                + enc(target) + "&dt=t&ie=UTF-8&oe=UTF-8&q=" + enc(text);
        JSONArray root = new JSONArray(get(url));
        StringBuilder out = new StringBuilder();
        JSONArray parts = root.optJSONArray(0);
        if (parts != null) {
            for (int i = 0; i < parts.length(); i++) {
                JSONArray p = parts.optJSONArray(i);
                if (p != null && !p.isNull(0)) out.append(p.optString(0, ""));
            }
        }
        String detected = root.length() > 2 && !root.isNull(2) ? root.optString(2, null) : null;
        if (out.length() == 0) throw new IOException("empty");
        return new Result(out.toString(), detected);
    }

    private static Result myMemory(String text, String target) throws Exception {
        // MyMemory takes up to ~500 characters per call and needs the source language.
        StringBuilder out = new StringBuilder();
        String[] lines = text.split("\n");
        for (String line : lines) {
            if (line.trim().isEmpty()) { out.append('\n'); continue; }
            String url = "https://api.mymemory.translated.net/get?langpair="
                    + enc("en|" + target) + "&q=" + enc(line.length() > 480 ? line.substring(0, 480) : line);
            JSONObject o = new JSONObject(get(url));
            String t = o.getJSONObject("responseData").optString("translatedText", line);
            out.append(t).append('\n');
        }
        return new Result(out.toString().trim(), null);
    }

    private static String get(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(15000);
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) ScreenTranslator/1.0");
        try {
            int code = c.getResponseCode();
            if (code != 200) throw new IOException("HTTP " + code);
            InputStream in = c.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return bos.toString("UTF-8");
        } finally {
            c.disconnect();
        }
    }

    private static String enc(String s) throws IOException {
        return URLEncoder.encode(s, "UTF-8");
    }
}
