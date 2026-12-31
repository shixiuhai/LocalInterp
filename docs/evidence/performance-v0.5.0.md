# 性能与时延测量 · LocalInterp v0.5.0

环境：Android 13 x86_64 redroid 模拟器（CPU 软解，慢于真机），日志 `docs/evidence/emulator-test-run-v0.5.0.log`。
口径：`mtMs`=翻译；`ttsMs`=合成（不含播放）；`e2eAfterEouMs`=句末到文字/音频就绪（识别收尾+翻译+合成），不含播放。v0.5.0 全方向 beam=4 + 专用模型，翻译时延较 v0.4.0 上升，质量优先。

## 汇总

| 指标 | 次数 | 平均 ms | 中位 ms | P90 ms | 最大 ms |
|---|---:|---:|---:|---:|---:|
| 翻译 mtMs | 34 | 3077 | 2590 | 4825 | 6946 |
| 合成 ttsMs | 34 | 4124 | 4038 | 5405 | 6041 |
| 句末到就绪 e2eAfterEouMs | 20 | 8631 | 8568 | 11832 | 13676 |

## 内存（dumpsys meminfo，模拟器）

| 语言对 | 解压模型 | TOTAL PSS | TOTAL RSS |
|---|---|---:|---:|
| zh ⇄ en | zh-en/en-zh + asr zh/en-ru-uk + tts zh/en | 989 MB | 1045 MB |
| zh ⇄ ja | 再加 en-ja(240.5 MiB)/ja-en + asr ja + tts ja | 1263 MB | 1319 MB |

## 与 v0.4.0 对比

- v0.4.0：mt 中位 1114 ms、tts 中位 3767 ms、e2e 中位 5708 ms；PSS zh/en 833 MB、zh/uz 1.37 GB。
- v0.5.0：全方向 beam=4 + 16 专用模型；mt/tts/e2e 见上表；APK 2.28 GiB（按 pair 解压），PSS zh/en 989 MB、zh/ja 1.26 GB。
- 已知代价：APK 与单次翻译时延上升（用户确认慢一点可以接受，效果优先）。

