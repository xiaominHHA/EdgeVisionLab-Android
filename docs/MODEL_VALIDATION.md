# Model validation

Preview and CI need no weights. For local inference, first review the [model terms](PRIVACY_AND_LICENSES.md) and the [artifact manifest](../tools/model_validation/model_manifest.json). In a Python 3.12 virtual environment, run the following from the repository root. The export imports code from the upstream EdgeFace checkout. Review that checkout and record its commit for reproducibility.

```powershell
python -m pip install -r tools/model_validation/requirements.txt -r tools/model_validation/requirements-export.txt
python tools/model_validation/fetch_models.py
git clone https://github.com/otroshi/edgeface .local/edgeface-upstream
git -C .local/edgeface-upstream rev-parse HEAD
python tools/model_validation/export_edgeface.py .local/edgeface-upstream .local/models/edgeface_xxs.pt .local/models/edgeface_xxs.onnx
python tools/model_validation/validate.py scrfd .local/models/det_500m.onnx --size 640 --output .local/validation/scrfd-640
python tools/model_validation/validate.py scrfd .local/models/det_500m.onnx --size 320 --output .local/validation/scrfd-320
python tools/model_validation/validate.py edgeface .local/models/edgeface_xxs.onnx --output .local/validation/edgeface
python tools/model_validation/validate.py pad .local/models/MiniFASNetV2.onnx --output .local/validation/pad
```

Each run stores the input array, named output arrays and a JSON report. Use --image with a consented local image. Supply a pre-aligned crop for EdgeFace and a pre-cropped image for PAD. Keep generated arrays and media under .local.

| Model | Observed CPU output |
|---|---|
| SCRFD 640 | Nine arrays. Rows per stride of 8, 16, 32 are 12800, 3200, 800. Each stride has scores, boxes and keypoints. |
| SCRFD 320 | Nine arrays. Rows are 3200, 800, 200. ORT reports an output metadata mismatch since the graph declares 640-sized outputs. Use 640 as the initial Android baseline. |
| EdgeFace | 512 float features. PyTorch and CPU ONNX maximum absolute difference was 1.28e-6 on the export fixture. |
| MiniFASNetV2 | Three logits. The upstream reference treats class 1 as live and the other two as attack. |

The smoke tests verify execution, tensor layouts and finite output with generated pixels. These checks alone do not establish accuracy. See below for separate Android parity results.

## Android model deployment and validation

The debug APK reads the three model files from its own files/models directory. Build and install the APK, then run:

```powershell
python tools/model_validation/install_android_models.py --serial DEVICE_SERIAL
```

The provisioning tool uses ADB run-as and requires a debuggable installation. It loads the previously obtained SCRFD and PAD models and the locally exported EdgeFace model. Model weights are installed separately from the APK and kept out of Git. Reopen Live after provisioning. Use System to select Local or Remote. Switch from Live to People within 15 seconds of a live capture to enroll it, and use Delete to remove a template. The identity store uses Android Keystore AES-GCM and an atomic private file. Match and duplicate thresholds are provisional values for classroom testing.

Generate non-personal parity fixtures with android_fixture.py and face_fixture.py. Copy the generated fixtures to the same app-private model directory on a test device and run the test APK with:

```powershell
adb shell am instrument -w -e all true pro.edgevision.lab.test/pro.edgevision.lab.ModelParityInstrumentation
```

Run evaluate_faces.py with --android-fixtures to apply JPEG orientation and export upright PNGs. Provision those PNGs in the app-private directory and add `-e images true` to exercise positive detector and PAD cases. The original samples are in the [reference repository](https://github.com/yakhyo/face-anti-spoofing/tree/main/assets). Keep any image fixtures local. The model exposes one live class and two non-live classes. A label for the physical attack medium requires separate ground truth.

The emulator run compared the SCRFD input and all nine outputs and the PAD/EdgeFace input and output tensors against the CPU Python fixtures. The maximum absolute output error was 0 for the fixtures used here. The upright upstream samples produced classes 1, 0 and 2. The live fixture also produced the same 512-value embedding in the local and Binder paths. These checks did not exercise an actual phone camera or establish accuracy or operating thresholds.

## Automated validation boundaries

GitHub Actions runs model-free JVM and Python tests and four API 31 emulator checks. It does not download weights or use a physical camera. With both APKs installed, run each check separately on an emulator:

```sh
adb shell am instrument -w -e quality true pro.edgevision.lab.test/pro.edgevision.lab.ModelParityInstrumentation
```

Replace the quality flag with camera, binderRecovery or binderInFlight to run synthetic YUV parity, idle-worker recovery or in-flight worker recovery respectively. The quality check covers synthetic profiles and encrypted storage. Model parity and physical device exercises remain separate.
