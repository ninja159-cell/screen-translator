package com.screentranslator.app;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Finds things on the screen of other apps and presses, types or scrolls there. */
public final class ScreenActions {

    public static final class Found {
        public final AccessibilityNodeInfo node;
        public final String label;
        public final double score;
        Found(AccessibilityNodeInfo n, String l, double s) { node = n; label = l; score = s; }
    }

    private final AccessibilityService svc;

    public ScreenActions(AccessibilityService svc) { this.svc = svc; }

    // ------------------------------------------------------------ which windows

    /** Windows of other apps, the one in use first. */
    List<AccessibilityNodeInfo> roots(boolean includeSystem) {
        List<AccessibilityNodeInfo> first = new ArrayList<AccessibilityNodeInfo>();
        List<AccessibilityNodeInfo> rest = new ArrayList<AccessibilityNodeInfo>();
        String me = svc.getPackageName();
        try {
            for (AccessibilityWindowInfo w : svc.getWindows()) {
                int t = w.getType();
                boolean app = t == AccessibilityWindowInfo.TYPE_APPLICATION;
                boolean sys = t == AccessibilityWindowInfo.TYPE_SYSTEM;
                if (!app && !(includeSystem && sys)) continue;
                AccessibilityNodeInfo r = w.getRoot();
                if (r == null) continue;
                CharSequence pkg = r.getPackageName();
                if (pkg != null && me.contentEquals(pkg)) continue;
                if (app && (w.isActive() || w.isFocused()) && first.isEmpty()) first.add(r); else rest.add(r);
            }
        } catch (Exception ignored) { }
        if (first.isEmpty() && rest.isEmpty()) {
            AccessibilityNodeInfo r = svc.getRootInActiveWindow();
            if (r != null && (r.getPackageName() == null || !me.contentEquals(r.getPackageName()))) first.add(r);
        }
        first.addAll(rest);
        return first;
    }

    // ------------------------------------------------------------ finding by name

    private static final String[][] SYNONYMS = {
            {"send", "भेजो", "भेजें", "भेज", "सेंड"},
            {"delete", "डिलीट", "हटाओ", "हटाएं", "हटाएँ", "मिटाओ", "मिटाएं", "remove"},
            {"call", "voice call", "audio call", "कॉल", "फोन"},
            {"video call", "वीडियो कॉल"},
            {"search", "सर्च", "खोज", "खोजो", "खोजें", "ढूंढो", "ढूंढें"},
            {"reply", "जवाब", "रिप्लाई"},
            {"forward", "फॉरवर्ड", "आगे भेजो"},
            {"share", "शेयर"},
            {"like", "लाइक"},
            {"subscribe", "सब्सक्राइब"},
            {"play", "प्ले", "चलाओ"},
            {"pause", "पॉज़", "रोको"},
            {"next", "अगला", "आगे"},
            {"previous", "पिछला"},
            {"more options", "menu", "मेनू", "मेन्यू", "और विकल्प", "तीन बिंदु"},
            {"navigate up", "back", "पीछे", "वापस"},
            {"close", "बंद", "क्लोज़"},
            {"ok", "ओके", "ठीक है"},
            {"yes", "हाँ"},
            {"no", "नहीं"},
            {"save", "सेव", "सहेजें"},
            {"download", "डाउनलोड"},
            {"attach", "अटैच", "attachment"},
            {"camera", "कैमरा"},
            {"new chat", "नई चैट"},
            {"compose", "नया मेल", "मेल लिखो"},
            {"settings", "सेटिंग", "सेटिंग्स"},
            {"inbox", "इनबॉक्स"},
            {"home", "होम"},
            {"skip ad", "skip", "स्किप", "ऐड स्किप"},
    };

    static List<Phonetic.Form> queries(String spoken) {
        List<Phonetic.Form> out = new ArrayList<Phonetic.Form>();
        String n = AppMatcher.norm(spoken);
        out.add(new Phonetic.Form(n));
        for (String[] group : SYNONYMS) {
            boolean hit = false;
            for (String w : group) if (n.equals(AppMatcher.norm(w))) { hit = true; break; }
            if (!hit) continue;
            for (String w : group) out.add(new Phonetic.Form(w));
        }
        return out;
    }

    private static String labelOf(AccessibilityNodeInfo n) {
        CharSequence t = n.getText();
        boolean hint = Build.VERSION.SDK_INT >= 26 && n.isShowingHintText();
        if (!TextUtils.isEmpty(t) && !hint && !n.isPassword()) return t.toString();
        CharSequence d = n.getContentDescription();
        if (!TextUtils.isEmpty(d)) return d.toString();
        if (Build.VERSION.SDK_INT >= 26) {
            CharSequence h = n.getHintText();
            if (!TextUtils.isEmpty(h) && n.isEditable()) return h.toString();
        }
        return null;
    }

    private static String idWord(AccessibilityNodeInfo n) {
        String id = n.getViewIdResourceName();
        if (id == null) return null;
        int slash = id.lastIndexOf('/');
        return id.substring(slash + 1).replace('_', ' ');
    }

