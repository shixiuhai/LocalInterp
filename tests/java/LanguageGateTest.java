import com.shixiuhai.localinterp.core.LanguageGate;
import java.util.HashMap;
import java.util.Map;

public class LanguageGateTest {
  static int pass = 0, fail = 0;
  static void check(String name, boolean ok, String detail) {
    if (ok) { pass++; System.out.println("PASS " + name); }
    else { fail++; System.out.println("FAIL " + name + " :: " + detail); }
  }
  static float[] speech(int n) { float[] a = new float[n]; for (int i = 0; i < n; i++) a[i] = (float) (0.1 * Math.sin(i * 0.1)); return a; }
  static float[] silence(int n) { return new float[n]; }
  static LanguageGate.Lid lid(final float zh, final float en) {
    return new LanguageGate.Lid() {
      public Map<String, Float> predict(float[] audio, int length) {
        Map<String, Float> m = new HashMap<>();
        m.put("zh", zh); m.put("en", en); m.put("nospeech", 0.01f);
        return m;
      }
    };
  }
  public static void main(String[] args) {
    // 1. 1s speech -> LID decides zh
    LanguageGate g = new LanguageGate(lid(0.9f, 0.05f), new String[]{"zh", "en"}, "zh");
    LanguageGate.Decision d = null;
    for (int i = 0; i < 9; i++) d = g.add(speech(1600));
    check("wait before 1s", d != null && !d.ready, "early");
    d = g.add(speech(1600));
    check("decide after 1s", d.ready && "zh".equals(d.lang) && d.reason.equals("lid"), d.lang + "/" + d.reason);
    check("audio returned >=1s", d.audio != null && d.audio.length >= 16000, "len=" + (d.audio == null ? 0 : d.audio.length));
    check("previous updated", "zh".equals(g.getPreviousLang()), String.valueOf(g.getPreviousLang()));

    // 2. low confidence -> wait until pause, then fallback to previous
    g = new LanguageGate(lid(0.30f, 0.25f), new String[]{"zh", "en"}, "zh");
    g.setPreviousLang("en");
    for (int i = 0; i < 12; i++) d = g.add(speech(1600)); // 1.2s
    check("low conf waits", !d.ready, "unexpected decide " + d.lang);
    d = g.add(silence(8000)); // 0.5s pause
    check("pause fallback prev en", d.ready && "en".equals(d.lang) && d.reason.equals("fallback"), d.lang + "/" + d.reason);

    // 3. short utterance: still asks LID; strong signal wins, weak signal falls back
    g = new LanguageGate(lid(0.9f, 0.05f), new String[]{"zh", "en"}, "zh");
    d = g.add(speech(3200)); // 0.2s
    check("short waits", !d.ready, "early");
    d = g.add(silence(8000));
    check("short pause uses strong LID", d.ready && "zh".equals(d.lang) && d.reason.equals("lid"), d.lang + "/" + d.reason);
    // 3b. short English after Chinese: previous was zh but LID says en -> en (old code fell back to zh)
    g = new LanguageGate(lid(0.05f, 0.80f), new String[]{"zh", "en"}, "zh");
    g.setPreviousLang("zh");
    g.add(speech(3200));
    d = g.add(silence(8000));
    check("short english after zh picks en", d.ready && "en".equals(d.lang) && d.reason.equals("lid"), d.lang + "/" + d.reason);

    // 4. long silence is dropped without decision
    g = new LanguageGate(lid(0.9f, 0.05f), new String[]{"zh", "en"}, "zh");
    for (int i = 0; i < 25; i++) d = g.add(silence(1600)); // 4s
    check("silence dropped", !d.ready && g.getTotalSamples() == 0, "total=" + g.getTotalSamples());

    // 5. force at end of file
    g = new LanguageGate(lid(0.9f, 0.05f), new String[]{"zh", "en"}, "zh");
    g.add(speech(8000)); // 0.5s
    d = g.force();
    check("force decides", d.ready && "zh".equals(d.lang), d.lang + "/" + d.reason);

    System.out.println("SUMMARY pass=" + pass + " fail=" + fail);
    if (fail > 0) System.exit(1);
  }
}
