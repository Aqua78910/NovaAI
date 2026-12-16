# Nova AI Android MVP

A minimal Android Compose prototype with a configurable OpenAI-compatible chat endpoint.

## Build
The included GitHub Actions workflow builds a debug APK on pushes to `main` and on manual runs.

## Important limitations
- This is an MVP, not a finished ChatGPT replacement.
- It currently supports online chat only through a compatible Chat Completions API.
- Offline inference is NOT included. A local inference runtime and model integration are separate work.
- Do not use a valuable production API key in this prototype: the key is held in app memory only in this version, and endpoint security/configuration should be hardened before release.
- The APK is a debug build, not a Play Store release.
