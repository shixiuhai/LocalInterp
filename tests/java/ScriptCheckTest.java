import com.shixiuhai.localinterp.core.ScriptCheck;

public class ScriptCheckTest {
  static int pass = 0, fail = 0;
  static void check(String name, boolean ok, String detail) {
    if (ok) { pass++; System.out.println("PASS " + name); }
    else { fail++; System.out.println("FAIL " + name + " :: " + detail); }
  }
  public static void main(String[] args) {
    check("zh matches chinese", ScriptCheck.matches("zh", "今天天气很好"), "zh");
    check("zh rejects english", !ScriptCheck.matches("zh", "Hello, how are you today?"), "zh/en");
    check("en matches english", ScriptCheck.matches("en", "Hello, how are you today?"), "en");
    check("en rejects chinese", !ScriptCheck.matches("en", "今天天气很好"), "en/zh");
    check("en allows mixed with numbers", ScriptCheck.matches("en", "Room 2026, 3rd floor"), "en mix");
    check("ru matches cyrillic", ScriptCheck.matches("ru", "Как ты сегодня?"), "ru");
    check("ru rejects latin", !ScriptCheck.matches("ru", "Hello there"), "ru/lat");
    check("ja matches kana", ScriptCheck.matches("ja", "今日はいい天気ですね"), "ja");
    check("uz matches latin", ScriptCheck.matches("uz", "Salom, qalaysiz?"), "uz");
    check("digits only accepted", ScriptCheck.matches("zh", "2026"), "digits");
    check("empty is mismatch", !ScriptCheck.matches("zh", "  "), "empty");
    System.out.println("SUMMARY pass=" + pass + " fail=" + fail);
    if (fail > 0) System.exit(1);
  }
}
