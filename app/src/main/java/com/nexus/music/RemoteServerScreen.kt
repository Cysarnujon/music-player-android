package com.nexus.music

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class RemoteServerConfig(
    val provider: String,
    val baseUrl: String,
    val username: String,
    val password: String
)

object RemoteServerVault {
    private const val alias = "nexus_music_remote_server_key"
    private const val prefsName = "nexus_music_remote_server"

    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    fun save(context: Context, config: RemoteServerConfig) {
        val json = JSONObject().apply {
            put("provider", config.provider)
            put("baseUrl", config.baseUrl)
            put("username", config.username)
            put("password", config.password)
        }.toString().toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val encrypted = cipher.doFinal(json)
        val payload = cipher.iv + encrypted
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit()
            .putString("config", Base64.encodeToString(payload, Base64.NO_WRAP)).apply()
    }

    fun load(context: Context): RemoteServerConfig? = runCatching {
        val encoded = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).getString("config", null)
            ?: return null
        val payload = Base64.decode(encoded, Base64.NO_WRAP)
        val iv = payload.copyOfRange(0, 12)
        val encrypted = payload.copyOfRange(12, payload.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
        val json = JSONObject(String(cipher.doFinal(encrypted), Charsets.UTF_8))
        RemoteServerConfig(
            json.getString("provider"),
            json.getString("baseUrl"),
            json.getString("username"),
            json.getString("password")
        )
    }.getOrNull()

    fun clear(context: Context) {
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit().clear().apply()
    }
}

object RemoteMusicRepository {
    suspend fun search(config: RemoteServerConfig, query: String): List<MusicTrack> =
        withContext(Dispatchers.IO) {
            require(config.baseUrl.startsWith("http://") || config.baseUrl.startsWith("https://")) {
                "Informe um endereço HTTP ou HTTPS válido."
            }
            require(config.username.isNotBlank() && config.password.isNotBlank()) {
                "Informe usuário e senha do servidor."
            }
            if (config.provider == "Jellyfin") searchJellyfin(config, query) else searchSubsonic(config, query)
        }

    private fun searchSubsonic(config: RemoteServerConfig, query: String): List<MusicTrack> {
        val salt = ByteArray(8).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
        val token = md5(config.password + salt)
        val params = listOf(
            "u" to config.username, "t" to token, "s" to salt,
            "v" to "1.16.1", "c" to "NexusMusic", "f" to "json",
            "query" to query, "songCount" to "50", "albumCount" to "0", "artistCount" to "0"
        ).joinToString("&") { (key, value) -> "$key=${encode(value)}" }
        val json = getJson(config.baseUrl.trimEnd('/') + "/rest/search3.view?$params")
        val songs = json.optJSONObject("subsonic-response")?.optJSONObject("searchResult3")
            ?.optJSONArray("song") ?: return emptyList()
        return (0 until songs.length()).mapNotNull { index ->
            val item = songs.optJSONObject(index) ?: return@mapNotNull null
            val remoteId = item.optString("id")
            if (remoteId.isBlank()) return@mapNotNull null
            val stream = config.baseUrl.trimEnd('/') + "/rest/stream.view?$params&id=${encode(remoteId)}"
            MusicTrack(
                id = stableId("subsonic", remoteId, config.baseUrl),
                title = item.optString("title", "Faixa sem título"),
                artist = item.optString("artist", "Artista desconhecido"),
                album = item.optString("album", "Álbum desconhecido"),
                year = item.optInt("year", 0),
                genre = item.optString("genre", "Gênero não informado"),
                folder = "Servidor Navidrome/Subsonic",
                duration = item.optLong("duration", 0L) * 1000L,
                uri = android.net.Uri.parse(stream)
            )
        }
    }

    private fun searchJellyfin(config: RemoteServerConfig, query: String): List<MusicTrack> {
        val base = config.baseUrl.trimEnd('/')
        val auth = JSONObject().put("Username", config.username).put("Pw", config.password)
        val authConnection = (URL("$base/Users/AuthenticateByName").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 10000
            readTimeout = 10000
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty(
                "X-Emby-Authorization",
                "MediaBrowser Client=\"NexusMusic\", Device=\"Android\", DeviceId=\"nexus-music-android\", Version=\"1.0.0\""
            )
        }
        val authJson = try {
            authConnection.outputStream.use { it.write(auth.toString().toByteArray(Charsets.UTF_8)) }
            readResponse(authConnection)
        } finally {
            authConnection.disconnect()
        }
        val token = authJson.optString("AccessToken")
        val userId = authJson.optJSONObject("User")?.optString("Id").orEmpty()
        require(token.isNotBlank() && userId.isNotBlank()) { "Não foi possível autenticar no Jellyfin." }

        val url = "$base/Items?UserId=${encode(userId)}&SearchTerm=${encode(query)}&IncludeItemTypes=Audio&Recursive=true&Limit=50&Fields=Genres,ProductionYear,RunTimeTicks"
        val result = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10000
            readTimeout = 10000
            setRequestProperty("X-Emby-Token", token)
            setRequestProperty("Accept", "application/json")
        }
        val json = try { readResponse(result) } finally { result.disconnect() }
        val items = json.optJSONArray("Items") ?: return emptyList()
        return (0 until items.length()).mapNotNull { index ->
            val item = items.optJSONObject(index) ?: return@mapNotNull null
            val remoteId = item.optString("Id")
            if (remoteId.isBlank()) return@mapNotNull null
            val stream = "$base/Audio/${encode(remoteId)}/universal?UserId=${encode(userId)}&api_key=${encode(token)}&Container=mp3,aac,flac,ogg,wav"
            val genres = item.optJSONArray("Genres")
            MusicTrack(
                id = stableId("jellyfin", remoteId, base),
                title = item.optString("Name", "Faixa sem título"),
                artist = item.optString("AlbumArtist", item.optString("Artist", "Artista desconhecido")),
                album = item.optString("Album", "Álbum desconhecido"),
                year = item.optInt("ProductionYear", 0),
                genre = genres?.optString(0)?.takeIf { it.isNotBlank() } ?: "Gênero não informado",
                folder = "Servidor Jellyfin",
                duration = item.optLong("RunTimeTicks", 0L) / 10_000L,
                uri = android.net.Uri.parse(stream)
            )
        }
    }

    private fun getJson(address: String): JSONObject {
        val connection = (URL(address).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10000
            readTimeout = 10000
            setRequestProperty("Accept", "application/json")
        }
        return try { readResponse(connection) } finally { connection.disconnect() }
    }

    private fun readResponse(connection: HttpURLConnection): JSONObject {
        val status = connection.responseCode
        val stream = if (status in 200..299) connection.inputStream else connection.errorStream
        val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (status !in 200..299) error("Servidor respondeu HTTP $status.")
        return JSONObject(body)
    }

    private fun md5(value: String): String =
        MessageDigest.getInstance("MD5").digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun stableId(provider: String, id: String, base: String): Long =
        (provider + "|" + base + "|" + id).hashCode().toLong().let { if (it == 0L) Long.MIN_VALUE else it }
}

