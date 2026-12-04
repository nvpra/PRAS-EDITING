# Android Concat AI integration

Status: investigation only. No APK changes have been made yet.

## Verified from upstream Concat source

- Android UI is a native Kotlin + Jetpack Compose application in `android-native/`.
- Android edits are sent through `engine.EngineBridge`.
- The native engine bridge wraps the generated UniFFI `EditorApi`.
- The Android README documents one `EditorApi.call(json)` per request plus an events callback.
- The desktop `concat-server` / MCP server is not the Android integration point.
- The Android README says the fake in-memory bridge is used when native bindings are absent; a release build is expected to include the native engine.

## Proposed integration

1. Add an AI command panel to the Android Compose UI.
2. Send the user's natural-language instruction to the existing PRAS EDIT AI Worker.
3. Validate the returned edit-plan JSON on-device.
4. Translate only supported, validated operations into Concat `EditorApi.call(json)` requests.
5. Read engine events/state and show the final result; require confirmation before destructive edits or export.

## Important constraints

- Never expose the Cloudflare Worker secret in the APK. Use a short-lived, scoped session/token design.
- The Worker must not receive private media files unless the user explicitly chooses to upload them.
- Do not assume operation names or JSON schemas: inspect `concat-api` and the Android bridge before implementing.
- The upstream Concat source must be forked/copied into an account-owned repository before modifying its Android app.
- Build and smoke-test an ARM64 APK before asking the user to install it.

## Current state

This file is a technical work plan only. The existing Concat APK and deployed Worker are unchanged.