    /** The best match for the spoken name among the visible things on screen, or null. */
    public Found find(String spoken, double minScore) {
        List<Phonetic.Form> qs = queries(spoken);
        Found best = null;
        for (AccessibilityNodeInfo root : roots(true)) {
            List<AccessibilityNodeInfo> all = new ArrayList<AccessibilityNodeInfo>();
            collect(root, all, 0);
            for (AccessibilityNodeInfo n : all) {
                String label = labelOf(n);
                String id = idWord(n);
                double s = 0;
                if (label != null) {
                    Phonetic.Form lf = new Phonetic.Form(label);
                    for (Phonetic.Form q : qs) {
                        double sc = Phonetic.score(q, lf);
                        if (lf.keys.size() > q.keys.size() + 2) sc = Math.max(sc * 0.9, 0.9 * Phonetic.coverage(q, lf) - 0.01 * lf.keys.size());
                        s = Math.max(s, sc);
                    }
                }
                if (id != null && id.length() >= 3) {
                    Phonetic.Form idf = new Phonetic.Form(id);
                    for (Phonetic.Form q : qs) s = Math.max(s, 0.88 * Phonetic.score(q, idf));
                }
                if (s <= 0) continue;
                if (clickTarget(n) != null) s += 0.03;
                if (best == null || s > best.score) {
                    best = new Found(n, label != null ? label : (id != null ? id : spoken), s);
                }
            }
            if (best != null && best.score >= 0.95) break;
        }
        return best != null && best.score >= minScore ? best : null;
    }

    private static void collect(AccessibilityNodeInfo n, List<AccessibilityNodeInfo> out, int depth) {
        if (n == null || depth > 60 || out.size() > 1500) return;
        if (n.isVisibleToUser()) out.add(n);
        for (int i = 0; i < n.getChildCount(); i++) collect(n.getChild(i), out, depth + 1);
    }

    // ------------------------------------------------------------ lists ("पहला मेल")

    /** The rows of the main list on screen, top to bottom. */
    public List<AccessibilityNodeInfo> listRows() {
        List<AccessibilityNodeInfo> roots = roots(false);
        if (roots.isEmpty()) return new ArrayList<AccessibilityNodeInfo>();
        AccessibilityNodeInfo list = biggestScrollable(roots.get(0));
        List<AccessibilityNodeInfo> rows = new ArrayList<AccessibilityNodeInfo>();
        if (list != null) {
            for (int i = 0; i < list.getChildCount(); i++) {
                AccessibilityNodeInfo c = list.getChild(i);
                if (c == null || !c.isVisibleToUser() || !hasText(c, 0)) continue;
                Rect r = new Rect();
                c.getBoundsInScreen(r);
                if (r.height() < 24) continue;
                rows.add(c);
            }
        }
        sortByTop(rows);
        return rows;
    }

    private static boolean hasText(AccessibilityNodeInfo n, int depth) {
        if (n == null || depth > 8) return false;
        if (!TextUtils.isEmpty(n.getText()) || !TextUtils.isEmpty(n.getContentDescription())) return true;
        for (int i = 0; i < n.getChildCount(); i++) if (hasText(n.getChild(i), depth + 1)) return true;
        return false;
    }

    private static void sortByTop(List<AccessibilityNodeInfo> nodes) {
        Collections.sort(nodes, new Comparator<AccessibilityNodeInfo>() {
            @Override public int compare(AccessibilityNodeInfo a, AccessibilityNodeInfo b) {
                Rect ra = new Rect(), rb = new Rect();
                a.getBoundsInScreen(ra);
                b.getBoundsInScreen(rb);
                return ra.top - rb.top;
            }
        });
    }

    /** All the text inside a node, joined, for saying what was opened. */
    public static String textOf(AccessibilityNodeInfo n) {
        StringBuilder b = new StringBuilder();
        textOf(n, b, 0);
        return b.toString().replaceAll("\\s+", " ").trim();
    }

    private static void textOf(AccessibilityNodeInfo n, StringBuilder b, int depth) {
        if (n == null || depth > 10 || b.length() > 200) return;
        String l = labelOf(n);
        if (l != null) b.append(l).append(' ');
        for (int i = 0; i < n.getChildCount(); i++) textOf(n.getChild(i), b, depth + 1);
    }

    private AccessibilityNodeInfo biggestScrollable(AccessibilityNodeInfo root) {
        List<AccessibilityNodeInfo> all = new ArrayList<AccessibilityNodeInfo>();
        collect(root, all, 0);
        AccessibilityNodeInfo best = null;
        long bestArea = 0;
        for (AccessibilityNodeInfo n : all) {
            if (!n.isScrollable()) continue;
            Rect r = new Rect();
            n.getBoundsInScreen(r);
            long area = (long) r.width() * r.height();
            if (area > bestArea) { bestArea = area; best = n; }
        }
        return best;
    }

    // ------------------------------------------------------------ actions

