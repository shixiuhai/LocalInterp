# 文档影响面 · LocalInterp v0.4.0

- 版本 0.4.0 / versionCode 7；APK `localinterp-0.4.0-{arm64-v8a,x86_64}.apk`；旧 0.3.1 移入 `dist/old-0.3.1/`。
- `Pipeline.Listener` 新增 `onRecognized/onTranslated`；新增 `cancelCurrentTurn/cancelCurrentPtt/cancelPushToTalk`、`isBusyTurn`；`runPttFileTest` 输出 `events=` 顺序。
- `MtEngine`：HPLT uz↔en beam=4 解码、英文缩写展开、UZ_EN 短语表、输出清理。
- 新增 `docs/testing-plan.md`、`tests/make_fixtures.py`、`tests/run_ui_tests.py`、`tests/tts_roundtrip.py`、`docs/evidence/{quality,performance}-v0.4.0.md`、`apk-static-check-v0.4.0.log`、`ui-test-run-v0.4.0.log`、`emulator-test-run-v0.4.0.log`。
- 更新 README/CLAUDE/docs/{requirements,architecture,testing,ui-redesign,models,build,licenses}、dist 下载页、调研文档、项目记忆。
