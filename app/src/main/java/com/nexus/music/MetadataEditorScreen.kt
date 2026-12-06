package com.nexus.music

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.audio.mp3.MP3File
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.Tag
import java.io.File

@Composable
fun MetadataEditorScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var fileName by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var artist by remember { mutableStateOf("") }
    var album by remember { mutableStateOf("") }
    var genre by remember { mutableStateOf("") }
    var year by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Selecione um arquivo MP3 para começar.") }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            selectedUri = uri
            busy = true
            status = "Lendo arquivo..."
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val name = displayName(context, uri) ?: "audio.mp3"
                        val temp = copyToCache(context, uri)
                        try {
                            val audio = AudioFileIO.read(temp)
                            require(audio is MP3File) { "Selecione um arquivo MP3." }
                            val tag = audio.tagOrCreateAndSetDefault
                            TagValues(name, tag.getFirst(FieldKey.TITLE).orEmpty(),
                                tag.getFirst(FieldKey.ARTIST).orEmpty(),
                                tag.getFirst(FieldKey.ALBUM).orEmpty(),
                                tag.getFirst(FieldKey.GENRE).orEmpty(),
                                tag.getFirst(FieldKey.YEAR).orEmpty())
                        } finally { temp.delete() }
                    }
                }
                result.onSuccess {
                    fileName = it.name
                    title = it.title
                    artist = it.artist
                    album = it.album
                    genre = it.genre
                    year = it.year
                    status = "Arquivo carregado. Faça as alterações e salve."
                }.onFailure {
                    selectedUri = null
                    status = "Não foi possível ler o arquivo: ${it.message ?: "erro desconhecido"}"
                }
                busy = false
            }
        }
    }

    fun save() {
        val uri = selectedUri ?: return
        busy = true
        status = "Salvando alterações..."
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val temp = copyToCache(context, uri)
                    try {
                        val audio = AudioFileIO.read(temp)
                        require(audio is MP3File) { "O arquivo não é um MP3 válido." }
                        val tag = audio.tagOrCreateAndSetDefault
                        writeField(tag, FieldKey.TITLE, title)
                        writeField(tag, FieldKey.ARTIST, artist)
                        writeField(tag, FieldKey.ALBUM, album)
                        writeField(tag, FieldKey.GENRE, genre)
                        writeField(tag, FieldKey.YEAR, year)
                        audio.commit()
                        val output = context.contentResolver.openOutputStream(uri, "wt")
                            ?: error("O provedor do arquivo não permite gravação.")
                        output.use { stream -> temp.inputStream().use { it.copyTo(stream) } }
                    } finally { temp.delete() }
                }
            }
            status = if (result.isSuccess) "Metadados salvos no arquivo MP3."
                else "Falha ao salvar: ${result.exceptionOrNull()?.message ?: "erro desconhecido"}"
            busy = false
        }
    }

    Column(
        Modifier.fillMaxSize().background(Color(0xFF0B0D12))
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Editor de metadados", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text("Primeira versão • MP3", color = Color(0xFF9298A5), fontSize = 12.sp)
        Column(
            Modifier.fillMaxWidth().background(Color(0xFF171A22), RoundedCornerShape(18.dp)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(fileName.ifBlank { "Nenhum arquivo selecionado" }, color = Color.White, fontWeight = FontWeight.SemiBold)
            Text("Escolha um MP3 pelo seletor do Android. O original só será alterado quando você tocar em Salvar.", color = Color(0xFF9298A5), fontSize = 12.sp)
            Button(onClick = { picker.launch(arrayOf("audio/mpeg", "audio/mp3", "audio/*")) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text("Selecionar arquivo MP3")
            }
        }
        if (selectedUri != null) {
            Column(
                Modifier.fillMaxWidth().background(Color(0xFF171A22), RoundedCornerShape(18.dp)).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Informações principais", color = Color(0xFFB6F36B), fontWeight = FontWeight.Bold)
                EditTagField("Título", title) { title = it }
                EditTagField("Artista", artist) { artist = it }
                EditTagField("Álbum", album) { album = it }
                EditTagField("Gênero", genre) { genre = it }
                EditTagField("Ano", year) { year = it }
                Button(onClick = ::save, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text("Salvar metadados")
                }
            }
        }
        if (busy) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(modifier = Modifier.height(22.dp), color = Color(0xFFB6F36B))
                Text(status, color = Color(0xFF9298A5), fontSize = 12.sp)
            }
        } else Text(status, color = Color(0xFF9298A5), fontSize = 12.sp)
        Spacer(Modifier.height(12.dp))
        Text("Esta etapa altera título, artista, álbum, gênero e ano. Capas, edição em lote e outros formatos serão adicionados em etapas seguintes.", color = Color(0xFF9298A5), fontSize = 11.sp)
    }
}

@Composable
private fun EditTagField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(value = value, onValueChange = onChange, label = { Text(label) },
        singleLine = true, modifier = Modifier.fillMaxWidth())
}

private data class TagValues(
    val name: String, val title: String, val artist: String,
    val album: String, val genre: String, val year: String
)

private fun displayName(context: Context, uri: Uri): String? {
    return context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(it.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)) else null
    }
}

private fun copyToCache(context: Context, uri: Uri): File {
    val temp = File.createTempFile("nexus_tag_", ".mp3", context.cacheDir)
    context.contentResolver.openInputStream(uri)?.use { input ->
        temp.outputStream().use { output -> input.copyTo(output) }
    } ?: error("Não foi possível abrir o arquivo selecionado.")
    return temp
}

private fun writeField(tag: Tag, key: FieldKey, value: String) {
    tag.deleteField(key)
    if (value.isNotBlank()) tag.setField(key, value.trim())
}
