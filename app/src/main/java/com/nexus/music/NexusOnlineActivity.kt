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
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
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
import androidx.media3.common.MediaMetadata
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
private const val AUDIUS_BASE = "https://discoveryprovider.audius.co/v1"
private const val AUDIUS_APP = "NexusMusicAndroid"

private data class OnlineItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val streamUrl: String,
    val artworkUrl: String? = null,
    val provider: String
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
                            val ready = withContext(Dispatchers.IO) {
                                runCatching { pending.get() }.getOrNull()
                            }
                            val active = controller ?: ready
                            if (active == null) {
                                toast("O player ainda está iniciando. Tente novamente.")
                            } else {
                                controller = active
                                val metadata = MediaMetadata.Builder()
                                    .setTitle(item.title)
                                    .setArtist(item.subtitle)
                                    .setAlbumTitle(item.provider)
                                    .apply {
                                        item.artworkUrl?.let { setArtworkUri(Uri.parse(it)) }
                                    }.build()
                                active.setMediaItem(
                                    MediaItem.Builder().setUri(item.streamUrl)
                                        .setMediaMetadata(metadata).build()
                                )
                                active.prepare()
                                active.play()
                                if (item.provider == "Radio Browser") {
                                    withContext(Dispatchers.IO) { registerRadioClick(item.id) }
                                }
                            }
                        }
                    }
                )
            }
        }
    }

    private fun toast(message: String) {
        android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_SHORT).show()
    }

    override fun onDestroy() {
        future?.let { MediaController.releaseFuture(it) }
        controller = null
        future = null
        super.onDestroy()
    }
}

