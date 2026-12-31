# 文档影响面 · LocalInterp v0.5.0

- 版本 0.5.0 / versionCode 8；APK `localinterp-0.5.0-{arm64-v8a,x86_64}.apk`（2.28 GiB）；旧 0.4.0 移入 `dist/old-0.4.0/`。
- `Langs.directDirection` 改为全专用方向映射；`scripts/prepare_assets.py` MT_DIRS=16 个专用方向（移除 mul-en/en-mul）；`MtEngine` 全向 beam=4、短语校正移入 `translateDirect`、新增 EN_UZ/EN_JA 短语表；`Pipeline.runMtMatrixEval` + `tests/mt_eval_corpus.tsv` + `tests/score_mt_eval.py`。
- 更新 README/CLAUDE/docs/{models,architecture,requirements,testing-plan,testing,build,licenses}、dist 页面（v0.5.0/2.28GiB）、调研文档、项目记忆；新增 `docs/evidence/mt-matrix-v0.5.0.*`、`quality-v0.5.0.md`、`performance-v0.5.0.md`、`emulator-test-run-v0.5.0.log`、`ui-test-run-v0.5.0.log`、`apk-static-check-v0.5.0.log`。
