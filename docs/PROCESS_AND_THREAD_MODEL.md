# Process and thread model

| Execution context | Work |
|---|---|
| Main application UI thread | Lifecycle registration, Compose state display, camera binding and Binder connection callbacks |
| camera-analyzer | Accept CameraX frames, acquire the scheduler permit, copy YUV and close ImageProxy exactly once |
| edge-infer-worker in main process | SCRFD, face crop and alignment, local computation or waiting for an asynchronous Binder reply, identity matching and CSV writes |
| Binder threads in :inference | Validate request sizes and enqueue work, then deliver replies |
| edge-infer-worker in :inference | MiniFASNetV2 and conditional EdgeFace inference |
| ORT CPU worker threads | Configured by the packaged runtime profile, with two intra-op threads by default |
| Dispatchers.IO | User-initiated encrypted template mutations |

CameraX KEEP_ONLY_LATEST discards upstream frames by default. Building with `-PedgeVisionCameraBackpressure=fifo-2` selects CameraX BLOCK_PRODUCER with queue depth two for controlled comparisons. The app Semaphore bounds active plus queued application work. The scheduler owns permits until a task finishes unless a queued task is successfully removed on cancellation. Running cancellation retains the permit until the worker exits. Rejected submissions and work cancelled before execution release any prepared bitmap and return the permit. Camera teardown clears the analyzer, delegates scheduler close off main, and drains work before closing sessions. Request IDs are monotonic within the application process.

The captured app drop counter excludes CameraX-internal drops. Perfetto can show the application spans beside kernel scheduler events. It does not establish camera hardware IRQ timings.

With one permit, an Analyzer callback arriving while a frame is in flight is dropped before bitmap conversion. Local holds the permit through local PAD and optional recognition. Remote holds it through crop preparation and the Binder reply or timeout, including any service queueing, model startup and compute. This can reject more callbacks as the request occupies the worker for longer. More permits allow older frames to queue behind the same worker and consume additional bitmap memory.

The Xiaomi log from November 30 shows the app opening its camera but has no per-mode counts or Binder timing. A higher Remote Dropped count alone cannot distinguish longer observation, different face routes, cold startup, timeout or routine IPC overhead. Use matching-length, warmed Local and Remote trials, then compare delivered callbacks, scheduler drops, IPC outcomes, and stage times.
