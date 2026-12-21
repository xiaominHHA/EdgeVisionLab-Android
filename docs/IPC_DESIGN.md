# Binder IPC

The service is unexported and lives in :inference. The same interface supports a local implementation in the app process.

The oneway request contains a request ID, monotonic send timestamp, caller PID for telemetry, an absolute elapsed-realtime deadline, 80×80×3 interleaved BGR and 112×112×3 interleaved RGB. The two arrays total 56,832 bytes. The service validates lengths before enqueue. The application keeps the camera frame in its process.

The oneway callback correlates a result to its request ID and returns status, worker PID, receive/start/finish timestamps, optional PAD stage and recognition times, PAD class and score, and an optional embedding. Failed, unavailable, disconnected and timed-out requests are represented explicitly.

The client links a death recipient, completes pending requests when the connection is lost, removes pending entries after timeout or cancellation, and retries binding with capped exponential backoff. A late callback belongs to its original deferred. The client budgets the Binder send and reply against one deadline. The service checks that deadline before executing dequeued work, so expired queued requests skip ORT. Client cancellation releases the pending reply; already running native inference can finish after client cancellation or timeout. The app keeps the camera permit while waiting for a reply. An IPC round trip includes service queueing and inference. It is not a measure of Binder transport alone.
