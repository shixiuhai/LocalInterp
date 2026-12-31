# 测试记录 · LocalInterp v0.5.0

环境：Android 13 x86_64 redroid 模拟器（`emulator-5554`，无真实麦克风/音频设备）；JVM 单测在 开发主机。证据见 `docs/evidence/`。

## 1. 主机 JVM 单测（36/36 通过）

`bash tests/run_unit_tests.sh`：
- `LanguageGateTest`（11 项）：等待窗时长、LID 判定、低置信度停顿回退、**短句送 LID（短 English 跟在中文后不再回退成中文）**、长静音丢弃、强制 flush、候选二选一等逻辑。
- `ScriptCheckTest`（11 项）：zh/en/ru/ja/uz 脚本匹配与拒绝、数字混合、空文本。
- `LangArbiterTest`（9 项）：中文正确高覆盖 vs 英文更长幻觉保持中文；英文低覆盖幻觉切回中文；脚本不符切换；双方脚本合法时覆盖率差 ≥0.15 才切换；空文本/双方不符/覆盖率接近等。
- `TokenizerTest`（5 项）：OPUS-MT 词表、前缀 token、Viterbi 编码/解码、长句截断。
- 日志：`docs/evidence/unit-tests-v0.3.1.log`。
- `TokenizerTest`（5 项）：OPUS-MT en-zh / zh-en 词表、`>>cmn_Hans<<` id=5、Viterbi 编码、解码、128 token 截断。
- host 另用 `TokCheck` 校验 `uz-en` / `en-uz` / `mul-en` / `en-mul` 词表：vocab 64001/64172/64110、pad 64000/64171/64109、`>>uzb_Latn<<` id=908，编码与 Python `tokenizers`/SentencePiece 一致。
- 主机 `build/host/asr_cli` 校验 6 个 TinyASR 包语言代码：zh(zh-Hans/zh-Hant)、en-ru-uk(en/ru/uk)、uz(en/uz-Latn/uz-Latin-Russian/uz-Cyrl)、ja(ja/ja-Hira/ja-Kana)、en-es-it-pt(en/es/it/pt)、fr-de(fr/de)；tinylid 79 语种含 `uz`/`ja`/`uk` 等。
- 主机 Python sherpa-onnx 1.13.8 + espeak-ng-data 回环测试 9 语种 Piper 音色：合成 → 16 kHz → TinyASR 识别 + tinylid；uz/ru/uk/es/fr/de 全部正确（LID 0.73–0.94），ja 短句正确（长句语气停顿偏多），zh/en 用 lexicon 正常。

## 2. 模拟器端到端（28/28 通过）

`bash tests/run_emulator_tests.sh`（APK `dist/test/localinterp-0.5.0-x86_64.apk`；脚本自动 `install -r`，按需解压语言对模型）。日志：`docs/evidence/emulator-test-run-v0.5.0.log`。

