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
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * Requests a plan only. It intentionally never applies model-generated edits.
 * The bearer token is held only in this composable's transient state.
 */
@Composable
fun PrasAiPanel(view: ProjectView?, onClose: () -> Unit) {
    var token by remember { mutableStateOf("") }
    var instruction by remember { mutableStateOf("") }
    var planText by remember { mutableStateOf("") }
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
                        scope.launch {
                            try {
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
                                                    .put("sourceStart", clip.sourceStart))
                                            }
                                        })
                                }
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
            }
        }
    }
}
