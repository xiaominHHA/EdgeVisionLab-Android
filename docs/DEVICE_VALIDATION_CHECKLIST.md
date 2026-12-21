# Device validation checklist

Status **Pending**. Use the consented rehearsal environment on Xiaomi 22021211RC, Android 12 / API 31. Keep samples and logs local.

- [ ] Install the Debug APK, provision model files and verify front-camera permission, deny/retry, backgrounding and resume.
- [ ] Inspect bounding boxes and all five points with the phone upright and rotated. Check mirroring near both edges and with more than one face.
- [ ] Verify live acceptance, then use labeled printed and screen presentation samples. Record expected versus observed outcomes and score the trials. Confirm attack-class outputs cannot enroll. [Accuracy experiment protocol](ACCURACY_EXPERIMENT.md)
- [ ] Enroll a live capture, restart the app, confirm recognition, duplicate rejection and unknown rejection, then delete and verify recognition no longer matches the template.
- [ ] Compare local and remote paths. Check distinct worker PID, request ID correlation, disconnect and recovery, and scheduler capacity after failures.
- [ ] Run the controlled repeat matrix, record ambient/device conditions and thermal status, capture Perfetto and retain raw CSVs.
- [ ] Mark unsupported settings, missing measurements and any observed stalls explicitly.

## Diagnostic capture for the next device run

Run from the repository root. Replace SERIAL with the Xiaomi serial shown by adb devices -l. An in-place install preserves app data. Stop if Android rejects the signing certificate and use the signing key that matches the existing install.

```powershell
adb devices -l
adb -s SERIAL install -r -g app/build/outputs/apk/debug/app-debug.apk
python tools/model_validation/install_android_models.py --serial SERIAL
adb -s SERIAL shell run-as pro.edgevision.lab ls -l files/models
adb -s SERIAL shell am start -n pro.edgevision.lab/.MainActivity
adb -s SERIAL logcat -v threadtime -s EdgeVisionDiag:I
```

Leave Live visible with one consenting live face. Test Local first. In System select Remote, then return to Live with the same face. The analyzer is disposed while System is visible. Wait for at least two camera summaries. The summaries report callbacks, accepted submissions, detector success, queue drops, conversion failures and face-routing reasons.

- scrfd_file present=false means no usable regular file was found at files/models/det_500m.onnx. A present file still needs a successful scrfd_load status=READY.
- binder_connection status=CONNECTED and binder_service_bound session_state=LAZY mean a service connection is available. PAD opens on the first eligible request and EdgeFace opens after PAD returns the live class.
- Check binder_send, binder_service_request, ort_session and binder_result using the same request_id when sampled. READY on a Binder result means successful engine execution. IPC completed counts decoded service replies, including MODEL_UNAVAILABLE and FAILED replies. A missing transaction, disconnect or timeout can leave completed unchanged.
- In a ready run, confirm the PAD and EdgeFace Session READY events use the remote worker PID. Save diagnostics without images, vectors or names. Device camera geometry and recognition acceptance remain separate visual checks.
