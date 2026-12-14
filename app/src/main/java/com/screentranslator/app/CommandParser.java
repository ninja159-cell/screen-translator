package com.screentranslator.app;

/** Turns what the user said into one command. Pure Java, no Android classes. */
public final class CommandParser {

    public enum Type {
        OPEN,        // open an app, or something on screen, by name
        OPEN_ITEM,   // open a chat / mail / message on screen (by name or position)
        TAP,         // press a button or item on screen
        READ, STOP, BACK, HOME, RECENTS, NOTIFICATIONS,
        SCROLL_DOWN, SCROLL_UP,
        TYPE,        // write text into the box on screen
        CONFIRM, CANCEL, YES,
        TORCH_ON, TORCH_OFF,
        TIME, DATE, BATTERY, VOLUME_UP, VOLUME_DOWN, SCREENSHOT, LOCK,
        COPY, SHARE, SLOWER, FASTER, REPEAT, HELP,
        UNKNOWN
    }

    public static final class Command {
        public final Type type;
        public String target = "";   // app or item name, button text, or text to type
        public String inApp = "";    // "WhatsApp में राहुल की चैट खोलो" -> inApp = WhatsApp
        public int ordinal = 0;      // 1 = first, -1 = last
        public boolean readAfter;    // "खोलकर पढ़ो"
        public boolean bareName;     // no verb was said
        public final String heard;

        Command(Type t, String heard) { type = t; this.heard = heard; }

        @Override public String toString() {
            return type + (target.isEmpty() ? "" : " [" + target + "]")
                    + (inApp.isEmpty() ? "" : " in[" + inApp + "]")
                    + (ordinal != 0 ? " #" + ordinal : "") + (readAfter ? " +read" : "")
                    + (bareName ? " (bare)" : "");
        }
    }

    private CommandParser() { }

