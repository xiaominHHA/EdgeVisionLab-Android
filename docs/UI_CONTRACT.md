# UI contract

AppViewModel in pro.edgevision.lab exposes `state: StateFlow<LabUiState>` and accepts `dispatch(LabEvent)`. Collect with `collectAsStateWithLifecycle()`. LabUiState contains the current page and four page states.

| Page | Fields available now | User events and empty states |
|---|---|---|
| Live | LiveState.camera is PermissionRequired, Starting, Preview or Failed. LiveState.model starts as MODEL_UNAVAILABLE. LiveState.detections is nullable with geometry, confidence and landmarks when the detector runs. | Show permission request or preview retry in the Live host. Render the app-owned CameraFeed while permission is granted. A null detection list means results are unavailable. An empty list means a real detector reported no faces. |
| People | PeopleState.enrolledNames is nullable. | Show enrollment unavailable when null. An empty list means a connected identity store has no users. Registration and deletion events will be added with the identity store. |
| System | SystemState.mainPid and cameraCallbacks, ipc.connected/sent/completed/timedOut/lastRoundTripNs, nullable scheduler.available/inFlight/processed/dropped. | Dispatch ConnectInference to bind the private service. Show absent timing and scheduler metrics as unavailable. Zero requests and disconnected are separate states. |
| Benchmark | BenchmarkState.summary is nullable. BenchmarkSummary has samples, p50Ns, p95Ns, fps, dropRate in [0,1] and ipcP95Ns. | Show no samples until a recording run exists. Capture and CSV export controls will be connected when the capture lifecycle is implemented. |

Navigate with `LabEvent.SelectPage(LabPage)`. The host currently owns camera permission and preview retry. Keep collection and user interaction in the UI, with camera binding and analysis in CameraFeed. The IPC/benchmark numeric timing units are nanoseconds. Scheduler drops are application-level rejections, separate from frames discarded internally by CameraX.

Use the Live preview as the dominant surface. Keep status and measured values compact with accessible labels. Preserve explicit loading, error and empty states. Only show measured results and real detections.