@Composable
fun RemoteServerScreen(
    modifier: Modifier = Modifier,
    onPlay: (MusicTrack, List<MusicTrack>) -> Unit,
    onDownload: (MusicTrack) -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var provider by rememberSaveable { mutableStateOf("Subsonic/Navidrome") }
    var baseUrl by rememberSaveable { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<MusicTrack>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        RemoteServerVault.load(context)?.let { saved ->
            provider = saved.provider
            baseUrl = saved.baseUrl
            username = saved.username
            password = saved.password
        }
    }
    Column(modifier.fillMaxSize().background(Color(0xFF0B0D12)).padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Cloud, null, tint = Color(0xFFB6F36B))
            Spacer(Modifier.width(10.dp))
            Column {
                Text("MÚSICA EM SERVIDOR", color = Color(0xFF9298A5), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Text("Conectar biblioteca", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(12.dp))
        Text("Conecte seu próprio servidor. As credenciais são criptografadas com uma chave protegida pelo Android Keystore.", color = Color(0xFF9298A5), fontSize = 11.sp)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Subsonic/Navidrome", "Jellyfin").forEach { option ->
                FilterChip(
                    selected = provider == option,
                    onClick = { provider = option; results = emptyList(); message = null },
                    label = { Text(option, fontSize = 11.sp) }
                )
            }
        }
        OutlinedTextField(
            value = baseUrl,
            onValueChange = { value -> baseUrl = value },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("Endereço do servidor") },
            placeholder = { Text("https://servidor.exemplo.com") }
        )
        OutlinedTextField(
            value = username,
            onValueChange = { value -> username = value },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("Usuário") }
        )
        OutlinedTextField(
            value = password,
            onValueChange = { value -> password = value },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("Senha") },
            visualTransformation = PasswordVisualTransformation()
        )
        Button(
            onClick = {
                val config = RemoteServerConfig(if (provider == "Jellyfin") "Jellyfin" else "Subsonic/Navidrome", baseUrl.trim(), username.trim(), password)
                runCatching { RemoteServerVault.save(context, config) }
                    .onSuccess { message = "Configuração salva com criptografia local." }
                    .onFailure { message = "Não foi possível proteger as credenciais: ${it.message}" }
            },
            enabled = baseUrl.isNotBlank() && username.isNotBlank() && password.isNotBlank()
        ) { Text("Salvar conexão") }
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { value -> query = value },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("Pesquisar no servidor") }
        )
        Button(
            onClick = {
                loading = true
                message = null
            },
            enabled = !loading && query.isNotBlank() && baseUrl.isNotBlank() && username.isNotBlank() && password.isNotBlank()
        ) { Text(if (loading) "Pesquisando..." else "Buscar músicas") }
        if (loading) {
            LaunchedEffect(loading, query, provider, baseUrl, username, password) {
                val config = RemoteServerConfig(if (provider == "Jellyfin") "Jellyfin" else "Subsonic/Navidrome", baseUrl.trim(), username.trim(), password)
                runCatching { RemoteMusicRepository.search(config, query.trim()) }
                    .onSuccess {
                        results = it
                        message = if (it.isEmpty()) "Nenhuma música encontrada." else "${it.size} músicas encontradas."
                        RemoteServerVault.save(context, config)
                    }
                    .onFailure {
                        if (it is CancellationException) throw it
                        message = it.message ?: "Falha ao conectar ao servidor."
                    }
                loading = false
            }
        }
        message?.let { Text(it, color = Color(0xFFB6F36B), fontSize = 11.sp) }
        Spacer(Modifier.height(8.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(results, key = { it.id }) { track ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF171A22)).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(track.title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text("${track.artist} · ${track.album}", color = Color(0xFF9298A5), fontSize = 11.sp, maxLines = 1)
                    }
                    IconButton(onClick = { onDownload(track) }) {
                        Icon(Icons.Rounded.CloudDownload, "Baixar para ouvir offline", tint = Color(0xFF9298A5))
                    }
                    IconButton(onClick = { onPlay(track, results) }) {
                        Icon(Icons.Rounded.PlayArrow, "Reproduzir", tint = Color(0xFFB6F36B))
                    }
                }
            }
        }
    }
}