    // words are matched after norm(): lower case, nukta and chandrabindu folded
    private static final String[] OPEN = {
            "खोलकर", "खोल कर", "खोल के", "खोलके", "ओपन करके", "ओपन कर के", "खोलो", "खोल", "खोलें", "खोलिए", "खोलिये", "खोलना", "खोल दो", "खोल दे", "खोल दीजिए", "खुलो",
            "ओपन करो", "ओपन कर", "ओपन करें", "ओपन", "open", "kholo", "khol", "khol do",
            "चालू करो", "चालू कर", "चालू करें", "चलाओ", "चला दो", "चला", "शुरू करो", "स्टार्ट करो", "स्टार्ट",
            "start", "launch", "लॉन्च करो", "लॉन्च",
    };
    private static final String[] READ = {
            "पढ़ो", "पढ़", "पढ़ कर सुनाओ", "पढ़कर सुनाओ", "पढ़ दो", "पढ़ के सुनाओ", "पढ़िए", "पढ़ें", "पढ़ना",
            "सुनाओ", "सुना दो", "बोलकर सुनाओ", "read", "padho", "रीड करो", "रीड",
    };
    private static final String[] STOP = {
            "रुको", "रुक जाओ", "रुक", "चुप", "चुप हो जाओ", "बस करो", "बस", "stop", "स्टॉप", "बोलना बंद करो",
            "बंद करो बोलना", "pause", "पॉज़", "पॉज",
    };
    private static final String[] BACK = { "वापस जाओ", "वापस", "पीछे जाओ", "पीछे", "back", "बैक", "बैक करो" };
    private static final String[] HOME = { "होम स्क्रीन", "होम पर जाओ", "होम", "home", "मेन स्क्रीन" };
    private static final String[] RECENTS = { "रीसेंट", "recent", "recents", "हाल के ऐप", "हाल ही के ऐप", "खुले हुए ऐप", "सारे खुले ऐप" };
    private static final String[] NOTIF = { "नोटिफिकेशन", "notification", "notifications", "सूचना", "सूचनाएं" };
    private static final String[] DOWN = { "नीचे", "down", "डाउन" };
    private static final String[] UP = { "ऊपर", "उपर", "up", "अप" };
    private static final String[] SCROLL = { "स्क्रॉल", "scroll", "सरकाओ", "खिसकाओ", "करो", "जाओ", "चलो", "कर दो" };
    private static final String[] TYPE = { "लिखो", "लिख दो", "लिख", "लिखिए", "टाइप करो", "टाइप", "type", "likho" };
    private static final String[] TAP = {
            "दबाओ", "दबा दो", "दबा", "दबाइए", "क्लिक करो", "क्लिक", "click", "टैप करो", "टैप", "tap", "press", "प्रेस करो",
            "प्रेस", "चुनो", "सेलेक्ट करो", "select", "छुओ",
    };
    // asking for one of these goes to the screen and always needs a confirm word
    private static final String[] SEND = { "भेजो", "भेज दो", "भेज", "भेजें", "send", "सेंड करो", "सेंड" };
    private static final String[] DELETE = { "डिलीट करो", "डिलीट", "delete", "मिटाओ", "मिटा दो", "हटाओ", "हटा दो" };
    private static final String[] CALL = { "कॉल करो", "कॉल लगाओ", "फोन करो", "फोन लगाओ", "call" };
    private static final String[] YES = { "हाँ", "हां", "हा", "हाँजी", "हांजी", "जी हाँ", "yes", "haan", "han", "ha", "हम्म" };
    private static final String[] NO = { "नहीं", "नही", "ना", "मत", "रहने दो", "cancel", "कैंसिल", "कैंसल", "no", "नो" };
    private static final String[] SURE = { "पक्का", "confirm", "कन्फर्म", "बिल्कुल", "ज़रूर", "जरूर" };
    private static final String[] ACTION_WORDS = {
            "भेजो", "भेज", "दबाओ", "दबा", "करो", "कर", "डिलीट", "मिटाओ", "हटाओ", "send", "press", "do", "ok", "ओके", "पे करो",
    };
    private static final String[] TORCH = { "टॉर्च", "torch", "फ्लैशलाइट", "flashlight", "फ्लैश", "बत्ती", "लाइट" };
    private static final String[] ON = { "चालू", "जलाओ", "जला दो", "on", "ऑन" };
    private static final String[] OFF = { "बंद", "बुझाओ", "off", "ऑफ" };
    private static final String[] ITEM_WORDS = {
            "की चैट", "का चैट", "चैट", "chat", "का मेल", "की मेल", "मेल", "ईमेल", "mail", "email",
            "का मैसेज", "की मैसेज", "मैसेज", "मेसेज", "message", "का संदेश", "संदेश", "वाला", "वाली", "वाले",
    };
    private static final String[][] ORDINALS = {
            {"पहला", "1"}, {"पहली", "1"}, {"पहले", "1"}, {"first", "1"}, {"सबसे ऊपर", "1"}, {"ऊपर वाला", "1"},
            {"दूसरा", "2"}, {"दूसरी", "2"}, {"दूसरे", "2"}, {"second", "2"},
            {"तीसरा", "3"}, {"तीसरी", "3"}, {"third", "3"},
            {"चौथा", "4"}, {"चौथी", "4"}, {"fourth", "4"},
            {"पांचवा", "5"}, {"पांचवां", "5"}, {"पांचवी", "5"}, {"fifth", "5"},
            {"आखिरी", "-1"}, {"आख़िरी", "-1"}, {"last", "-1"}, {"सबसे नीचे", "-1"}, {"नीचे वाला", "-1"},
    };
    private static final String[] TIME = { "समय", "टाइम", "time", "कितने बजे", "कितना बजा", "बजे हैं", "बजा है" };
    private static final String[] DATE = { "तारीख", "तारीख़", "डेट", "date", "कौन सा दिन", "कौनसा दिन", "कौन सी तारीख", "आज क्या दिन" };
    private static final String[] BATTERY = { "बैटरी", "battery", "बैट्री", "चार्जिंग", "चार्ज कितना" };
    private static final String[] VOLUME = { "आवाज", "आवाज़", "वॉल्यूम", "वोल्यूम", "volume", "साउंड", "sound" };
    private static final String[] MORE = { "बढ़ाओ", "बढ़ा दो", "बढ़ा", "तेज", "तेज़", "ज्यादा", "ज़्यादा", "ऊंची", "ऊँची", "up", "अप", "फुल" };
    private static final String[] LESS = { "कम", "घटाओ", "घटा दो", "धीमी", "धीमा", "down", "डाउन", "नीची" };
    private static final String[] SPEAK = { "बोलो", "बोल", "बोलिए", "बोलना", "पढ़ो", "speak", "talk" };
    private static final String[] SLOW = { "धीरे", "धीमे", "आराम से", "slow", "slowly", "स्लो" };
    private static final String[] FAST = { "तेज", "तेज़", "जल्दी", "fast", "फास्ट", "फ़ास्ट", "तेजी से" };
    private static final String[] SCREENSHOT = { "स्क्रीनशॉट", "स्क्रीन शॉट", "screenshot", "स्क्रीनशॉट लो", "फोटो खींचो स्क्रीन" };
    private static final String[] LOCK = { "लॉक करो", "लॉक कर दो", "फोन लॉक", "फ़ोन लॉक", "लॉक", "lock", "स्क्रीन लॉक" };
    private static final String[] COPY = { "कॉपी", "copy", "कॉपी करो", "कॉपी कर दो" };
    private static final String[] SHARE = { "शेयर", "share", "शेयर करो", "शेयर कर दो" };
    private static final String[] REPEAT = { "दोबारा", "दुबारा", "फिर से", "एक बार और", "repeat", "रिपीट", "again" };
    private static final String[] HELP = { "मदद", "help", "हेल्प", "क्या कर सकते हो", "क्या क्या कर सकते", "क्या बोलूं", "कमांड" };

