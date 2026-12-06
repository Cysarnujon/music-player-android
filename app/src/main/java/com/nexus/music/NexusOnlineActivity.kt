package com.nexus.music

import android.content.ComponentName
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executor

private val OnlineBg = Color(0xFF0B0D12)
private val OnlineCard = Color(0xFF171A22)
private val OnlineGreen = Color(0xFFB6F36B)
private val OnlineGray = Color(0xFF9298A5)

private data class OnlineResult(
    val id: String,
    val title: String,
    val creator: String
)

class NexusOnlineActivity : ComponentActivity() {
    private var controller: MediaController? = null
    private var future: com.google.common.util.concurrent.ListenableFuture<MediaController>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pending = MediaController.Builder(
            this, SessionToken(this, ComponentName(this, MusicPlaybackService::class.java))
        ).buildAsync()
        future = pending
        pending.addListener({ runCatching { controller = pending.get() } }, Executor { it.run() })
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                background = OnlineBg, surface = OnlineCard, primary = OnlineGreen,
                onPrimary = Color(0xFF10130B), onBackground = Color.White, onSurface = Color.White
            )) {
                OnlineScreen(
                    onBack = { finish() },
                    onPlay = { item ->
                        lifecycleScope.launch {
                            val url = withContext(Dispatchers.IO) { resolveOnlineAudio(item.id) }
                            if (url == null) {
                                android.widget.Toast.makeText(this@NexusOnlineActivity, "Não encontrei um arquivo de áudio reproduzível.", android.widget.Toast.LENGTH_SHORT).show()
                            } else {
                                controller?.let {
                                    it.setMediaItem(MediaItem.fromUri(url))
                                    it.prepare()
                                    it.play()
                                } ?: android.widget.Toast.makeText(this@NexusOnlineActivity, "Player ainda está conectando. Tente novamente.", android.widget.Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                )
            }
        }
    }

    override fun onDestroy() {
        future?.let { MediaController.releaseFuture(it) }
        controller = null
        future = null
        super.onDestroy()
    }
}

@Composable
private fun OnlineScreen(onBack: () -> Unit, onPlay: (OnlineResult) -> Unit) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf(emptyList<OnlineResult>()) }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("Pesquise um artista, título ou estilo.") }
    val scope = rememberCoroutineScope()

    fun search() {
        val term = query.trim()
        if (term.length < 2 || loading) return
        loading = true
        message = ""
        results = emptyList()
        scope.launch {
            val response = withContext(Dispatchers.IO) { searchOnlineAudio(term) }
            results = response.first
            message = response.second ?: ""
            loading = false
        }
    }

    Column(Modifier.fillMaxSize().background(OnlineBg).padding(horizontal = 18.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, "Voltar", tint = Color.White) }
            Column(Modifier.weight(1f)) {
                Text("NEXUS ONLINE", color = OnlineGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Text("Músicas na internet", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
            Icon(Icons.Rounded.Cloud, null, tint = OnlineGreen, modifier = Modifier.size(28.dp))
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Nome da música, artista ou estilo", color = OnlineGray) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            trailingIcon = {
                IconButton(onClick = ::search, enabled = !loading && query.trim().length >= 2) {
                    Icon(Icons.Rounded.Search, "Pesquisar", tint = OnlineGreen)
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search() }),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                focusedBorderColor = OnlineGreen, unfocusedBorderColor = Color(0xFF3A414D),
                cursorColor = OnlineGreen
            )
        )
        Spacer(Modifier.height(9.dp))
        Text("Acervo público • resultados com licença declarada", color = OnlineGray, fontSize = 11.sp)
        Spacer(Modifier.height(14.dp))
        if (loading) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = OnlineGreen)
            }
        } else if (results.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.MusicNote, null, tint = OnlineGreen, modifier = Modifier.size(44.dp))
                    Spacer(Modifier.height(12.dp))
                    Text(message, color = OnlineGray, fontSize = 13.sp)
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(9.dp),
                contentPadding = PaddingValues(bottom = 18.dp)
            ) {
                items(results, key = { it.id }) { item ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                            .background(OnlineCard).clickable { onPlay(item) }.padding(13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.size(42.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF293322)), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.PlayArrow, null, tint = OnlineGreen)
                        }
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(item.title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(item.creator.ifBlank { "Artista não informado" }, color = OnlineGray, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("Licença declarada • Internet Archive", color = OnlineGreen, fontSize = 9.sp)
                        }
                        Icon(Icons.Rounded.PlayArrow, null, tint = OnlineGreen)
                    }
                }
            }
        }
        Text("Os direitos e a disponibilidade são informados no acervo de origem.", color = OnlineGray, fontSize = 10.sp, modifier = Modifier.padding(vertical = 8.dp))
    }
}

private fun searchOnlineAudio(term: String): Pair<List<OnlineResult>, String?> {
    return try {
        val clean = term.replace("\\", " ").replace("\"", " ").take(80)
        val q = "mediatype:audio AND licenseurl:* AND (title:\"" + clean + "\" OR creator:\"" + clean + "\")"
        val fields = listOf("identifier", "title", "creator").joinToString("&") {
            "fl[]=" + URLEncoder.encode(it, "UTF-8")
        }
        val address = "https://archive.org/advancedsearch.php?q=" + URLEncoder.encode(q, "UTF-8") +
            "&" + fields + "&rows=40&page=1&output=json"
        val docs = JSONObject(getOnlineUrl(address)).optJSONObject("response")?.optJSONArray("docs")
            ?: return Pair(emptyList(), "O catálogo não retornou dados. Tente novamente.")
        val found = ArrayList<OnlineResult>()
        for (i in 0 until docs.length()) {
            val doc = docs.optJSONObject(i) ?: continue
            val id = doc.optString("identifier")
            if (id.isNotBlank()) found.add(OnlineResult(id, doc.optString("title").ifBlank { "Áudio sem título" }, doc.optString("creator")))
        }
        Pair(found, if (found.isEmpty()) "Nenhum resultado com licença declarada foi encontrado." else null)
    } catch (_: Exception) {
        Pair(emptyList(), "Não foi possível acessar o catálogo. Verifique a internet e tente novamente.")
    }
}

private fun resolveOnlineAudio(id: String): String? {
    return try {
        val root = JSONObject(getOnlineUrl("https://archive.org/metadata/" + Uri.encode(id)))
        val files = root.optJSONArray("files") ?: return null
        for (i in 0 until files.length()) {
            val file = files.optJSONObject(i) ?: continue
            val name = file.optString("name")
            val lower = name.lowercase()
            if (lower.endsWith(".mp3") || lower.endsWith(".ogg") || lower.endsWith(".m4a")) {
                return "https://archive.org/download/" + Uri.encode(id) + "/" + Uri.encode(name)
            }
        }
        null
    } catch (_: Exception) { null }
}

private fun getOnlineUrl(address: String): String {
    val connection = URL(address).openConnection() as HttpURLConnection
    connection.connectTimeout = 15000
    connection.readTimeout = 20000
    connection.setRequestProperty("User-Agent", "NexusMusic/1.0 Android")
    return try {
        if (connection.responseCode !in 200..299) error("HTTP " + connection.responseCode)
        connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    } finally { connection.disconnect() }
}
