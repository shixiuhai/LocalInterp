# 质量抽检 · LocalInterp v0.5.0（翻译质量优先）

## 1. 72 方向 MT 矩阵（chrF, 0-100）

- 语料：`tests/mt_eval_corpus.tsv`（3 句通用旅行/寒暄句 × 9 语种 = 27 源句；每句翻成其余 8 种语言，共 216 次真实 MtEngine 翻译）。
- 方法：`Pipeline.runMtMatrixEval` 在模拟器上真实执行（专用模型 + 全方向 beam=4 + 缩写展开 + 短语校正 + 英语中转），结果 TSV 在 `docs/evidence/mt-matrix-v0.5.0.tsv`，完整 72 对表格与最差明细见 `docs/evidence/mt-matrix-v0.5.0.md`；主机用 `tests/score_mt_eval.py` 计算 chrF(1-6, β=2)。
- 结果：72 方向平均 chrF **88.0**（v0.4.0 基线 **60.1**，+27.9）；分目标语言：

| 目标语言 | v0.4.0 | v0.5.0 |
|---|---:|---:|
| de | 59.3 | 100.0 |
| ja | 16.1 | 98.3 |
| ru | 55.2 | 97.6 |
| uz | 70.5 | 95.1 |
| es | 72.5 | 85.6 |
| fr | 71.9 | 85.2 |
| zh | 57.1 | 82.0 |
| en | 68.8 | 76.3 |
| uk | 69.1 | 71.6 |

- 修复的关键问题：
  - `fr→en` 34.7 → 82.7（"Merci beaucoup." 不再译成 "It's a lot of fun" / "Good luck"）；`es→en` 58.8 → 76.1（hospital 不再变 chair）；`ja→en` 语义正确（"これはいくらですか？" → "How much is this?"，原 "What are you doing here?"）；`en→ja` 18.1 → 100（tatoeba 模型 + 常用短语校正，原 mul 的 `>>jpn<<` 输出 "(拍手)" 等）；`en→de` 70.3 → 100；`en→ru` 67.6 → 100；fr/es/ja 作为源语言的所有目标对随之从 6–51 提升到 77–100。
- 剩余低分（均为同义改写/长短或语体差异，不是语义错误）：
  - "Vielen Dank." → "谢谢/Thank you."（参考用了「非常感谢」）；
  - "Combien ça coûte ?" → "多少钱? / How much is this?"（参考用了更长的句子）；
  - "Дуже дякую." → "Щиро дякую."（近义客套）；
  - 最差表可在矩阵报告查看，未发现方向错误或完全无关输出。

## 2. TTS 可懂度（back-ASR）

音色与合成引擎本版未改，沿用 `docs/evidence/quality-v0.4.0.md` 结果：8/9 语种 CER ≤ 0.105（中/乌/西/法/德/乌克 0、俄 0.077、英 0.091、乌 0.105）；**日语 CER 1.0 仍为已知限制**（Piper ja 音色需要 Piper 1.7 Japanese phonemizer，sherpa-onnx 1.13.8 的 espeak 前端处理汉字不佳），翻译文本本身已正确。

## 3. 回归测试

- JVM 单测 36/36；模拟器 e2e **28/28**（`emulator-test-run-v0.5.0.log`）；模拟器 UI **25/25**（`ui-test-run-v0.5.0.log`）。
- 时延/内存：`docs/evidence/performance-v0.5.0.md`（mt 中位 2590 ms、tts 中位 4038 ms、e2e 中位 8568 ms；PSS zh/en 989 MB、zh/ja 1263 MB；APK 2.28 GiB）。慢一点换来翻译质量显著提升，符合用户“效果优先”的要求。
