# 文档影响：LocalInterp v0.1.0

- 新项目，无旧文档需要修改。
- 新增事实源：
  - `README.md`（下载/使用/技术栈/已知限制）
  - `docs/requirements.md`（需求状态版）
  - `docs/architecture.md`（数据流、线程、LanguageGate、切句规则、MT 分词/推理、TTS、模型打包、坑）
  - `docs/build.md`（工具链、模型获取与量化/metadata、native、APK 打包、nginx）
  - `docs/testing.md`（单测/模拟器 e2e/证据/未测项）
  - `docs/models.md`、`docs/licenses.md`、`CLAUDE.md`
- 调研目录回填：`docs/research/ondevice-interpreter-2026-12（内部）/`（README/REQUIREMENTS 已为 v0.3 口径；索引已登记）。
- 对外可见变化：LAN 下载站 `http://<LAN-IP>:8096/`（nginx `/etc/nginx/conf.d/localinterp.conf`，root `dist/`）。
- 配置变化：无系统级服务改动（仅 nginx 新增站点）；Android 权限（RECORD_AUDIO、前台服务、通知）。
- 已知不实/待验证表述：arm64 真机性能与音频播放未验证（文档已明确标注）。
