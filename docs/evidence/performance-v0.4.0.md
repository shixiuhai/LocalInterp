# 性能与时延测量 · LocalInterp v0.4.0

环境：Android 13 x86_64 redroid 模拟器（CPU 软解，慢于真机），日志来源 `docs/evidence/emulator-test-run-v0.4.0.log`。
口径：`mtMs` = 翻译耗时；`ttsMs` = Piper 合成耗时（不含播放）；`e2eAfterEouMs` = 句末到文字+音频就绪（识别收尾+翻译+合成），不含播放时间。

## 汇总

| 指标 | 次数 | 平均 ms | 中位 ms | P90 ms | 最大 ms |
|---|---:|---:|---:|---:|---:|
| 翻译 mtMs | 34 | 1424 | 1114 | 1938 | 4626 |
| 合成 ttsMs | 34 | 3633 | 3767 | 4043 | 4420 |
| 句末到就绪 e2eAfterEouMs | 20 | 5855 | 5708 | 9002 | 9163 |

## 明细（自动测试日志中出现 mtMs/ttsMs 的用例）

| 用例 | mtMs | ttsMs | e2eAfterEouMs |
|---|---:|---:|---:|
| zh_to_en | 1512 | 4207 | 6500 |
| en_to_zh | 1040 | 3760 | 5070 |
| mixed_auto_switch | 1378 | 3901 | 5734 |
| mixed_auto_switch | 890 | 3825 | 4891 |
| en_zh_auto_switch | 997 | 3743 | 4945 |
| en_zh_auto_switch | 1329 | 3936 | 5683 |
| short_b_after_a | 1410 | 4035 | 5899 |
| short_b_after_a | 854 | 3570 | 4705 |
| noisy_two_turns | 1503 | 3987 | 9163 |
| noisy_two_turns | 894 | 3768 | 4975 |
| wrong_gate_zh_as_en | 1414 | 4043 | 8015 |
| wrong_gate_en_as_zh | 924 | 3854 | 6255 |
| four_turns_zh_en | 1420 | 4002 | 5916 |
| four_turns_zh_en | 950 | 3766 | 4919 |
| four_turns_zh_en | 817 | 2098 | 3735 |
| four_turns_zh_en | 337 | 1876 | 2535 |
| zh_noisy10 | 1440 | 4058 | 8045 |
| en_noisy10 | 961 | 3908 | 6376 |
| ptt_en_to_zh | 932 | 3890 | — |
| ptt_zh_to_en | 1405 | 3908 | — |
| ptt_zh_to_uz | 4233 | 3636 | — |
| ptt_uz_to_zh | 909 | 3602 | — |
| zh_to_uz | 4626 | 3769 | 9002 |
| uz_to_zh | 897 | 3584 | 4738 |
| text_en_to_zh | 982 | 3543 | — |
| text_zh_to_en | 1076 | 3455 | — |
| text_zh_to_uz | 4232 | 3796 | — |
| text_en_to_uz | 1938 | 3364 | — |
| text_uz_to_zh | 993 | 3674 | — |
| text_en_to_ru | 1196 | 3241 | — |
| text_en_to_ja | 1151 | 4420 | — |
| text_en_to_de | 1063 | 2906 | — |
| text_en_to_es | 1354 | 3350 | — |
| text_en_to_fr | 1356 | 3062 | — |
