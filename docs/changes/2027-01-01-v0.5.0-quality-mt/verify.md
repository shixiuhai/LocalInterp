# 验证记录 · LocalInterp v0.5.0

- 72 方向 chrF 矩阵：平均 **88.0**（基线 60.1）；分目标 de 100 / ja 98.3 / ru 97.6 / uz 95.1 / es 85.6 / fr 85.2 / zh 82.0 / en 76.3 / uk 71.6；证据 `docs/evidence/mt-matrix-v0.5.0.{md,tsv}`、`quality-v0.5.0.md`。
- JVM 36/36；模拟器 e2e **28/28**（`emulator-test-run-v0.5.0.log`）；UI **25/25**（`ui-test-run-v0.5.0.log`）。
- 性能/内存：`performance-v0.5.0.md`（mt 中位 2590 ms、tts 中位 4038 ms、e2e 中位 8568 ms；PSS zh/en 989 MB、zh/ja 1263 MB）。
- 构建：arm64 `2,449,723,616 B` SHA-256 `6a7f41d635ca6d1101d1ced3f63f44fa6721c9734fd037e476f7eb3c98a664bf`；x86_64 `2,461,941,972 B` SHA-256 `a30c34289ed316eb0eb1f022412a89416e0e432ff7210383681cb81530fbeecf`；zipalign/签名通过（`apk-static-check-v0.5.0.log`）。
- 未验证：K40 真机实时麦克风/AEC/PTT 手感与延迟；日语 TTS 可懂度仍为已知限制。
