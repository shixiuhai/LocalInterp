import com.shixiuhai.localinterp.mt.Tokenizer;
import java.io.File;
import java.util.Arrays;

public class TokenizerTest {
  static int pass = 0, fail = 0;
  static void check(String name, boolean ok, String detail) {
    if (ok) { pass++; System.out.println("PASS " + name); }
    else { fail++; System.out.println("FAIL " + name + " :: " + detail); }
  }
  public static void main(String[] args) throws Exception {
    String base = args.length > 0 ? args[0] : System.getProperty("user.dir") + "/models/opus";
    long t0 = System.currentTimeMillis();
    Tokenizer enzh = Tokenizer.load(new File(base, "en-zh/tokenizer.json"));
    Tokenizer zhen = Tokenizer.load(new File(base, "zh-en/tokenizer.json"));
    System.out.println("load ms=" + (System.currentTimeMillis() - t0) + " vocab en-zh=" + enzh.vocabSize() + " zh-en=" + zhen.vocabSize());
    int[] ids = enzh.encode("Hello, how are you?", enzh.tokenId(">>cmn_Hans<<"));
    check("en-zh prefix token id", enzh.tokenId(">>cmn_Hans<<") == 5, "id=" + enzh.tokenId(">>cmn_Hans<<"));
    check("en-zh encode", Arrays.equals(ids, new int[]{5, 3828, 2, 529, 46, 39, 25, 0}), Arrays.toString(ids));
    String dec = enzh.decode(new int[]{5359, 2, 143, 7581, 25}, 5);
    check("en-zh decode zh", dec.equals("你好,你好吗?"), dec);

    int[] zi = zhen.encode("你好，请问火车站怎么走？", -1);
    String pyIds = args.length > 1 ? args[1] : null;
    System.out.println("zh-en ids=" + Arrays.toString(zi));
    check("zh-en has eos", zi[zi.length - 1] == 0, Arrays.toString(zi));
    String den = zhen.decode(new int[]{3874, 13, 764, 212, 11, 110, 5050, 14, 5, 6}, 10);
    System.out.println("zh-en decode sample=" + den);
    int[] longIds = enzh.encode("This app runs entirely on your phone without an internet connection.", 5);
    check("en-zh long len<=128", longIds.length <= 128 && longIds[longIds.length - 1] == 0, "len=" + longIds.length);
    System.out.println("SUMMARY pass=" + pass + " fail=" + fail);
    if (fail > 0) System.exit(1);
  }
}
