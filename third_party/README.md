# third_party

Committed source: `tinyasr_src/` (dkaraush/tinyasr, Apache-2.0; C API and Rust crate used by `native/tinyasr_jni.c`).

Fetched binaries are excluded from git. Run `scripts/fetch_third_party.sh` to download them:

| File | Source | License |
|---|---|---|
| `onnxruntime-android-1.32.0.aar` | Maven Central `com.microsoft.onnxruntime:onnxruntime-android:1.32.0` | MIT |
| `sherpa-onnx-jvm-1.13.8.jar` | GitHub release k2-fsa/sherpa-onnx v1.13.8 | Apache-2.0 |
| `sherpa-onnx-jni-1.13.8-{arm64-v8a,x86_64}.so` | Same release, `android-static-link-onnxruntime` archive | Apache-2.0 |

Models (TinyASR packs, OPUS-MT/HPLT ONNX files, Piper voices and espeak-ng-data) are not stored in git. See [docs/models.md](../docs/models.md) for file names, sizes, sources and conversion scripts, and [docs/licenses.md](../docs/licenses.md) for license details.
