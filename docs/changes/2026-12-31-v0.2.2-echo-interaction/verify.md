# 验证记录 · LocalInterp v0.2.2

- JVM 单测 15/15（`docs/evidence/unit-tests-v0.2.1.log`，未变）。
- 模拟器 e2e **14/14 pass**（`docs/evidence/emulator-test-run-v0.2.2.log`）。
- 构建：arm64 `1,165,984,382 B` SHA-256 `6caf6e7ec189b66acd61f9b46327b4f2946a4c36235f9f06a2190b182423cee6`；x86_64 `1,178,198,642 B` SHA-256 `e6ea3c20c8baa7ee5bbcb07f78c66c283e7e865a34233b9f0fcee7748b68efb0`；zipalign 16KB + apksigner 通过（`docs/evidence/apk-static-check-v0.2.2.log`）。
- 截图（模拟器 1080×2400）：`main_listen.png`、`main_listen_running.png`、`main_listen_active.png`、`main_talk.png`、`main_talk_running.png`、`main_talk_active.png`、`main_read.png`、`language_picker.png`、`settings_sheet.png`、`main_listen_dark.png`、`talk_flip_dark.png`。
- 手工验证：同传大圆形麦克风启动显示脉冲环+红色停止图标/状态「正在听…」；对话两侧胶囊点按变「停止对话」；导航图标/文字居中对齐；亮/暗与倒置正常。
- 未验证（真机依赖）：AEC 实际效果、播报中语音打断、外放回声自环、K40 麦克风底噪。模拟器无音频设备；半双工/回声守卫/打断逻辑通过代码审查与回归测试。