| 用例 | 输入 | 语言对 | 断言结果 |
|---|---|---|---|
| zh_to_en | test_zh_16k.wav | zh/en | lang=zh->en，原文正确，TTS WAV |
| en_to_zh | test_en_16k.wav | zh/en | lang=en->zh，原文正确 |
| mixed_auto_switch | test_zh_en_mix_16k.wav | zh/en | **segments=2**（中→英、英→中） |
| en_zh_auto_switch | test_en_zh_mix_16k.wav（英文在前） | zh/en | **segments=2**（英→中、中→英，验证无先后顺序） |
| short_b_after_a | test_zh_short_en_16k.wav（中文后跟 0.75 s 短英文） | zh/en | **segments=2**，第二段 en→zh（短句 LID/重试路径） |
| ptt_en_to_zh | test_en_16k.wav（PTT 固定 src=en） | zh/en | src=en tgt=zh，译文“你好”，TTS 样本 >1000 |
| ptt_zh_to_en | test_zh_16k.wav（PTT 固定 src=zh） | zh/en | src=zh tgt=en，译文“It's a nice day”，TTS 样本 >1000 |
| wrong_gate_zh_as_en | test_zh_16k.wav，强制 lock=en（模拟门控把中文判成英文） | zh/en | 仲裁纠正回 **zh→en**，原文中文、译文英文 |
| wrong_gate_en_as_zh | test_en_16k.wav，强制 lock=zh（模拟门控把英文判成中文） | zh/en | 仲裁纠正回 **en→zh**，原文英文、译文中文 |
| four_turns_zh_en | test_zh_en_zh_en_16k.wav（4 轮交替） | zh/en | **segments=4**，严格顺序 zh→en,en→zh,zh→en,en→zh |
| zh_noisy10 / en_noisy10 | 10 dB 白噪声版本 | zh/en | 1 段，方向与源文正确 |
| noise_only_silence | 5 s 低噪纯背景 | zh/en | **segments=0**，不产生幻觉段 |
| ptt_zh_to_uz / ptt_uz_to_zh | 固定侧 PTT + 中乌双向 | zh/uz | src/tgt 正确、译文正确、回调顺序 recognized→translated→segment |
| noisy_two_turns | test_zh_noisy_zh_en_16k.wav（底噪 RMS 0.025，1.5 s 间隔） | zh/en | **segments=2**（Silero VAD 下两句都切出） |
| zh_to_uz | test_zh_16k.wav | zh/uz | lang=zh->uz，译文经 zh-en+en-uz |
| uz_to_zh | test_uz_16k.wav（Piper 合成乌语） | zh/uz | lang=uz->zh，原文 "Salom, qalaysiz?" |
| text_en_to_zh | Where is the nearest hospital? | zh/en | 最近的医院 |
| text_zh_to_en | 请问最近的地铁站在哪里？ | zh/en | subway station |
| text_zh_to_uz | 今天天气很好，我们出去走走吧。 | zh/uz | Yaxshi kun…（经英语中转） |
| text_en_to_uz | Where is the train station? | en/uz | Temir yo'l（HPLT en→uz） |
| text_uz_to_zh | Salom, qalaysiz? | zh/uz | src=uz tgt=zh（HPLT uz→en + zh-en） |
| text_en_to_ru | Hello, how are you today? | en/ru | как ты（mul，ru_RU-denis 音色） |
| text_en_to_ja | Hello, how are you today? | en/ja | 今日は（mul，ja_JP-kokoro） |
| text_en_to_de | Where is the train station? | en/de | Bahnhof（mul，de_DE-kerstin） |
| text_en_to_es | Where is the nearest hospital? | en/es | hospital（mul，es_ES-carlfm） |
| text_en_to_fr | Where is the nearest hospital? | en/fr | hôpital（mul，fr_FR-siwis） |

补充手工验证（同一 x86_64 包）：
- `text_tts`（英文仅朗读）：27556 样本 / 22.05 kHz（修复 1.13.8 下 lexicon 只出 4096 样本的问题）。
- `zh/en/ru` TTS 音频长度正常（19k–47k 样本）；pair 切换触发按需解压（如 en/ja 只补 asr:ja + tts:ja）。
- 语言选择 Bottom Sheet 列出 9 种语言，含 Oʻzbekcha；默认全局语言对 中文 ⇄ English（乌兹别克语可选）；亮/暗主题截图见 `docs/screenshots/`。
- v0.2.1 布局重构与标准能力：见 `docs/ui-redesign.md`；模拟器无音频设备，语音打断/AEC/AudioFocus 仅编译与回归通过，真机待测。
- 稳定性：`zipalign -c -P 16`、apksigner v1/v2/v3 校验通过；arm64/x86_64 静态检查见 `docs/evidence/apk-static-check-v0.2.2.log`。
- v0.3.0 UI（模拟器截图 + 触摸注入）：对话页按住上方按钮时仅上方卡片/按钮高亮为实心、下方按钮变淡禁用（修复“点一侧另一侧也被触发”）；松开后自动复位（无麦克风输入时提示没听到声音）；消息结果页上半屏显示 English 原文、下半屏显示中文译文；亮/暗主题与 180° 倒置均验证；同传页运行态脉冲环/停止红按钮正常。
- 静态检查：`zipalign -c -P 16`、apksigner v1/v2/v3（`docs/evidence/apk-static-check-v0.5.0.log`）。
- v0.5.0 质量优先模型矩阵（16 专用方向 + 全向 beam=4）下 e2e 仍 **28/28**、UI **25/25**；72 方向 chrF 矩阵平均 88.0（`docs/evidence/mt-matrix-v0.5.0.md`、`quality-v0.5.0.md`）；时延/内存见 `performance-v0.5.0.md`。

