// SPDX-License-Identifier: AGPL-3.0-or-later
package app.concat.editor.ui.editor

import app.concat.editor.api.Commands
import app.concat.editor.api.ProjectView
import org.json.JSONArray
import org.json.JSONObject

/**
 * Converts only a small, explicitly supported subset of planner operations
 * into Concat wire commands. Every referenced ID is resolved against the
 * currently-open project; unknown operations and fields are rejected.
 */
object PrasEditPlanAdapter {
    data class Prepared(val commands: List<JSONObject>, val destructive: Boolean)

    fun prepare(plan: JSONObject, view: ProjectView): Prepared {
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
