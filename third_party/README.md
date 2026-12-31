# third_party

已提交到仓库的源码：`tinyasr_src/`（dkaraush/tinyasr，Apache-2.0；提供 C 接口和 Rust crate，供 `native/tinyasr_jni.c` 使用）。

以下二进制文件不纳入 git，运行 `scripts/fetch_third_party.sh` 下载：

| 文件 | 来源 | 许可证 |
|---|---|---|
| `onnxruntime-android-1.32.0.aar` | Maven Central `com.microsoft.onnxruntime:onnxruntime-android:1.32.0` | MIT |
| `sherpa-onnx-jvm-1.13.8.jar` | GitHub 发布包 k2-fsa/sherpa-onnx v1.13.8 | Apache-2.0 |
| `sherpa-onnx-jni-1.13.8-{arm64-v8a,x86_64}.so` | 同一发布包中的 `android-static-link-onnxruntime` 压缩包 | Apache-2.0 |

模型文件（TinyASR 语言包、OPUS-MT/HPLT ONNX、Piper 音色和 espeak-ng-data）不存放在 git 中。文件名、大小、来源和转换脚本见 [docs/models.md](../docs/models.md)，许可信息见 [docs/licenses.md](../docs/licenses.md)。
