# third_party

Committed sources: `tinyasr_src/` (dkaraush/tinyasr, Apache-2.0 — C API + Rust crate used by `native/tinyasr_jni.c`).

Fetched binaries (excluded from git, run `scripts/fetch_third_party.sh` or use the copies from the build machine):

| File | Source | License |
|---|---|---|
| `onnxruntime-android-1.32.0.aar` | Maven Central `com.microsoft.onnxruntime:onnxruntime-android:1.32.0` | MIT |
| `sherpa-onnx-jvm-1.13.8.jar` | GitHub release k2-fsa/sherpa-onnx v1.13.8 | Apache-2.0 |
| `sherpa-onnx-jni-1.13.8-{arm64-v8a,x86_64}.so` | same release, `android-static-link-onnxruntime` tarball | Apache-2.0 |

Models (TinyASR packs, OPUS-MT/HPLT ONNX, Piper voices, espeak-ng-data) are **not** in git; see `docs/models.md` for URLs, conversion scripts and licenses.
