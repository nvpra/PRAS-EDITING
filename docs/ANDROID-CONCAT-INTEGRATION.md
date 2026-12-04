# Android Concat AI integration

Status: source inspection complete; implementation has not yet been built into an APK.

## Repository layout verified

The existing `nvpra/PRAS-EDITING` repository already contains the Concat Android source and Rust engine. The Android app is under `android-native/`; the engine and API crates are under `src/crates/`. No separate fork or second repository is required for this integration.

Work is isolated on branch `pras-edit-ai-android-integration`. The default `main` branch is not changed.

## Verified Android call path

- Native Android UI is Kotlin + Jetpack Compose.
- The editor view model uses `ConcatApi`.
- `ConcatApi` sends JSON requests through `EngineBridge.call(json)`.
- The native bridge wraps the generated UniFFI `EditorApi`.
- The desktop MCP server is not the Android integration point.

## Planned implementation

1. Add an AI assistant panel to the Android Compose editor.
2. Send only the user's editing instruction and non-sensitive project metadata to the PRAS EDIT AI Worker.
3. Validate the returned plan against the currently opened project and Concat API.
4. Show a human-readable preview of the proposed changes.
5. Apply supported operations through Concat's own API, one validated operation at a time.
6. Require explicit confirmation for destructive changes and export.
7. Build and smoke-test an ARM64 APK with the real Rust engine before distributing it.

## Security constraints

- Never embed the Worker `API_TOKEN` or any other server secret in the APK.
- The current Worker `/v1/edit-plan` endpoint requires a bearer token. A secure user session or another server-side authentication design must be implemented before the app can call it safely.
- Do not upload private media files unless the user explicitly chooses to do so.
- Never trust model-generated media, clip, track, project, or effect IDs; resolve them from the open project.
- Reject unknown operations and invalid values before applying any edit.

## Current state

- Added: `android-native/app/src/main/java/app/concat/editor/ai/PrasEditAiClient.kt`, a coroutine-based HTTP client for the existing Worker planning endpoint. It accepts the bearer token at call time and contains no embedded secret.
- Not yet wired into the Compose screen; no APK build or runtime test has been completed for this new client.
- Confirmed: Concat Android source and Rust engine are already present in this repository.
- Confirmed: Android editor bridge and JSON API path.
- Confirmed: AI Worker health endpoint and token-protected edit-plan endpoint.
- Added: `PrasEditAiClient.kt` for the Worker plan endpoint and `PrasAiPanel.kt` wired into the Android editor toolbar as **PRAS AI**. The panel accepts an instruction and a bearer token, sends a limited project snapshot (no local file paths), and displays the returned plan only.
- Not yet implemented: secure user-session issuance (the panel currently needs the Worker bearer token entered by the user), strict plan adapter, edit confirmation/application, and APK build/smoke test.
- The existing installed APK and deployed Worker have not been modified by this investigation.
