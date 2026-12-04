// SPDX-License-Identifier: AGPL-3.0-or-later
package app.concat.editor.ui.editor

import app.concat.editor.api.Commands
import app.concat.editor.api.ProjectView
import app.concat.editor.api.PackageInfo
import org.json.JSONArray
import org.json.JSONObject

/**
 * Converts only a small, explicitly supported subset of planner operations
 * into Concat wire commands. Every referenced ID is resolved against the
 * currently-open project; unknown operations and fields are rejected.
 */
object PrasEditPlanAdapter {
    data class Prepared(val commands: List<JSONObject>, val destructive: Boolean)

    fun prepare(plan: JSONObject, view: ProjectView, catalogue: List<PackageInfo> = emptyList()): Prepared {
        if (plan.optBoolean("needs_clarification")) {
            val questions = plan.optJSONArray("questions")
            val questionText = if (questions == null || questions.length() == 0) {
                "AI membutuhkan klarifikasi."
            } else {
                (0 until questions.length()).joinToString(" ") { questions.optString(it) }
            }
            throw IllegalArgumentException(questionText)
        }
        val operations = plan.optJSONArray("operations")
            ?: throw IllegalArgumentException("Rencana AI tidak memiliki daftar operasi.")
        require(operations.length() in 1..30) { "Rencana harus berisi 1–30 operasi." }

        val mediaIds = view.media.map { it.id }.toSet()
        val trackIds = view.tracks.map { it.id }.toSet()
        val clips = view.clips.associateBy { it.id }
        val packages = catalogue.associateBy { it.id }
        val commands = mutableListOf<JSONObject>()
        var destructive = false

        fun finite(args: JSONObject, key: String, min: Double = 0.0): Double {
            val value = args.optDouble(key, Double.NaN)
            require(value.isFinite() && value >= min) { "Nilai '$key' tidak valid." }
            return value
        }
        fun id(args: JSONObject, key: String, known: Set<String>): String {
            val value = args.optString(key)
            require(value.isNotBlank() && value in known) { "ID '$key' tidak ditemukan pada proyek saat ini." }
            return value
        }
        fun ids(args: JSONObject, key: String, known: Set<String>): List<String> {
            val array = args.optJSONArray(key) ?: throw IllegalArgumentException("Daftar '$key' tidak tersedia.")
            require(array.length() in 1..100) { "Jumlah '$key' tidak valid." }
            return (0 until array.length()).map { index ->
                val value = array.optString(index)
                require(value.isNotBlank() && value in known) { "Ada ID pada '$key' yang tidak ditemukan." }
                value
            }.distinct().also { require(it.isNotEmpty()) }
        }

        for (index in 0 until operations.length()) {
            val operation = operations.optJSONObject(index)
                ?: throw IllegalArgumentException("Operasi AI ke-${index + 1} tidak valid.")
            val tool = operation.optString("tool")
            val args = operation.optJSONObject("arguments")
                ?: throw IllegalArgumentException("Argumen operasi '$tool' tidak tersedia.")
            val command = when (tool) {
                "clip_add" -> {
                    val mediaId = id(args, "mediaId", mediaIds)
                    val trackId = id(args, "trackId", trackIds)
                    Commands.addClip(mediaId, trackId, finite(args, "start"), args.optBoolean("ripple"))
                }
                "clip_trim" -> {
                    val clipId = id(args, "clipId", clips.keys)
                    val edge = args.optString("edge")
                    require(edge == "start" || edge == "end") { "Tepi trim harus start atau end." }
                    val delta = args.optDouble("delta", Double.NaN)
                    require(delta.isFinite() && delta != 0.0) { "Nilai trim tidak valid." }
                    Commands.trimClip(clipId, edge, delta, args.optBoolean("ripple"))
                }
                "clips_split" -> {
                    val clipIds = ids(args, "clipIds", clips.keys)
                    val at = finite(args, "time")
                    require(clipIds.all { at > clips.getValue(it).start && at < clips.getValue(it).end }) {
                        "Titik split harus berada di dalam setiap klip yang dipilih."
                    }
                    Commands.splitClips(clipIds, at)
                }
                "clips_move" -> {
                    val moves = args.optJSONArray("moves")
                        ?: throw IllegalArgumentException("Daftar moves tidak tersedia.")
                    require(moves.length() in 1..50) { "Jumlah pemindahan tidak valid." }
                    val validated = (0 until moves.length()).map { moveIndex ->
                        val move = moves.optJSONObject(moveIndex)
                            ?: throw IllegalArgumentException("Data pemindahan tidak valid.")
                        val clipId = id(move, "clipId", clips.keys)
                        val trackId = if (move.has("trackId") && !move.isNull("trackId")) {
                            id(move, "trackId", trackIds)
                        } else {
                            clips.getValue(clipId).trackId
                        }
                        Triple(clipId, finite(move, "start"), trackId)
                    }
                    Commands.moveClips(validated)
                }
                "clips_remove" -> {
                    val clipIds = ids(args, "clipIds", clips.keys)
                    destructive = true
                    Commands.removeClips(clipIds, args.optBoolean("ripple", true))
                }
                "track_add" -> Commands.addTrack(args.optBoolean("bottom"))
                "clip_speed" -> {
                    val clipId = id(args, "clipId", clips.keys)
                    val speed = finite(args, "speed", 0.1)
                    require(speed <= 10.0) { "Kecepatan harus antara 0,1x dan 10x." }
                    Commands.setClipSpeed(clipId, speed)
                }
                "clip_transform" -> {
                    val clipId = id(args, "clipId", clips.keys)
                    val clip = clips.getValue(clipId)
                    val scale = args.optDouble("scale", clip.scale)
                    val x = args.optDouble("offsetX", clip.offsetX)
                    val y = args.optDouble("offsetY", clip.offsetY)
                    val rotation = args.optDouble("rotation", clip.rotation)
                    require(listOf(scale, x, y, rotation).all { it.isFinite() } && scale in 0.1..10.0) {
                        "Transformasi klip tidak valid."
                    }
                    Commands.setClipTransform(clipId, scale, x, y, rotation)
                }
                "clip_keyframe" -> {
                    val clipId = id(args, "clipId", clips.keys)
                    val property = args.optString("property")
                    require(property in setOf("scale", "offsetX", "offsetY", "rotation", "opacity", "volume")) {
                        "Properti keyframe tidak didukung."
                    }
                    val at = args.optDouble("at", Double.NaN)
                    val value = args.optDouble("value", Double.NaN)
                    require(at.isFinite() && at in 0.0..1.0 && value.isFinite()) {
                        "Posisi atau nilai keyframe tidak valid."
                    }
                    when (property) {
                        "scale" -> require(value in 0.1..10.0) { "Scale keyframe harus 0,1–10." }
                        "opacity" -> require(value in 0.0..1.0) { "Opacity keyframe harus 0–1." }
                        "volume" -> require(value in 0.0..4.0) { "Volume keyframe harus 0–4." }
                        "offsetX", "offsetY" -> require(value in -5.0..5.0) { "Offset keyframe di luar batas." }
                        "rotation" -> require(value in -3600.0..3600.0) { "Rotasi keyframe di luar batas." }
                    }
                    Commands.setClipKey(clipId, property, at, value)
                }
                "audio_add" -> {
                    val mediaId = id(args, "mediaId", mediaIds)
                    val item = view.media.first { it.id == mediaId }
                    require(item.kind.equals("audio", ignoreCase = true)) {
                        "Media yang dipilih bukan file audio."
                    }
                    val start = finite(args, "start")
                    Commands.addClipsInSequence(listOf(mediaId), start)
                }
                "clip_effect" -> {
                    val clipId = id(args, "clipId", clips.keys)
                    val clip = clips.getValue(clipId)
                    val packageId = args.optString("packageId")
                    val pack = packages[packageId] ?: throw IllegalArgumentException("Efek '$packageId' tidak ada di katalog editor.")
                    val field = if (clip.kind == app.concat.editor.api.ClipKind.Audio) "filters" else "videoEffects"
                    require(pack.kind == "effect" || pack.kind == "filter" || (field == "filters" && pack.kind == "audio")) {
                        "Paket yang dipilih bukan efek yang cocok untuk klip ini."
                    }
                    val params = JSONObject()
                    pack.params.forEach { param -> params.put(param.key, param.default) }
                    val supplied = args.optJSONObject("params")
                    supplied?.keys()?.forEach { key ->
                        val spec = pack.params.firstOrNull { it.key == key }
                            ?: throw IllegalArgumentException("Parameter efek '$key' tidak dikenal.")
                        val value = supplied.optDouble(key, Double.NaN)
                        require(value.isFinite() && value in spec.min..spec.max) { "Nilai parameter '$key' di luar batas." }
                        params.put(key, value)
                    }
                    val chain = (if (field == "filters") clip.filters else clip.videoEffects).map { it.raw }
                    Commands.setChain(clipId, field, chain + JSONObject().put("id", packageId).put("params", params).put("enabled", true))
                }
                "clip_transition" -> {
                    val packageId = args.optString("packageId")
                    val pack = packages[packageId] ?: throw IllegalArgumentException("Transisi '$packageId' tidak ada di katalog editor.")
                    require(pack.kind == "transition") { "Paket yang dipilih bukan transisi." }
                    val clipId = id(args, "clipId", clips.keys)
                    val clip = clips.getValue(clipId)
                    val duration = finite(args, "duration", 0.1).coerceAtMost(clip.duration)
                    val start = args.optDouble("start", (clip.start - duration / 2).coerceAtLeast(0.0))
                    require(start.isFinite() && start >= 0.0) { "Posisi transisi tidak valid." }
                    Commands.addTransitionClip(packageId, pack.name, start, duration)
                }
                "clip_fade" -> {
                    val clipId = id(args, "clipId", clips.keys)
                    val clip = clips.getValue(clipId)
                    val fadeIn = args.optDouble("fadeIn", clip.fadeIn)
                    val fadeOut = args.optDouble("fadeOut", clip.fadeOut)
                    require(fadeIn.isFinite() && fadeOut.isFinite() && fadeIn >= 0.0 && fadeOut >= 0.0 &&
                        fadeIn <= clip.duration / 2 && fadeOut <= clip.duration / 2) { "Durasi fade tidak valid." }
                    Commands.updateClip(clipId, JSONObject().put("fadeIn", fadeIn).put("fadeOut", fadeOut))
                }
                "clip_opacity" -> {
                    val clipId = id(args, "clipId", clips.keys)
                    val opacity = args.optDouble("opacity", Double.NaN)
                    require(opacity.isFinite() && opacity in 0.0..1.0) { "Opacity harus antara 0 dan 1." }
                    Commands.updateClip(clipId, JSONObject().put("opacity", opacity))
                }
                "clip_motion" -> {
                    val clipId = id(args, "clipId", clips.keys)
                    val clip = clips.getValue(clipId)
                    val phase = args.optString("phase")
                    require(phase in setOf("in", "out", "loop")) { "Fase animasi tidak valid." }
                    val kind = args.optString("kind")
                    val allowed = if (phase == "loop")
                        setOf("pulse", "heartbeat", "float", "wiggle", "sway", "jitter", "spin", "flicker", "breathe")
                    else setOf("fade", "slide-left", "slide-right", "slide-up", "slide-down", "zoom-in", "zoom-out", "pop", "drop", "rise", "spin", "flip", "swing", "squash")
                    require(kind in allowed) { "Jenis animasi tidak didukung." }
                    val seconds = finite(args, "seconds", 0.1).coerceAtMost(if (phase == "loop") 4.0 else (clip.duration / 2).coerceAtMost(3.0))
                    val motion = JSONObject(clip.motion?.toString() ?: "{}")
                    val move = JSONObject().put("kind", kind).put("seconds", seconds)
                    if (phase == "loop") move.put("amount", args.optDouble("amount", 1.0).coerceIn(0.1, 4.0))
                    motion.put(phase, move)
                    Commands.updateClip(clipId, JSONObject().put("motion", motion))
                }
                "title_add" -> {
                    val start = finite(args, "start")
                    val text = args.optString("text", args.optString("content")).trim()
                    require(text.isNotEmpty() && text.length <= 2000) { "Isi judul kosong atau terlalu panjang." }
                    val fontSize = args.optDouble("fontSize", 64.0)
                    require(fontSize in 8.0..300.0) { "Ukuran judul tidak valid." }
                    val color = args.optString("color", "#FFFFFF")
                    require(Regex("^#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?$").matches(color)) { "Warna judul tidak valid." }
                    val duration = if (args.has("duration")) finite(args, "duration", 0.1) else null
                    val trackId = if (args.has("trackId") && !args.isNull("trackId")) id(args, "trackId", trackIds) else null
                    Commands.addTextClip(start, Commands.textStyle(text, fontSize, color), duration, trackId)
                }
                else -> throw IllegalArgumentException("Operasi '$tool' belum didukung. Tidak ada perubahan yang diterapkan.")
            }
            commands += command
        }
        return Prepared(commands, destructive)
    }
}
