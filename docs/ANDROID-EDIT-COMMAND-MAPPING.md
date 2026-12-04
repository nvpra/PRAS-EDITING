# PRAS EDIT AI → Concat Android command mapping

This document records the verified integration contract before Android source changes.

## Repository and Android call path

The Concat Android source is already present in `nvpra/PRAS-EDITING` under `android-native/`; no additional fork or repository is needed. Work is isolated on `pras-edit-ai-android-integration`.

- Compose editor obtains its `EditorViewModel`.
- The view model owns/uses `ConcatApi`.
- `ConcatApi.request(JSONObject)` calls `EngineBridge.call(request.toString())` on `Dispatchers.IO`.
- `ConcatApi.apply(path, command)` sends `{"method":"edit.apply","path":...,"command":...}`.
- The native bridge reaches the Rust `concat-api`; this is the correct Android timeline control path.

## Verified command envelope

Concat edit commands are JSON objects tagged by `op`; field names are camelCase; times are seconds; IDs are strings.

The Rust `Command` enum uses `#[serde(tag = "op", rename_all = "camelCase", rename_all_fields = "camelCase")]`.

| AI planner tool | Concat command | Notes |
|---|---|---|
| `clip_add` | `addClip` | Requires existing mediaId and trackId; start in seconds |
| `clips_add_sequence` | `addClipsInSequence` | Requires existing mediaIds; start in seconds |
| `clip_trim` | `trimClip` | Requires clipId, edge and delta |
| `clips_split` | `splitClips` | Requires clipIds and time |
| `clips_move` | `moveClips` | Requires validated clip/track/time destinations |
| `clips_remove` | `removeClips` | Destructive; confirmation required |
| `track_add` | `addTrack` | Creates a track |
| `title_add` | `addTextClip` | Needs a supported text style and timeline location |
| `clip_transform` | `setClipTransform` | Requires an existing clipId |
| `clip_speed` | `setClipSpeed` | Requires an existing clipId |
| `effect_layer_add` | `addLayerClip` | Requires a valid effect package ID |
| `keyframe_set` | `setClipKey` | Requires a valid clip and property |
| `project_save` | `project.save` request | Not an edit command |
| `export_start` | `export.run` request | Must be user-confirmed |

The planner's current tool names are not Concat command names. A strict adapter is required; do not pass AI JSON directly to `edit.apply`.

## Safety and correctness requirements

1. Read current project state from Concat first; never trust model-generated IDs.
2. Resolve media IDs, clip IDs, track IDs and effect IDs against the current project/catalogue.
3. Reject unknown operations, unknown fields, non-finite numbers, negative/invalid ranges and unsupported combinations.
4. Preview the plan and require confirmation before applying it.
5. Apply one validated command at a time or a documented batch; refresh preview and state after changes.
6. Confirm before export and show the output destination.
7. Keep an undo path available. Never auto-run destructive operations without confirmation.

## Blocking issue: Worker authentication

The current PRAS EDIT AI Worker requires `Authorization: Bearer API_TOKEN`. That secret must NOT be embedded in an APK because it can be extracted.

Before shipping an Android AI panel, add a secure user-authentication/session flow or another server-side design that does not expose privileged secrets to the app. The existing Worker health endpoint is public; the edit-plan endpoint is not.

## Implementation status

- Confirmed: Android engine bridge and Concat edit API.
- Added: Worker client and the PRAS AI Compose panel in the Android editor toolbar.
- Added: strict adapter for `clip_add`, `clip_trim`, `clips_split`, `clips_move`, `clips_remove`, `track_add`, `title_add`, `clip_transform`, and `clip_speed`. IDs are checked against the open project; unsupported operations are rejected.
- Added: explicit review/confirmation before applying commands; deletion plans receive an additional warning. Validated commands are serialized through the existing editor change queue and refresh the project preview.
- Updated: Worker planning prompt now emits only the operation subset currently supported by the Android adapter.
- Not implemented: secure user-session issuance (the user must currently enter the Worker bearer token manually), APK build/device smoke test, and remaining operations such as captions/effects/export.
- No separate Concat fork is needed: the source already exists in this repository.
