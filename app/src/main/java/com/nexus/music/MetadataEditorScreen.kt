package com.nexus.music

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Bitmap.CompressFormat
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.audio.mp3.MP3File
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.Tag
import org.jaudiotagger.tag.images.StandardArtwork
import java.io.File

@Composable
fun MetadataEditorScreen(
    modifier: Modifier = Modifier,
    initialUri: Uri? = null,
    onInitialUriConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var fileName by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var artist by remember { mutableStateOf("") }
    var album by remember { mutableStateOf("") }
    var genre by remember { mutableStateOf("") }
    var year by remember { mutableStateOf("") }
    var albumArtist by remember { mutableStateOf("") }
    var composer by remember { mutableStateOf("") }
    var track by remember { mutableStateOf("") }
    var trackTotal by remember { mutableStateOf("") }
    var discNumber by remember { mutableStateOf("") }
    var discTotal by remember { mutableStateOf("") }
    var lyrics by remember { mutableStateOf("") }
    var comment by remember { mutableStateOf("") }
    var cover by remember { mutableStateOf<Bitmap?>(null) }
    var coverChanged by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Selecione um arquivo MP3 para começar.") }
    var menuExpanded by remember { mutableStateOf(false) }
    var applicationKey by remember {
        mutableStateOf(context.getSharedPreferences("nexus_music_library", Context.MODE_PRIVATE)
            .getString("acoustid_application_key", "").orEmpty())
    }
    var identification by remember { mutableStateOf<MusicIdentification?>(null) }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    BitmapFactory.decodeStream(input)?.let {
                        cover = resizeCover(it)
                        coverChanged = true
                    }
                }
            }.onFailure { status = "Não foi possível abrir a imagem: ${it.message}" }
        }
    }

    fun loadUri(uri: Uri) {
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
                                tag.getFirst(FieldKey.YEAR).orEmpty(),
                                tag.getFirst(FieldKey.ALBUM_ARTIST).orEmpty(),
                                tag.getFirst(FieldKey.COMPOSER).orEmpty(),
                                tag.getFirst(FieldKey.TRACK).orEmpty(),
                                tag.getFirst(FieldKey.TRACK_TOTAL).orEmpty(),
                                tag.getFirst(FieldKey.DISC_NO).orEmpty(),
                                tag.getFirst(FieldKey.DISC_TOTAL).orEmpty(),
                                tag.getFirst(FieldKey.LYRICS).orEmpty(),
                                tag.getFirst(FieldKey.COMMENT).orEmpty(),
                                tag.firstArtwork?.binaryData?.let { bytes -> BitmapFactory.decodeByteArray(bytes, 0, bytes.size) })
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
                    albumArtist = it.albumArtist
                    composer = it.composer
                    track = it.track
                    trackTotal = it.trackTotal
                    discNumber = it.discNumber
                    discTotal = it.discTotal
                    lyrics = it.lyrics
                    comment = it.comment
                    cover = it.cover
                    coverChanged = false
                    status = "Arquivo carregado. Faça as alterações e salve."
                }.onFailure {
                    selectedUri = null
                    status = "Não foi possível ler o arquivo: ${it.message ?: "erro desconhecido"}"
                }
                busy = false
            }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) loadUri(uri)
    }

    LaunchedEffect(initialUri) {
        initialUri?.let {
            loadUri(it)
            onInitialUriConsumed()
        }
    }

    fun identifyMusic() {
        val uri = selectedUri ?: return
        if (applicationKey.isBlank()) {
            status = "Informe a chave da aplicação para identificar a música."
            return
        }
        busy = true
        status = "Analisando o áudio e procurando correspondências..."
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val temp = copyToCache(context, uri)
                    try {
                        MusicRecognition.identify(temp, applicationKey)
                    } finally {
                        temp.delete()
                    }
                }
            }
            result.onSuccess {
                identification = it
                status = "Correspondência encontrada. Revise os dados antes de aplicar."
            }.onFailure {
                status = "Não foi possível identificar: ${it.message ?: "erro desconhecido"}"
            }
            busy = false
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
                        writeField(tag, FieldKey.ALBUM_ARTIST, albumArtist)
                        writeField(tag, FieldKey.COMPOSER, composer)
                        writeField(tag, FieldKey.TRACK, track)
                        writeField(tag, FieldKey.TRACK_TOTAL, trackTotal)
                        writeField(tag, FieldKey.DISC_NO, discNumber)
                        writeField(tag, FieldKey.DISC_TOTAL, discTotal)
                        writeField(tag, FieldKey.LYRICS, lyrics)
                        writeField(tag, FieldKey.COMMENT, comment)
                        if (coverChanged) {
                            if (cover == null) {
                                tag.deleteArtworkField()
                            } else {
                                val imageFile = File.createTempFile("nexus_cover_", ".jpg", context.cacheDir)
                                try {
                                    imageFile.outputStream().use { cover!!.compress(CompressFormat.JPEG, 92, it) }
                                    val artwork = StandardArtwork.createArtworkFromFile(imageFile).apply {
                                        pictureType = 3
                                        mimeType = "image/jpeg"
                                    }
                                    tag.deleteArtworkField()
                                    tag.setField(tag.createField(artwork))
                                } finally { imageFile.delete() }
                            }
                        }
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

    identification?.let { match ->
        AlertDialog(
            onDismissRequest = { identification = null },
            title = { Text("Resultado da identificação") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Confiança da correspondência: ${(match.score * 100).toInt()}%")
                    Text("Título: ${match.title}")
                    Text("Artista: ${match.artist.ifBlank { "Não informado" }}")
                    Text("Álbum: ${match.album.ifBlank { "Não informado" }}")
                    Text(if (match.cover != null) "Capa encontrada no catálogo." else "Não foi encontrada uma capa para este lançamento.")
                    Text("Nada será alterado até você tocar em Aplicar sugestões.")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    title = match.title
                    if (match.artist.isNotBlank()) artist = match.artist
                    if (match.album.isNotBlank()) album = match.album
                    match.cover?.let { cover = it; coverChanged = true }
                    identification = null
                    status = "Sugestões aplicadas ao formulário. Toque em Salvar metadados para gravar no MP3."
                }) { Text("Aplicar sugestões") }
            },
            dismissButton = {
                TextButton(onClick = { identification = null }) { Text("Cancelar") }
            }
        )
    }

    Column(
        modifier.fillMaxSize().background(Color(0xFF0B0D12))
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Editor de metadados", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Text("Primeira versão • MP3", color = Color(0xFF9298A5), fontSize = 12.sp)
            }
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "Mais opções", tint = Color.White)
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(
                        text = { Text("Selecionar outro MP3") },
                        onClick = { menuExpanded = false; if (!busy) picker.launch(arrayOf("audio/mpeg", "audio/mp3", "audio/*")) }
                    )
                    DropdownMenuItem(
                        text = { Text("Fechar arquivo") },
                        onClick = {
                            menuExpanded = false
                            if (!busy) {
                                selectedUri = null
                                fileName = ""
                                title = ""; artist = ""; album = ""; genre = ""; year = ""
                                albumArtist = ""; composer = ""; track = ""; trackTotal = ""
                                discNumber = ""; discTotal = ""; lyrics = ""; comment = ""
                                cover = null; coverChanged = false
                                status = "Arquivo fechado. Selecione outro MP3."
                            }
                        },
                        enabled = !busy && selectedUri != null
                    )
                }
            }
        }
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
                Text("Capa do álbum", color = Color(0xFFB6F36B), fontWeight = FontWeight.Bold)
                cover?.let { bitmap ->
                    Image(bitmap.asImageBitmap(), contentDescription = "Capa do álbum", contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(14.dp)))
                } ?: Text("Nenhuma capa selecionada", color = Color(0xFF9298A5), fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { imagePicker.launch("image/*") }, enabled = !busy) { Text("Escolher capa") }
                    Button(onClick = { cover = null; coverChanged = true }, enabled = !busy && cover != null) { Text("Remover") }
                }
                Text("Identificação automática", color = Color(0xFFB6F36B), fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = applicationKey,
                    onValueChange = {
                        applicationKey = it
                        context.getSharedPreferences("nexus_music_library", Context.MODE_PRIVATE)
                            .edit().putString("acoustid_application_key", it.trim()).apply()
                    },
                    label = { Text("Chave da aplicação AcoustID") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "A chave fica salva somente neste aparelho. O áudio não é enviado: apenas a impressão digital acústica.",
                    color = Color(0xFF9298A5), fontSize = 11.sp
                )
                Button(onClick = ::identifyMusic, enabled = !busy && applicationKey.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()) {
                    Text("Identificar música e buscar capa")
                }
                Text("Informações principais", color = Color(0xFFB6F36B), fontWeight = FontWeight.Bold)
                EditTagField("Título", title) { title = it }
                EditTagField("Artista", artist) { artist = it }
                EditTagField("Álbum", album) { album = it }
                EditTagField("Gênero", genre) { genre = it }
                EditTagField("Ano", year) { year = it }
                Text("Créditos e organização", color = Color(0xFFB6F36B), fontWeight = FontWeight.Bold)
                EditTagField("Artista do álbum", albumArtist) { albumArtist = it }
                EditTagField("Compositor", composer) { composer = it }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) { EditTagField("Faixa nº", track) { track = it } }
                    Column(Modifier.weight(1f)) { EditTagField("Total de faixas", trackTotal) { trackTotal = it } }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) { EditTagField("Disco nº", discNumber) { discNumber = it } }
                    Column(Modifier.weight(1f)) { EditTagField("Total de discos", discTotal) { discTotal = it } }
                }
                EditTagArea("Letra da música", lyrics) { lyrics = it }
                EditTagArea("Comentários", comment) { comment = it }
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
        Text("Editor MP3: informações principais, créditos, numeração, letras, comentários e capa. Edição em lote e outros formatos serão adicionados em etapas seguintes.", color = Color(0xFF9298A5), fontSize = 11.sp)
    }
}

@Composable
private fun EditTagField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(value = value, onValueChange = onChange, label = { Text(label) },
        singleLine = true, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun EditTagArea(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(value = value, onValueChange = onChange, label = { Text(label) },
        minLines = 3, modifier = Modifier.fillMaxWidth())
}

private data class TagValues(
    val name: String, val title: String, val artist: String,
    val album: String, val genre: String, val year: String,
    val albumArtist: String, val composer: String, val track: String,
    val trackTotal: String, val discNumber: String, val discTotal: String,
    val lyrics: String, val comment: String, val cover: Bitmap?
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

private fun resizeCover(source: Bitmap): Bitmap {
    val maxSide = 1200f
    val scale = minOf(1f, maxSide / maxOf(source.width, source.height))
    if (scale >= 1f) return source
    return Bitmap.createScaledBitmap(source, (source.width * scale).toInt().coerceAtLeast(1),
        (source.height * scale).toInt().coerceAtLeast(1), true)
}

private fun writeField(tag: Tag, key: FieldKey, value: String) {
    tag.deleteField(key)
    if (value.isNotBlank()) tag.setField(key, value.trim())
}
