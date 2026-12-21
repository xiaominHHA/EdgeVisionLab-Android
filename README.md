# EdgeVisionLab

[简体中文](README_CN.md) · [Architecture](docs/ARCHITECTURE.md) · [Device study (中文)](docs/BACKPRESSURE_DEVICE_CN.md) · [Model setup](docs/MODEL_VALIDATION.md) · [Contributing](CONTRIBUTING.md)

**Explore how Android schedules real-time inference using a front camera.** EdgeVisionLab detects faces, checks liveness and matches volunteers against local templates. Switch between in-process inference and a private Binder worker, then trace where frames wait, which ones get dropped and how old a result is when inference finishes.

## Why did processing more frames make results arrive later?

On one phone, an unbounded FIFO completed 7.89 frames per second while its worker fell behind the camera. The default policy admits one frame at a time and drops arrivals before pixel conversion when the worker is busy. Mean queue time fell from **1,167 ms to 0.12 ms**.

| Application policy | FPS within window | Mean of trial P95 latencies | Mean drain time |
| --- | ---: | ---: | ---: |
| Unbounded FIFO | 7.89 | 2,335.44 ms | 2,384.39 ms |
| One permit (default) | 6.11 | **164.26 ms** | 91.84 ms |
| Adaptive sampling with one permit | 6.33 | 169.99 ms | 88.07 ms |

One participant, one 22021211RC phone running Android 12, ONNX Runtime 1.24.3, one process and three 3-second capture windows per policy. Latency runs from the camera analyzer callback to inference completion, including frames that finished while the queue drained. It excludes sensor and display time. The study skipped identity lookup. Callback counts differed across policies, so these results describe this short workload only.

[Trial data, excluded runs, model SHA-256 hashes and reproduction steps (中文)](docs/BACKPRESSURE_DEVICE_CN.md) · [Queue replay (中文)](docs/BACKPRESSURE_REPLAY_CN.md) · [Time to first match (中文)](docs/IDENTITY_RESPONSE_CN.md)

## Follow a frame

```mermaid
flowchart TD
    C[CameraX front camera] --> Q{Admit frame?}
    Q -->|Busy or skipped| X[Release image]
    Q -->|Yes| D[YUV conversion and SCRFD detection]
    D --> V[Preview overlay]
    D --> F[Crop and align using five landmarks]
    F -->|In process| L[Local inference]
    F -->|Crops via AIDL| R[Private Binder worker]
    L --> P[MiniFASNetV2 liveness check]
    R --> P
    P -->|Live| E[EdgeFace XXS embedding]
    E --> M[Temporal matching in app process]
    T[Encrypted local templates] --> M
```

| Question | Try it | Source |
| --- | --- | --- |
| Which frames get dropped? | Watch Live and toggle adaptive sampling in System. | [CameraFeed](app/src/main/java/pro/edgevision/lab/CameraFeed.kt) · [Vision](core/vision) |
| Does a match persist as the participant turns? | Follow the [multi-view enrollment guide (中文)](docs/MULTI_VIEW_IDENTITY.md) in People. | [Inference](core/inference) · [Template store](app/src/main/java/pro/edgevision/lab/FaceIdentityStore.kt) |
| What does IPC cost? | Switch between Local and Remote in System and compare process IDs and IPC times. | [Binder](core/ipc) · [Processes and threads](docs/PROCESS_AND_THREAD_MODEL.md) |
| Which stage adds latency? | Export timings from Benchmark and follow the [experiment method](docs/BENCHMARK_METHODOLOGY.md). | [Frame records](core/benchmark) · [Analysis scripts](benchmark/scripts) |

## Quick start

Use JDK 21, Android SDK 36, Build Tools 35.0.0 and platform-tools. The project uses the included Gradle 8.14 wrapper and AGP 8.13.1. Connect an Android 9 (API 28) or newer phone with a front camera and USB debugging enabled. Run commands from the repository root. On Windows use `.\gradlew.bat` in place of `./gradlew`.

**Preview without models.** Replace `DEVICE_SERIAL` with the serial from the first command.

```sh
adb devices
./gradlew :app:assembleDebug
adb -s DEVICE_SERIAL install -r app/build/outputs/apk/debug/app-debug.apk
```

Open the app and grant camera access. You can inspect the preview and model status. Detection, enrollment and matching require separate weights.

**Enable inference.** Read the [model terms](docs/PRIVACY_AND_LICENSES.md) and follow the [Python 3.12 setup guide](docs/MODEL_VALIDATION.md) to download and convert the models. The installer copies local files to the debug app and stops it. Reopen the app afterwards.

```sh
python tools/model_validation/install_android_models.py --serial DEVICE_SERIAL
```

Keep just one consenting participant in view. In People, enter an alias, select a profile and start multi-view enrollment. Face the camera, turn to one side, then the other. Return to Live to observe temporal matching. Delete the templates in People when finished.

## Verification and limits

```sh
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug :core:vision:test :core:inference:test :core:benchmark:test
python -m unittest discover -s benchmark/tests -v
python tools/check_distribution.py --apk app/build/outputs/apk/debug/app-debug.apk
```

[CI](.github/workflows/android-ci.yml) builds both APKs, runs lint and host tests, and exercises an API 31 emulator without model weights. [Single-participant observations (中文)](docs/EYEWEAR_DEVICE_CN.md) are available. Independent impostor trials and cross-device calibration remain open. Use this project for teaching and research. Do not rely on it for access control, payments or unlocking devices. [Accuracy protocol](docs/ACCURACY_EXPERIMENT.md) · [Device checklist](docs/DEVICE_VALIDATION_CHECKLIST.md)

## Privacy and license

The app requests no Internet permission. Templates stay on the device under a key managed by Android Keystore. Exports can include device metadata and similarity scores. Keep raw records, media and embeddings private.

Original code, documentation and the vector launcher icon are licensed under [Apache-2.0](LICENSE). Third-party components retain their own terms. Model weights are excluded. The source license grants no commercial use or redistribution rights to those weights. See [notices](NOTICE) and [model and data policies](docs/PRIVACY_AND_LICENSES.md).
