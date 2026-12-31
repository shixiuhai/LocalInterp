# 验收证据：LocalInterp v0.1.0

| # | 验收标准 | 证据 | 结果 |
|---|---|---|---|
| 1 | 飞行模式可用 / 无 INTERNET | AndroidManifest 未声明 INTERNET；核心代码无网络调用；模拟器同传/文件测试均可运行 | ✅（模拟器） |
| 2 | 中/英 WAV 全链路 | `tests/run_emulator_tests.sh`：`zh_to_en`、`en_to_zh` PASS；输出 `file_test.log` 见 docs/testing.md §2；TTS 回听一致 | ✅ |
| 3 | 同会话中英自动切换 | `mixed_auto_switch` PASS：`segments=2`，zh→en 与 en→zh 两段；另跑 3 轮 zh/en/zh（3 段） | ✅ |
| 4 | 文本翻译 + 文件测试 | `text_en_to_zh`、`text_zh_to_en` PASS；朗读页按钮同代码路径 | ✅ |
| 5 | 模型内置/校验/APK | `prepare_assets.py`：22 文件、362.1 MiB；APK 407 MiB（426.6 MB）；`apksigner verify` v2/v3；`.so` LOAD align 0x4000；`zipalign -P 16` | ✅ |
| 6 | 前台服务与 UI | `dumpsys activity services`：`InterpreterService isForeground=true foregroundId=2417`；停止后 0 条；截图 3 张 | ✅（模拟器） |
| 7 | 文档齐全 | README、docs/{requirements,architecture,build,testing,models,licenses}.md、CLAUDE.md、本变更目录 | ✅ |
| 8 | 局域网下载 | nginx 8096 `/` 与 APK 直链；`curl -I` 200；见 README §1 | ✅ |

## 单元测试

- `tests/run_unit_tests.sh`：LanguageGateTest 10/10、TokenizerTest 5/5。

## 模拟器 e2e

- `tests/run_emulator_tests.sh`：5/5 PASS（Android 13 x86_64 redroid）。
- 日志：`build/emulator-test/*.log`；截图：`docs/screenshots/`。

## 未覆盖

- 实体 arm64 手机（K40）真机全链路、扬声器/耳机实听、麦克风拾音、蓝牙/AEC、耗电/热：待老板装机反馈（见 docs/testing.md §6）。
