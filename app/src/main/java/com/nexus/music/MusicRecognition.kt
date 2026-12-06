package com.nexus.music

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.lalilu.fpcalc.Fpcalc
import com.lalilu.fpcalc.FpcalcParams
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class MusicRecognitionSuggestion(
    val title: String = "", val artist: String = "", val album: String = "",
    val year: String = "", val genre: String = "", val albumArtist: String = "",
    val composer: String = "", val track: String = "", val trackTotal: String = "",
    val score: Double, val cover: Bitmap?
)

class AcoustIdSecretsStore(context: Context) {
    private val prefs = context.getSharedPreferences("nexus_music_secrets", Context.MODE_PRIVATE)
    private val alias = "nexus_music_acoustid_key"

    fun read(name: String): String = runCatching {
        val packed = prefs.getString(name, null) ?: return ""
        val bytes = Base64.decode(packed, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
        String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8)
    }.getOrDefault("")

    fun write(name: String, value: String) {
        if (value.isBlank()) { prefs.edit().remove(name).apply(); return }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        prefs.edit().putString(name, Base64.encodeToString(cipher.iv + cipher.doFinal(value.trim().toByteArray()), Base64.NO_WRAP)).apply()
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true).build())
        return generator.generateKey()
    }
}

object MusicRecognitionService {
    private const val USER_AGENT = "NexusMusic/1.0.0 (https://github.com/Cysarnujon/music-player-android)"
    @Volatile private var lastMbRequest = 0L

