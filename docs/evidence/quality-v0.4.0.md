# 质量抽检 · LocalInterp v0.4.0

环境：Android 13 x86_64 redroid 模拟器 + 主机 TinyASR（`build/host/asr_cli`）。方法见 `docs/testing-plan.md`。

## 1. TTS 可懂度（back-ASR，Piper 合成 → 16 kHz → TinyASR 识别，归一化字错率 CER）

脚本：`tests/tts_roundtrip.py`（每个语种用原生短句，`autotest=tts` 只合成原文）。结果：

| 语种 | 参考句子 | 回识别 | CER |
|---|---|---|---:|
| 中文 | 今天天气很好 | 今天天气很好。 | 0.000 |
| 英语 | Where is the train station | Where is the trans station? | 0.091 |
| 乌兹别克语 | Bugun havo juda yaxshi | Bugun havo juda yaxshi. | 0.105 |
| 俄语 | Привет, как дела | Привет, как дело? | 0.077 |
| 乌克兰语 | Привіт, як справи | Привіт, як справи? | 0.000 |
| 日语 | 今日はいい天気ですね | じゃあ20と何Z | **1.000** |
| 西班牙语 | Hola, cómo estás | Hola, ¿cómo estás? | 0.000 |
| 法语 | Bonjour, comment allez-vous | Bonjour, comment allez-vous? | 0.000 |
| 德语 | Guten Tag, wie geht es Ihnen | Guten Tag, wie geht es Ihnen? | 0.000 |

结论：8/9 语种回识别 CER ≤ 0.105（英语/乌兹别克语有个别音近字差异），**日语 Piper 音色 + espeak 音素对含汉字的句子可懂度很差**（已作为已知限制记录；后续需要换日语 phonemizer / 音色，本次未改模型）。

## 2. 乌兹别克语任务型翻译（修复后实测）

| 方向 | 输入 | 输出 | 判定 |
|---|---|---|---|
| zh→uz（经 en） | 今天天气很好，我们出去走走吧。 | Bu juda yaxshi kun, keling, bir yurish qilaylik. | 正确（修复前：Yaxshi kun, keling, bir yurish.） |
| uz→zh（经 en） | Salom, qalaysiz? | 你好,你好吗? | 正确（修复前：嘿,你要留下来?） |
| uz→zh | Tushunmadim | 我不懂你说什么 | 正确 |
| uz→zh | Hojatxona qayerda? | 洗手间在哪里? | 正确 |
| en→uz | Where is the train station? | Temir yo'l qayerda joylashgan? | 可接受（修复前丢词：Temir yo'l qayerda?） |
| en→uz | It is a nice day. Let us go for a walk. | Bu juda yaxshi kun, keling, bir yurish qilaylik. | 正确 |
| en→uz | Hello, how are you today? | Salom, bugun qandaysiz? | 正确 |
| zh→en | 今天天气很好，我们出去走走吧。 | It's a nice day. Let's go for a walk. | 正确 |
| en→zh | Hello, how are you today? | 你好,你今天好吗? | 正确 |

## 3. 时延（模拟器 x86_64，详见 `performance-v0.4.0.md`）

- 翻译 mtMs：平均 1424 ms，中位 1114 ms，最大 4626 ms（中文→乌兹别克语两步中转 + 乌语 beam）。
- 合成 ttsMs：平均 3633 ms，中位 3767 ms（占端到端延迟最大头，与文献中 TTS 占比最高的结论一致）。
- 句末到文字/音频就绪 e2eAfterEouMs：平均 5855 ms，中位 5708 ms，最大 9163 ms（不含播放时长；模拟器 CPU 慢于目标手机）。
- 改进：beam=4 只对 HPLT uz↔en 开启，其余方向保持贪心；乌语两步中转时延从早期 6.6 s 降到约 5 s（zh→en 1.4–1.6 s + en→uz 1.8–2.2 s）。

## 4. 内存（`dumpsys meminfo` TOTAL PSS，模拟器 x86_64）

| 当前语言对 | TOTAL PSS | TOTAL RSS |
|---|---:|---:|
| zh ⇄ en（加载 ASR zh+en-ru-uk、MT zh-en/en-zh、TTS zh/en） | 833 MB | 909 MB |
| zh ⇄ uz（再加载 ASR uz、MT uz-en/en-uz、TTS uz，retain 释放旧方向） | 1369 MB | 1445 MB |
| 切到 en ⇄ uz 后（旧 zh 包/音色释放） | 331 MB（测试中尚未重新完成加载） | 405 MB |

结论：8 GB 手机可运行 zh⇄uz 组合（模拟器 PSS≈1.37 GB）；切 pair 的 retain 确实释放了大量 native 内存；建议中低端机优先 zh⇄en（约 0.83 GB）。

## 5. 交互与回归结果

- JVM 单测：36/36（`unit-tests-v0.3.1.log`，本版模型/仲裁逻辑未变，新增 UI/管线改动由 e2e/UI 覆盖）。
- 模拟器 e2e：**28/28**（`emulator-test-run-v0.4.0.log`）。
- 模拟器 UI：**25/25**（`ui-test-run-v0.4.0.log`），包括 PTT 单侧激活/滑出取消/松开复位、语言对选择/互换/Oʻzbekcha/运行中切换、调试 WAV 内置示例完整运行。
