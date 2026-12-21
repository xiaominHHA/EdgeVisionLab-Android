# ADR 001 · Private Binder worker

Accepted. Keep CameraX and SCRFD in the app process. Execute PAD and EdgeFace locally or in the unexported :inference service using the same engine adapter. Only fixed-size model-ready crops cross Binder. This adds marshalling and lifecycle cost, which is measurable using the local path as a baseline.
