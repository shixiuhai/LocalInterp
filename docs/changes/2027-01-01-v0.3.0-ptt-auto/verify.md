# 验证记录 · LocalInterp v0.3.0

- JVM 单测 **27/27**：LanguageGate 11（新增短 English 跟在中文后选 en）、ScriptCheck 11、Tokenizer 5；日志 `docs/evidence/unit-tests-v0.3.0.log`。
- 模拟器 e2e **18/18**（`docs/evidence/emulator-test-run-v0.3.0.log`）：
  - 自动双向：zh→en、en→zh、mixed（zh→en→zh 两段）、**en_zh_auto_switch**（en→zh→en 两段）、**short_b_after_a**（中文后 0.75 s 短英文仍判 en→zh）、noisy_two_turns、zh↔uz。
  - **PTT 固定侧**：ptt_en_to_zh（src=en → 中文“你好”+ TTS 38552 样本）、ptt_zh_to_en（src=zh → 英文 It's a nice day + TTS）。
  - 其余文本/TTS 9 项（en/zh→uz、uz→zh、en→ru/ja/de）。
- UI 触摸注入（模拟器）：按住上方按钮仅上方激活高亮、下方禁用；松开无输入时复位并提示；结果页上英下中、暗色与 180° 倒置截图；见 `docs/screenshots/main_talk*.png`、`talk_flip_dark.png`。
- 构建：arm64 `1,166,000,766 B` SHA-256 `3b83c8ac5dff564b51459b53e9e0e416828ce00a35ac385028a68726727dbd1a`；x86_64 `1,178,215,026 B` SHA-256 `68dcb5418ecdcfea86f003d67b6cb07b8e53741dfd372ce043f97f028ac59f17`；zipalign/签名通过（`docs/evidence/apk-static-check-v0.3.0.log`）。
- 未验证（真机依赖）：K40 麦克风/外放/AEC/语音打断、PTT 实际按住录音听感与端到端时延。
