package com.screentranslator.app;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Locale;

/** Languages the user can pick to hear the screen in. */
public final class Langs {
    private Langs() {}

    public static final String[] CODES = {
            "hi", "en", "bn", "mr", "gu", "pa", "ta", "te", "kn", "ml", "ur", "ne",
            "es", "fr", "de", "ar", "ja", "zh-CN", "ru"
    };

    public static final String[] NAMES = {
            "हिंदी", "English", "বাংলা (Bengali)", "मराठी (Marathi)", "ગુજરાતી (Gujarati)",
            "ਪੰਜਾਬੀ (Punjabi)", "தமிழ் (Tamil)", "తెలుగు (Telugu)", "ಕನ್ನಡ (Kannada)",
            "മലയാളം (Malayalam)", "اردو (Urdu)", "नेपाली (Nepali)",
            "Español (Spanish)", "Français (French)", "Deutsch (German)", "العربية (Arabic)",
            "日本語 (Japanese)", "中文 (Chinese)", "Русский (Russian)"
    };

    /** Short label shown on the floating menu chip. */
    public static final String[] SHORT = {
            "हिंदी", "English", "বাংলা", "मराठी", "ગુજરાતી", "ਪੰਜਾਬੀ", "தமிழ்", "తెలుగు", "ಕನ್ನಡ",
            "മലയാളം", "اردو", "नेपाली", "Español", "Français", "Deutsch", "العربية", "日本語",
            "中文", "Русский"
    };

    private static final String PREFS = "settings";
    private static final String KEY_LANG = "target_lang";
    private static final String KEY_ON = "circle_on";
    private static final String KEY_VOICE = "voice_mode";
    private static final String KEY_ONLINE = "allow_online";
    private static final String KEY_SPEED = "speech_speed";

    /** Speaking speeds: slow, normal, fast, faster. */
    public static final float[] SPEEDS = { 0.8f, 1.0f, 1.2f, 1.4f };

    /**
     * Voice choices: the app's natural voice (neural, female / male), the app's light voice
     * (eSpeak, male / female), or the phone's Text-to-speech.
     */
    public static final String VOICE_NATURAL_FEMALE = "nat_f";
    public static final String VOICE_NATURAL_MALE = "nat_m";
    public static final String VOICE_APP_MALE = "app_m";
    public static final String VOICE_APP_FEMALE = "app_f";
    public static final String VOICE_PHONE = "phone";
    public static final String[] VOICE_CODES = {
            VOICE_NATURAL_FEMALE, VOICE_NATURAL_MALE, VOICE_APP_MALE, VOICE_APP_FEMALE, VOICE_PHONE};

    public static boolean isNatural(String v) {
        return VOICE_NATURAL_FEMALE.equals(v) || VOICE_NATURAL_MALE.equals(v);
    }

    public static boolean isFemale(String v) {
        return VOICE_NATURAL_FEMALE.equals(v) || VOICE_APP_FEMALE.equals(v);
    }

    public static int indexOf(String code) {
        for (int i = 0; i < CODES.length; i++) if (CODES[i].equals(code)) return i;
        return 0;
    }

    public static String getTarget(Context c) { return prefs(c).getString(KEY_LANG, "hi"); }

    public static void setTarget(Context c, String code) {
        prefs(c).edit().putString(KEY_LANG, code).apply();
    }

    /** Whether the user wants the floating circle shown. */
    public static boolean isOn(Context c) { return prefs(c).getBoolean(KEY_ON, false); }

    public static void setOn(Context c, boolean on) { prefs(c).edit().putBoolean(KEY_ON, on).apply(); }

    public static String getVoice(Context c) {
        String v = prefs(c).getString(KEY_VOICE, Flavor.NATURAL ? VOICE_NATURAL_FEMALE : VOICE_APP_FEMALE);
        if (!Flavor.NATURAL && isNatural(v)) v = VOICE_NATURAL_MALE.equals(v) ? VOICE_APP_MALE : VOICE_APP_FEMALE;
        return v;
    }

    /** The voice choices this build offers (the light build has no natural voice). */
    public static int firstVoiceChoice() { return Flavor.NATURAL ? 0 : 2; }

    public static void setVoice(Context c, String v) { prefs(c).edit().putString(KEY_VOICE, v).apply(); }

    public static int voiceIndex(String v) {
        for (int i = 0; i < VOICE_CODES.length; i++) if (VOICE_CODES[i].equals(v)) return i;
        return 0;
    }

    /** Whether languages other than English to Hindi may be translated over the internet. */
    public static boolean allowOnline(Context c) { return prefs(c).getBoolean(KEY_ONLINE, false); }

    public static void setAllowOnline(Context c, boolean on) { prefs(c).edit().putBoolean(KEY_ONLINE, on).apply(); }

    public static int speedIndex(Context c) {
        int i = prefs(c).getInt(KEY_SPEED, 1);
        return i < 0 || i >= SPEEDS.length ? 1 : i;
    }

    public static float speed(Context c) { return SPEEDS[speedIndex(c)]; }

    public static void setSpeedIndex(Context c, int i) {
        prefs(c).edit().putInt(KEY_SPEED, Math.max(0, Math.min(SPEEDS.length - 1, i))).apply();
    }

    public static String name(String code) { return NAMES[indexOf(code)]; }

    public static String shortName(String code) { return SHORT[indexOf(code)]; }

    /** Base language, e.g. "zh-CN" -> "zh". */
    public static String base(String code) {
        int i = code.indexOf('-');
        return i > 0 ? code.substring(0, i) : code;
    }

    public static Locale locale(String code) {
        if ("zh-CN".equals(code)) return Locale.SIMPLIFIED_CHINESE;
        String b = base(code);
        switch (b) {
            case "hi": case "bn": case "mr": case "gu": case "pa": case "ta":
            case "te": case "kn": case "ml":
                return new Locale(b, "IN");
            case "ur": return new Locale("ur", "PK");
            case "ne": return new Locale("ne", "NP");
            default: return new Locale(b);
        }
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
