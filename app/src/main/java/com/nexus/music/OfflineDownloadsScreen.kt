package com.nexus.music

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import android.widget.Toast
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
@UnstableApi
fun OfflineDownloadsScreen(
    modifier: Modifier = Modifier,
    onPlay: (MusicTrack, List<MusicTrack>) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var downloads by remember { mutableStateOf(emptyList<OfflineTrack>()) }
    fun refreshDownloads() {
        scope.launch { downloads = withContext(Dispatchers.IO) { NexusDownloadStore.all(context) } }
    }
    val downloadManager = remember(context) { NexusDownloadStore.manager(context) }
    DisposableEffect(downloadManager) {
        val listener = object : DownloadManager.Listener {
            override fun onInitialized(downloadManager: DownloadManager) {
                refreshDownloads()
            }

            override fun onDownloadChanged(downloadManager: DownloadManager, download: Download, finalException: Exception?) {
                refreshDownloads()
            }

            override fun onDownloadRemoved(downloadManager: DownloadManager, download: Download) {
                refreshDownloads()
            }
        }
        downloadManager.addListener(listener)
        onDispose { downloadManager.removeListener(listener) }
    }
    LaunchedEffect(Unit) {
        downloads = withContext(Dispatchers.IO) { NexusDownloadStore.all(context) }
    }
    Column(modifier.fillMaxSize().background(Color(0xFF0B0D12)).padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.CloudDownload, null, tint = Color(0xFFB6F36B))
            Spacer(Modifier.width(10.dp))
            Column {
                Text("MÚSICAS OFFLINE", color = Color(0xFF9298A5), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Text("Downloads", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("Faixas baixadas de servidores conectados ficam disponíveis sem internet enquanto o arquivo permanecer neste aparelho.", color = Color(0xFF9298A5), fontSize = 11.sp)
        Spacer(Modifier.height(14.dp))
        if (downloads.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.CloudDownload, null, tint = Color(0xFF9298A5), modifier = Modifier.size(42.dp))
                    Spacer(Modifier.height(10.dp))
                    Text("Nenhum download", color = Color.White, fontWeight = FontWeight.SemiBold)
                    Text("Use o ícone de download nas músicas do servidor.", color = Color(0xFF9298A5), fontSize = 11.sp)
                }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(9.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(downloads, key = { it.download.request.id }) { entry ->
                    val item = entry.download
                    val status = when (item.state) {
                        Download.STATE_COMPLETED -> "Disponível offline"
                        Download.STATE_DOWNLOADING -> "Baixando ${item.percentDownloaded.toInt().coerceAtLeast(0)}%"
                        Download.STATE_QUEUED -> "Na fila"
                        Download.STATE_FAILED -> "Falha no download"
                        Download.STATE_STOPPED -> "Pausado"
                        Download.STATE_REMOVING -> "Removendo"
                        Download.STATE_RESTARTING -> "Reiniciando"
                        else -> "Preparando"
                    }
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp))
                            .background(Color(0xFF171A22)).padding(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(entry.track.title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                Text("${entry.track.artist} · ${entry.track.album}", color = Color(0xFF9298A5), fontSize = 10.sp, maxLines = 1)
                                Text(status, color = if (item.state == Download.STATE_COMPLETED) Color(0xFFB6F36B) else Color(0xFF9298A5), fontSize = 10.sp)
                            }
                            val actions = NexusDownloadStore.downloadActionsFor(item.state, item.stopReason)
                            if (DownloadAction.Pause in actions) {
                                IconButton(onClick = {
                                    runCatching { NexusDownloadStore.pause(context, item.request.id) }
                                        .onFailure { Toast.makeText(context, "Não foi possível pausar o download.", Toast.LENGTH_SHORT).show() }
                                }) {
                                    Icon(Icons.Rounded.Pause, "Pausar download", tint = Color(0xFF9298A5))
                                }
                            }
                            if (DownloadAction.Resume in actions) {
                                IconButton(onClick = {
                                    runCatching { NexusDownloadStore.resume(context, item.request.id) }
                                        .onFailure { Toast.makeText(context, "Não foi possível retomar o download.", Toast.LENGTH_SHORT).show() }
                                }) {
                                    Icon(Icons.Rounded.PlayArrow, "Retomar download", tint = Color(0xFFB6F36B))
                                }
                            }
                            if (DownloadAction.Retry in actions) {
                                IconButton(onClick = {
                                    runCatching { NexusDownloadStore.retry(context, item.request) }
                                        .onFailure { Toast.makeText(context, "Não foi possível repetir o download.", Toast.LENGTH_SHORT).show() }
                                }) {
                                    Icon(Icons.Rounded.Refresh, "Repetir download", tint = Color(0xFF9298A5))
                                }
                            }
                            if (DownloadAction.Play in actions) {
                                IconButton(onClick = { onPlay(entry.track, downloads.filter { it.download.state == Download.STATE_COMPLETED }.map { it.track }) }) {
                                    Icon(Icons.Rounded.PlayArrow, "Reproduzir offline", tint = Color(0xFFB6F36B))
                                }
                            }
                            IconButton(
                                onClick = { NexusDownloadStore.remove(context, item.request.id) },
                                enabled = DownloadAction.Remove in actions
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, "Remover download", tint = Color(0xFF9298A5))
                            }
                        }
                        if (item.state == Download.STATE_DOWNLOADING || item.state == Download.STATE_QUEUED) {
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { (item.percentDownloaded / 100f).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth(),
                                color = Color(0xFFB6F36B),
                                trackColor = Color(0xFF30343E)
                            )
                        }
                    }
                }
            }
        }
    }
}
