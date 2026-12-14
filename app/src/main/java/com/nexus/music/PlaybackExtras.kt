package com.nexus.music

import android.content.Context
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import java.io.File
import android.provider.OpenableColumns
import android.util.LruCache
import kotlin.math.pow
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

private const val EXTRAS_PREFS = "nexus_music_extras"
private val ExtrasBackground = Color(0xFF0B0D12)
private val ExtrasSurface = Color(0xFF171A22)
private val ExtrasAccent = Color(0xFFB6F36B)
private val ExtrasMuted = Color(0xFF9298A5)

data class PlaybackHistoryEntry(
    val trackId: Long,
    val title: String,
    val artist: String,
    val album: String,
    val playedAt: Long
)

object PlaybackHistoryStore {
    // Serializes read-modify-write cycles so concurrent calls (e.g. rapid skips)
    // cannot lose entries when recording moves off the main thread.
    private val mutex = Mutex()

    fun entries(context: Context): List<PlaybackHistoryEntry> {
        val raw = context.getSharedPreferences(EXTRAS_PREFS, Context.MODE_PRIVATE)
            .getString("history", null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                PlaybackHistoryEntry(
                    trackId = item.optLong("id"),
                    title = item.optString("title"),
                    artist = item.optString("artist"),
                    album = item.optString("album"),
                    playedAt = item.optLong("playedAt")
                )
            }
        }.getOrDefault(emptyList())
    }

    fun record(context: Context, track: MusicTrack) {
        val updated = (listOf(
            PlaybackHistoryEntry(track.id, track.title, track.artist, track.album, System.currentTimeMillis())
        ) + entries(context)).take(1000)
        val array = JSONArray()
        updated.forEach { entry ->
            array.put(JSONObject().apply {
                put("id", entry.trackId)
                put("title", entry.title)
                put("artist", entry.artist)
                put("album", entry.album)
                put("playedAt", entry.playedAt)
            })
        }
        context.getSharedPreferences(EXTRAS_PREFS, Context.MODE_PRIVATE)
            .edit().putString("history", array.toString()).apply()
    }

    /**
     * Records [track] and returns the updated history. Parses and rewrites the
     * stored JSON (up to 1000 entries) on IO under [mutex]; callers on the main
     * thread previously paid that cost on every track change.
     */
    suspend fun recordAndGet(context: Context, track: MusicTrack): List<PlaybackHistoryEntry> =
        mutex.withLock {
            withContext(Dispatchers.IO) {
                record(context, track)
                entries(context)
            }
        }

    fun clear(context: Context) {
        context.getSharedPreferences(EXTRAS_PREFS, Context.MODE_PRIVATE)
            .edit().remove("history").apply()
    }
}

object ReplayGainReader {
    private val cache = LruCache<Long, Float>(512)

    suspend fun volume(context: Context, track: MusicTrack): Float =
        volumeFor(context, track.id, track.uri)

