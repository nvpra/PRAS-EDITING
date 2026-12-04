// SPDX-License-Identifier: AGPL-3.0-or-later
// PRAS EDIT AI Android client.
//
// This client deliberately accepts the bearer token at call time. Do not
// hard-code a Worker secret in the APK or commit one to the repository.

package app.concat.editor.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

class PrasEditAiException(
    val statusCode: Int,
    override val message: String,
) : Exception(message)

/**
 * Calls the PRAS EDIT AI planning endpoint. This returns a proposed plan only;
 * it does not execute edits. A separate strict adapter and confirmation UI
 * must validate and apply operations through ConcatApi.
 */
class PrasEditAiClient(
    private val endpoint: String = DEFAULT_ENDPOINT,
) {
    suspend fun createPlan(
        bearerToken: String,
        instruction: String,
        project: JSONObject?,
        media: List<JSONObject> = emptyList(),
        preferences: JSONObject = JSONObject(),
    ): JSONObject = withContext(Dispatchers.IO) {
        require(bearerToken.isNotBlank()) { "Token AI belum diisi." }
        require(instruction.isNotBlank()) { "Perintah editing belum diisi." }
        require(instruction.length <= MAX_INSTRUCTION) { "Perintah terlalu panjang." }
        require(media.size <= MAX_MEDIA) { "Terlalu banyak media." }

        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            doOutput = true
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Authorization", "Bearer $bearerToken")
        }

        try {
            val body = JSONObject()
                .put("instruction", instruction.trim())
                .put("project", project ?: JSONObject.NULL)
                .put("media", org.json.JSONArray(media))
                .put("preferences", preferences)

            OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use { it.write(body.toString()) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val responseText = stream?.use { input ->
                BufferedReader(InputStreamReader(input, Charsets.UTF_8)).use { it.readText() }
            }.orEmpty()
            val response = try {
                JSONObject(responseText)
            } catch (_: Exception) {
                throw PrasEditAiException(status, "Server AI mengirim respons yang tidak valid.")
            }

            if (status !in 200..299 || response.optBoolean("ok").not()) {
                val message = response.optString("error").ifBlank {
                    "Permintaan AI gagal (HTTP $status)."
                }
                throw PrasEditAiException(status, message)
            }
            response.optJSONObject("plan")
                ?: throw PrasEditAiException(status, "Server tidak mengirim rencana editing.")
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        const val DEFAULT_ENDPOINT = "https://c05b2971-pras-editing2.noviprasetyo05.workers.dev/v1/edit-plan"
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 90_000
        private const val MAX_INSTRUCTION = 12_000
        private const val MAX_MEDIA = 100
    }
}
