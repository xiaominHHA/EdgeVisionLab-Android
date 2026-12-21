# Contributing to EdgeVisionLab

Describe the behavior change and how it was verified. Keep camera and SCRFD changes independently reviewable from PAD, enrollment and IPC changes.

Run the local checks before submitting changes.

```sh
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug :core:vision:test :core:inference:test :core:benchmark:test
python -m unittest discover -s benchmark/tests
python tools/check_distribution.py --apk app/build/outputs/apk/debug/app-debug.apk
```

For performance changes, record the APK commit, device, runtime version, model hashes and repeated measurements. Report failed trials and classify emulator evidence separately from physical-device acceptance. Keep model weights, personal media, tensor fixtures, databases and credentials outside Git. Retain the applicable notices for incorporated third-party code.

Review staged files and commit metadata before sharing. Use synthetic inputs in bug reports. Avoid posting device serials, raw logs, face images or similarity records. The distribution check screens filenames only.

Contributions are submitted under the [Apache License 2.0](LICENSE). Identify any third-party material and include its terms. See the [project scope and release workflow](docs/ENGINEERING_SCOPE_CN.md), [experiment methodology](docs/BENCHMARK_METHODOLOGY.md) and [privacy and licenses](docs/PRIVACY_AND_LICENSES.md).
