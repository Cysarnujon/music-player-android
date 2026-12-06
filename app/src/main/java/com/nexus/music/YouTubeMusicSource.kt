package com.nexus.music

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Conector independente para pesquisa pública do YouTube Music (InnerTube).
 * Não usa SDK de terceiros, login ou credenciais fornecidas pelo usuário.
 *
 * A interface InnerTube não é uma API pública estável; respostas e reprodução
 * podem mudar conforme as validações do YouTube.
 */
data class YouTubeMusicTrack(
    val videoId: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationSeconds: Long,
    val artworkUrl: String?
)

object YouTubeMusicSource {
    private const val BASE_URL = "https://music.youtube.com/youtubei/v1/"
    private const val WEB_CLIENT_VERSION = "1.20250616.01.00"
    private const val ANDROID_MUSIC_VERSION = "8.05"
    // Chaves públicas dos clientes oficiais usadas pelo próprio aplicativo; não são chaves do usuário.
    private const val WEB_API_KEY = "AIzaSyC9XL3ZjWddXya6X74dJoCTL-WEYFDNX30"
    private const val ANDROID_API_KEY = "AIzaSyAOghZGza2MQSZkY_zfZ370N-PUdXEo8AI"
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 10; Mobile) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36"

    suspend fun search(query: String): List<YouTubeMusicTrack> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        require(cleanQuery.isNotEmpty()) { "Digite o nome de uma música ou artista." }

        val body = JSONObject()
            .put("context", clientContext("WEB_REMIX", WEB_CLIENT_VERSION))
            .put("query", cleanQuery)
        val response = post("search", WEB_API_KEY, body, "WEB_REMIX", WEB_CLIENT_VERSION)
        val renderers = mutableListOf<JSONObject>()
        collectObjects(response, "musicResponsiveListItemRenderer", renderers)

        renderers.mapNotNull(::parseTrack)
            .distinctBy { it.videoId }
            .take(30)
    }

    /**
     * Resolve somente URLs de áudio diretas entregues pelo endpoint de player.
     * Se o YouTube devolver assinatura cifrada, não tenta contornar a proteção:
     * retorna erro claro para que o app não apresente uma reprodução falsa.
     */
    suspend fun resolveStream(videoId: String): String = withContext(Dispatchers.IO) {
        require(videoId.isNotBlank()) { "Identificador da música inválido." }
        val clients = listOf(
            Triple("ANDROID_MUSIC", ANDROID_MUSIC_VERSION, ANDROID_API_KEY),
            Triple("WEB_REMIX", WEB_CLIENT_VERSION, WEB_API_KEY)
        )
        var lastError: Exception? = null

        for ((clientName, version, key) in clients) {
            try {
                val body = JSONObject()
                    .put("context", clientContext(clientName, version))
                    .put("videoId", videoId)
                    .put("contentCheckOk", true)
                    .put("racyCheckOk", true)
                val response = post("player", key, body, clientName, version)
                val streaming = response.optJSONObject("streamingData")
                    ?: throw IllegalStateException(
                        response.optJSONObject("playabilityStatus")
                            ?.optString("reason")
                            ?.takeIf { it.isNotBlank() }
                            ?: "O YouTube não liberou um fluxo de áudio para esta faixa."
                    )
                val formats = streaming.optJSONArray("adaptiveFormats") ?: JSONArray()
                val directUrl = (0 until formats.length())
                    .mapNotNull { formats.optJSONObject(it) }
                    .filter { it.optString("mimeType").startsWith("audio/") }
                    .sortedByDescending { it.optInt("bitrate") }
                    .firstNotNullOfOrNull { format ->
                        format.optString("url").takeIf { it.startsWith("https://") }
                    }
                if (directUrl != null) return@withContext directUrl

                lastError = IllegalStateException(
                    "O YouTube retornou um áudio com assinatura protegida. Esta versão ainda não consegue resolver esse formato."
                )
            } catch (error: Exception) {
                lastError = error
            }
        }
        throw IllegalStateException(
            lastError?.message ?: "Não foi possível obter o áudio do YouTube Music."
        )
    }

    private fun clientContext(clientName: String, version: String): JSONObject =
        JSONObject()
            .put(
                "client",
                JSONObject()
                    .put("clientName", clientName)
                    .put("clientVersion", version)
                    .put("hl", "pt")
                    .put("gl", "BR")
                    .put("utcOffsetMinutes", -180)
            )

    private fun post(endpoint: String, apiKey: String, body: JSONObject, clientName: String, clientVersion: String): JSONObject {
        val encodedKey = URLEncoder.encode(apiKey, "UTF-8")
        val connection = (URL("${BASE_URL}${endpoint}?key=${encodedKey}&prettyPrint=false")
            .openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 20000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Origin", "https://music.youtube.com")
            setRequestProperty("Referer", "https://music.youtube.com/")
            setRequestProperty("X-YouTube-Client-Name", if (clientName == "ANDROID_MUSIC") "21" else "67")
            setRequestProperty("X-YouTube-Client-Version", clientVersion)
        }
        try {
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                throw IllegalStateException("YouTube respondeu HTTP $status.")
            }
            return JSONObject(text)
        } finally {
            connection.disconnect()
        }
    }

    private fun collectObjects(value: Any?, key: String, output: MutableList<JSONObject>) {
        when (value) {
            is JSONObject -> {
                val keys = value.keys()
                while (keys.hasNext()) {
                    val childKey = keys.next()
                    val child = value.opt(childKey)
                    if (childKey == key && child is JSONObject) output += child
                    collectObjects(child, key, output)
                }
            }
            is JSONArray -> for (index in 0 until value.length()) {
                collectObjects(value.opt(index), key, output)
            }
        }
    }

    private fun parseTrack(renderer: JSONObject): YouTubeMusicTrack? {
        val videoId = renderer.optJSONObject("playlistItemData")?.optString("videoId")
            ?.takeIf { !it.isNullOrBlank() }
            ?: findString(renderer, "videoId")
            ?: return null

        val columns = renderer.optJSONArray("flexColumns") ?: return null
        val title = columns.optJSONObject(0)?.let(::textOf)?.takeIf { it.isNotBlank() } ?: return null
        val secondary = columns.optJSONObject(1)
        val artist = secondary?.let(::textOf)?.trim().orEmpty().ifBlank { "Artista desconhecido" }
        val album = columns.optJSONObject(2)?.let(::textOf)?.trim().orEmpty()
        val durationText = columns.optJSONObject(columns.length() - 1)?.let(::textOf).orEmpty()
        val duration = parseDuration(durationText)
        val artwork = renderer.optJSONObject("thumbnail")
            ?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")
            ?.optJSONArray("thumbnails")
            ?.let { thumbs ->
                thumbs.optJSONObject(thumbs.length() - 1)?.optString("url")
            }
            ?.takeIf { it.startsWith("https://") }

        return YouTubeMusicTrack(
            videoId = videoId,
            title = title,
            artist = artist,
            album = album,
            durationSeconds = duration,
            artworkUrl = artwork
        )
    }

    private fun textOf(value: JSONObject): String {
        val runs = mutableListOf<String>()
        collectRunTexts(value, runs)
        if (runs.isNotEmpty()) return runs.joinToString("").trim()
        return value.optJSONObject("text")?.optString("simpleText")?.trim().orEmpty()
    }

    private fun collectRunTexts(value: Any?, output: MutableList<String>) {
        when (value) {
            is JSONObject -> {
                val runs = value.optJSONArray("runs")
                if (runs != null) {
                    for (i in 0 until runs.length()) {
                        val text = runs.optJSONObject(i)?.optString("text").orEmpty()
                        if (text.isNotBlank()) output += text
                    }
                } else {
                    val keys = value.keys()
                    while (keys.hasNext()) collectRunTexts(value.opt(keys.next()), output)
                }
            }
            is JSONArray -> for (i in 0 until value.length()) collectRunTexts(value.opt(i), output)
        }
    }

    private fun findString(value: Any?, key: String): String? {
        when (value) {
            is JSONObject -> {
                val direct = value.optString(key).takeIf { it.isNotBlank() && it != "null" }
                if (direct != null) return direct
                val keys = value.keys()
                while (keys.hasNext()) findString(value.opt(keys.next()), key)?.let { return it }
            }
            is JSONArray -> for (i in 0 until value.length()) findString(value.opt(i), key)?.let { return it }
        }
        return null
    }

    private fun parseDuration(value: String): Long {
        val parts = value.trim().split(":").mapNotNull { it.toLongOrNull() }
        if (parts.isEmpty()) return 0L
        return parts.reversed().mapIndexed { index, number ->
            number * when (index) { 0 -> 1L; 1 -> 60L; else -> 3600L }
        }.sum()
    }
}
