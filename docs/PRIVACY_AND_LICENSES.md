# Privacy and licenses

## Source distribution

The [Apache License 2.0](../LICENSE) covers original EdgeVisionLab code, documentation and the [vector launcher artwork](../app/src/main/res/drawable/launcher_icon_foreground.xml). Keep the [NOTICE](../NOTICE) and upstream copyright headers. The source distribution excludes model weights, personal media, generated arrays, databases and APKs.

- The [Gradle wrapper](https://github.com/gradle/gradle/tree/v8.14.0/gradle/wrapper) carries its own Apache-2.0 terms. Its JAR includes a license.
- The report generator embeds the [Plotly.js MIT notice](../benchmark/scripts/PLOTLY_JS_LICENSE.txt) when writing offline reports.
- The build resolves [AndroidX](https://android.googlesource.com/platform/frameworks/support/+/androidx-main/LICENSE.txt), [Kotlin](https://github.com/JetBrains/kotlin/blob/master/license/LICENSE.txt) and [ONNX Runtime](https://github.com/microsoft/onnxruntime/blob/main/LICENSE) separately. Review all bundled dependencies and their notices before redistributing a compiled app. Debug artifacts are for validation.

## Separately obtained weights

The [manifest](../tools/model_validation/model_manifest.json) records upstream URLs and hashes. The optional fetch script retrieves all three artifacts. Check the upstream terms for your intended use before running it. A matching hash identifies a file and conveys no license.

- [InsightFace](https://github.com/deepinsight/insightface#license) distinguishes the MIT code from pretrained models, which it limits to non-commercial research.
- [Idiap EdgeFace-XXS weights](https://huggingface.co/Idiap/EdgeFace-XXS) list CC BY-NC-SA 4.0.
- [MiniVision upstream](https://github.com/minivision-ai/Silent-Face-Anti-Spoofing) supplies the MiniFASNetV2 model lineage. [ONNX release](https://github.com/yakhyo/face-anti-spoofing/releases/tag/weights) supplies the converted artifact. Weight-specific redistribution permission remains unverified.

Keep evaluation media and generated arrays under .local. Use only consenting participants. Do not publish fixtures derived from personal images.

## Local template handling

The app keeps camera frames in memory, sends only fixed-size crops to its private inference process, and has no Internet permission. Android Keystore supplies a per-install AES-GCM key. Ciphertext lives in noBackupFilesDir and template deletion rewrites the active encrypted store without the removed entry. Secure flash erasure is outside application control. When an existing ciphertext has no available key, loading fails closed and the original ciphertext is preserved. UI and logs use controlled messages without biometric content.

Exclude evaluation images, recordings, templates, credentials, signing files, APKs and scratch files from Git. Benchmark exports contain timing, device metadata, PAD scores and anonymous similarity diagnostics. Keep raw exports and label files private. Android CI does not provision weights or personal data.

The [eyewear review](EYEWEAR_REVIEW_CN.md) describes reference projects. No iris or eyewear model is bundled. Run `python tools/check_distribution.py --apk app/build/outputs/apk/debug/app-debug.apk` to screen filenames. Review contents, commit metadata and repository history separately.
