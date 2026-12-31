# 验证记录 · LocalInterp v0.2.0

- JVM 单测：`bash tests/run_unit_tests.sh` → LanguageGate 10/10 + Tokenizer 5/5 = 15/15（`docs/evidence/unit-tests-v0.2.log`）。
- 模拟器 e2e：`bash tests/run_emulator_tests.sh` → **14/14 pass**（`docs/evidence/emulator-test-run-v0.2.log`）：
  zh_to_en, en_to_zh, mixed_auto_switch, noisy_two_turns, zh_to_uz, uz_to_zh, text_en_to_zh, text_zh_to_en, text_zh_to_uz, text_en_to_uz, text_uz_to_zh, text_en_to_ru, text_en_to_ja, text_en_to_de。
- 主机回环：9 语种 Piper TTS → TinyASR + tinylid；6 个 TinyASR 包语言代码；TokCheck 校验 uz/mul 词表（见 docs/testing.md）。
- 构建：`scripts/build_apk.sh x86_64`、`arm64-v8a` 成功；arm64 `1,165,962,906 B` sha `8c5841e4…94300a`；x86_64 `1,178,177,166 B` sha `52e7c59e…cd453b`。
- 截图：`docs/screenshots/main_{listen,talk,read}.png`、`language_picker.png`（模拟器 1080×2400；默认语言对 中文 ⇄ English，乌兹别克语可选）。
- 未验证：K40 真机麦克风/扬声器/后台/内存（adb 不可达）。