## 2.1 模拟器 UI 交互测试（25/25 通过）

`python3 tests/run_ui_tests.py`（uiautomator + `input motionevent`，关闭系统动画缩放使无限脉冲动画不再阻塞 dump）：

- 同传启停：`开始同传` → 运行中 content-desc 变 `停止同传` → 停止复位。
- 对话 PTT：按住上方仅上方出现「松开结束 · 正在听…」且下方 `enabled=false`；按住下方对称；滑出按钮出现「松开取消」、松手后无任务并复位；静音松开（模拟器无麦克风）提示后复位。
- 语言切换：语言弹层 9 语种；选择 English 与当前 B 互换 → 顶部胶囊、对话按钮同步；交换按钮恢复；选择 Oʻzbekcha → 对话按钮显示「按住说 Oʻzbekcha」→ 恢复 中文；运行中切换语言对会自动停止同传并回到 `开始同传`。
- 调试 WAV：设置→调试→内置示例中文→载入真实路径→运行文件测试→结果含 `segments=1`，不再出现「找不到文件」。
- 证据：`docs/evidence/ui-test-run-v0.5.0.log`（v0.5.0 复跑 25/25）。

## 2.2 质量 / 性能 / 内存抽检

见 `docs/evidence/quality-v0.4.0.md`、`docs/evidence/performance-v0.4.0.md`：TTS back-ASR 8/9 语种 CER≤0.105（日语 1.0 已知问题）；翻译 mtMs 中位 1114 ms、合成中位 3767 ms、句末到就绪中位 5708 ms；PSS zh⇄en≈833 MB、zh⇄uz≈1.37 GB。

## 3. 复现的旧版问题（v0.1 → v0.2 修复验证）

1. **固定 RMS 阈值**：带噪双句 WAV（底噪 RMS 0.025 > 0.010）在 v0.1 算法下静音永不成立；v0.2 用 Silero VAD 后 `noisy_two_turns` 通过（2 段）。
2. **无文本会话卡死**：`AsrStream` 3.5 s 无文本 `abortSession()` + `try/finally` 复位；模拟器未再出现后续语音丢失。
3. **半双工 muteMic/AudioPlayer**：`try/finally` + 每次播放独立取消令牌 + `onDone` 必回调；`zh_to_en`、`mixed_auto_switch` 连续两段播报后仍正常。
4. **双向自动检测**：zh/uz 双向（zh_to_uz 与 uz_to_zh）、zh/en 混合双向均通过；同传模式固定 `auto`。

## 4. 未覆盖 / 待真机

- **Redmi K40 真机**：adb 无线调试未开启，无法安装复测；真机麦克风底噪、扬声器回声、按住说话实时听感、长时间运行、锁屏/后台保活待验证。
- VAD 阈值（0.5）、等待窗时长（1 s）、切句静音（0.9/1.2 s）基于模拟器 WAV 与合成音；真机可微调。
- 4 GB 内存机型的实际峰值 RSS 未测（按语言对懒加载与 retain 设计，zh↔uz 预计 0.6–0.8 GB）。
- 英语/其他语种长句翻译质量、乌兹别克语短句误译（模型能力所限）未做基准评测。
- TTS 9 语种主观听感仅通过 ASR 回环与波形能量验证，未做人工听测。
