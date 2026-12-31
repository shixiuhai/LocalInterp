# 验证记录 · LocalInterp v0.3.1

- JVM 单测 **36/36**（LanguageGate 11、ScriptCheck 11、LangArbiter 9、Tokenizer 5）；日志 `docs/evidence/unit-tests-v0.3.1.log`。
- 模拟器 e2e **20/20**（`docs/evidence/emulator-test-run-v0.3.1.log`）：原 18 项全部通过 + `wrong_gate_zh_as_en`（中文音频强制 en 包 → 纠正为 zh→en，原文中文/译文英文）+ `wrong_gate_en_as_zh`（英文音频强制 zh 包 → 纠正为 en→zh）。
- 构建：arm64 `1,166,000,766 B` SHA-256 `98d98593f3a26907ff67f12d983d087264c6408f76ccf9edecfe18c6335dfe9f`；x86_64 `1,178,215,026 B` SHA-256 `5472d96c32c2e627a83003f68ef718ed57beaf2cefc40ae1ab08136eafdb2a54`；zipalign/签名通过（`docs/evidence/apk-static-check-v0.3.1.log`）。
- 未验证：真机 K40 实时麦克风下的 LID 表现与播报听感（代码路径与强制错门控已回归）。
