# 验证记录 · LocalInterp v0.2.1（布局重构 + 生产级能力）

- JVM 单测：`bash tests/run_unit_tests.sh` → LanguageGate 10/10 + Tokenizer 5/5 = **15/15**（`docs/evidence/unit-tests-v0.2.1.log`）。
- 模拟器 e2e：`bash tests/run_emulator_tests.sh` → **14/14 pass**（`docs/evidence/emulator-test-run-v0.2.1.log`）：zh_to_en、en_to_zh、mixed_auto_switch、noisy_two_turns、zh_to_uz、uz_to_zh、text_en_to_zh、text_zh_to_en、text_zh_to_uz、text_en_to_uz、text_uz_to_zh、text_en_to_ru、text_en_to_ja、text_en_to_de。
- 构建：`scripts/build_apk.sh x86_64`、`arm64-v8a` 成功（aapt2 生成 R.java；d8 dex 384 KB）。
  - arm64：`1,165,984,382 B`，SHA-256 `e5bb9bea3faa30b37b5ea3b7ee71baba45656e6f7949ae9cf01417882f16bd73`；16 KB 对齐 + v1/v2/v3 签名通过（`docs/evidence/apk-static-check-v0.2.1.log`）。
  - x86_64：`1,178,198,642 B`，SHA-256 `c6d5dd8f5e6699d49fce8d6e380741436d8d61bf14cd31951e4f0e18b01b006c`。
- 默认语言对：新装/清数据后首页显示 `中文 ⇄ English`；语言 Bottom Sheet 列出 9 种（含 Oʻzbekcha · Uzbek）。
- UI 截图（模拟器 1080×2400）：`docs/screenshots/{main_listen,main_listen_active,main_talk,main_read,language_picker,settings_sheet,main_listen_dark,talk_flip_dark}.png`。
- 手工验证：文件 WAV 自动测试在新 UI 下产生气泡（左原文 / 右译文）并填充对话页译文卡；暗色主题与上半屏 180° 倒置正常；设置弹层含「语音打断播报（VAD）」开关。
- 未验证（真机依赖）：AEC 实际回声抑制、播报中语音打断触发、AudioFocus 被电话/音乐抢占、K40 真机麦克风底噪与扬声器回声（redroid 模拟器无音频设备）。仅完成编译与全部回归测试。
