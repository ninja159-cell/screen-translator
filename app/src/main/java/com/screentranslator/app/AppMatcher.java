package com.screentranslator.app;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Finds which installed app the user named. Pure Java, no Android classes. */
public final class AppMatcher {

    /** One launcher entry (an app can have several). */
    public static final class App {
        public final String label, pkg, cls;
        final Phonetic.Form form;
        final List<Phonetic.Form> pkgForms = new ArrayList<Phonetic.Form>();

        public App(String label, String pkg, String cls) {
            this.label = label;
            this.pkg = pkg;
            this.cls = cls;
            form = new Phonetic.Form(label);
            for (String part : pkg.split("\\.")) {
                if (part.length() < 4 || IGNORE_PKG.contains("," + part + ",")) continue;
                pkgForms.add(new Phonetic.Form(part));
            }
        }
    }

    public static final class Match {
        public final App app;
        public final double score;
        Match(App app, double score) { this.app = app; this.score = score; }
    }

    private static final String IGNORE_PKG = ",com,android,google,apps,app,mobile,client,launcher,"
            + "samsung,miui,xiaomi,coloros,oppo,vivo,huawei,oneplus,motorola,sec,lite,main,user,";

    /** Spoken names whose sound is far from the label. Value: packages, then label words after "|". */
    private static final String[][] ALIASES = {
            {"जीमेल|gmail|जी मेल|ईमेल|इमेल|email|e mail|मेल", "com.google.android.gm|gmail,email,mail,outlook"},
            {"क्रोम|chrome|गूगल क्रोम|ब्राउज़र|ब्राउजर|browser", "com.android.chrome|chrome,browser,internet"},
            {"गूगल|google", "com.google.android.googlequicksearchbox|google"},
            {"फोटो|फ़ोटो|फोटोज|फ़ोटोज़|फोटोस|photos|photo|तस्वीर|तस्वीरें",
                    "com.google.android.apps.photos,com.sec.android.gallery3d,com.miui.gallery,com.coloros.gallery3d,com.oneplus.gallery,com.vivo.gallery|photos,gallery"},
            {"गैलरी|गेलरी|gallery",
                    "com.sec.android.gallery3d,com.miui.gallery,com.coloros.gallery3d,com.oneplus.gallery,com.vivo.gallery,com.google.android.apps.photos|gallery,photos"},
            {"कैमरा|कैमरे|camera", "|camera"},
            {"सेटिंग|सेटिंग्स|सेटिंग्ज|सेटिंग्ज़|settings|setting", "com.android.settings|settings"},
            {"घड़ी|घडी|अलार्म|clock|alarm", "com.google.android.deskclock,com.sec.android.app.clockpackage,com.android.deskclock|clock"},
            {"कैलकुलेटर|हिसाब|calculator", "|calculator"},
            {"फोन|फ़ोन|डायलर|phone|dialer|कॉल|call", "com.google.android.dialer,com.samsung.android.dialer,com.android.dialer|phone,dialer"},
            {"मैसेज|मैसेजेस|मेसेज|एसएमएस|sms|messages|message|संदेश",
                    "com.google.android.apps.messaging,com.samsung.android.messaging,com.android.mms|messages,messaging"},
            {"कॉन्टैक्ट|कांटेक्ट|कॉन्टेक्ट|कॉन्टैक्ट्स|संपर्क|contacts|contact", "|contacts"},
            {"कैलेंडर|calendar", "|calendar"},
            {"मैप|मैप्स|मेप|नक्शा|गूगल मैप|गूगल मैप्स|maps|map", "com.google.android.apps.maps|maps"},
            {"प्ले स्टोर|प्लेस्टोर|play store|playstore", "com.android.vending|play store"},
            {"एक्स|ट्विटर|twitter|x", "com.twitter.android|x,twitter"},
            {"हॉटस्टार|जियो हॉटस्टार|hotstar", "in.startv.hotstar|hotstar"},
            {"फाइल|फ़ाइल|फाइल्स|फ़ाइलें|फ़ाइल मैनेजर|फाइल मैनेजर|files|file manager",
                    "com.google.android.apps.nbu.files,com.sec.android.app.myfiles,com.mi.android.globalFileexplorer|files,file manager,my files"},
            {"रिकॉर्डर|recorder", "|recorder,voice recorder"},
            {"गाने|गाना|म्यूजिक|म्यूज़िक|music", "|music"},
            {"मौसम|weather", "|weather"},
            {"नोट्स|नोट|notes|keep", "com.google.android.keep|notes,keep"},
            {"गूगल पे|जीपे|जी पे|gpay|google pay", "com.google.android.apps.nbu.paisa.user|google pay,gpay"},
            {"व्हाट्सएप बिज़नेस|व्हाट्सएप बिजनेस|whatsapp business", "com.whatsapp.w4b|whatsapp business"},
            {"व्हाट्सएप|व्हाट्सऐप|वॉट्सऐप|वाट्सएप|व्हाट्सअप|वॉट्सएप|whatsapp", "com.whatsapp|whatsapp"},
            {"यूट्यूब|युट्यूब|यूट्यूब|youtube|you tube", "com.google.android.youtube|youtube"},
            {"इंस्टा|इंस्टाग्राम|insta|instagram", "com.instagram.android|instagram"},
            {"फेसबुक|facebook|fb", "com.facebook.katana|facebook"},
            {"ड्राइव|गूगल ड्राइव|drive", "com.google.android.apps.docs|drive"},
            {"अमेज़न|अमेजन|amazon", "in.amazon.mShop.android.shopping,com.amazon.mShop.android.shopping|amazon"},
    };

