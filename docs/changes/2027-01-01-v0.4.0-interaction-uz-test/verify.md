# 验证记录 · LocalInterp v0.4.0

- JVM 单测 36/36（`docs/evidence/unit-tests-v0.3.1.log`）。
- 模拟器 e2e **28/28**（`docs/evidence/emulator-test-run-v0.4.0.log`）：新增 four_turns_zh_en（4 轮严格顺序）、zh_noisy10 / en_noisy10、noise_only_silence（0 段）、ptt_zh_to_uz / ptt_uz_to_zh（并校验回调顺序）、text_en_to_es/fr；zh→uz 断言 `Bu juda yaxshi kun`、uz→zh 断言「你好」。
- 模拟器 UI **25/25**（`docs/evidence/ui-test-run-v0.4.0.log`）：同传启停、PTT 单侧激活/滑出取消/松开复位、语言选择/互换/Oʻzbekcha/运行中切换、调试 WAV 内置示例完整跑通。
- 质量：`docs/evidence/quality-v0.4.0.md`（TTS back-ASR 8/9 CER≤0.105，日语 1.0 已知；uz 任务型翻译全部符合预期）；性能 `performance-v0.4.0.md`（mt 中位 1114 ms、tts 中位 3767 ms、e2e 中位 5708 ms）；内存 PSS zh⇄en 833 MB / zh⇄uz 1.37 GB。
- 构建：arm64 `1,166,164,744 B` SHA-256 `a39674426b658a5c02d7d9bbebcac02e212a4add3b3fb3a06b2899e356e81e92`；x86_64 `1,178,379,004 B` SHA-256 `68f890138621f39e8e0078fb996760bb33ca312e4d385c3b0d6c7a681546f31f`；zipalign/签名通过（`apk-static-check-v0.4.0.log`）。
- 未验证：真机 K40 实时麦克风/AEC/PTT 手感、后台保活；见 `docs/testing-plan.md` 附录 A 清单。
