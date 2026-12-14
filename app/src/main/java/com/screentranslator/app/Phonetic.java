package com.screentranslator.app;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Sound-alike matching for Hindi (Devanagari) and English (Latin) words, so that a
 * spoken "यूट्यूब" matches the app label "YouTube" and "राहुल" matches "Rahul Sharma".
 * Pure Java, no Android classes.
 */
public final class Phonetic {

    private Phonetic() { }

    // ------------------------------------------------------------ Devanagari -> Latin

    private static String cons(char c) {
        switch (c) {
            case 'क': return "k";  case 'ख': return "kh"; case 'ग': return "g";  case 'घ': return "gh";
            case 'ङ': return "n";  case 'च': return "ch"; case 'छ': return "chh"; case 'ज': return "j";
            case 'झ': return "jh"; case 'ञ': return "n";  case 'ट': return "t";  case 'ठ': return "th";
            case 'ड': return "d";  case 'ढ': return "dh"; case 'ण': return "n";  case 'त': return "t";
            case 'थ': return "th"; case 'द': return "d";  case 'ध': return "dh"; case 'न': return "n";
            case 'प': return "p";  case 'फ': return "ph"; case 'ब': return "b";  case 'भ': return "bh";
            case 'म': return "m";  case 'य': return "y";  case 'र': return "r";  case 'ल': return "l";
            case 'ळ': return "l";  case 'व': return "v";  case 'श': return "sh"; case 'ष': return "sh";
            case 'स': return "s";  case 'ह': return "h";
            case 'क़': return "k"; case 'ख़': return "kh"; case 'ग़': return "g";
            case 'ज़': return "z"; case 'ड़': return "r";  case 'ढ़': return "rh";
            case 'फ़': return "f"; case 'य़': return "y";
            default: return null;
        }
    }

    private static String nukta(String base) {
        if ("j".equals(base)) return "z";
        if ("ph".equals(base)) return "f";
        if ("d".equals(base)) return "r";
        if ("dh".equals(base)) return "rh";
        if ("kh".equals(base)) return "kh";
        return base;
    }

    private static String vowel(char c) {
        switch (c) {
            case 'अ': return "a"; case 'आ': return "a"; case 'इ': return "i"; case 'ई': return "i";
            case 'उ': return "u"; case 'ऊ': return "u"; case 'ऋ': return "ri"; case 'ए': return "e";
            case 'ऐ': return "ai"; case 'ओ': return "o"; case 'औ': return "au"; case 'ऑ': return "o";
            case 'ऍ': return "e"; case 'ऎ': return "e"; case 'ऒ': return "o";
            default: return null;
        }
    }

    private static String matra(char c) {
        switch (c) {
            case 'ा': return "a"; case 'ि': return "i"; case 'ी': return "i"; case 'ु': return "u";
            case 'ू': return "u"; case 'ृ': return "ri"; case 'े': return "e"; case 'ै': return "ai";
            case 'ो': return "o"; case 'ौ': return "au"; case 'ॉ': return "o"; case 'ॅ': return "e";
            case 'ॆ': return "e"; case 'ॊ': return "o";
            default: return null;
        }
    }