    private static final String[] FILLERS = {
            "ऐप", "एप", "एप्प", "ऐप्प", "app", "apps", "एप्लीकेशन", "एप्लिकेशन", "application",
            "मेरा", "मेरी", "मेरे", "my", "the", "वाला", "वाली", "वाले", "ज़रा", "जरा", "प्लीज़", "प्लीज", "please",
    };

    private final List<App> apps;
    private final Map<String, String> aliasIndex = new HashMap<String, String>();

    public AppMatcher(List<App> apps) {
        this.apps = apps;
        for (String[] a : ALIASES) {
            for (String name : a[0].split("\\|")) aliasIndex.put(norm(name), a[1]);
        }
    }

    public List<App> apps() { return apps; }

    static String norm(String s) {
        return s.toLowerCase(Locale.ROOT).replace("़", "").replace('ँ', 'ं')
                .replaceAll("[^\\p{L}\\p{M}\\p{N}]+", " ").replaceAll("\\s+", " ").trim();
    }

    public static String stripFillers(String s) {
        String t = " " + norm(s) + " ";
        for (String f : FILLERS) t = t.replace(" " + norm(f) + " ", " ");
        return t.trim();
    }

    /** Best match, or null when the list is empty. */
    public Match best(String spoken) {
        List<Match> all = rank(spoken);
        return all.isEmpty() ? null : all.get(0);
    }

    /** All apps, best first. */
    public List<Match> rank(String spoken) {
        String q = stripFillers(spoken);
        List<Match> out = new ArrayList<Match>();
        if (q.isEmpty()) return out;
        Phonetic.Form qf = new Phonetic.Form(q);

        String alias = aliasIndex.get(q);
        String[] aliasPkgs = new String[0], aliasWords = new String[0];
        if (alias != null) {
            String[] parts = alias.split("\\|", -1);
            if (parts[0].length() > 0) aliasPkgs = parts[0].split(",");
            if (parts.length > 1 && parts[1].length() > 0) aliasWords = parts[1].split(",");
        }
        List<Phonetic.Form> aliasForms = new ArrayList<Phonetic.Form>();
        for (String w : aliasWords) aliasForms.add(new Phonetic.Form(w));

        for (App a : apps) {
            double s = Phonetic.score(qf, a.form);
            for (Phonetic.Form pf : a.pkgForms) s = Math.max(s, 0.9 * Phonetic.score(qf, pf));
            for (int i = 0; i < aliasPkgs.length; i++) {
                if (aliasPkgs[i].equals(a.pkg)) s = Math.max(s, 1.0 - 0.001 * i);
            }
            for (Phonetic.Form af : aliasForms) s = Math.max(s, 0.97 * Phonetic.score(af, a.form));
            out.add(new Match(a, s));
        }
        java.util.Collections.sort(out, new java.util.Comparator<Match>() {
            @Override public int compare(Match x, Match y) {
                int c = Double.compare(y.score, x.score);
                if (c != 0) return c;
                return x.app.label.length() - y.app.label.length();
            }
        });
        return out;
    }
}
