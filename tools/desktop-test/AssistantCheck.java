import com.screentranslator.app.*;
import java.util.*;

public class AssistantCheck {
    public static void main(String[] a) {
        String[][] apps = {
            {"YouTube","com.google.android.youtube"},{"YouTube Music","com.google.android.apps.youtube.music"},
            {"WhatsApp","com.whatsapp"},{"WhatsApp Business","com.whatsapp.w4b"},{"Gmail","com.google.android.gm"},
            {"Instagram","com.instagram.android"},{"Facebook","com.facebook.katana"},{"Chrome","com.android.chrome"},
            {"Google","com.google.android.googlequicksearchbox"},{"Maps","com.google.android.apps.maps"},
            {"Photos","com.google.android.apps.photos"},{"Camera","com.sec.android.app.camera"},
            {"Settings","com.android.settings"},{"Clock","com.sec.android.app.clockpackage"},
            {"Calculator","com.sec.android.app.popupcalculator"},{"Phone","com.samsung.android.dialer"},
            {"Messages","com.samsung.android.messaging"},{"Contacts","com.samsung.android.app.contacts"},
            {"Calendar","com.samsung.android.calendar"},{"Play Store","com.android.vending"},
            {"Telegram","org.telegram.messenger"},{"Spotify","com.spotify.music"},{"X","com.twitter.android"},
            {"Snapchat","com.snapchat.android"},{"Paytm","net.one97.paytm"},{"PhonePe","com.phonepe.app"},
            {"Google Pay","com.google.android.apps.nbu.paisa.user"},{"Amazon Shopping","in.amazon.mShop.android.shopping"},
            {"Flipkart","com.flipkart.android"},{"Netflix","com.netflix.mediaclient"},{"JioHotstar","in.startv.hotstar"},
            {"Zomato","com.application.zomato"},{"Swiggy","in.swiggy.android"},{"Truecaller","com.truecaller"},
            {"My Files","com.sec.android.app.myfiles"},{"Gallery","com.sec.android.gallery3d"},{"Drive","com.google.android.apps.docs"},
            {"Meesho","com.meesho.supply"},{"Rapido","com.rapido.passenger"},{"Ola","com.olacabs.customer"},{"Uber","com.ubercab"},
            {"BHIM","in.org.npci.upiapp"},{"Free Fire","com.dts.freefireth"},{"Moj","in.mohalla.video"},{"ShareChat","in.mohalla.sharechat"},
            {"स्क्रीन अनुवादक","com.screentranslator.app"},{"Voice Recorder","com.sec.android.app.voicenote"},{"Weather","com.sec.android.daemonapp"},
        };
        List<AppMatcher.App> list = new ArrayList<AppMatcher.App>();
        for (String[] x : apps) list.add(new AppMatcher.App(x[0], x[1], x[1] + ".Main"));
        AppMatcher m = new AppMatcher(list);
        String[] spoken = {
            "यूट्यूब खोलो","YouTube ओपन करो","व्हाट्सएप खोल","वॉट्सऐप ओपन करो","जीमेल खोलो","इंस्टाग्राम खोलो","फेसबुक चालू करो",
            "क्रोम खोलो","गूगल खोलो","गूगल मैप खोलो","कैमरा खोलो","गैलरी खोलो","फोटो खोलो","सेटिंग खोलो","कैलकुलेटर खोलो",
            "फ़ोन खोलो","मैसेज खोलो","प्ले स्टोर खोलो","टेलीग्राम खोलो","स्पॉटिफाई खोलो","ट्विटर खोलो","स्नैपचैट खोलो","पेटीएम खोलो",
            "फोनपे खोलो","फ़ोन पे खोलो","गूगल पे खोलो","अमेज़न खोलो","फ्लिपकार्ट खोलो","नेटफ्लिक्स खोलो","हॉटस्टार खोलो","ज़ोमैटो खोलो",
            "स्विगी खोलो","ट्रूकॉलर खोलो","मीशो खोलो","रैपिडो खोलो","ओला खोलो","उबर खोलो","भीम ऐप खोलो","फ्री फायर खोलो","मोज खोलो",
            "शेयरचैट खोलो","यूट्यूब म्यूजिक खोलो","व्हाट्सएप बिज़नेस खोलो","फाइल मैनेजर खोलो","ड्राइव खोलो","घड़ी खोलो","कॉन्टैक्ट खोलो",
            "कैलेंडर खोलो","रिकॉर्डर खोलो","मौसम खोलो","यूट्यूब","राहुल खोलो",
        };
        for (String s : spoken) {
            CommandParser.Command c = CommandParser.parse(s, false, false);
            String r = c.toString();
            if (c.type == CommandParser.Type.OPEN) {
                List<AppMatcher.Match> rk = m.rank(c.target);
                r += String.format("  -> %s %.2f | 2nd %s %.2f", rk.get(0).app.label, rk.get(0).score, rk.get(1).app.label, rk.get(1).score);
            }
            System.out.println(s + "  =>  " + r);
        }
        String[] cmds = {"व्हाट्सएप में राहुल की चैट खोलो","पहला मेल खोलो","दूसरा मैसेज खोलकर पढ़ो","राहुल का मैसेज पढ़ो","इसे पढ़ो",
            "इस मैसेज को पढ़ो","नीचे स्क्रॉल करो","नीचे जाओ","ऊपर करो","वापस जाओ","पीछे","होम पर जाओ","होम स्क्रीन","रीसेंट ऐप दिखाओ",
            "नोटिफिकेशन दिखाओ","रुको","चुप हो जाओ","हेलो कैसे हो लिखो","लिखो मैं दस मिनट में आ रहा हूँ","टाइप करो Hello",
            "भेजो","मैसेज भेज दो","Send दबाओ","सर्च पर क्लिक करो","Subscribe बटन दबाओ","डिलीट करो","राहुल को कॉल करो",
            "टॉर्च जलाओ","टॉर्च बंद करो","जीमेल में अमेज़न वाला मेल खोलो","आखिरी मैसेज खोलो","Settings में Wi-Fi खोलो",
            "कितने बजे हैं","टाइम क्या हुआ है","आज कौन सा दिन है","आज की तारीख बताओ","बैटरी कितनी है","आवाज़ बढ़ाओ",
            "आवाज़ तेज करो","वॉल्यूम कम करो","आवाज़ धीमी करो","धीरे बोलो","थोड़ा तेज़ बोलो","जल्दी जल्दी बोलो","स्क्रीनशॉट लो",
            "फोन लॉक करो","ऐप लॉक","कॉपी करो","अनुवाद शेयर करो","फिर से पढ़ो","दोबारा बोलो","एक बार और","तुम क्या कर सकते हो",
            "मदद","शेयरचैट खोलो","टाइम्स ऑफ इंडिया खोलो","बैटरी सेवर खोलो","जल्दी यूट्यूब खोलो","धीरे से नीचे करो"};
        for (String s : cmds) System.out.println(s + "  =>  " + CommandParser.parse(s, false, false));
        String[] conf = {"हाँ भेजो","हां","हाँ दबाओ","पक्का","नहीं","yes send","भेजो","हाँ हाँ"};
        for (String s : conf) System.out.println("[confirm] " + s + " => " + CommandParser.parse(s, true, false).type);
        for (String s : new String[]{"हाँ","हाँ खोलो","नहीं","ठीक है"}) System.out.println("[yes?] " + s + " => " + CommandParser.parse(s, false, true).type);
        // on-screen
        String[] screen = {"Rahul Sharma","Mom","Amazon.in","Your order has shipped","Send","Search","New chat","राहुल","Priya Verma"};
        for (String q : new String[]{"राहुल","अमेज़न","सर्च","प्रिया","माँ","मम्मी"}) {
            Phonetic.Form qf = new Phonetic.Form(q); StringBuilder b = new StringBuilder(q + ": ");
            for (String s : screen) b.append(String.format("%s=%.2f/%.2f  ", s, Phonetic.score(qf, new Phonetic.Form(s)), Phonetic.coverage(qf, new Phonetic.Form(s))));
            System.out.println(b);
        }
    }
}
