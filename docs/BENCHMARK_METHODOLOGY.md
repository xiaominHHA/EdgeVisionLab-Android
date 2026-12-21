# Benchmark methodology

Each camera session produces one run per observed backend mode. The random run ID joins the frame CSV (up to 300 samples) and the `.totals.csv` companion, written after the analyzer and worker drain. Leave Live to finish the session. For independent repeats, start a fresh session for each trial. A process kill can leave usable frame rows without final totals. A run with callbacks but no worker samples exports totals alone.

The optional `.resources.csv` companion contains available process snapshots from the same sampled frame window. Join on `run_id` and the `sampled_ns` monotonic timestamp. Each row identifies the process role and PID, along with permitted CPU, PSS and thread measurements. Blank fields represent unavailable metrics. The analyzer discovers this companion beside the frame file and includes it in the run's JSON.

List files with `adb shell run-as pro.edgevision.lab ls files/benchmark`. Retrieve each file with `adb exec-out run-as pro.edgevision.lab cat files/benchmark/FILE.csv`. Preserve matching filenames in the same directory so the analyzer discovers companions automatically. Pass totals-only files explicitly. Benchmark files are app-private. Recent frame CSVs include PAD scores and best identity similarity when available. They contain no pixels, embeddings, identity names or template identifiers. Keep exported scores private.

| Fields | Definition |
|---|---|
| run_id, timestamp | Random run ID and per-row UTC wall clock |
| device_model, android_api, backend_mode | Device and configuration identity |
| ort_threads, semaphore_permits | Effective ORT intra-op configuration and app permits |
| model_version, input_resolution | SCRFD/PAD/EdgeFace file SHA-256 digests in that order, or absent for missing files. Detector input size. |
| request_id, accepted_ns, started_ns, finished_ns | Process request ID and monotonic timestamps |
| camera_copy_ns, worker_queue_ns | YUV conversion and rotation time, followed by the time from the prepared bitmap to the worker start |
| camera_callback_age_ns | Sensor timestamp to analyzer callback for cameras reporting the REALTIME clock |
| detection_latency_ns | SCRFD session startup if applicable, preprocessing, inference and decode |
| pad_latency_ns, recognition_latency_ns | Each stage when executed. Empty indicates unavailable or skipped work. |
| ipc_latency_ns | Remote round trip including service queue and computation. Empty for local paths. |
| end_to_end_latency_ns | Finished minus accepted including queue and work through identity matching, measured before rendering |
| processed_frames, dropped_frames | Cumulative run samples and app-side rejections since the first completed frame |
| profile, ort_inter_op_threads, binder_timeout_ms, service_queue_capacity | Packaged profile and effective scheduling settings. Inter-op 0 leaves the ORT runtime default. |
| ort_runtime_version | ORT runtime reported by the Android build |
| frame_outcome | Backend status, SCRFD face route when no backend was needed, or worker failure |
| thermal_status | Android PowerManager thermal enum when supported |
| camera_backpressure | CameraX keep-latest or two-buffer blocking producer mode |
| capture_kind | `timed` for an explicit Benchmark experiment or `preview` for a regular camera session |

```sh
python benchmark/scripts/analyze.py run1.csv run2.csv run3.csv --chart comparison.svg
```

