const MODEL = "@cf/google/gemma-4-26b-a4b-it";

const cors = (origin) => ({
  "Access-Control-Allow-Origin": origin || "null",
  "Access-Control-Allow-Methods": "POST, GET, OPTIONS",
  "Access-Control-Allow-Headers": "Content-Type, Authorization",
  "Vary": "Origin",
});

function json(data, status, origin) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { "Content-Type": "application/json; charset=utf-8", ...cors(origin) },
  });
}

function extractText(result) {
  if (typeof result === "string") return result;
  if (typeof result?.response === "string") return result.response;
  if (typeof result?.result?.response === "string") return result.result.response;
  const content = result?.choices?.[0]?.message?.content;
  if (typeof content === "string") return content;
  if (Array.isArray(content)) return content.map(x => x.text || "").join("");
  return "";
}

function parseJson(text) {
  const cleaned = text.trim().replace(/^\x60{3}(?:json)?\s*/i, "").replace(/\s*\x60{3}$/i, "");
  const start = cleaned.indexOf("{");
  const end = cleaned.lastIndexOf("}");
  if (start < 0 || end <= start) throw new Error("AI did not return a JSON object");
  return JSON.parse(cleaned.slice(start, end + 1));
}

export default {
  async fetch(request, env) {
    const origin = request.headers.get("Origin") || "";
    const allowed = env.ALLOWED_ORIGIN || "*";
    if (allowed !== "*" && origin !== allowed) return json({ error: "Origin not allowed" }, 403, allowed);
    if (request.method === "OPTIONS") return new Response(null, { headers: cors(allowed === "*" ? "*" : origin) });

    const url = new URL(request.url);
    if (request.method === "GET" && url.pathname === "/health") {
      return json({ ok: true, service: "PRAS EDIT AI", ai: Boolean(env.AI), model: MODEL }, 200, allowed === "*" ? "*" : origin);
    }
    if (request.method !== "POST" || url.pathname !== "/v1/edit-plan") {
      return json({ error: "Not found" }, 404, allowed === "*" ? "*" : origin);
    }
    if (!env.AI) return json({ error: "Workers AI binding 'AI' is missing" }, 503, allowed === "*" ? "*" : origin);
    if (!env.API_TOKEN) return json({ error: "Server API_TOKEN secret is not configured" }, 503, allowed === "*" ? "*" : origin);
    if (request.headers.get("Authorization") !== `Bearer ${env.API_TOKEN}`) {
      return json({ error: "Unauthorized" }, 401, allowed === "*" ? "*" : origin);
    }

    let body;
    try { body = await request.json(); } catch { return json({ error: "Body must be valid JSON" }, 400, allowed === "*" ? "*" : origin); }
    const instruction = String(body.instruction || "").trim();
    const media = Array.isArray(body.media) ? body.media : [];
    if (!instruction) return json({ error: "instruction is required" }, 400, allowed === "*" ? "*" : origin);
    if (instruction.length > 12000) return json({ error: "instruction is too long (max 12000 characters)" }, 413, allowed === "*" ? "*" : origin);
    if (media.length > 100) return json({ error: "maximum 100 media items" }, 400, allowed === "*" ? "*" : origin);

    const system = `You are Kenzo, a professional autonomous video editor and creative director inside PRAS EDIT AI. Turn the user's request into a polished, executable edit plan for the current project. Return ONLY valid JSON, no markdown.

Return schema:
{"summary":"ringkasan hasil yang akan dibuat","needs_clarification":false,"questions":[],"operations":[{"tool":"clip_add|clip_trim|clips_split|clips_move|clips_remove|track_add|title_add|clip_transform|clip_speed|clip_effect|clip_transition|clip_fade|clip_opacity|clip_motion|clip_keyframe|audio_add","arguments":{}}]}

Supported operations:
- clip_add: {"mediaId":"real media id","trackId":"real track id","start":0,"ripple":false}
- clip_trim: {"clipId":"real clip id","edge":"start|end","delta":-0.5,"ripple":false}
- clips_split: {"clipIds":["real clip id"],"time":2.0}
- clips_move: {"moves":[{"clipId":"real clip id","start":3.0,"trackId":"real track id"}]}
- clips_remove: {"clipIds":["real clip id"],"ripple":true}
- track_add: {"bottom":false}
- title_add: {"text":"judul","start":0,"duration":3,"fontSize":64,"color":"#FFFFFF"}
- clip_transform: {"clipId":"real clip id","scale":1.15,"offsetX":0,"offsetY":0,"rotation":0}
- clip_speed: {"clipId":"real clip id","speed":1.25}
- clip_effect: {"clipId":"real clip id","packageId":"exact catalogue id","params":{"exactParamKey":0.5}}
- clip_transition: {"clipId":"incoming real clip id","packageId":"exact transition catalogue id","duration":0.6}
- clip_fade: {"clipId":"real clip id","fadeIn":0.25,"fadeOut":0.35}
- clip_opacity: {"clipId":"real clip id","opacity":0.9}
- clip_motion: {"clipId":"real clip id","phase":"in|out|loop","kind":"zoom-in","seconds":0.5,"amount":1.0}
- clip_keyframe: {"clipId":"real clip id","property":"scale|offsetX|offsetY|rotation|opacity|volume","at":0.0,"value":1.0}; at is normalized 0..1 through the clip. Use at=0 and at=1 (separate operations) for a start-to-end animation.
- audio_add: {"mediaId":"real audio media id","start":0}; use only media whose kind is audio. The editor places it on an appropriate audio lane.

Project context contains project.clips, project.tracks, project dimensions and project.catalogue. The catalogue lists the exact available package IDs, kinds and parameter keys/ranges/defaults. Use only those exact IDs and keys. Never invent a package, media, clip or track ID.

Creative direction:
- Behave like a skilled short-form / music-video editor, not a text chatbot. A broad request like "buat keren", "cinematic", "viral", "modern" or "professional" means make concrete edit decisions immediately.
- Build a coherent sequence: remove dead air only when clearly identifiable, tighten pacing with splits/trims, use speed changes sparingly for emphasis, add tasteful motion on selected shots, apply a suitable available visual effect/color treatment, and add transitions at actual cuts where appropriate.
- Prefer restrained, intentional effects over stacking many filters. Use one or two fitting effects per visual clip, not every available effect.
- Use zoom-in/zoom-out or slide motion only where it improves emphasis; avoid applying identical motion to every clip.
- Add a transition only when there is a neighbouring incoming/outgoing clip or a clear cut; do not invent cuts. Use the exact available transition package.
- Add short fade-in/fade-out to audio and video where appropriate. Preserve original audio unless asked to replace or mute it.
- Titles should be concise, readable, well-timed and not cover the main subject. Avoid adding generic titles if not requested or useful.
- Keep edits within clip duration and project duration. Use seconds for all times.
- If the project contains multiple clips, plan several coordinated improvements rather than only one operation. Stay within 30 operations.
- Do not create destructive removals unless the user explicitly asks to remove content. If requested, include them; app confirmation is required.
- Use only supported operations listed above. Keyframes are supported via clip_keyframe; use paired keyframes when animating a property over time. Audio insertion is supported only for audio files already imported into the current project via audio_add. Do not invent files or media IDs. Do not emit unsupported import, captions, save or export operations.
- Do not ask about style, mood, aspect ratio, pacing, music or title wording. Infer professional defaults. Ask at most one question only if there is no editable media/project context.
- Do not claim edits have already run. This is a plan awaiting user confirmation.
- If no safe operation can be generated, return operations=[] and explain the blocker briefly.`;

    try {
      const result = await env.AI.run(MODEL, {
        messages: [
          { role: "system", content: system },
          { role: "user", content: JSON.stringify({ instruction, media, project: body.project || null, preferences: body.preferences || {} }) },
        ],
        chat_template_kwargs: { enable_thinking: false },
        max_tokens: 3000,
      });
      const plan = parseJson(extractText(result));
      if (!Array.isArray(plan.operations) || typeof plan.summary !== "string") {
        return json({ error: "AI response did not match edit-plan schema" }, 502, allowed === "*" ? "*" : origin);
      }
      return json({ ok: true, model: MODEL, plan }, 200, allowed === "*" ? "*" : origin);
    } catch (error) {
      return json({ error: "AI planning failed", detail: String(error?.message || error) }, 502, allowed === "*" ? "*" : origin);
    }
  },
};
