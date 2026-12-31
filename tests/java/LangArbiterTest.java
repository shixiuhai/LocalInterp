import com.shixiuhai.localinterp.core.LangArbiter;
import com.shixiuhai.localinterp.core.LangArbiter.Candidate;
import com.shixiuhai.localinterp.core.LangArbiter.Decision;

public class LangArbiterTest {
  static int pass = 0, fail = 0;
  static void check(String name, boolean ok, String detail) {
    if (ok) { pass++; System.out.println("PASS " + name); }
    else { fail++; System.out.println("FAIL " + name + " :: " + detail); }
  }
  public static void main(String[] args) {
    // 1. Screenshot regression: Chinese speech -> zh pack Chinese (high coverage)
    //    vs en pack hallucinated English (longer text, low coverage). Must keep zh.
    Decision d = LangArbiter.choose(
        new Candidate("zh", "无论它到哪里,都是手段", 0.86f),
        new Candidate("en", "Whereabouts are watchers are means. Am.", 0.29f));
    check("chinese beats longer english hallucination", "zh".equals(d.lang) && !d.switched, d.lang);

    // 2. Reverse: en pack hallucination was primary, zh replay tracks full utterance -> switch to zh.
    d = LangArbiter.choose(
        new Candidate("en", "Where was also also machine c.", 0.29f),
        new Candidate("zh", "哪里还有机器C", 0.83f));
    check("low-coverage english switches to chinese", "zh".equals(d.lang) && d.switched, d.lang);

    // 3. zh pack on English audio emits English words (script mismatch for zh) -> switch to en.
    d = LangArbiter.choose(
        new Candidate("zh", "Hello, how are you today?", 0.74f),
        new Candidate("en", "Hello, how are you today?", 0.74f));
    check("script mismatch zh->en", "en".equals(d.lang) && d.switched, d.lang);

    // 4. English primary correct vs zh alt Chinese hallucination with lower coverage -> keep en.
    d = LangArbiter.choose(
        new Candidate("en", "Hello, how are you today?", 0.80f),
        new Candidate("zh", "你好吗", 0.30f));
    check("good english kept", "en".equals(d.lang) && !d.switched, d.lang);

    // 5. Empty primary -> take alt.
    d = LangArbiter.choose(new Candidate("en", "", 0f), new Candidate("zh", "今天天气很好", 0.8f));
    check("empty primary takes alt", "zh".equals(d.lang) && d.switched, d.lang);

    // 6. Empty alt -> keep primary.
    d = LangArbiter.choose(new Candidate("zh", "今天天气很好", 0.8f), new Candidate("en", "", 0f));
    check("empty alt keeps primary", "zh".equals(d.lang) && !d.switched, d.lang);

    // 7. Both script-mismatched -> higher coverage wins.
    d = LangArbiter.choose(new Candidate("zh", "Hello world", 0.30f), new Candidate("en", "Hello world", 0.70f));
    check("both mismatch coverage wins", "en".equals(d.lang) && d.switched, d.lang);

    // 8. Both script-valid with nearly equal coverage -> keep primary (gate's guess).
    d = LangArbiter.choose(new Candidate("zh", "好的", 0.62f), new Candidate("en", "Okay", 0.68f));
    check("close coverage keeps primary", "zh".equals(d.lang) && !d.switched, d.lang);

    // 9. Symmetric English speech: en correct high coverage vs zh Chinese hallucination low.
    d = LangArbiter.choose(new Candidate("en", "What do I mean?", 0.82f), new Candidate("zh", "什么意思", 0.25f));
    check("english kept over low zh", "en".equals(d.lang) && !d.switched, d.lang);

    System.out.println("SUMMARY pass=" + pass + " fail=" + fail);
    if (fail > 0) System.exit(1);
  }
}
