# ADR 002 · Local model and biometric persistence

Accepted. Weights are provisioned to the debug app independently, allowing one APK to build in CI without model redistribution. Templates are encrypted with an Android Keystore AES-GCM key and stored atomically in noBackupFilesDir. Persistence fails closed if a key backing an existing file is unavailable. This keeps evaluation artifacts separate from source and leaves device-specific recovery for explicit testing.
