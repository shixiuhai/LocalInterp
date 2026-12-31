# 文档影响面 · LocalInterp v0.2.0

- 需求：`docs/requirements.md` 升 v0.4（9 语种、全局 pair、双向、VAD/看门狗、布局、按需解压）。
- 架构：`docs/architecture.md` 全面更新（Vad/AsrStream/Langs/MtEngine 路由/TtsEngine 1.13.8/ModelStore manifest v2/UI）。
- 构建：`docs/build.md` 更新 sherpa 1.13.8 jar+jni、模型转换脚本、v0.2.0 版本与体积。
- 测试：`docs/testing.md` 更新 14 项 e2e、噪声/乌语用例、9 语种回环与未覆盖项。
- 模型：`docs/models.md` 更新 413 文件/1087.3 MiB、6 ASR 包、6 MT 方向（HPLT 转换+去重）、9 音色、espeak-ng-data、1.13.8。
- 许可：`docs/licenses.md` 增加 HPLT、OPUS-MT mul、7 个新音色、espeak-ng-data GPL-3.0、弃用 irina/lexicon-en-us。
- 根文档：`README.md`、`CLAUDE.md`、`dist/index.html`；调研文档 `docs/research/ondevice-interpreter-2026-12（内部）/` 待同步。
- 旧说法失效：v0.1「仅中文 ⇄ English」「407 MB」「sherpa-onnx 2.0.4」「模型首启全量解压」「仅 5 项 e2e」「ro 音色」等均已更新。
