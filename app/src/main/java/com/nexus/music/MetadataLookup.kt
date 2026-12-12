package com.nexus.music

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer

data class MetadataSuggestion(
    val source: String,
    val title: String,
    val artist: String,
    val album: String,
    val year: String,
    val genre: String,
    val coverUrl: String,
    val durationSeconds: Long,
    val cover: Bitmap? = null
)

/**
 * Keyless catalog lookup (Deezer + iTunes Search) used to suggest tag values
 * for files in the metadata editor. Suggestions are only previews: the user
 * picks a candidate and the editor fields are filled for review before saving.
 */
object MetadataLookupService {
    // Process-lifetime caches: batch organizer runs reuse the same artists
    // and albums across many tracks, so each is resolved only once.
    private val artistGenreCache = mutableMapOf<String, String?>()
    private val albumDetailsCache = mutableMapOf<Long, Pair<String, String>>()
    suspend fun search(title: String, artist: String, includeItunesFallback: Boolean = true): List<MetadataSuggestion> =
        withContext(Dispatchers.IO) {
            val results = mutableListOf<MetadataSuggestion>()
            runCatching { results += searchDeezer(title, artist) }
            if (includeItunesFallback) runCatching { results += searchItunes(title, artist) }
            // Catalog genres are broad ("Brazilian Music", "Brazilian", "Latin").
            // When the suggested genre is generic/blank, recognize the style
            // from the artist instead: curated Brazilian overrides first, then
            // the artist's own MusicBrainz genres.
            var musicBrainzCalls = 0
            fun genreForArtist(artistName: String): String? {
                val key = normalizeName(artistName)
                if (artistGenreCache.containsKey(key)) return artistGenreCache[key]
                val genre = run {
                    if (musicBrainzCalls > 0) Thread.sleep(1100L)
                    musicBrainzCalls++
                    runCatching { musicBrainzArtistGenre(artistName) }.getOrNull()
                }
                artistGenreCache[key] = genre
                return genre
            }
            val enriched = results.map { suggestion ->
                // Curated artist knowledge always wins; MusicBrainz only
                // replaces broad/generic catalog genres.
                val artistGenre = curatedArtistGenres[normalizeName(suggestion.artist)]
                    ?: if (isGenericGenre(suggestion.genre)) genreForArtist(suggestion.artist) else null
                if (artistGenre != null) suggestion.copy(genre = artistGenre) else suggestion
            }
            enriched.map { suggestion ->
                val bitmap = suggestion.coverUrl.takeIf { it.isNotBlank() }?.let { downloadCover(it) }
                suggestion.copy(cover = bitmap)
            }
        }

