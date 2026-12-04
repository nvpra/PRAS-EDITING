# PRAS EDIT AI Web

This is the first browser/PWA editor shell.

## Run locally
Serve this folder over HTTPS or localhost. It supports media import, preview of a selected video, simple clip ordering, title overlay, and requests an edit plan from the Cloudflare Worker.

## Android
Open the deployed HTTPS site in Chrome and use **Install app / Add to Home screen**. This creates an installable PWA. A signed APK is a later packaging step.

## AI access
The browser asks the user to enter the Worker `API_TOKEN` at runtime. Do not hardcode the secret in source code or commit it to GitHub.

## Current limitations
The first version does not yet apply AI operations to a real render timeline and does not export MP4. The editor-engine adapter and render/export pipeline are the next implementation stage.
