# System architecture

- app owns CameraX permission and lifecycle, ImageProxy copying, preview overlay, ViewModel state, encrypted local templates and benchmark capture.
- core/vision owns SCRFD head mapping, box and landmark decoding, NMS and bounded frame scheduling.
- core/inference contains the common backend contract, local adapter and cosine matching.
- core/ipc contains the private service, ORT PAD and recognition models, and the client binding lifecycle.
- core/benchmark measures real samples. Python tools produce CPU parity fixtures and analyze measured CSV runs.

CameraX delivers the latest front-camera frame. The analyzer acquires a permit, copies the YUV crop while the ImageProxy is valid and releases the proxy in finally. The analyzer rotates the copied pixels into detector coordinates. The worker runs and decodes SCRFD, and sends only the selected face crops to the chosen backend. PAD gates EdgeFace. The app matches embeddings in its own process. Overlay coordinates mirror the upright detector geometry into the front-camera viewport.

Trace scopes cover the camera callback, copy, SCRFD preparation, ORT, decode, crop, alignment, backend stages and overlay. CSV includes stage times, configuration, request ID, thermal state and frame counters. Identity names, vectors and pixels are absent.

See the [process and thread model](PROCESS_AND_THREAD_MODEL.md), [IPC design](IPC_DESIGN.md), [test checklist](DEVICE_VALIDATION_CHECKLIST.md) and [architectural decisions](decisions/).
