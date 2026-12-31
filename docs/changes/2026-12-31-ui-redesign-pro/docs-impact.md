# 文档影响面 · LocalInterp v0.2.1

- 新增 `docs/ui-redesign.md`（调研、v0.2.0 诊断、设计系统、三页布局、Bottom Sheet、标准能力、证据与取舍）。
- 更新：`README.md`、`CLAUDE.md`、`docs/{requirements,architecture,build,testing,models,licenses}.md`、`dist/index.html`、调研文档与项目记忆、`third_party/README.md`、`scripts/fetch_third_party.sh`。
- 默认语言对：**中文 ⇄ English**；乌兹别克语可在 9 语种中选择（v0.2.0 文档“默认 zh⇄uz”作废）。
- 版本：0.2.1 / versionCode 3；APK `localinterp-0.2.1-{arm64-v8a,x86_64}.apk`；旧 0.2.0 移入 `dist/old-0.2.0/`。
- 标准能力：Silero VAD（已有，默认开）→ 新增播报中语音打断 + AEC + AudioFocus + 通知栏停止。
- 构建：`scripts/fetch_third_party.sh` 新增；`build_apk.sh` 先 aapt2 生成 R.java 再 javac（vector 图标资源）。
- 测试证据：`docs/evidence/{unit-tests-v0.2.1.log,emulator-test-run-v0.2.1.log,apk-static-check-v0.2.1.log}`。