    /** Lower-case Latin text; Devanagari is spelled out; anything else becomes a space. */
    public static String latin(String s) {
        if (s == null) return "";
        StringBuilder out = new StringBuilder(s.length() + 8);
        String lower = s.toLowerCase(Locale.ROOT);
        int n = lower.length();
        for (int i = 0; i < n; i++) {
            char c = lower.charAt(i);
            String k = cons(c);
            if (k != null) {
                int j = i + 1;
                if (j < n && lower.charAt(j) == '़') { k = nukta(k); j++; }
                out.append(k);
                if (j < n) {
                    char d = lower.charAt(j);
                    String m = matra(d);
                    if (m != null) { out.append(m); j++; }
                    else if (d == '्') { j++; }          // virama: no vowel
                    else out.append('a');                      // inherent vowel
                } else {
                    out.append('a');
                }
                i = j - 1;
                continue;
            }
            String v = vowel(c);
            if (v != null) { out.append(v); continue; }
            if (c == 'ं' || c == 'ँ') { out.append('n'); continue; }
            if (c == 'ः') { out.append('h'); continue; }
            if (c >= '०' && c <= '९') { out.append((char) ('0' + (c - '०'))); continue; }
            if (c == '़' || c == '्' || c == '‌' || c == '‍') continue;
            String m = matra(c);
            if (m != null) { out.append(m); continue; }
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) { out.append(c); continue; }
            if (Character.isLetterOrDigit(c)) {
                String plain = java.text.Normalizer.normalize(String.valueOf(c), java.text.Normalizer.Form.NFD)
                        .replaceAll("\\p{M}", "");
                if (plain.length() == 1 && plain.charAt(0) >= 'a' && plain.charAt(0) <= 'z') out.append(plain);
                else out.append(c);
                continue;
            }
            out.append(' ');
        }
        return out.toString().replaceAll("\\s+", " ").trim();
    }

    public static List<String> tokens(String s) {
        List<String> out = new ArrayList<String>();
        for (String t : latin(s).split(" ")) if (t.length() > 0) out.add(t);
        return out;
    }

    // ------------------------------------------------------------ sound key

    private static boolean isVowel(char c) { return c == 'a' || c == 'e' || c == 'i' || c == 'o' || c == 'u'; }

    private static boolean isCons(char c) { return c >= 'a' && c <= 'z' && !isVowel(c) && c != 'y'; }

    /** A spelling-independent key for one Latin word (vowels kept). */
    public static String key(String w) {
        if (w.isEmpty()) return w;
        String s = w.replace("ph", "f").replace("ck", "k").replace("q", "k").replace("x", "ks")
                .replace("z", "j").replace("w", "v");
        StringBuilder a = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            char next = i + 1 < s.length() ? s.charAt(i + 1) : 0;
            if (c == 'c') {
                if (next == 'h') { a.append('c'); i++; continue; }
                a.append(next == 'e' || next == 'i' || next == 'y' ? 's' : 'k');
                continue;
            }
            a.append(c);
        }
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < a.length(); i++) {
            char c = a.charAt(i);
            char prev = b.length() > 0 ? b.charAt(b.length() - 1) : 0;
            char next = i + 1 < a.length() ? a.charAt(i + 1) : 0;
            if (c == 'h' && prev != 0 && isCons(prev)) continue;            // aspiration
            if (c == 'y') {
                if (prev != 0 && isCons(prev)) continue;                     // "ty" in यूट्यूब
                boolean consonant = (prev == 0 || isVowel(prev)) && isVowel(next);
                c = consonant ? 'y' : 'i';
            }
            if (c == prev) continue;                                         // double letters
            b.append(c);
        }
        return b.toString();
    }

    /** Consonants of the key only. */
    public static String skel(String key) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < key.length(); i++) {
            char c = key.charAt(i);
            if (isVowel(c)) continue;
            if (b.length() > 0 && b.charAt(b.length() - 1) == c) continue;
            b.append(c);
        }
        return b.length() == 0 ? key : b.toString();
    }

    public static int lev(String a, String b) {
        int[] prev = new int[b.length() + 1], cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] t = prev; prev = cur; cur = t;
        }
        return prev[b.length()];
    }

    public static double sim(String a, String b) {
        if (a.isEmpty() || b.isEmpty()) return 0;
        if (a.equals(b)) return 1;
        return 1.0 - (double) lev(a, b) / Math.max(a.length(), b.length());
    }

    /** Pre-computed form of a phrase. */
    public static final class Form {
        public final String raw;
        public final List<String> keys = new ArrayList<String>();
        public final List<String> skels = new ArrayList<String>();
        public final String key, skel;

        public Form(String text) {
            raw = text == null ? "" : text.toLowerCase(Locale.ROOT).trim();
            StringBuilder k = new StringBuilder(), s = new StringBuilder();
            for (String t : tokens(text)) {
                String kk = key(t);
                if (kk.isEmpty()) continue;
                keys.add(kk);
                skels.add(skel(kk));
                k.append(kk);
                s.append(skel(kk));
            }
            key = k.toString();
            skel = s.toString();
        }

        public boolean isEmpty() { return key.isEmpty(); }
    }

    private static double pairScore(String qKey, String qSkel, String lKey, String lSkel) {
        if (qKey.equals(lKey)) return 1.0;
        if (qSkel.equals(lSkel) && qSkel.length() >= 2) return 0.95;
        double s = 0.7 * sim(qSkel, lSkel) + 0.3 * sim(qKey, lKey);
        // very short words need a near-exact sound
        if (Math.min(qSkel.length(), lSkel.length()) <= 2 && !qSkel.equals(lSkel)) s *= 0.7;
        return s;
    }

    /**
     * How well a spoken phrase matches a label, 0..1. The phrase may match the whole label
     * ("व्हाट्सएप" / "WhatsApp") or a run of its words ("हॉटस्टार" / "Disney+ Hotstar").
     */
    public static double score(Form q, Form label) {
        if (q.isEmpty() || label.isEmpty()) return 0;
        if (q.raw.equals(label.raw)) return 1.0;
        double best = pairScore(q.key, q.skel, label.key, label.skel);
        int n = label.keys.size();
        for (int i = 0; i < n; i++) {
            StringBuilder k = new StringBuilder(), s = new StringBuilder();
            for (int j = i; j < n && j < i + 4; j++) {
                k.append(label.keys.get(j));
                s.append(label.skels.get(j));
                int extra = n - (j - i + 1);
                double p = pairScore(q.key, q.skel, k.toString(), s.toString());
                p = p * (p >= 0.95 ? 0.94 : 0.88) - 0.015 * extra;
                if (p > best) best = p;
            }
        }
        // the spoken words start the label ("गूगल" / "Google Maps" is weaker than "Google")
        if (label.skel.startsWith(q.skel) && q.skel.length() >= 3) {
            best = Math.max(best, 0.78 - 0.02 * (label.skel.length() - q.skel.length()));
        }
        return Math.max(0, Math.min(1, best));
    }

    /** How much of the spoken phrase appears in a longer on-screen text, 0..1. */
    public static double coverage(Form q, Form text) {
        if (q.isEmpty() || text.isEmpty()) return 0;
        double sum = 0;
        for (int i = 0; i < q.keys.size(); i++) {
            String qk = q.keys.get(i), qs = q.skels.get(i);
            double best = 0;
            for (int j = 0; j < text.keys.size(); j++) {
                double p = pairScore(qk, qs, text.keys.get(j), text.skels.get(j));
                if (p > best) best = p;
            }
            sum += best;
        }
        return sum / q.keys.size();
    }
}
