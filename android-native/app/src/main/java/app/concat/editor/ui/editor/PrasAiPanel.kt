// SPDX-License-Identifier: AGPL-3.0-or-later
package app.concat.editor.ui.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.concat.editor.ai.PrasEditAiClient
import app.concat.editor.api.ProjectView
import app.concat.editor.api.PackageInfo
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * Requests a plan only. It intentionally never applies model-generated edits.
 * The bearer token is held only in this composable's transient state.
 */
@Composable
fun PrasAiPanel(view: ProjectView?, onClose: () -> Unit, onLoadCatalogues: suspend () -> List<PackageInfo>, onApply: (List<JSONObject>) -> Unit) {
    var token by remember { mutableStateOf("") }
    var instruction by remember { mutableStateOf("") }
    var planText by remember { mutableStateOf("") }
    var pendingCommands by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var destructive by remember { mutableStateOf(false) }
    var confirmation by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val client = remember { PrasEditAiClient() }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.extraLarge,
        tonalElevation = 4.dp,
    ) {
        Column(
            modifier = Modifier.padding(16.dp).heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("PRAS EDIT AI", style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = onClose) { Text("Tutup") }
            }
            Text(
                "AI akan membuat rancangan editing. Belum ada perubahan timeline yang dijalankan.",
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedTextField(
                value = token,
                onValueChange = { token = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Worker API token") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
            )
            OutlinedTextField(
                value = instruction,
                onValueChange = { instruction = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Perintah editing") },
                placeholder = { Text("Contoh: buat video vertikal, potong bagian kosong, tambahkan judul...") },
                minLines = 3,
                maxLines = 5,
            )
            Button(
                onClick = {
                    if (!loading) {
                        loading = true
                        errorText = ""
                        planText = ""
                        pendingCommands = emptyList()
                        confirmation = false
                        scope.launch {
                            try {
                                val catalogue = onLoadCatalogues()
                                val project = view?.let {
                                    JSONObject()
                                        .put("name", it.name)
                                        .put("width", it.width)
                                        .put("height", it.height)
                                        .put("fps", it.fps)
                                        .put("duration", it.duration)
                                        .put("timelineId", it.timelineId)
                                        .put("tracks", JSONArray().apply {
                                            it.tracks.forEach { track -> put(JSONObject().put("id", track.id)) }
                                        })
                                        .put("clips", JSONArray().apply {
                                            it.clips.forEach { clip ->
                                                put(JSONObject()
                                                    .put("id", clip.id)
                                                    .put("trackId", clip.trackId)
                                                    .put("mediaId", clip.mediaId)
                                                    .put("kind", clip.kind.name)
                                                    .put("start", clip.start)
                                                    .put("duration", clip.duration)
                                                    .put("sourceStart", clip.sourceStart)
                                                    .put("scale", clip.scale)
                                                    .put("offsetX", clip.offsetX)
                                                    .put("offsetY", clip.offsetY)
                                                    .put("rotation", clip.rotation)
                                                    .put("opacity", clip.opacity)
                                                    .put("volume", clip.volume)
                                                    .put("speed", clip.speed)
                                                    .put("fadeIn", clip.fadeIn)
                                                    .put("fadeOut", clip.fadeOut)
                                                    .put("keys", JSONArray().apply {
                                                        clip.keys.forEach { (property, times) ->
                                                            times.forEach { at -> put(JSONObject().put("property", property).put("at", at)) }
                                                        }
                                                    }))
                                            }
                                        })
                                }
                                project?.put("catalogue", JSONArray().apply {
                                    catalogue.forEach { pack ->
                                        put(JSONObject().put("id", pack.id).put("name", pack.name)
                                            .put("kind", pack.kind).put("category", pack.category)
                                            .put("description", pack.description)
                                            .put("params", JSONArray().apply {
                                                pack.params.forEach { param ->
                                                    put(JSONObject().put("key", param.key).put("type", param.type)
                                                        .put("min", param.min).put("max", param.max)
                                                        .put("default", param.default)
                                                        .put("values", JSONArray(param.values)))
                                                }
                                            }))
                                    }
                                })
                                val media = view?.media?.map { item ->
                                    JSONObject()
                                        .put("id", item.id)
                                        .put("name", item.name)
                                        .put("kind", item.kind)
                                        .put("duration", item.duration ?: JSONObject.NULL)
                                }.orEmpty()
                                val result = client.createPlan(
                                    bearerToken = token,
                                    instruction = instruction,
                                    project = project,
                                    media = media,
                                )
                                planText = result.toString(2)
                                val current = view ?: throw IllegalStateException("Proyek belum siap.")
                                val prepared = PrasEditPlanAdapter.prepare(result, current, catalogue)
                                pendingCommands = prepared.commands
                                destructive = prepared.destructive
                            } catch (error: Exception) {
                                errorText = error.message ?: "Gagal menghubungi AI."
                            } finally {
                                loading = false
                            }
                        }
                    }
                },
                enabled = !loading && token.isNotBlank() && instruction.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (loading) CircularProgressIndicator()
                else Text("Buat rencana editing")
            }
            if (errorText.isNotBlank()) {
                Text(errorText, color = MaterialTheme.colorScheme.error)
            }
            if (planText.isNotBlank()) {
                Text("Rancangan AI", style = MaterialTheme.typography.titleSmall)
                Text(planText, style = MaterialTheme.typography.bodySmall)
                Text(
                    "Rancangan ini belum diterapkan ke timeline. Periksa dahulu sebelum tahap eksekusi.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary,
                )
                if (pendingCommands.isNotEmpty()) {
                    if (destructive) {
                        Text("Perhatian: rencana ini menghapus klip. Pastikan daftar klip sudah benar.", color = MaterialTheme.colorScheme.error)
                    }
                    if (!confirmation) {
                        Button(onClick = { confirmation = true }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (destructive) "Tinjau dan konfirmasi penghapusan" else "Konfirmasi dan terapkan ke timeline")
                        }
                    } else {
                        Text(if (destructive) "Konfirmasi akhir: klip akan dihapus. Lanjutkan?" else "Jalankan " + pendingCommands.size + " perubahan pada timeline?")
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            androidx.compose.material3.OutlinedButton(onClick = { confirmation = false }, modifier = Modifier.weight(1f)) { Text("Batal") }
                            Button(onClick = {
                                onApply(pendingCommands)
                                pendingCommands = emptyList()
                                confirmation = false
                                planText = "Perintah dikirim ke editor. Periksa hasilnya pada timeline."
                            }, modifier = Modifier.weight(1f)) { Text("Ya, terapkan") }
                        }
                    }
                }
            }
        }
    }
}