    static AccessibilityNodeInfo clickTarget(AccessibilityNodeInfo n) {
        AccessibilityNodeInfo cur = n;
        for (int i = 0; cur != null && i < 7; i++) {
            if (cur.isClickable() && cur.isEnabled()) return cur;
            cur = cur.getParent();
        }
        return null;
    }

    /** Presses a node: the app's own click if it has one, otherwise a tap on its middle. */
    public boolean press(AccessibilityNodeInfo n) {
        if (n == null) return false;
        AccessibilityNodeInfo t = clickTarget(n);
        if (t != null && t.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        if (r.isEmpty()) return false;
        return tap(r.exactCenterX(), r.exactCenterY());
    }

    public boolean tap(float x, float y) {
        Path p = new Path();
        p.moveTo(x, y);
        GestureDescription g = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(p, 0, 60)).build();
        return svc.dispatchGesture(g, null, null);
    }

    public boolean scroll(boolean down) {
        List<AccessibilityNodeInfo> roots = roots(false);
        if (!roots.isEmpty()) {
            AccessibilityNodeInfo s = biggestScrollable(roots.get(0));
            if (s != null && s.performAction(down ? AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                    : AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) return true;
        }
        int w = svc.getResources().getDisplayMetrics().widthPixels;
        int h = svc.getResources().getDisplayMetrics().heightPixels;
        Path p = new Path();
        p.moveTo(w / 2f, down ? h * 0.72f : h * 0.30f);
        p.lineTo(w / 2f, down ? h * 0.30f : h * 0.72f);
        GestureDescription g = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(p, 0, 320)).build();
        return svc.dispatchGesture(g, null, null);
    }

    /** Writes text into the box being typed in (or the first box on screen). Never sends. */
    public boolean type(String text) {
        AccessibilityNodeInfo box = null;
        for (AccessibilityNodeInfo r : roots(false)) {
            AccessibilityNodeInfo f = r.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
            if (f != null && f.isEditable()) { box = f; break; }
        }
        if (box == null) {
            for (AccessibilityNodeInfo r : roots(false)) {
                List<AccessibilityNodeInfo> all = new ArrayList<AccessibilityNodeInfo>();
                collect(r, all, 0);
                for (AccessibilityNodeInfo n : all) if (n.isEditable() && !n.isPassword()) { box = n; break; }
                if (box != null) break;
            }
        }
        if (box == null || box.isPassword()) return false;
        box.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
        CharSequence old = box.getText();
        boolean hint = Build.VERSION.SDK_INT >= 26 && box.isShowingHintText();
        String value = (TextUtils.isEmpty(old) || hint) ? text : old.toString().replaceAll("\\s+$", "") + " " + text;
        Bundle b = new Bundle();
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value);
        if (box.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)) return true;
        try {   // some apps only accept pasting
            ClipboardManager cm = (ClipboardManager) svc.getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("text", text));
            return box.performAction(AccessibilityNodeInfo.ACTION_PASTE);
        } catch (Exception e) {
            return false;
        }
    }

    // ------------------------------------------------------------ safety

    private static final String[] RISKY = {
            "send", "भेज", "delete", "डिलीट", "हटा", "मिटा", "remove", "pay", "भुगतान", "पेमेंट", "payment",
            "buy", "खरीद", "order", "ऑर्डर", "checkout", "purchase", "transfer", "ट्रांसफर", "withdraw",
            "post", "पोस्ट", "publish", "submit", "सबमिट", "call", "कॉल", "dial", "forward", "फॉरवर्ड",
            "uninstall", "block", "ब्लॉक", "report", "clear", "sign out", "log out", "logout", "unsubscribe",
            "accept", "स्वीकार", "agree", "confirm", "proceed", "place", "book", "बुक", "reply all",
    };

    /** True if pressing this would send, delete, pay, call or similar (needs a clear "हाँ भेजो"). */
    public static boolean risky(AccessibilityNodeInfo n, String spoken) {
        StringBuilder b = new StringBuilder(" ");
        b.append(spoken).append(' ');
        AccessibilityNodeInfo t = clickTarget(n);
        for (AccessibilityNodeInfo x : new AccessibilityNodeInfo[]{n, t}) {
            if (x == null) continue;
            if (x.getText() != null) b.append(x.getText()).append(' ');
            if (x.getContentDescription() != null) b.append(x.getContentDescription()).append(' ');
            String id = x.getViewIdResourceName();
            if (id != null) b.append(id.substring(id.lastIndexOf('/') + 1).replace('_', ' ')).append(' ');
        }
        String all = b.toString().toLowerCase(Locale.ROOT);
        String latin = " " + Phonetic.latin(all) + " ";
        for (String w : RISKY) {
            String lw = w.toLowerCase(Locale.ROOT);
            if (lw.charAt(0) < 128) {
                // English words must start a word: "book" is not in "facebook"
                if (java.util.regex.Pattern.compile("(^|[^a-z])" + java.util.regex.Pattern.quote(lw)).matcher(all).find()) return true;
            } else if (all.contains(lw)) {
                return true;
            }
        }
        return latin.contains(" bhej") || latin.contains(" delit") || latin.contains(" mita") || latin.contains(" hata");
    }
}
