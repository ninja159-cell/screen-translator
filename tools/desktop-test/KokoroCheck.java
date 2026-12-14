import com.screentranslator.app.KokoroCore;
import java.io.*;
import java.nio.charset.Charset;
import java.util.*;

/** Checks the neural voice on a computer: eSpeak IPA -> Kokoro -> WAV file. */
public class KokoroCheck {
    public static void main(String[] a) throws Exception {
        String dir = a[0], voice = a[1], lang = a[2], text = a[3], outWav = a[4];
        ProcessBuilder pb = new ProcessBuilder("espeak-ng", "-q", "--ipa", "--tie=^", "-v", lang, "--stdin");
        Process p = pb.start();
        p.getOutputStream().write(text.getBytes(Charset.forName("UTF-8")));
        p.getOutputStream().close();
        BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), "UTF-8"));
        List<String> lines = new ArrayList<String>();
        String l;
        while ((l = r.readLine()) != null) lines.add(l);
        p.waitFor();
        String ps = KokoroCore.fixPhonemes(text, lines);
        System.out.println("phonemes: " + ps);
        long t0 = System.currentTimeMillis();
        KokoroCore k = new KokoroCore(null, dir + "/model.onnx", new FileInputStream(dir + "/vocab.txt"), 4);
        long t1 = System.currentTimeMillis();
        float[] v = KokoroCore.readVoice(new FileInputStream(dir + "/voices/" + voice + ".bin"));
        System.out.println("tokens: " + Arrays.toString(k.tokens(ps)));
        float[] audio = k.synth(ps, v, 1.0f);
        long t2 = System.currentTimeMillis();
        double sec = audio.length / (double) KokoroCore.SAMPLE_RATE;
        double rms = 0, peak = 0;
        for (float f : audio) { rms += f * f; peak = Math.max(peak, Math.abs(f)); }
        rms = Math.sqrt(rms / Math.max(1, audio.length));
        System.out.printf("load %d ms, synth %d ms, audio %.2f s, rms %.4f, peak %.3f%n", t1 - t0, t2 - t1, sec, rms, peak);
        DataOutputStream o = new DataOutputStream(new FileOutputStream(outWav));
        int n = audio.length;
        o.writeBytes("RIFF"); o.writeInt(Integer.reverseBytes(36 + n * 2)); o.writeBytes("WAVEfmt ");
        o.writeInt(Integer.reverseBytes(16)); o.writeShort(Short.reverseBytes((short) 1)); o.writeShort(Short.reverseBytes((short) 1));
        o.writeInt(Integer.reverseBytes(KokoroCore.SAMPLE_RATE)); o.writeInt(Integer.reverseBytes(KokoroCore.SAMPLE_RATE * 2));
        o.writeShort(Short.reverseBytes((short) 2)); o.writeShort(Short.reverseBytes((short) 16));
        o.writeBytes("data"); o.writeInt(Integer.reverseBytes(n * 2));
        for (float f : audio) { int s = (int) Math.max(-32768, Math.min(32767, f * 32767)); o.writeShort(Short.reverseBytes((short) s)); }
        o.close();
        k.close();
    }
}
