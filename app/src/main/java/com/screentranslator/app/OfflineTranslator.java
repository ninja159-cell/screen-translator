package com.screentranslator.app;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.AssetManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * English -> Hindi translation that runs fully on the phone.
 *
 * Mozilla's Bergamot engine (WebAssembly) and Mozilla's en-hi model are packed inside the
 * app. They run in a hidden WebView whose every request is answered from the app's own
 * files, so nothing is sent over the internet.
 */
public class OfflineTranslator {

    private static final String HOST = "appassets.androidplatform.net";
    private static final String PAGE = "https://" + HOST + "/mt/index.html";
    private static final long READY_WAIT_MS = 45000;
    private static final long CALL_WAIT_MS = 60000;

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private WebView web;
    private volatile boolean ready = false;
    private volatile String failure = null;
    private CountDownLatch readyLatch = new CountDownLatch(1);

    private final AtomicInteger ids = new AtomicInteger(1);
    private final Map<Integer, Call> calls = new HashMap<Integer, Call>();

    private static final class Call {
        final CountDownLatch done = new CountDownLatch(1);
        String json;
        String error;
    }

    public OfflineTranslator(Context context) {
        ctx = context.getApplicationContext();
    }

    public boolean isReady() { return ready; }

    public String failure() { return failure; }

    /** Starts loading the engine and model in the background. Main thread only. */
    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    public void start() {
        if (web != null) return;
        ready = false;
        failure = null;
        readyLatch = new CountDownLatch(1);
        try {
            web = new WebView(ctx);
        } catch (Throwable t) {
            failure = "WebView: " + t;
            readyLatch.countDown();
            return;
        }
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setBlockNetworkImage(true);
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        web.addJavascriptInterface(new Bridge(), "ST");
        web.setWebViewClient(new LocalOnlyClient(ctx.getAssets()));
        web.loadUrl(PAGE);
    }

    /** Frees the engine and its memory. Main thread only. */
    public void stop() {
        ready = false;
        if (web != null) {
            try {
                web.stopLoading();
                web.loadUrl("about:blank");
                web.destroy();
            } catch (Throwable ignored) { }
            web = null;
        }
        synchronized (calls) {
            for (Call c : calls.values()) {
                c.error = "stopped";
                c.done.countDown();
            }
            calls.clear();
        }
        readyLatch.countDown();
    }

    /**
     * Translates English lines into Hindi. Blocks, so call it from a worker thread.
     * Returns null when the offline engine can't be used.
     */
    public List<String> translate(List<String> lines) {
        if (lines.isEmpty()) return new ArrayList<String>();
        try {
            if (!readyLatch.await(READY_WAIT_MS, TimeUnit.MILLISECONDS) || !ready) return null;
        } catch (InterruptedException e) {
            return null;
        }
        final int id = ids.getAndIncrement();
        final Call call = new Call();
        synchronized (calls) { calls.put(id, call); }

        final String json = new JSONArray(lines).toString();
        main.post(new Runnable() {
            @Override public void run() {
                if (web == null) {
                    call.error = "stopped";
                    call.done.countDown();
                    return;
                }
                web.evaluateJavascript("stTranslate(" + id + "," + JSONObjectQuote(json) + ");", null);
            }
        });
        try {
            call.done.await(CALL_WAIT_MS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            return null;
        } finally {
            synchronized (calls) { calls.remove(id); }
        }
        if (call.json == null) return null;
        try {
            JSONArray a = new JSONArray(call.json);
            if (a.length() != lines.size()) return null;
            List<String> out = new ArrayList<String>(a.length());
            for (int i = 0; i < a.length(); i++) out.add(a.optString(i, ""));
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    /** Puts a string into JavaScript source as a quoted string literal. */
    private static String JSONObjectQuote(String s) {
        return org.json.JSONObject.quote(s);
    }

    private final class Bridge {
        @JavascriptInterface public void onReady() {
            ready = true;
            readyLatch.countDown();
        }

        @JavascriptInterface public void onFail(String why) {
            failure = why;
            ready = false;
            readyLatch.countDown();
        }

        @JavascriptInterface public void onResult(int id, String json) {
            finish(id, json, null);
        }

        @JavascriptInterface public void onError(int id, String why) {
            finish(id, null, why);
        }

        private void finish(int id, String json, String err) {
            Call c;
            synchronized (calls) { c = calls.get(id); }
            if (c == null) return;
            c.json = json;
            c.error = err;
            c.done.countDown();
        }
    }

    /** Serves the page from the app's own files and blocks everything else. */
    private static final class LocalOnlyClient extends WebViewClient {
        private final AssetManager assets;

        LocalOnlyClient(AssetManager a) { assets = a; }

        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            Uri u = request.getUrl();
            String path = u.getPath();
            if ("https".equals(u.getScheme()) && HOST.equals(u.getHost())
                    && path != null && path.startsWith("/mt/") && !path.contains("..")) {
                try {
                    InputStream in = assets.open(path.substring(1));
                    WebResourceResponse r = new WebResourceResponse(mime(path), null, in);
                    Map<String, String> h = new HashMap<String, String>();
                    h.put("Access-Control-Allow-Origin", "https://" + HOST);
                    r.setResponseHeaders(h);
                    return r;
                } catch (Exception ignored) { }
            }
            WebResourceResponse blocked = new WebResourceResponse("text/plain", "utf-8",
                    new ByteArrayInputStream(new byte[0]));
            blocked.setStatusCodeAndReasonPhrase(404, "Not here");
            return blocked;
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            return true;  // never navigate anywhere
        }

        private static String mime(String path) {
            if (path.endsWith(".html")) return "text/html";
            if (path.endsWith(".js")) return "application/javascript";
            if (path.endsWith(".wasm")) return "application/wasm";
            return "application/octet-stream";
        }
    }
}