    internal fun normalizeName(value: String): String =
        Normalizer.normalize(value.lowercase().trim(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("\\s+"), " ")

    private val genericGenreTags = setOf(
        "brazilian music", "brazilian", "brazil", "latin", "latin music",
        "world", "world music", "popular", "music of brazil",
        "musica brasileira", "musica latina", "latina", "brasileira", "brasil",
        "internacional", "musica internacional"
    )

    internal fun isGenericGenre(genre: String): Boolean {
        if (genre.isBlank()) return true
        val normalized = normalizeName(genre)
        return normalized in genericGenreTags ||
            normalized.contains("brazil") || normalized.contains("brasileir") ||
            normalized.contains("latina") || normalized == "latin"
    }

    internal val curatedArtistGenres = mapOf(
        "gusttavo lima" to "Sertanejo",
        "henrique e juliano" to "Sertanejo",
        "marilia mendonca" to "Sertanejo",
        "maiara e maraisa" to "Sertanejo",
        "ze neto e cristiano" to "Sertanejo",
        "jorge e mateus" to "Sertanejo",
        "fernando e sorocaba" to "Sertanejo",
        "cristiano araujo" to "Sertanejo",
        "hugo e guilherme" to "Sertanejo",
        "mari fernandez" to "Sertanejo",
        "naiara azevedo" to "Sertanejo",
        "wesley safadao" to "Forró",
        "xand aviao" to "Forró",
        "avioes do forro" to "Forró",
        "joao gomes" to "Piseiro",
        "tarcisio do acordeon" to "Piseiro",
        "chico buarque" to "MPB",
        "gilberto gil" to "MPB",
        "caetano veloso" to "MPB",
        "milton nascimento" to "MPB",
        "ivan lins" to "MPB",
        "tom jobim" to "Bossa Nova",
        "joao gilberto" to "Bossa Nova",
        "zeca pagodinho" to "Samba",
        "martinho da vila" to "Samba",
        "beth carvalho" to "Samba",
        "alcione" to "Samba",
        "thiaguinho" to "Pagode",
        "ferrugem" to "Pagode",
        "sorriso maroto" to "Pagode",
        "ivete sangalo" to "Axé",
        "bell marques" to "Axé",
        "emicida" to "Rap",
        "djonga" to "Rap",
        "racionais mcs" to "Rap",
        "matue" to "Trap",
        "orochi" to "Trap",
        "veigh" to "Trap",
        "luisa sonza" to "Pop",
        "iza" to "Pop",
        "pablo vittar" to "Pop",
        "titas" to "Rock brasileiro",
        "paralamas do sucesso" to "Rock brasileiro",
        "skank" to "Rock brasileiro",
        "legiao urbana" to "Rock brasileiro",
        "aline barros" to "Gospel",
        "fernanda brum" to "Gospel",
        "alok" to "Eletrônica",
        "vintage culture" to "Eletrônica"
    )

    private val genreTagLabels = mapOf(
        "sertanejo" to "Sertanejo",
        "sertanejo universitario" to "Sertanejo",
        "forro" to "Forró",
        "piseiro" to "Piseiro",
        "pagode" to "Pagode",
        "samba" to "Samba",
        "mpb" to "MPB",
        "bossa nova" to "Bossa Nova",
        "axe" to "Axé",
        "funk carioca" to "Funk",
        "brazilian funk" to "Funk",
        "funk" to "Funk",
        "brazilian hip hop" to "Rap",
        "hip hop" to "Hip Hop",
        "rap" to "Rap",
        "trap" to "Trap",
        "gospel" to "Gospel",
        "christian" to "Gospel",
        "electronic" to "Eletrônica",
        "electronica" to "Eletrônica",
        "rock brasileiro" to "Rock brasileiro",
        "indie" to "Indie",
        "pop" to "Pop",
        "romantic" to "Romântico"
    )

    internal fun musicBrainzArtistGenre(artist: String): String? {
        val query = URLEncoder.encode("artist:\"$artist\"", "UTF-8")
        val json = JSONObject(getText("https://musicbrainz.org/ws/2/artist/?query=$query&fmt=json&limit=1"))
        val artists = json.optJSONArray("artists") ?: return null
        val first = artists.optJSONObject(0) ?: return null
        if (first.optInt("score", 0) < 85) return null
        val genres = first.optJSONArray("genres") ?: return null
        for (index in 0 until genres.length()) {
            val name = genres.optJSONObject(index)?.optString("name")?.trim().orEmpty()
            if (name.isBlank()) continue
            val normalized = normalizeName(name)
            if (normalized in genericGenreTags) continue
            return genreTagLabels[normalized] ?: name.replaceFirstChar { it.uppercase() }
        }
        return null
    }

    private fun searchDeezer(title: String, artist: String): List<MetadataSuggestion> {
        val query = URLEncoder.encode("$artist $title".trim(), "UTF-8")
        val json = JSONObject(getText("https://api.deezer.com/search?q=$query&limit=3&order=RANKING"))
        val data = json.optJSONArray("data") ?: return emptyList()
        return (0 until data.length()).mapNotNull { index ->
            val item = data.optJSONObject(index) ?: return@mapNotNull null
            val album = item.optJSONObject("album") ?: return@mapNotNull null
            val albumId = album.optLong("id")
            val (year, genre) = albumDetailsCache.getOrPut(albumId) {
                runCatching {
                    val details = JSONObject(getText("https://api.deezer.com/album/$albumId"))
                    val releaseYear = details.optString("release_date").take(4)
                    val genreName = details.optJSONArray("genres")
                        ?.optJSONObject(0)?.optString("name").orEmpty()
                    releaseYear to genreName
                }.getOrDefault("" to "")
            }
            MetadataSuggestion(
                source = "Deezer",
                title = item.optString("title"),
                artist = item.optJSONObject("artist")?.optString("name").orEmpty(),
                album = album.optString("title"),
                year = year,
                genre = genre,
                coverUrl = album.optString("cover_big").ifBlank { album.optString("cover_medium") },
                durationSeconds = item.optLong("duration")
            )
        }
    }

    private fun searchItunes(title: String, artist: String): List<MetadataSuggestion> {
        val term = URLEncoder.encode("$artist $title".trim(), "UTF-8")
        val json = JSONObject(getText("https://itunes.apple.com/search?term=$term&entity=song&limit=3&country=BR"))
        val results = json.optJSONArray("results") ?: return emptyList()
        return (0 until results.length()).mapNotNull { index ->
            val item = results.optJSONObject(index) ?: return@mapNotNull null
            MetadataSuggestion(
                source = "iTunes",
                title = item.optString("trackName"),
                artist = item.optString("artistName"),
                album = item.optString("collectionName"),
                year = item.optString("releaseDate").take(4),
                genre = item.optString("primaryGenreName"),
                coverUrl = item.optString("artworkUrl100").replace("100x100bb.jpg", "600x600bb.jpg"),
                durationSeconds = item.optLong("trackTimeMillis") / 1000L
            )
        }
    }

    private fun downloadCover(url: String): Bitmap? = runCatching {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("User-Agent", "NexusMusic/1.0 (+https://github.com/Cysarnujon/music-player-android)")
        }
        try {
            if (connection.responseCode !in 200..299) return@runCatching null
            connection.inputStream.use { BitmapFactory.decodeStream(it) }
        } finally {
            connection.disconnect()
        }
    }.getOrNull()

