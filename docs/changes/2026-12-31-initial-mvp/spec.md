# 变更规格：LocalInterp v0.1.0 初始 MVP

- 日期：2026-12-31
- 上级调研：`docs/research/ondevice-interpreter-2026-12（内部）/`（README.md、REQUIREMENTS.md）
- 档位：新项目首版（B/C 级：多模块、模型打包、许可与隐私约束）

## 目标

交付一个可安装到 Android 手机、**完全离线、模型内置**的语音同传 APK：
- TinyASR（zh/en）识别 → OPUS-MT int8 ONNX（ONNX Runtime）翻译 → Piper int8（sherpa-onnx）合成
- 同一会话中文 ⇄ English 自动判语种、自动互译（LanguageGate 语言等待窗）
- 三种模式：同传收听 / 面对面对话 / 朗读·文本（含 WAV 文件测试）
- 不用 llama.cpp / GGUF；TTS 小；无 INTERNET 权限；大部分手机可用（Android 8+ arm64，6 GB 舒适）

## 范围

做：模型内置与首启解压校验、LanguageGate、流式 ASR 与切句、OPUS-MT ONNX 翻译、Piper TTS、半双工播报、前台服务、三模式 UI、adb 自动测试、LAN 下载站、文档/许可。
不做（P1/P2）：历史持久化、术语表、媒体内录、流式边译边播、系统 TTS、蓝牙/AEC 调优、M2M100 高配包、在线音色、上架 Play。

## 验收标准

1. 首装后开飞行模式可用；无 INTERNET 权限。
2. 中文 WAV → 识别正确 → 英译正确 → 英文 TTS WAV 非空；英文 WAV 反向同理。
3. 同一会话中英混合 WAV 自动切成两段并双向互译。
4. 文本翻译两方向 + TTS 正常；WAV 文件测试可产出 log 与 WAV。
5. APK 模型内置（Stored）+ 首启 SHA-256 校验；APK ~0.4 GB；arm64 包 16 KB 对齐、v2/v3 签名通过。
6. 前台服务可启动/停止，通知存在；UI 三 tab 可切换、截图正常。
7. 文档齐全：README、requirements、architecture、build、testing、models、licenses、CLAUDE。
8. 局域网下载地址可访问（nginx 8096）。

## 回滚

新项目，无存量系统；APK 卸载即回滚。模型/配置全部在应用私有目录与 `Android/data/.../files`。