    private static final String[] JOIN = { "में", "पे", "पर", "in", "on" };
    private static final String[] GLUE = {
            "को", "का", "की", "के", "से", "ने", "जी", "भी", "अभी", "जल्दी", "ज़रा", "जरा", "प्लीज़", "प्लीज", "please",
            "मेरा", "मेरी", "मेरे", "मुझे", "दो", "दे", "दीजिए", "दें", "करो", "कर", "करें", "करिए", "कीजिए", "ये", "यह",
            "इस", "इसे", "इसको", "उस", "उसे", "वो", "वह", "the", "a", "an", "to", "my", "this", "and", "और", "फिर", "तो",
            "हे", "ओके", "ok", "okay", "सुनो", "अरे",
    };

    public static String norm(String s) { return AppMatcher.norm(s); }

    private static String pad(String s) { return " " + s + " "; }

    /** True if any phrase occurs as whole words in t (t is padded). */
    private static boolean has(String t, String[] phrases) {
        for (String p : phrases) if (t.contains(pad(norm(p)))) return true;
        return false;
    }

    private static String remove(String t, String[] phrases) {
        // longest phrases first so "खोल दो" goes before "खोल"
        String[] sorted = phrases.clone();
        java.util.Arrays.sort(sorted, new java.util.Comparator<String>() {
            @Override public int compare(String a, String b) { return b.length() - a.length(); }
        });
        for (String p : sorted) {
            String np = pad(norm(p));
            while (t.contains(np)) t = t.replace(np, " ");
        }
        return t;
    }

    private static String clean(String t) {
        t = remove(t, GLUE);
        return t.replaceAll("\\s+", " ").trim();
    }

