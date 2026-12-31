# 测试计划 · LocalInterp（v0.5.0）

> 目标：不是只证明「能跑」，而是按语音翻译系统的通用评测维度把**正确性、鲁棒性、交互、性能、可复现性**都量化下来，并明确哪些只能在真机验证。

## 1. 调研依据（测试维度怎么定）

| 来源 | 提供的测试思路 | 我们落地成什么 |
|---|---|---|
| Springer《A modular offline multilingual speech-to-speech translation system…》（2026） | 离线级联系统要分别测 ASR 识别错误、翻译质量、TTS 可懂度（**back-ASR WER**：把合成语音再识别回文本算 WER）、端到端时延；语言路由需要单独看路由准确率 | 四级测试：JVM 逻辑单测（语言门控/仲裁/分词）、模拟器 WAV 文件 e2e（识别→翻译→TTS）、强制错门控路由测试、TTS back-ASR 抽检 |
| OpenSTBench（arXiv 2026）/ StreamSpeech 论文 | 语音翻译要同时看翻译质量（BLEU/COMET/关键词）、语音质量、时延（Average Lagging / CA-AL），单一指标不够 | 每个 e2e 用例同时记录 `segments`、`lang=` 方向、`source/translation` 关键字、`mtMs/ttsMs/e2eAfterEouMs`，分开报告质量与时延 |
| Deepgram《Real-time speech-to-speech translation: architecture guide》（2026） | 实时链路做延迟预算：ASR / MT / TTS 各段拆分，TTS 常是最大头；RTF 要单独测 | 日志按段记录 `mtMs`、`ttsMs`、`e2eAfterEouMs`（句末到文字可达），性能表按阶段汇总 |
| Parley / iTrans / DuoTalk / SimpliTalk（2026 面对面翻译产品） | 按住说话、松开翻译、滑出取消；两侧按钮互斥；上屏顺序「原文→译文→播报」 | 交互测试：uiautomator 断点断言按住只亮一侧、滑出取消、松开复位、上屏顺序回调 |
| 微信式语音交互 & 状态机实践（2026 语音翻译助手实战） | 待机/录音/识别/翻译/播报五状态互斥；**任意状态下人类新输入最高优先级**；滑出取消避免老人等 4 秒 | `Pipeline` 用 `listenTurnGen` / `pttGeneration` 代际号 + `cancelCurrentTurn/cancelCurrentPtt/cancelPushToTalk` 支持每个阶段取消；对话页 busy 时按钮变「取消本轮」 |

## 2. 测试分层

| 层 | 工具/入口 | 覆盖 | 数量目标 |
|---|---|---|---|
| L1 主机 JVM 单测 | `bash tests/run_unit_tests.sh` | `LanguageGate`（等待窗/短句 LID/回退）、`ScriptCheck`（脚本匹配）、`LangArbiter`（覆盖率仲裁）、`Tokenizer`（词表/前缀/Viterbi） | 36 |
| L2 模拟器 e2e（确定性 WAV） | `bash tests/run_emulator_tests.sh` | 同传自动双向、逆序/四轮、短句、10 dB 噪声、纯噪声、错门控纠正、中乌双向、PTT 两向、文本翻译/朗读 | 28 |
| L3 模拟器交互 UI 测试 | `python3 tests/run_ui_tests.py` | 同传启停、对话 PTT 单侧激活/滑出取消/松开复位、设置/语言弹层 9 语种、**顶部语言对切换与互换后三页联动**、调试 WAV 内置示例完整跑通 | 21 |
| L4 质量抽检 | 手动+脚本（见 §4） | 72 方向 MT 矩阵 chrF（`tests/mt_eval_corpus.tsv` + `runMtMatrixEval` + `score_mt_eval.py`）、TTS 回环识别、阶段时延、内存占用 | 报告 |
| L5 真机清单（待 K40） | 附录 A | 真实麦克风底噪、外放回声、AEC 打断、PTT 手感、后台保活、蓝牙/耳机 | 人工 |

## 3. 覆盖矩阵（L2 e2e）