    suspend fun identify(context: Context, uri: Uri, appKey: String, userKey: String): MusicRecognitionSuggestion =
        withContext(Dispatchers.IO) {
            require(appKey.isNotBlank()) { "Informe a chave de aplicação AcoustID." }
            val file = File.createTempFile("nexus_fp_", ".audio", context.cacheDir)
            try {
                context.contentResolver.openInputStream(uri)?.use { input -> file.outputStream().use(input::copyTo) }
                    ?: error("Não foi possível abrir o áudio.")
                val fpResult = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use {
                    Fpcalc.calc(FpcalcParams(targetFd = it.fd, gMaxDuration = 120))
                }
                fpResult.errorMessage?.takeIf(String::isNotBlank)?.let { error(it) }
                val fingerprint = fpResult.fingerprint?.takeIf(String::isNotBlank)
                    ?: error("O aparelho não conseguiu gerar a impressão digital.")
                val duration = (fpResult.sourceDurationMs / 1000L).coerceAtLeast(1L)
                val lookup = acoustIdLookup(appKey, userKey, duration, fingerprint)
                val result = lookup.optJSONArray("results")?.optJSONObject(0)
                    ?: error("Nenhuma correspondência encontrada para esta música.")
                val recording = result.optJSONArray("recordings")?.optJSONObject(0)
                    ?: error("A faixa foi localizada, mas não há metadados disponíveis.")
                val recordingId = recording.optString("id").takeIf(String::isNotBlank)
                    ?: error("A base não retornou o identificador da gravação.")

                synchronized(this) {
                    val wait = 1100L - (System.currentTimeMillis() - lastMbRequest)
                    if (wait > 0) Thread.sleep(wait)
                    lastMbRequest = System.currentTimeMillis()
                }
                val mbUrl = "https://musicbrainz.org/ws/2/recording/$recordingId?inc=" +
                    enc("artists+releases+artist-credits+tags+work-rels") + "&fmt=json"
                val mb = getJson(mbUrl, mapOf("User-Agent" to USER_AGENT))
                val releases = mb.optJSONArray("releases") ?: JSONArray()
                val acoustReleaseId = recording.optJSONArray("releases")?.optJSONObject(0)?.optString("id").orEmpty()
                val release = (0 until releases.length()).mapNotNull { releases.optJSONObject(it) }
                    .firstOrNull { it.optString("id") == acoustReleaseId } ?: releases.optJSONObject(0)
                val releaseId = release?.optString("id").orEmpty()
                val medium = release?.optJSONArray("media")?.optJSONObject(0)
                val trackList = medium?.optJSONArray("tracks")
                val matchedTrack = trackList?.let { list ->
                    (0 until list.length()).mapNotNull { list.optJSONObject(it) }
                        .firstOrNull { it.optJSONObject("recording")?.optString("id") == recordingId }
                        ?: list.optJSONObject(0)
                }
                val tags = mb.optJSONArray("tags")
                val genre = tags?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }
                    .maxByOrNull { it.optInt("count", 0) }?.optString("name").orEmpty() }.orEmpty()
                val composer = mb.optJSONArray("relations")?.let { a ->
                    (0 until a.length()).mapNotNull { a.optJSONObject(it) }
                        .filter { it.optString("type").contains("composer", true) }
                        .mapNotNull { it.optJSONObject("artist")?.optString("name")?.takeIf(String::isNotBlank) }
                        .distinct().joinToString(", ")
                }.orEmpty()
                MusicRecognitionSuggestion(
                    title = mb.optString("title").ifBlank { recording.optString("title") },
                    artist = credit(mb.optJSONArray("artist-credit")).ifBlank { credit(recording.optJSONArray("artists")) },
                    album = release?.optString("title").orEmpty(),
                    year = release?.optString("date").orEmpty().take(4),
                    genre = genre,
                    albumArtist = release?.let { credit(it.optJSONArray("artist-credit")) }.orEmpty(),
                    composer = composer,
                    track = matchedTrack?.optString("number").orEmpty(),
                    trackTotal = medium?.optInt("track-count", 0)?.takeIf { it > 0 }?.toString().orEmpty(),
                    score = result.optDouble("score", 0.0),
                    cover = if (releaseId.isBlank()) null else getCover(releaseId)
                )
            } finally { file.delete() }
        }

    private fun acoustIdLookup(appKey: String, userKey: String, duration: Long, fingerprint: String): JSONObject {
        val c = URL("https://api.acoustid.org/v2/lookup").openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"; c.connectTimeout = 15000; c.readTimeout = 20000; c.doOutput = true
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("Acoustid-App-Key", appKey)
            if (userKey.isNotBlank()) c.setRequestProperty("Acoustid-User-Key", userKey)
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            val body = listOf(
                "client" to appKey,
                "duration" to duration.toString(),
                "fingerprint" to fingerprint,
                "meta" to "recordings+releases",
                "format" to "json"
            ).joinToString("&") { "${enc(it.first)}=${enc(it.second)}" }
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code == 429) error("Limite de consultas atingido. Aguarde um pouco.")
            if (code !in 200..299) {
                val detail = runCatching {
                    val errorJson = JSONObject(text)
                    errorJson.optJSONObject("error")?.let { err ->
                        listOf(err.optString("message"), err.optString("type"), err.optString("reason"))
                            .filter { it.isNotBlank() }.distinct().joinToString(": ")
                    }?.takeIf { it.isNotBlank() }
                }.getOrNull()
                error("AcoustID respondeu com HTTP $code" + (detail?.let { ": $it" } ?: "."))
            }
            val json = JSONObject(text)
            if (json.optString("status") != "ok") {
                val apiError = json.optJSONObject("error")
                if (apiError?.optInt("code") == 21) error("O AcoustID exige a chave pessoal. Preencha esse campo.")
                error(apiError?.optString("message") ?: "Falha na consulta AcoustID.")
            }
            return json
        } finally { c.disconnect() }
    }

    private fun getJson(url: String, headers: Map<String, String>): JSONObject {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15000; c.readTimeout = 20000
            c.setRequestProperty("Accept", "application/json")
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (c.responseCode !in 200..299) error("MusicBrainz respondeu com HTTP ${c.responseCode}.")
            return JSONObject(c.inputStream.bufferedReader().use { it.readText() })
        } finally { c.disconnect() }
    }

    private fun getCover(id: String): Bitmap? = runCatching {
        val c = URL("https://coverartarchive.org/release/$id/front-250").openConnection() as HttpURLConnection
        try { c.connectTimeout = 10000; c.readTimeout = 15000; c.instanceFollowRedirects = true; c.inputStream.use(BitmapFactory::decodeStream) }
        finally { c.disconnect() }
    }.getOrNull()

    private fun credit(a: JSONArray?): String {
        if (a == null) return ""
        val b = StringBuilder()
        for (i in 0 until a.length()) {
            val item = a.opt(i)
            if (item is JSONObject) {
                b.append(item.optJSONObject("artist")?.optString("name").orEmpty().ifBlank { item.optString("name") })
                b.append(item.optString("joinphrase"))
            } else if (item is String) b.append(item)
        }
        return b.toString().trim()
    }
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
}