@Composable
private fun OnlineScreen(onBack: () -> Unit, onPlay: (OnlineItem) -> Unit) {
    var provider by remember { mutableStateOf("Audius") }
    var query by remember { mutableStateOf("") }
    var radioFilter by remember { mutableStateOf("Brasil") }
    var results by remember { mutableStateOf(emptyList<OnlineItem>()) }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("Pesquise músicas independentes ou descubra rádios ao vivo.") }
    val scope = rememberCoroutineScope()

    fun search() {
        if (loading) return
        val term = query.trim()
        if (provider == "Audius" && term.length < 2) {
            message = "Digite pelo menos 2 letras para pesquisar músicas."
            results = emptyList()
            return
        }
        loading = true
        message = ""
        results = emptyList()
        scope.launch {
            val response = withContext(Dispatchers.IO) {
                if (provider == "Audius") searchAudius(term)
                else searchRadioBrowser(term, radioFilter)
            }
            results = response.first
            message = response.second ?: ""
            loading = false
        }
    }

    LaunchedEffect(provider, radioFilter) {
        if (provider == "Radio Browser") search()
    }

    Column(Modifier.fillMaxSize().background(OnlineBg).padding(horizontal = 16.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, "Voltar", tint = Color.White) }
            Column(Modifier.weight(1f)) {
                Text("NEXUS ONLINE", color = OnlineGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Text("Música e rádio pela internet", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
            Icon(Icons.Rounded.GraphicEq, null, tint = OnlineGreen, modifier = Modifier.size(27.dp))
        }

        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(OnlineCard).padding(4.dp)) {
            listOf("Audius", "Radio Browser").forEach { option ->
                val selected = provider == option
                Row(
                    Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                        .background(if (selected) Color(0xFF293322) else Color.Transparent)
                        .clickable {
                            provider = option
                            query = ""
                            results = emptyList()
                            message = if (option == "Audius") "Pesquise músicas e artistas independentes." else "Encontre rádios do Brasil e do mundo."
                        }.padding(vertical = 11.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(if (option == "Audius") Icons.Rounded.MusicNote else Icons.Rounded.Radio, null,
                        tint = if (selected) OnlineGreen else OnlineGray, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(option, color = if (selected) OnlineGreen else Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(if (provider == "Audius") "Nome da música ou artista" else "Nome da rádio (opcional)", color = OnlineGray) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            trailingIcon = {
                IconButton(onClick = ::search, enabled = !loading) {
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

        if (provider == "Radio Browser") {
            Spacer(Modifier.height(9.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                listOf("Brasil", "Todas", "Rock", "Pop", "Sertanejo", "Notícias").forEach { filter ->
                    FilterChip(
                        selected = radioFilter == filter,
                        onClick = { radioFilter = filter },
                        label = { Text(filter, fontSize = 11.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color(0xFF293322),
                            selectedLabelColor = OnlineGreen
                        )
                    )
                }
            }
            Text("Rádios ao vivo • diretório gratuito e sem cadastro", color = OnlineGray, fontSize = 10.sp,
                modifier = Modifier.padding(top = 2.dp))
        } else {
            Text("Músicas independentes • sem login ou chave de API", color = OnlineGray, fontSize = 10.sp,
                modifier = Modifier.padding(top = 9.dp))
        }

        Spacer(Modifier.height(12.dp))
        if (loading) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = OnlineGreen)
            }
        } else if (results.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(if (provider == "Audius") Icons.Rounded.MusicNote else Icons.Rounded.Radio, null,
                        tint = OnlineGreen, modifier = Modifier.size(44.dp))
                    Spacer(Modifier.height(12.dp))
                    Text(message, color = OnlineGray, fontSize = 13.sp)
                    if (provider == "Audius") {
                        TextButton(onClick = ::search) { Text("Tentar novamente", color = OnlineGreen) }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 18.dp)
            ) {
                items(results, key = { "${it.provider}_${it.id}" }) { item ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                            .background(OnlineCard).clickable { onPlay(item) }.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF293322)),
                            contentAlignment = Alignment.Center) {
                            Icon(if (item.provider == "Audius") Icons.Rounded.MusicNote else Icons.Rounded.Radio,
                                null, tint = OnlineGreen)
                        }
                        Column(Modifier.weight(1f).padding(horizontal = 11.dp)) {
                            Text(item.title, color = Color.White, fontWeight = FontWeight.SemiBold,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(item.subtitle.ifBlank { item.provider }, color = OnlineGray, fontSize = 11.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (item.provider == "Audius") "Audius • música independente" else "Ao vivo • ${item.provider}",
                                color = OnlineGreen, fontSize = 9.sp)
                        }
                        Icon(Icons.Rounded.PlayArrow, null, tint = OnlineGreen)
                    }
                }
            }
        }
        Text("A disponibilidade depende dos serviços e das emissoras. Alguns streams podem ficar temporariamente fora do ar.",
            color = OnlineGray, fontSize = 9.sp, modifier = Modifier.padding(vertical = 7.dp))
    }
}

private fun searchAudius(term: String): Pair<List<OnlineItem>, String?> {
    return try {
        val address = "$AUDIUS_BASE/tracks/search?query=${enc(term)}&app_name=$AUDIUS_APP&limit=40"
        val root = JSONObject(getOnlineUrl(address))
        val data = root.optJSONArray("data") ?: return Pair(emptyList(), "O Audius não retornou resultados.")
        val found = ArrayList<OnlineItem>()
        for (i in 0 until data.length()) {
            val track = data.optJSONObject(i) ?: continue
            val id = track.optString("id")
            if (id.isBlank() || !track.optBoolean("is_streamable", true)) continue
            val user = track.optJSONObject("user")
            val artwork = track.optJSONObject("artwork")
            val image = artwork?.optString("480x480")?.takeIf { it.startsWith("https://") }
                ?: artwork?.optString("150x150")?.takeIf { it.startsWith("https://") }
            found.add(OnlineItem(
                id = id,
                title = track.optString("title").ifBlank { "Faixa sem título" },
                subtitle = user?.optString("name").orEmpty(),
                streamUrl = "$AUDIUS_BASE/tracks/${enc(id)}/stream?app_name=$AUDIUS_APP",
                artworkUrl = image,
                provider = "Audius"
            ))
        }
        Pair(found, if (found.isEmpty()) "Nenhuma faixa reproduzível encontrada. Tente outro artista ou música." else null)
    } catch (_: Exception) {
        Pair(emptyList(), "Não foi possível acessar o Audius. Verifique a internet e tente novamente.")
    }
}

private fun searchRadioBrowser(term: String, filter: String): Pair<List<OnlineItem>, String?> {
    val servers = listOf("https://de1.api.radio-browser.info", "https://de2.api.radio-browser.info", "https://nl1.api.radio-browser.info")
    for (server in servers) {
        try {
            val params = ArrayList<String>()
            if (term.isNotBlank()) params.add("name=${enc(term)}")
            when (filter) {
                "Brasil" -> params.add("countrycode=BR")
                "Rock", "Pop", "Sertanejo", "Notícias" -> params.add("tag=${enc(if (filter == "Notícias") "news" else filter.lowercase())}")
            }
            params.add("hidebroken=true")
            params.add("order=clickcount")
            params.add("reverse=true")
            params.add("limit=60")
            val root = org.json.JSONArray(getOnlineUrl("$server/json/stations/search?${params.joinToString("&")}"))
            val found = ArrayList<OnlineItem>()
            for (i in 0 until root.length()) {
                val station = root.optJSONObject(i) ?: continue
                val id = station.optString("stationuuid")
                val stream = station.optString("url_resolved").ifBlank { station.optString("url") }
                if (id.isBlank() || !stream.startsWith("http")) continue
                val country = station.optString("country")
                val codec = station.optString("codec")
                val bitrate = station.optInt("bitrate")
                val detail = listOf(country, codec.takeIf { it.isNotBlank() }, bitrate.takeIf { it > 0 }?.let { "${it} kbps" })
                    .filterNotNull().filter { it.isNotBlank() }.joinToString(" • ")
                val favicon = station.optString("favicon").takeIf { it.startsWith("https://") }
                found.add(OnlineItem(
                    id = id,
                    title = station.optString("name").ifBlank { "Rádio sem nome" },
                    subtitle = detail,
                    streamUrl = stream,
                    artworkUrl = favicon,
                    provider = "Radio Browser"
                ))
            }
            return Pair(found, if (found.isEmpty()) "Nenhuma rádio encontrada. Tente outro nome ou filtro." else null)
        } catch (_: Exception) {
            // Try another public mirror when one server is unavailable.
        }
    }
    return Pair(emptyList(), "O diretório de rádios está indisponível no momento. Tente novamente.")
}

private fun registerRadioClick(stationId: String) {
    runCatching {
        getOnlineUrl("https://de1.api.radio-browser.info/json/url/${enc(stationId)}")
    }
}

private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

private fun getOnlineUrl(address: String): String {
    val connection = URL(address).openConnection() as HttpURLConnection
    connection.connectTimeout = 12000
    connection.readTimeout = 18000
    connection.instanceFollowRedirects = true
    connection.setRequestProperty("User-Agent", "NexusMusic/1.1 Android")
    connection.setRequestProperty("Accept", "application/json, audio/*, */*")
    return try {
        if (connection.responseCode !in 200..299) error("HTTP ${connection.responseCode}")
        connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    } finally {
        connection.disconnect()
    }
}
