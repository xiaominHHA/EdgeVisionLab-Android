# Inference diagnostics

Frame CSV adds optional columns. Existing CSVs remain readable because the original fields keep their names and order.

| Field | Meaning |
|---|---|
| scenario_id | Optional session tag from app-private files/benchmark-scenario. Supported values are live_face, photo_replay, video_replay and multi_face. Set before entering Live and keep the setting fixed until leaving Live. |
| face_detected | True if SCRFD found one or more faces, false on a completed no-face result, empty if detection failed. |
| pad_score | Softmax probability of MiniFAS class 1 (live) on every evaluated frame. |
| pad_label | Raw MiniFAS argmax class (0 or 2 means non-live, 1 means live). |
| pad_predicted_score | Softmax probability of the argmax class. This equals pad_score only when live wins or scores are tied. |
| identity_status | Anonymous outcome, including not evaluated, matched, empty store, below threshold, invalid input and store error. |
| identity_similarity | Best cosine score when comparison ran. Empty when no score exists. A score is a biometric-derived metric, so keep the CSV private. |
| reject_reason | Fixed reason code for the earliest rejection. Empty if there was no rejection reason. |

CSV contains no identity names, IDs, raw images or embedding vectors. To set a scenario on a debuggable app, run:

```sh
adb shell "run-as pro.edgevision.lab sh -c 'echo video_replay > files/benchmark-scenario'"
```

Use an empty setting to omit scenario tagging. Unknown values are ignored.

## PAD confirmation and enrollment

The app requires three consecutive READY results with raw PAD class 1 by default.
Set `-PedgeVisionPadConfirmFrames=2` through `10` at build time to choose the
count. No MiniFAS score threshold changes. Consecutive faces must overlap by
at least 0.35 IoU, with a maximum frame gap and result age of 1.5 seconds.
The main process applies this policy to Local and Remote results. A non-live
result rejects immediately. Missing or multiple faces, failures, playback
gaps, camera lifecycle changes and backend changes invalidate confirmation.

Identity matching starts only after confirmation. Enrollment uses a valid
embedding produced by the latest confirmed READY frame, consumed once. The
direct Live-to-People handoff keeps this registration sample for at most
15 seconds from the camera timestamp. A new camera session or mode change
clears it. Failed enrollment attempts require a fresh capture.

This policy filters isolated live predictions. Sustained high-scoring video
replays can still pass. It is not a validated replay-attack defense.

## SCRFD timing

The 640×640 detector keeps worker-owned pixels, normalized input and a direct
ONNX input tensor for the session. Existing frames keep the aggregate
detection_latency_ns field. New frames add these optional fields, in nanoseconds:

- scrfd_preprocess_ns includes scaling, reading pixels, normalization and copying into the direct input tensor.
- scrfd_ort_ns covers the ORT session call.
- scrfd_output_copy_ns covers reading outputs and releasing the result.
- scrfd_postprocess_ns covers decoding, sorting and NMS.

All four timings exclude initial model load. Historical CSVs leave the split
metrics unavailable. Reusable buffers are validated against the nine existing
CPU fixtures and repeated inference with alternating source dimensions.
