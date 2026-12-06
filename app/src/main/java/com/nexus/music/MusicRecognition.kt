package com.nexus.music

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import com.geecko.fpcalc.FpCalc
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class MusicIdentification(
    val title: String,
    val artist: String,
    val album: String,
    val score: Double,
    val cover: Bitmap?
)

object MusicRecognition {
    suspend fun identify(file: File, applicationKey: String): MusicIdentification =
        withContext(Dispatchers.IO) {
            require(applicationKey.isNotBlank()) { "Informe a chave da aplicação AcoustID." }
            require(file.exists() && file.length() > 0L) { "Arquivo de áudio inválido." }

            val retriever = MediaMetadataRetriever()
            val durationSeconds = try {
                retriever.setDataSource(file.absolutePath)
                ((retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: 0L) / 1000L).toInt()
            } finally {
                runCatching { retriever.release() }
            }
            require(durationSeconds >= 10) { "A música precisa ter pelo menos 10 segundos." }

            val output = FpCalc.fpCalc(arrayOf("-length", "120", file.absolutePath))
            val fingerprint = Regex("(?m)^FINGERPRINT=(.+)$")
                .find(output.orEmpty())?.groupValues?.get(1)?.trim()
            require(!fingerprint.isNullOrBlank()) {
                "Não foi possível gerar a impressão digital deste arquivo."
            }

            val params = listOf(
                "duration" to durationSeconds.toString(),
                "fingerprint" to fingerprint,
                "meta" to "recordings+releasegroups"
            ).joinToString("&") { (key, value) ->
                "${enc(key)}=${enc(value)}"
            }
            val connection = (URL("https://api.acoustid.org/v2/lookup").openConnection()
                as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15000
                readTimeout = 20000
                doOutput = true
                setRequestProperty("Acoustid-App-Key", applicationKey.trim())
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                setRequestProperty("Accept", "application/json")
            }
            val response = try {
                connection.outputStream.use { it.write(params.toByteArray(Charsets.UTF_8)) }
                val stream = if (connection.responseCode in 200..299) connection.inputStream
                    else connection.errorStream
                val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                check(connection.responseCode in 200..299) {
                    "AcoustID respondeu HTTP ${connection.responseCode}."
                }
                JSONObject(body)
            } finally {
                connection.disconnect()
            }

            check(response.optString("status") == "ok") {
                response.optJSONArray("error")?.toString() ?: "A consulta não foi aceita pelo AcoustID."
            }
            val results = response.optJSONArray("results")
                ?: error("Nenhuma correspondência encontrada.")
            val best = (0 until results.length())
                .map { results.getJSONObject(it) }
                .maxByOrNull { it.optDouble("score", 0.0) }
                ?: error("Nenhuma correspondência encontrada.")
            val recordings = best.optJSONArray("recordings")
                ?: error("A música foi identificada, mas não há metadados disponíveis.")
            val recording = recordings.optJSONObject(0)
                ?: error("Não foram encontrados dados da gravação.")
            val title = recording.optString("title").takeIf { it.isNotBlank() }
                ?: error("O serviço não retornou o título.")
            val artists = recording.optJSONArray("artists")
            val artist = artists?.optJSONObject(0)?.optString("name").orEmpty()
            val groups = recording.optJSONArray("releasegroups")
            val group = groups?.optJSONObject(0)
            val album = group?.optString("title").orEmpty()
            val groupId = group?.optString("id").orEmpty()
            val cover = if (groupId.isNotBlank()) loadCover(groupId) else null

            MusicIdentification(title, artist, album, best.optDouble("score", 0.0), cover)
        }

    private fun loadCover(releaseGroupId: String): Bitmap? {
        val connection = (URL(
            "https://coverartarchive.org/release-group/${enc(releaseGroupId)}/front-500"
        ).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10000
            readTimeout = 15000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "NexusMusic/1.0.0 (Android music metadata helper)")
        }
        return try {
            if (connection.responseCode !in 200..299) null
            else connection.inputStream.use { BitmapFactory.decodeStream(it) }
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    private fun enc(value: String): String =
        URLEncoder.encode(value, "UTF-8")
}
