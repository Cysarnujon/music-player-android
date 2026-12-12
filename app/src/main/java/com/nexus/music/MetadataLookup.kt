package com.nexus.music

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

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
    suspend fun search(title: String, artist: String): List<MetadataSuggestion> =
        withContext(Dispatchers.IO) {
            val results = mutableListOf<MetadataSuggestion>()
            runCatching { results += searchDeezer(title, artist) }
            runCatching { results += searchItunes(title, artist) }
            results.map { suggestion ->
                val bitmap = suggestion.coverUrl.takeIf { it.isNotBlank() }?.let { downloadCover(it) }
                suggestion.copy(cover = bitmap)
            }
        }

    private fun searchDeezer(title: String, artist: String): List<MetadataSuggestion> {
        val query = URLEncoder.encode("$artist $title".trim(), "UTF-8")
        val json = JSONObject(getText("https://api.deezer.com/search?q=$query&limit=3&order=RANKING"))
        val data = json.optJSONArray("data") ?: return emptyList()
        val albumDetails = mutableMapOf<Long, Pair<String, String>>()
        return (0 until data.length()).mapNotNull { index ->
            val item = data.optJSONObject(index) ?: return@mapNotNull null
            val album = item.optJSONObject("album") ?: return@mapNotNull null
            val albumId = album.optLong("id")
            val (year, genre) = albumDetails.getOrPut(albumId) {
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
            setRequestProperty("User-Agent", "NexusMusic/1.0")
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
            setRequestProperty("User-Agent", "NexusMusic/1.0")
        }
        try {
            check(connection.responseCode in 200..299) { "HTTP ${connection.responseCode}" }
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }
}
