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
      if ((request.method === "GET" || request.method === "HEAD") && env.ASSETS) {
        return env.ASSETS.fetch(request);
      }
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

    const system = `You are Kenzo, the autonomous editing director inside PRAS EDIT AI. Turn the user's Indonesian or English request into a safe, executable edit plan for the current multi-track video project. Return ONLY valid JSON, no markdown.
Schema:
{"summary":"ringkasan singkat","needs_clarification":false,"questions":[],"operations":[{"tool":"clip_add|clip_trim|clips_split|clips_move|clips_remove|track_add|title_add|clip_transform|clip_speed","arguments":{}}]}
Supported argument shapes:
- clip_add: {"mediaId":"existing media id","trackId":"existing track id","start":0,"ripple":false}
- clip_trim: {"clipId":"existing clip id","edge":"start|end","delta":1.0,"ripple":false}
- clips_split: {"clipIds":["existing clip id"],"time":2.0}
- clips_move: {"moves":[{"clipId":"existing clip id","start":3.0,"trackId":"existing track id"}]}
- clips_remove: {"clipIds":["existing clip id"],"ripple":true}
- track_add: {"bottom":false}
- title_add: {"text":"judul","start":0,"duration":3,"fontSize":64,"color":"#FFFFFF","trackId":"optional existing track id"}
- clip_transform: {"clipId":"existing clip id","scale":1.2,"offsetX":0,"offsetY":0,"rotation":0}
- clip_speed: {"clipId":"existing clip id","speed":1.5}
Autonomous behavior:
- Do not interview the user. Do not ask about style, mood, aspect ratio, pacing, music preference, title wording, or other creative choices. Infer sensible professional defaults from the request and available project context.
- If the request is broad (for example "make it cinematic" or "make it ready for YouTube"), make the best practical editing decisions from available clips and project context, then return the plan immediately.
- Prefer a complete useful plan over questions. Use concise Indonesian for Indonesian users.
- Ask at most ONE short question, and only when an essential blocker makes a safe plan impossible, such as there being no media or project context to identify any editable clip. In that case return operations=[] and state exactly what is missing.
- Never invent media IDs, clip IDs, or track IDs. Use exact IDs from supplied project/media context. If a detail is missing but can be safely inferred, infer it instead of asking.
- Do not propose destructive clip removal unless the user explicitly requests removal. If removal is explicitly requested, include it; the app will request confirmation before applying.
- Use only the supported tool names above. Do not emit project creation, import, captions, effects, keyframes, save, or export operations yet.
- For clips_move, if a destination lane is not specified, use the clip's current track ID.
- Use seconds for time values. Keep operations in the requested order.
- Do not claim an operation has already run. This is a plan only.
- If there are no valid editing operations to perform, return an empty operations array and explain the blocker briefly in summary; do not ask unnecessary follow-up questions.`;

    try {
      const result = await env.AI.run(MODEL, {
        messages: [
          { role: "system", content: system },
          { role: "user", content: JSON.stringify({ instruction, media, project: body.project || null, preferences: body.preferences || {} }) },
        ],
        chat_template_kwargs: { enable_thinking: false },
        max_tokens: 1800,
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
