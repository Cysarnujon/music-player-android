package com.nexus.music

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

@Composable
fun YouTubeMusicScreen(
    modifier: Modifier = Modifier,
    onPlay: suspend (YouTubeMusicTrack) -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf(emptyList<YouTubeMusicTrack>()) }
    var searching by remember { mutableStateOf(false) }
    var playingId by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf("Pesquise músicas, artistas ou álbuns.") }
    val scope = rememberCoroutineScope()

    Column(modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 14.dp)) {
        Text("YouTube Music", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text("Pesquisa online", color = Color(0xFF9298A5), fontSize = 13.sp)
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text("Nome da música ou artista") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            trailingIcon = {
                IconButton(
                    enabled = query.isNotBlank() && !searching,
                    onClick = {
                        scope.launch {
                            searching = true
                            error = null
                            status = "Pesquisando no YouTube Music..."
                            try {
                                results = YouTubeMusicSource.search(query)
                                status = if (results.isEmpty()) "Nenhum resultado encontrado." else "${results.size} resultados"
                            } catch (e: Exception) {
                                error = e.message ?: "Falha ao pesquisar."
                                status = "Não foi possível concluir a pesquisa."
                            } finally {
                                searching = false
                            }
                        }
                    }
                ) { Icon(Icons.Rounded.Search, contentDescription = "Pesquisar") }
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Color(0xFFB6F36B),
                cursorColor = Color(0xFFB6F36B),
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White
            )
        )
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = {
                scope.launch {
                    searching = true
                    error = null
                    status = "Pesquisando no YouTube Music..."
                    try {
                        results = YouTubeMusicSource.search(query)
                        status = if (results.isEmpty()) "Nenhum resultado encontrado." else "${results.size} resultados"
                    } catch (e: Exception) {
                        error = e.message ?: "Falha ao pesquisar."
                        status = "Não foi possível concluir a pesquisa."
                    } finally {
                        searching = false
                    }
                }
            },
            enabled = query.isNotBlank() && !searching,
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB6F36B), contentColor = Color(0xFF10130B))
        ) {
            if (searching) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else Text("Pesquisar")
        }
        Spacer(Modifier.height(12.dp))
        Text(status, color = Color(0xFF9298A5), fontSize = 12.sp)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
        Spacer(Modifier.height(8.dp))
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 18.dp)
        ) {
            items(results, key = { it.videoId }) { track ->
                Card(
                    modifier = Modifier.fillMaxWidth().clickable(enabled = playingId == null) {
                        scope.launch {
                            playingId = track.videoId
                            error = null
                            status = "Preparando áudio: ${track.title}"
                            try {
                                onPlay(track)
                                status = "Reproduzindo: ${track.title}"
                            } catch (e: Exception) {
                                error = e.message ?: "Não foi possível reproduzir esta faixa."
                                status = "Falha ao iniciar a reprodução."
                            } finally {
                                playingId = null
                            }
                        }
                    },
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF171A22)),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = Color(0xFFB6F36B), modifier = Modifier.size(36.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(track.title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(track.artist, color = Color(0xFF9298A5), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (track.album.isNotBlank()) Text(track.album, color = Color(0xFF777F8D), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (playingId == track.videoId) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Rounded.PlayArrow, contentDescription = "Reproduzir", tint = Color(0xFFB6F36B))
                    }
                }
            }
        }
    }
}