    public static Command parse(String heard, boolean waitingForConfirm, boolean waitingForYes) {
        String t = pad(norm(heard));
        String plain = t.trim();
        if (plain.isEmpty()) return new Command(Type.UNKNOWN, heard);

        // ---- answers to a question we asked
        if (waitingForConfirm) {
            if (has(t, NO)) return new Command(Type.CANCEL, heard);
            boolean yes = has(t, YES), sure = has(t, SURE), action = has(t, ACTION_WORDS) || has(t, SEND) || has(t, DELETE);
            if (sure || (yes && action)) return new Command(Type.CONFIRM, heard);
            if (yes && plain.split(" ").length <= 3) return new Command(Type.YES, heard);
        }
        if (waitingForYes) {
            if (has(t, NO)) return new Command(Type.CANCEL, heard);
            if (has(t, YES) || has(t, SURE) || plain.equals("ठीक है") || plain.equals("ठीक")) {
                if (plain.split(" ").length <= 3) return new Command(Type.YES, heard);
            }
        }

        // ---- torch
        if (has(t, TORCH)) {
            if (has(t, OFF)) return new Command(Type.TORCH_OFF, heard);
            if (has(t, ON) || has(t, OPEN)) return new Command(Type.TORCH_ON, heard);
        }

        // ---- typing: everything except the verb is the text
        if (has(t, TYPE)) {
            Command c = new Command(Type.TYPE, heard);
            String rest = remove(t, TYPE);
            rest = rest.replaceAll("\\s+", " ").trim();
            // "हेलो लिख दो" / "लिखो हेलो" / "टाइप करो हेलो"
            rest = rest.replaceAll("^(करो|कर|दो) ", "").replaceAll(" (करो|कर|दो)$", "").trim();
            c.target = originalWords(heard, rest);
            if (!c.target.isEmpty()) return c;
        }

        boolean open = has(t, OPEN);
        boolean read = has(t, READ);
        int words = plain.split(" ").length;

        // ---- quick things the phone can answer or do by itself
        if (!open && words <= 7) {
            if (has(t, HELP)) return new Command(Type.HELP, heard);
            if (has(t, SCREENSHOT)) return new Command(Type.SCREENSHOT, heard);
            if (has(t, VOLUME) && has(t, MORE)) return new Command(Type.VOLUME_UP, heard);
            if (has(t, VOLUME) && has(t, LESS)) return new Command(Type.VOLUME_DOWN, heard);
            if (has(t, SPEAK) && has(t, SLOW)) return new Command(Type.SLOWER, heard);
            if (has(t, SPEAK) && has(t, FAST)) return new Command(Type.FASTER, heard);
            if (has(t, REPEAT) && (read || has(t, SPEAK) || has(t, new String[]{"सुनाओ"}) || words <= 3))
                return new Command(Type.REPEAT, heard);
            if (has(t, BATTERY)) return new Command(Type.BATTERY, heard);
            if (has(t, DATE)) return new Command(Type.DATE, heard);
            if (has(t, TIME)) return new Command(Type.TIME, heard);
            if (has(t, COPY)) return new Command(Type.COPY, heard);
            if (has(t, SHARE) && !has(t, TAP)) return new Command(Type.SHARE, heard);
            if (has(t, LOCK) && !has(t, TAP) && words <= 4
                    && (words == 1 || has(t, new String[]{"फोन", "फ़ोन", "स्क्रीन", "मोबाइल", "phone", "screen", "लॉक करो", "लॉक कर दो"})))
                return new Command(Type.LOCK, heard);
        }

        // ---- stop speaking
        if (has(t, STOP) && !open && !has(t, TYPE)) return new Command(Type.STOP, heard);

        // ---- global moves
        if (!open || plain.split(" ").length <= 3) {
            if (has(t, HOME) && !has(t, new String[]{"होमपेज"})) return new Command(Type.HOME, heard);
            if (has(t, RECENTS)) return new Command(Type.RECENTS, heard);
            if (has(t, NOTIF)) return new Command(Type.NOTIFICATIONS, heard);
        }
        if (has(t, BACK) && !open && !has(t, TAP)) return new Command(Type.BACK, heard);

        // ---- position words
        int ordinal = 0;
        for (String[] o : ORDINALS) {
            if (t.contains(pad(norm(o[0])))) { ordinal = Integer.parseInt(o[1]); t = t.replace(pad(norm(o[0])), " "); break; }
        }

        // ---- scrolling ("नीचे जाओ", "ऊपर स्क्रॉल करो")
        if (ordinal == 0 && !read && (has(t, DOWN) || has(t, UP))) {
            String rest = clean(remove(remove(remove(remove(remove(t, DOWN), UP), SCROLL), SLOW), new String[]{"थोड़ा", "और", "जरा", "पूरा"}));
            if (rest.isEmpty() || has(t, new String[]{"स्क्रॉल", "scroll"})) {
                return new Command(has(t, DOWN) ? Type.SCROLL_DOWN : Type.SCROLL_UP, heard);
            }
        }

        // ---- send / delete / call: find that button on screen (always needs a confirm word)
        if (!open && (has(t, SEND) || has(t, DELETE) || has(t, CALL))) {
            Command c = new Command(Type.TAP, heard);
            c.target = has(t, SEND) ? "send" : has(t, DELETE) ? "delete" : "call";
            return c;
        }

        // ---- press a button
        if (has(t, TAP) && !open) {
            Command c = new Command(Type.TAP, heard);
            String rest = clean(remove(remove(t, TAP), new String[]{"बटन", "button", "पर", "पे", "on"}));
            c.target = originalWords(heard, rest);
            c.ordinal = ordinal;
            if (!c.target.isEmpty() || ordinal != 0) return c;
        }

        // ---- open something
        if (open || (read && ordinal != 0) || (read && hasItemWord(t))) {
            String rest = remove(t, OPEN);
            boolean alsoRead = read;
            rest = remove(rest, READ);
            rest = remove(rest, new String[]{"कर के", "करके", "के", "कर"});
            boolean item = hasItemWord(rest) || ordinal != 0;

            // "<app> में <name> की चैट खोलो"
            String inApp = "";
            for (String j : JOIN) {
                String nj = pad(norm(j));
                int at = rest.indexOf(nj);
                if (at > 0) {
                    String left = clean(rest.substring(0, at + 1));
                    String right = rest.substring(at + nj.length() - 1);
                    if (!left.isEmpty() && !clean(remove(right, ITEM_WORDS)).isEmpty()) {
                        inApp = left;
                        rest = right;
                        item = true;
                    }
                    break;
                }
            }
            rest = clean(remove(rest, ITEM_WORDS));
            Command c = new Command(item ? Type.OPEN_ITEM : Type.OPEN, heard);
            c.target = originalWords(heard, rest);
            c.inApp = originalWords(heard, inApp);
            c.ordinal = ordinal;
            c.readAfter = alsoRead;
            if (!c.target.isEmpty() || ordinal != 0) return c;
            // "मैसेज खोलो" / "मेल खोलो": the word names an app
            String word = clean(remove(remove(remove(t, OPEN), READ), new String[]{"करके", "कर के"}));
            if (!word.isEmpty() && !alsoRead) {
                Command o = new Command(Type.OPEN, heard);
                o.target = originalWords(heard, word);
                return o;
            }
        }

        // ---- read the screen
        if (read) return new Command(Type.READ, heard);

        // ---- just a name, e.g. "यूट्यूब"
        String rest = clean(t);
        if (!rest.isEmpty() && rest.split(" ").length <= 4) {
            Command c = new Command(Type.OPEN, heard);
            c.target = originalWords(heard, rest);
            c.bareName = true;
            return c;
        }
        return new Command(Type.UNKNOWN, heard);
    }

    private static boolean hasItemWord(String t) { return has(pad(t.trim()), ITEM_WORDS); }

    /** Keeps the words as they were heard (case, spelling), in the order of the cleaned text. */
    private static String originalWords(String heard, String cleaned) {
        cleaned = cleaned.trim();
        if (cleaned.isEmpty()) return "";
        String[] want = cleaned.split(" ");
        String[] got = heard.trim().split("\\s+");
        StringBuilder out = new StringBuilder();
        int k = 0;
        for (String g : got) {
            if (k >= want.length) break;
            if (norm(g).equals(want[k])) {
                if (out.length() > 0) out.append(' ');
                out.append(g.replaceAll("^[\\p{P}]+|[\\p{P}]+$", ""));
                k++;
            }
        }
        return k == want.length ? out.toString() : cleaned;
    }
}