| 维度 | 用例 |
|---|---|
| 自动双向（A→B / B→A） | zh_to_en、en_to_zh、mixed_auto_switch（中文先）、en_zh_auto_switch（英文先）、four_turns_zh_en（4 轮严格顺序 zh→en→zh→en） |
| 短句 / 噪声 / 静音 | short_b_after_a（中文后 0.75 s 英文）、zh_noisy10 / en_noisy10（10 dB 信噪比）、noisy_two_turns（0.025 RMS 底噪）、noise_only_silence（5 s 低噪纯背景 → 0 段） |
| 错误路由自恢复 | wrong_gate_zh_as_en（中文音频强制英文包）、wrong_gate_en_as_zh（英文音频强制中文包） |
| 乌兹别克语方向 | zh_to_uz、uz_to_zh、ptt_zh_to_uz、ptt_uz_to_zh、text_zh_to_uz、text_uz_to_zh、text_en_to_uz |
| 其它语种 | en→ru/ja/de/es/fr 文本翻译 + TTS、zh→en、en→zh |
| PTT 固定侧 | ptt_en_to_zh、ptt_zh_to_en、ptt_zh_to_uz、ptt_uz_to_zh（并校验回调顺序 recognized→translated→segment） |
| 文本功能 | text_en_to_zh、text_zh_to_en、text_zh_to_uz、text_en_to_uz、text_uz_to_zh、text_en_to_ru/ja/de/es/fr |

## 4. 质量与性能判定标准

1. **识别/翻译正确性（L2）**：方向 `lang=src->tgt` 必须正确；源文关键字与译文关键字必须命中（如 uz→zh 必须出「你好」、zh→uz 必须出 `Bu juda yaxshi kun`）；0 段/错方向直接失败。
2. **合成可懂度（back-ASR）**：把 TTS 输出 WAV 再送 TinyASR，对关键内容做子串/字错率核对；记录到质量报告（非每次 CI 硬门禁，因为 ASR 回环有模型误差）。
3. **翻译质量（v0.5.0 起）**：72 方向 chrF 矩阵，目标平均 ≥ 80（v0.5.0 达 88.0）；低分项必须人工复核，区分「同义改写」与「语义错误」，语义错误必须修。
4. **时延**：记录 `mtMs`（翻译）、`ttsMs`（合成）、`e2eAfterEouMs`（句末→文字可达）。判定：模拟器 x86 上不设硬阈值，报告列 P50/P90，质量优先时允许时延上升但须记录对比（v0.5.0 mt 中位 2590 ms）。
5. **交互正确性（L3）**：每个断言都基于 `uiautomator` 的 content-desc/text/enabled 而不是坐标截图像素；必须验证：仅按下侧高亮且另一侧 `enabled=false`；滑出出现「松开取消」且松手后不产生任务；语言对切换（选择/互换/运行中切换）后顶部胶囊、对话按钮、文本方向全部同步且运行中的同传被安全停止；调试 WAV 不出现「找不到文件」。
6. **稳定性**：重复运行同一用例结果一致；异常路径 `try/finally` 复位；静态检查 `zipalign -c -P 16` 与 `apksigner verify` 通过。

## 5. 每次发布的门禁

```bash
bash tests/run_unit_tests.sh        # 必须全过
python3 tests/make_fixtures.py      # 可选：重建生成型测试音频（已入库）
bash tests/run_emulator_tests.sh    # 必须全过，日志存 docs/evidence/
python3 tests/run_ui_tests.py       # 必须全过，日志存 docs/evidence/
zipalign -c -P 16 -v 4 dist/...apk && apksigner verify ...   # 两 ABI
```

## 附录 A：真机（K40）人工清单

- [ ] 首次解压 zh↔en 耗时与剩余空间（需 ≥2.5 GB）
- [ ] 同传：中文/英文各说 5 句，方向正确率、部分结果延迟、句末到开播延迟
- [ ] 同传：播报中不说话确认不自环；播报中开口打断（AEC）是否生效、是否切半句
- [ ] 对话：按住说话录音手感、滑出取消、松开后先出原文再出译文再播报的顺序
- [ ] 对话：播放中点「取消本轮」是否立刻停声；另一侧按新按钮是否打断上一轮
- [ ] 顶部语言对切换：9 语种各选一次，确认三页标签/方向/模型解压进度正确
- [ ] 设置：语音播报开关、语音打断开关、调试 WAV 内置示例中/英各跑一次
- [ ] 后台/锁屏：通知栏停止、音频焦点被电话/音乐抢占、长时运行内存（`dumpsys meminfo`）
- [ ] 蓝牙耳机/有线耳机：输入输出路由是否正常
