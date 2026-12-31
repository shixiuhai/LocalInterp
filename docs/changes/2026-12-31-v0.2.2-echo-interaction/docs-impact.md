# 文档影响面 · LocalInterp v0.2.2

- 版本 0.2.2 / versionCode 4；APK `localinterp-0.2.2-{arm64-v8a,x86_64}.apk`；旧 0.2.1 移入 `dist/old-0.2.1/`。
- 更新 README、CLAUDE、docs/{requirements,architecture,build,testing,models,licenses,ui-redesign}、dist/index.html、调研文档、项目记忆。
- 关键语义变化：播报期间（含翻译/合成/尾音）不再向 ASR 输入；barge-in 仅在 AEC 启用时生效且不回放；同传/对话主交互改为大圆形麦克风与两侧「说 X」切换；删除对话页锁定芯片。
- 证据：`docs/evidence/{emulator-test-run-v0.2.2.log,apk-static-check-v0.2.2.log}`；截图更新。