    suspend fun volumeFor(context: Context, trackId: Long, uri: android.net.Uri): Float = withContext(Dispatchers.IO) {
        cache.get(trackId)?.let { return@withContext it }
        val extension = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0)?.substringAfterLast('.', "mp3") else "mp3"
            } ?: "mp3"
        }.getOrDefault("mp3").takeIf { it.matches(Regex("[A-Za-z0-9]{2,5}")) } ?: "mp3"
        val temp = runCatching { File.createTempFile("nexus-gain-", ".$extension", context.cacheDir) }.getOrNull()
            ?: return@withContext 1f
        val result = try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                temp.outputStream().use { output -> input.copyTo(output) }
            } ?: return@withContext 1f
            runCatching {
                val raw = AudioFileIO.read(temp).tag?.getFirst("REPLAYGAIN_TRACK_GAIN").orEmpty()
                val db = Regex("-?\\d+(?:\\.\\d+)?").find(raw)?.value?.toDoubleOrNull()
                db?.let { 10.0.pow(it / 20.0).toFloat().coerceIn(0.5f, 1f) } ?: 1f
            }.getOrDefault(1f)
        } finally {
            temp.delete()
        }
        cache.put(trackId, result)
        result
    }

    /** True only when a parseable REPLAYGAIN_TRACK_GAIN tag is readable; the
     *  gain factor alone (1f) cannot distinguish no-tag from a 0dB/+dB tag. */
    suspend fun hasReadableGain(context: Context, track: MusicTrack): Boolean = withContext(Dispatchers.IO) {
        val extension = runCatching {
            context.contentResolver.query(track.uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0)?.substringAfterLast('.', "mp3") else "mp3"
            } ?: "mp3"
        }.getOrDefault("mp3").takeIf { it.matches(Regex("[A-Za-z0-9]{2,5}")) } ?: "mp3"
        val temp = runCatching { File.createTempFile("nexus-gain-check-", ".$extension", context.cacheDir) }.getOrNull()
            ?: return@withContext false
        try {
            context.contentResolver.openInputStream(track.uri)?.use { input -> temp.outputStream().use { output -> input.copyTo(output) } }
                ?: return@withContext false
            runCatching {
                val raw = AudioFileIO.read(temp).tag?.getFirst("REPLAYGAIN_TRACK_GAIN").orEmpty()
                Regex("-?\\d+(?:\\.\\d+)?").find(raw)?.value?.toDoubleOrNull() != null
            }.getOrDefault(false)
        } finally {
            temp.delete()
        }
    }
}

data class LyricLine(val timeMs: Long?, val text: String)

object LyricsRepository {
    private fun preferences(context: Context) =
        context.getSharedPreferences(EXTRAS_PREFS, Context.MODE_PRIVATE)

    fun saved(context: Context, trackId: Long): String? =
        preferences(context).getString("lyrics_$trackId", null)

    fun save(context: Context, trackId: Long, lyrics: String) {
        preferences(context).edit().putString("lyrics_$trackId", lyrics).apply()
    }

    suspend fun loadEmbedded(context: Context, track: MusicTrack): String? = withContext(Dispatchers.IO) {
        // Jaudiotagger picks the parser by file extension: a generic suffix
        // (the previous ".audio") made AudioFileIO.read always fail, so the
        // embedded lyrics never loaded. Sniff the real container from the
        // first bytes (same helper as the metadata editor), fall back to the
        // resolver MIME type, then to "mp3".
        val buffered = context.contentResolver.openInputStream(track.uri)?.buffered()
            ?: return@withContext null
        buffered.use { input ->
            val header = ByteArray(128)
            input.mark(128)
            var read = 0
            while (read < header.size) {
                val count = input.read(header, read, header.size - read)
                if (count == -1) break
                read += count
            }
            input.reset()
            val extension = sniffAudioExtension(header)
                ?: when (context.contentResolver.getType(track.uri)) {
                    "audio/flac", "audio/x-flac" -> "flac"
                    "audio/mp4", "audio/x-m4a" -> "m4a"
                    "audio/ogg" -> "ogg"
                    "audio/opus" -> "opus"
                    "audio/wav", "audio/x-wav" -> "wav"
                    else -> "mp3"
                }
            val temp = runCatching { File.createTempFile("nexus-lyrics-", ".$extension", context.cacheDir) }.getOrNull()
                ?: return@withContext null
            try {
                temp.outputStream().use { output -> input.copyTo(output) }
                runCatching {
                    AudioFileIO.read(temp).tag?.getFirst(FieldKey.LYRICS)?.takeIf { it.isNotBlank() }
                }.getOrNull()
            } finally {
                temp.delete()
            }
        }
    }