    private fun getText(url: String): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("User-Agent", "NexusMusic/1.0 (+https://github.com/Cysarnujon/music-player-android)")
        }
        try {
            check(connection.responseCode in 200..299) { "HTTP ${connection.responseCode}" }
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }
}

data class AiProposedTags(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val year: String = "",
    val genre: String = ""
)

/**
 * On-demand AI metadata analysis via any OpenAI-compatible chat-completions
 * endpoint (OpenAI, Gemini's OpenAI-compatible endpoint, OpenRouter...).
 * The user supplies their own API key in the app; nothing runs in the
 * background — batches are only sent when the user taps the button, and
 * results come back as reviewable suggestions, never auto-applied.
 */
object AiMetadataAnalyzer {
    suspend fun analyze(
        baseUrl: String,
        apiKey: String,
        model: String,
        tracks: List<MusicTrack>,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false }
    ): Map<Long, AiProposedTags> = withContext(Dispatchers.IO) {
        val results = mutableMapOf<Long, AiProposedTags>()
        val batches = tracks.chunked(40)
        batches.forEachIndexed { index, batch ->
            if (isCancelled()) return@withContext results
            onProgress(index + 1, batches.size)
            runCatching { requestBatch(baseUrl, apiKey, model, batch) }
                .onSuccess { results.putAll(it) }
            if (index < batches.lastIndex) kotlinx.coroutines.delay(600L)
        }
        results
    }

    private fun requestBatch(
        baseUrl: String,
        apiKey: String,
        model: String,
        batch: List<MusicTrack>
    ): Map<Long, AiProposedTags> {
        val tracksJson = org.json.JSONArray().apply {
            batch.forEach { track ->
                put(JSONObject().apply {
                    put("id", track.id)
                    put("title", track.title)
                    put("artist", track.artist)
                    put("album", track.album)
                    put("year", if (track.year > 0) track.year.toString() else "")
                    put("genre", track.genre)
                })
            }
        }
        val systemPrompt = "Você é um organizador de metadados musicais. " +
            "Receberá um array JSON de faixas com id, title, artist, album, year e genre atuais (podem estar vazios, genéricos ou sujos). " +
            "Para cada faixa, devolva as melhores correções possíveis usando seu conhecimento sobre os artistas. " +
            "Regras: genre deve ser o estilo específico do artista em português (ex.: Sertanejo, Pagode, Forró, MPB, Samba, Trap, Funk, Gospel, Axé, Pop, Rock); " +
            "normalize o nome do artista (caixa correta, sem partes de feat.); " +
            "limpe títulos removendo sufixos promocionais (Official Video/Audio, clipe oficial) e prefixos numéricos; " +
            "preencha year apenas se tiver confiança razoável, senão deixe vazio. " +
            "Responda SOMENTE com um array JSON (sem texto antes ou depois), um objeto por faixa com as chaves id, title, artist, album, year, genre. " +
            "Campos que não devem mudar podem vir vazios."
        val payload = JSONObject().apply {
            put("model", model)
            put("temperature", 0.2)
            put(
                "messages", org.json.JSONArray()
                    .put(JSONObject().apply { put("role", "system"); put("content", systemPrompt) })
                    .put(JSONObject().apply { put("role", "user"); put("content", tracksJson.toString()) })
            )
        }
        val endpoint = baseUrl.trim().trimEnd('/')
        val url = if (endpoint.endsWith("/chat/completions")) endpoint else "$endpoint/chat/completions"
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 90000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Authorization", "Bearer $apiKey")
            setRequestProperty("User-Agent", "NexusMusic/1.0 (+https://github.com/Cysarnujon/music-player-android)")
        }
        try {
            connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val responseText = if (connection.responseCode in 200..299) {
                connection.inputStream.bufferedReader().use { it.readText() }
            } else {
                val errorBody = runCatching { connection.errorStream?.bufferedReader()?.use { it.readText() } }.getOrNull().orEmpty()
                error("HTTP ${connection.responseCode}: ${errorBody.take(300)}")
            }
            val content = JSONObject(responseText)
                .optJSONArray("choices")?.optJSONObject(0)
                ?.optJSONObject("message")?.optString("content").orEmpty()
            val start = content.indexOf('[')
            val end = content.lastIndexOf(']')
            require(start >= 0 && end > start) { "Resposta da IA sem lista JSON." }
            val items = org.json.JSONArray(content.substring(start, end + 1))
            val results = mutableMapOf<Long, AiProposedTags>()
            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i) ?: continue
                val id = item.optLong("id")
                if (id == 0L) continue
                val year = item.optString("year").trim().takeIf { it.matches(Regex("\\d{4}")) } ?: ""
                results[id] = AiProposedTags(
                    title = item.optString("title").trim(),
                    artist = item.optString("artist").trim(),
                    album = item.optString("album").trim(),
                    year = year,
                    genre = item.optString("genre").trim()
                )
            }
            return results
        } finally {
            connection.disconnect()
        }
    }
}
