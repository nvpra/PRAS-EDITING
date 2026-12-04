# PRAS EDIT AI — Cloudflare AI bridge

This Worker is the first AI layer for PRAS EDIT AI. It turns a natural-language editing request into a JSON edit plan. It does **not** execute edits in the editor yet.

## Deploy

1. Create a separate Cloudflare Worker named `pras-edit-ai` (do not reuse the KANTOR AI Worker).
2. Upload this folder or connect this repository and set the root directory to `cloudflare-ai`.
3. Ensure the Workers AI binding named `AI` is enabled. The model is `@cf/google/gemma-4-26b-a4b-it`.
4. Add a Worker secret named `API_TOKEN` with a long random value. Keep it private.
5. Set `ALLOWED_ORIGIN` to the app's real origin before public use. During initial testing it is `*`; restrict it before release.

## Test

GET `/health` returns service and binding status.

POST `/v1/edit-plan` with header `Authorization: Bearer YOUR_API_TOKEN` and JSON:
```json
{
  "instruction": "Buat video pendek 30 detik dari klip yang tersedia, tambahkan judul pembuka dan subtitle.",
  "media": []
}
```

The response is a proposed plan, not an executed edit.

## Important integration boundary

Concat's documented MCP server is launched as a local process (`concat --mcp`) and communicates over stdio. A Cloudflare Worker cannot directly launch that process on an Android phone. The Android app still needs an in-app bridge that validates and translates the returned operations into the editor's own command/API layer. Until that bridge is implemented and tested, this Worker only plans edits.