    suspend fun searchOnline(track: MusicTrack): String? = withContext(Dispatchers.IO) {
        val connection = runCatching {
            val title = URLEncoder.encode(track.title, "UTF-8")
            val artist = URLEncoder.encode(track.artist, "UTF-8")
            val duration = (track.duration / 1000L).coerceAtLeast(1L)
            URL("https://lrclib.net/api/get?track_name=$title&artist_name=$artist&duration=$duration")
                .openConnection() as HttpURLConnection
        }.getOrNull() ?: return@withContext null
        try {
            connection.connectTimeout = 7000
            connection.readTimeout = 7000
            connection.requestMethod = "GET"
            connection.setRequestProperty("User-Agent", "NexusMusic/1.0")
            if (connection.responseCode !in 200..299) return@withContext null
            val response = connection.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(response)
            (json.optString("syncedLyrics").takeIf { it.isNotBlank() }
                ?: json.optString("plainLyrics").takeIf { it.isNotBlank() })
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    fun parse(raw: String): List<LyricLine> {
        val timestamp = Regex("\\[(\\d{1,2}):(\\d{2})(?:[.:](\\d{1,3}))?]")
        return raw.lineSequence().flatMap { line ->
            val matches = timestamp.findAll(line).toList()
            val text = timestamp.replace(line, "").trim()
            if (matches.isEmpty()) {
                sequenceOf(LyricLine(null, line.trim())).filter { it.text.isNotBlank() }
            } else {
                matches.asSequence().map { match ->
                    val minutes = match.groupValues[1].toLongOrNull() ?: 0L
                    val seconds = match.groupValues[2].toLongOrNull() ?: 0L
                    val fractionText = match.groupValues[3]
                    val fraction = when (fractionText.length) {
                        1 -> (fractionText.toLongOrNull() ?: 0L) * 100L
                        2 -> (fractionText.toLongOrNull() ?: 0L) * 10L
                        else -> fractionText.toLongOrNull() ?: 0L
                    }
                    LyricLine((minutes * 60_000L) + (seconds * 1000L) + fraction, text)
                }.filter { it.text.isNotBlank() }
            }
        }.toList().sortedBy { it.timeMs ?: Long.MAX_VALUE }
    }
}

@Composable
fun LyricsScreen(
    track: MusicTrack,
    position: Long,
    modifier: Modifier = Modifier,
    onBack: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var rawLyrics by remember(track.id) { mutableStateOf<String?>(null) }
    var loading by remember(track.id) { mutableStateOf(true) }
    var searching by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val lines = remember(rawLyrics) { rawLyrics?.let(LyricsRepository::parse).orEmpty() }
    val listState = rememberLazyListState()
    LaunchedEffect(track.id) {
        loading = true
        rawLyrics = LyricsRepository.saved(context, track.id)
            ?: LyricsRepository.loadEmbedded(context, track)
        loading = false
    }
    val activeIndex = remember(lines, position) {
        lines.indexOfLast { it.timeMs != null && it.timeMs <= position }.coerceAtLeast(0)
    }
    LaunchedEffect(activeIndex, lines.size) {
        if (lines.isNotEmpty() && activeIndex < lines.size) {
            listState.animateScrollToItem((activeIndex - 3).coerceAtLeast(0))
        }
    }
    Column(modifier.fillMaxSize().background(ExtrasBackground).padding(horizontal = 18.dp)) {
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Rounded.MusicNote, "Voltar", tint = ExtrasAccent) }
            Column(Modifier.weight(1f)) {
                Text("LETRAS", color = ExtrasMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Text(track.title, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(track.artist, color = ExtrasMuted, fontSize = 12.sp, maxLines = 1)
            }
            IconButton(
                enabled = !searching,
                onClick = { searching = true; message = null }
            ) { Icon(Icons.Rounded.CloudDownload, "Buscar letras online", tint = ExtrasAccent) }
        }
        Spacer(Modifier.height(12.dp))
        if (searching) {
            LaunchedEffect(track.id, searching) {
                val found = LyricsRepository.searchOnline(track)
                if (found != null) {
                    LyricsRepository.save(context, track.id, found)
                    rawLyrics = found
                    message = "Letra encontrada e salva neste aparelho."
                } else message = "Nenhuma letra encontrada para esta música."
                searching = false
            }
        }
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = ExtrasAccent)
            }
            lines.isEmpty() -> Column(
                Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text("Ainda não há letras para esta música.", color = Color.White, textAlign = TextAlign.Center)
                Spacer(Modifier.height(8.dp))
                Text("Você pode procurar uma letra sincronizada online.", color = ExtrasMuted, fontSize = 12.sp, textAlign = TextAlign.Center)
                Button(onClick = { searching = true }, enabled = !searching) { Text(if (searching) "Buscando..." else "Buscar letras") }
                message?.let { Text(it, color = ExtrasMuted, fontSize = 11.sp, textAlign = TextAlign.Center) }
            }
            else -> {
                message?.let { Text(it, color = ExtrasMuted, fontSize = 11.sp) }
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    itemsIndexed(lines) { index, line ->
                        Text(
                            line.text,
                            color = if (index == activeIndex) ExtrasAccent else Color.White.copy(alpha = 0.48f),
                            fontSize = if (index == activeIndex) 21.sp else 17.sp,
                            fontWeight = if (index == activeIndex) FontWeight.Bold else FontWeight.Medium,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun PlaybackStatsScreen(
    modifier: Modifier = Modifier,
    entries: List<PlaybackHistoryEntry>,
    onClear: () -> Unit,
    tracks: List<MusicTrack> = emptyList(),
    onPlayTrack: (MusicTrack, List<MusicTrack>) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val tracksById = remember(tracks) { tracks.associateBy { it.id } }
    fun onEntryClick(entry: PlaybackHistoryEntry) {
        val track = tracksById[entry.trackId]
        if (track != null) onPlayTrack(track, tracks)
        else Toast.makeText(context, "Faixa não encontrada", Toast.LENGTH_SHORT).show()
    }
    val topTracks = remember(entries) {
        entries.groupBy { it.trackId }.map { (_, plays) -> plays.first() to plays.size }
            .sortedByDescending { it.second }.take(10)
    }
    Column(modifier.fillMaxSize().background(ExtrasBackground).padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("HISTÓRICO", color = ExtrasMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Text("Estatísticas", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
            }
            TextButton(onClick = onClear, enabled = entries.isNotEmpty()) { Text("Limpar", color = ExtrasAccent) }
        }
        Spacer(Modifier.height(12.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatCard("Reproduções", entries.size.toString(), Modifier.weight(1f))
                    StatCard("Faixas únicas", entries.map { it.trackId }.distinct().size.toString(), Modifier.weight(1f))
                }
            }
            item {
                Text("Mais reproduzidas", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
            if (topTracks.isEmpty()) {
                item { Text("Seu histórico aparecerá aqui conforme você ouvir músicas.", color = ExtrasMuted, fontSize = 12.sp) }
            } else {
                items(topTracks) { (entry, count) ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(ExtrasSurface)
                            .clickable(role = Role.Button, onClickLabel = "Reproduzir ${entry.title}") { onEntryClick(entry) }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(entry.title, color = Color.White, fontWeight = FontWeight.Medium, maxLines = 1)
                            Text(entry.artist, color = ExtrasMuted, fontSize = 11.sp, maxLines = 1)
                        }
                        Text("$count vezes", color = ExtrasAccent, fontSize = 11.sp)
                    }
                }
            }
            item { Text("Tocadas recentemente", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
            items(entries.take(30)) { entry ->
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(ExtrasSurface)
                        .clickable(role = Role.Button, onClickLabel = "Reproduzir ${entry.title}") { onEntryClick(entry) }
                        .padding(11.dp)
                ) {
                    Text(entry.title, color = Color.White, fontSize = 13.sp, maxLines = 1)
                    Text("${entry.artist} · ${entry.album}", color = ExtrasMuted, fontSize = 10.sp, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(ExtrasSurface).padding(14.dp)) {
        Text(value, color = ExtrasAccent, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text(label, color = ExtrasMuted, fontSize = 11.sp)
    }
}