For an offline interactive report, install the optional host dependency `plotly` and run
`python benchmark/scripts/analyze.py run1.csv --html report.html --output report.json`.
The HTML embeds Plotly.js and displays run latency and process resource series. Keep reports from private runs local.
[Plotly.py source and MIT license](https://github.com/plotly/plotly.py)

Timed UI capture uses the optional host package `uiautomator2`. On the test device, grant camera permission, install the local models, then preselect the desired scenario, duration and backend on the Benchmark page.

```sh
python benchmark/scripts/record_device_run.py --serial DEVICE_SERIAL .local/device-runs/trial-01
```

The runner selects controls in English or Chinese, waits for the timed UI to return and archives the matching CSVs and validated JSON. It uses `capture_kind` to select the timed run even if a preview session finishes exporting during the attempt. Install the matching debug APK before using the runner.
Pass `--check-resume` to check that the Benchmark controls return after Home and app resume. This check runs after archive collection.
[uiautomator2 selector source](https://github.com/openatx/uiautomator2/blob/master/uiautomator2/_selector.py)

On a dedicated test device with camera permission initially granted, the separate lifecycle checker revokes and restores the grant through Android's package manager. It checks the app's denial UI and a fresh camera session after recovery. Its rotation check requires Android display rotation to change and a fresh camera session to deliver frames at each orientation. Rotation and the initial grant are restored on failure. Use the soak option to check that one foreground session continues delivering callbacks for a fixed interval.

```sh
python benchmark/scripts/check_camera_lifecycle.py --serial DEVICE_SERIAL
python benchmark/scripts/check_camera_lifecycle.py --serial DEVICE_SERIAL --check soak --soak-seconds 300
```

### Display and jank evidence

During the same Benchmark run, record ten seconds with the checked-in Perfetto configuration. Use fresh device and host trace filenames for each trial.

```sh
adb push benchmark/edgevision-trace.pbtxt /data/misc/perfetto-configs/edgevision.pbtxt
adb shell perfetto --txt -c /data/misc/perfetto-configs/edgevision.pbtxt -o /data/misc/perfetto-traces/edgevision-trial.trace
adb pull /data/misc/perfetto-traces/edgevision-trial.trace .local/edgevision-trial.perfetto-trace
python benchmark/scripts/analyze_display_trace.py FRAME.csv .local/edgevision-trial.perfetto-trace --trace-processor PATH_TO_TRACE_PROCESSOR --output .local/display.json
```

The analyzer was verified with Trace Processor v59.1. It uses the main PID from the resource sidecar or `--pid` and matches overlay request IDs to CSV frames when the independently recorded monotonic timestamps agree inside the draw slice. Compare the matched count with the number of benchmark frames to see trace coverage. FrameTimeline counts distinct surface frame tokens for the same process and benchmark interval. One frame can have multiple reasons. The draw latencies and process-level presentation categories answer different questions. A report with missing FrameTimeline records leaves that section null.
[Perfetto FrameTimeline](https://perfetto.dev/docs/data-sources/frametimeline)

### Binder restart evidence

```sh
adb shell am instrument -r -w -e binderRecovery true -e requireModels true pro.edgevision.lab.test/pro.edgevision.lab.ModelParityInstrumentation
```

Install the app and instrumentation APKs and provision the local PAD and recognition models first. The checker completes an initial request, terminates the idle private worker and uses the monotonic clock to record connection loss, reconnection, the first reply and the first expected response from a replacement PID. Timed-out probes use unique IDs, retry within a 20-second window and are counted separately for initial startup and recovery. With `requireModels=true` the expected response is READY. GitHub Actions runs the model-free variant and expects MODEL_UNAVAILABLE. A separate controlled run under active load is required to account for interrupted requests and scheduler permits.

In one API 36 x86_64 emulator run using ORT 1.24.3, the connection returned after 1.97 s, and the replacement worker returned READY after 4.73 s with one recovery timeout. In the model-free run, the replacement worker replied after 1.49 s without a timeout. These runs verify the measurement boundaries for idle restarts.

Use `-e binderInFlight true` in place of the idle-recovery arguments to test three worker deaths with a request already executing. A private Debug-only marker synchronizes the fault with entry to the worker executor, before the reply. Each cycle asserts the failed request ID and explicit Binder disconnection, recovers the single scheduler permit, and requires a new request to finish under a different worker PID. CI exercises this with absent models. Repeat on a physical device under a controlled live workload for field acceptance.

Totals count callbacks delivered by CameraX, submitted frames, successful and failed submissions, app scheduler drops, callbacks skipped before submission, and conversion failures. A completed no-face or multiple-face SCRFD result counts as successful. A backend error or cancelled submission counts as failed. CameraX-internal drops are outside these counters. The session drop rate is scheduler drops divided by delivered callbacks. The sampled drop rate maintains the original first-to-last-sample metric.

The analyzer validates fields and reports per-stage mean, P50, P95 and P99, effective FPS, application drop rates and the submission success rate when session totals exist. Percentiles use nearest rank, the sorted element at ceil(p × n). Effective FPS divides completed frames by the monotonic interval from first accepted frame to last completed frame. Drop rate is dropped / (processed + dropped). Repeats with identical configuration use an equal-weight mean of per-run metrics. P95 across runs in the chart is a mean of run P95 values. Keep dissimilar configurations separate.

For device experiments, use a fixed scene, distance, lighting, phone orientation, runtime and model hashes. Warm the device/app consistently, separate cold-start runs and record at least three repeats per available configuration. Record the Android thermal state and document any app drops outside the captured window. Use `./gradlew :app:assembleDebug -PedgeVisionProfile=baseline` or set `-PedgeVisionProfile=single-thread`. Omit the property for baseline. Both builds keep 640 input, one app permit, one service worker, a two-entry service queue and a 2000 ms Binder deadline. Baseline configures two intra-op threads. Single-thread configures one intra-op thread and an inter-op value of one. ORT uses sequential execution in both profiles, where inter-op does not control parallel graph execution. The app and private service read the same packaged profile after process restart. Controlled device results are **Pending**. Emulator and synthetic test data are excluded from device reports.

Earlier frame-only CSVs can be read with --elapsed-ns and --dropped when those values were recorded alongside the file. They cannot participate in configuration comparisons without metadata.

For on-device archiving, manifest matching and controlled experiments, see the [device experiment protocol](DEVICE_EXPERIMENT_PROTOCOL.md).

For runs with diagnostics, the JSON report includes `diagnostic_counts` for
`pad_label`, `identity_status` and `reject_reason` per run and configuration.
Counts use sampled frame rows with a nonempty value for that field. Configuration
counts sum those rows across runs. Missing fields and blank values do not form
categories, and a run with no diagnostic observations has an empty counts object.
When a manifest matches a run, a nonempty CSV `scenario_id` must equal its
`scenario`. Untagged CSVs can still use the manifest scenario.
See the [field definitions](INFERENCE_DIAGNOSTICS.md).
