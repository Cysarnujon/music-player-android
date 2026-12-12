package com.nexus.music

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Bitmap.CompressFormat
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.Tag
import org.jaudiotagger.tag.images.StandardArtwork
import java.io.File

/**
 * Metadata editor (rewritten simple version).
 *
 * Flow: pick a track from the in-app library (or, secondarily, a device file)
 * -> edit the same tag fields as before -> optional one-tap suggestion
 * (Deezer/iTunes/MusicBrainz genre, or AI when a key is configured) fills
 * only empty/generic fields for review -> Salvar goes through the system
 * write-consent for MediaStore files, writes tags via a temp copy using the
 * real detected format, rescans and refreshes the library.
 */
@Composable
fun MetadataEditorScreen(
    modifier: Modifier = Modifier,
    initialUri: Uri? = null,
    onInitialUriConsumed: () -> Unit = {},
    libraryTracks: List<MusicTrack> = emptyList(),
    initialTrack: MusicTrack? = null,
    onLibraryModified: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var selectedTrack by remember { mutableStateOf<MusicTrack?>(null) }
    var fileName by rememberSaveable { mutableStateOf("") }
    var title by rememberSaveable { mutableStateOf("") }
    var artist by rememberSaveable { mutableStateOf("") }
    var album by rememberSaveable { mutableStateOf("") }
    var genre by rememberSaveable { mutableStateOf("") }
    var year by rememberSaveable { mutableStateOf("") }
    var albumArtist by rememberSaveable { mutableStateOf("") }
    var composer by rememberSaveable { mutableStateOf("") }
    var track by rememberSaveable { mutableStateOf("") }
    var trackTotal by rememberSaveable { mutableStateOf("") }
    var discNumber by rememberSaveable { mutableStateOf("") }
    var discTotal by rememberSaveable { mutableStateOf("") }
    var lyrics by rememberSaveable { mutableStateOf("") }
    var comment by rememberSaveable { mutableStateOf("") }
    var cover by remember { mutableStateOf<Bitmap?>(null) }
    var coverChanged by rememberSaveable { mutableStateOf(false) }
    var busy by rememberSaveable { mutableStateOf(false) }
    var status by rememberSaveable { mutableStateOf("Escolha uma música da biblioteca para começar.") }
    var showLibraryPicker by remember { mutableStateOf(false) }
    var showAiOrganizer by remember { mutableStateOf(false) }
    var libraryQuery by rememberSaveable { mutableStateOf("") }
    var pendingSaveAfterWriteGrant by remember { mutableStateOf(false) }
    val secrets = remember { AcoustIdSecretsStore(context) }
    var appKey by remember { mutableStateOf(secrets.read("client")) }
    var userKey by remember { mutableStateOf(secrets.read("user")) }
    var aiBaseUrl by remember { mutableStateOf(secrets.read("ai_base").ifBlank { "https://generativelanguage.googleapis.com/v1beta/openai" }) }
    var aiModel by remember { mutableStateOf(secrets.read("ai_model").ifBlank { "gemini-3.8-flash" }) }
    var aiApiKey by remember { mutableStateOf(secrets.read("ai_key")) }
    var recognition by remember { mutableStateOf<MusicRecognitionSuggestion?>(null) }
    var chosenFields by remember { mutableStateOf(setOf("title", "artist", "album", "year", "genre", "albumArtist", "composer", "track", "trackTotal", "cover")) }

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

    fun identifyMusic() {
        val uri = selectedUri ?: return
        if (appKey.isBlank()) { status = "Informe a chave de aplicação do AcoustID."; return }
        busy = true
        recognition = null
        status = "Analisando o áudio..."
        scope.launch {
            runCatching { MusicRecognitionService.identify(context, uri, appKey.trim(), userKey.trim()) }
                .onSuccess {
                    recognition = it
                    chosenFields = setOf("title", "artist", "album", "year", "genre", "albumArtist", "composer", "track", "trackTotal", "cover")
                    status = "Música identificada. Confira os campos sugeridos."
                }
                .onFailure { status = "Falha na identificação: ${it.message ?: "erro desconhecido"}" }
            busy = false
        }
    }

    fun applyRecognition() {
        val found = recognition ?: return
        if ("title" in chosenFields && found.title.isNotBlank()) title = found.title
        if ("artist" in chosenFields && found.artist.isNotBlank()) artist = found.artist
        if ("album" in chosenFields && found.album.isNotBlank()) album = found.album
        if ("year" in chosenFields && found.year.isNotBlank()) year = found.year
        if ("genre" in chosenFields && found.genre.isNotBlank()) genre = found.genre
        if ("albumArtist" in chosenFields && found.albumArtist.isNotBlank()) albumArtist = found.albumArtist
        if ("composer" in chosenFields && found.composer.isNotBlank()) composer = found.composer
        if ("track" in chosenFields && found.track.isNotBlank()) track = found.track
        if ("trackTotal" in chosenFields && found.trackTotal.isNotBlank()) trackTotal = found.trackTotal
        if ("cover" in chosenFields && found.cover != null) { cover = found.cover; coverChanged = true }
        recognition = null
        status = "Sugestões aplicadas. Revise e toque em Salvar metadados."
    }

    fun suggestMetadata() {
        val searchTitle = title.trim()
        val searchArtist = artist.trim()
        if (searchTitle.isBlank() && searchArtist.isBlank()) {
            status = "Informe título ou artista para receber sugestões."
            Toast.makeText(context, "Informe título ou artista primeiro.", Toast.LENGTH_LONG).show()
            return
        }
        busy = true
        status = "Buscando sugestões…"
        scope.launch {
            val applied = mutableListOf<String>()
            var usedAi = false
            if (aiApiKey.isNotBlank()) {
                val tempTrack = MusicTrack(
                    id = selectedTrack?.id ?: -1L,
                    title = searchTitle,
                    artist = searchArtist,
                    album = album.trim(),
                    year = year.toIntOrNull() ?: 0,
                    genre = genre.trim(),
                    folder = "",
                    duration = 0,
                    uri = selectedUri ?: return@launch,
                    albumId = selectedTrack?.albumId ?: -1L,
                    dateAdded = selectedTrack?.dateAdded ?: 0L
                )
                val aiProposed = runCatching {
                    AiMetadataAnalyzer.analyze(
                        baseUrl = aiBaseUrl,
                        apiKey = aiApiKey.trim(),
                        model = aiModel.trim().ifBlank { "gemini-3.8-flash" },
                        tracks = listOf(tempTrack)
                    )[tempTrack.id]
                }.getOrNull()
                if (aiProposed != null) {
                    usedAi = true
                    if (title.isBlank() && aiProposed.title.isNotBlank()) { title = aiProposed.title; applied += "título" }
                    if ((artist.isBlank() || artist == "Artista desconhecido") && aiProposed.artist.isNotBlank()) { artist = aiProposed.artist; applied += "artista" }
                    if ((album.isBlank() || album == "Álbum desconhecido") && aiProposed.album.isNotBlank()) { album = aiProposed.album; applied += "álbum" }
                    if (year.isBlank() && aiProposed.year.isNotBlank()) { year = aiProposed.year; applied += "ano" }
                    if (MetadataLookupService.isGenericGenre(genre) && aiProposed.genre.isNotBlank()) { genre = aiProposed.genre; applied += "gênero" }
                }
            }
            if (!usedAi) {
                val suggestion = runCatching { MetadataLookupService.search(searchTitle, searchArtist).firstOrNull() }.getOrNull()
                if (suggestion != null) {
                    if (title.isBlank() && suggestion.title.isNotBlank()) { title = suggestion.title; applied += "título" }
                    if ((artist.isBlank() || artist == "Artista desconhecido") && suggestion.artist.isNotBlank()) { artist = suggestion.artist; applied += "artista" }
                    if ((album.isBlank() || album == "Álbum desconhecido") && suggestion.album.isNotBlank()) { album = suggestion.album; applied += "álbum" }
                    if (year.isBlank() && suggestion.year.isNotBlank()) { year = suggestion.year; applied += "ano" }
                    if (MetadataLookupService.isGenericGenre(genre) && suggestion.genre.isNotBlank()) { genre = suggestion.genre; applied += "gênero" }
                    if (cover == null && suggestion.cover != null) { cover = resizeCover(suggestion.cover); coverChanged = true; applied += "capa" }
                }
            }
            busy = false
            if (applied.isEmpty()) {
                status = "Nenhuma sugestão útil encontrada. Ajuste título/artista e tente de novo."
                Toast.makeText(context, "Nenhuma sugestão encontrada.", Toast.LENGTH_LONG).show()
            } else {
                status = "Sugestões aplicadas nos campos: ${applied.joinToString(", ")}. Revise e toque em Salvar metadados."
            }
        }
    }

    fun loadUri(uri: Uri, knownTrack: MusicTrack? = null) {
        selectedUri = uri
        selectedTrack = knownTrack
        recognition = null
        busy = true
        status = "Lendo arquivo..."
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val name = displayName(context, uri) ?: "audio.mp3"
                    val temp = copyToCache(context, uri)
                    try {
                        val audio = AudioFileIO.read(temp)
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
            }.onFailure { error ->
                if (knownTrack != null) {
                    fileName = knownTrack.title
                    title = knownTrack.title
                    artist = knownTrack.artist
                    album = knownTrack.album
                    genre = knownTrack.genre
                    year = if (knownTrack.year > 0) knownTrack.year.toString() else ""
                    status = "Este formato não pôde ser lido para edição de tags (${error.message ?: "erro desconhecido"}). Os dados da biblioteca foram carregados."
                    Toast.makeText(context, "Formato não suportado para edição de tags.", Toast.LENGTH_LONG).show()
                } else {
                    selectedUri = null
                    selectedTrack = null
                    status = "Não foi possível ler o arquivo: ${error.message ?: "erro desconhecido"}"
                    Toast.makeText(context, "Não foi possível abrir este arquivo.", Toast.LENGTH_LONG).show()
                }
            }
            busy = false
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) loadUri(uri)
    }

    LaunchedEffect(initialUri, initialTrack) {
        initialUri?.let {
            loadUri(it, initialTrack)
            onInitialUriConsumed()
        }
    }

    fun doSave() {
        val uri = selectedUri ?: return
        busy = true
        status = "Salvando alterações..."
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val temp = copyToCache(context, uri)
                    try {
                        val audio = AudioFileIO.read(temp)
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
            if (result.isSuccess) {
                status = "Metadados salvos no arquivo."
                val savedPath = runCatching {
                    context.contentResolver.query(uri, arrayOf(MediaStore.Audio.Media.DATA), null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) cursor.getString(0) else null
                    }
                }.getOrNull()
                if (savedPath != null) {
                    MediaScannerConnection.scanFile(context, arrayOf(savedPath), null) { _, _ -> onLibraryModified() }
                } else {
                    onLibraryModified()
                }
            } else {
                status = "Falha ao salvar: ${result.exceptionOrNull()?.message ?: "erro desconhecido"}"
                Toast.makeText(context, "Falha ao salvar neste formato.", Toast.LENGTH_LONG).show()
            }
            busy = false
        }
    }

    val editorWriteRequestLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (pendingSaveAfterWriteGrant) {
            pendingSaveAfterWriteGrant = false
            if (result.resultCode == Activity.RESULT_OK) {
                doSave()
            } else {
                status = "Permissão de escrita cancelada. Nada foi alterado."
                Toast.makeText(context, "Permissão de escrita cancelada.", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun save() {
        val uri = selectedUri ?: return
        // MediaStore URIs cannot be written with just read permission on
        // Android 11+: the system asks the user to grant write access first.
        // Files picked through the system picker already carry that grant.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && uri.toString().startsWith("content://media/")) {
            val requested = runCatching {
                val request = MediaStore.createWriteRequest(context.contentResolver, listOf(uri))
                pendingSaveAfterWriteGrant = true
                editorWriteRequestLauncher.launch(IntentSenderRequest.Builder(request.intentSender).build())
                true
            }.getOrDefault(false)
            if (!requested) {
                status = "Não foi possível solicitar permissão de escrita."
                Toast.makeText(context, "Não foi possível solicitar permissão de escrita.", Toast.LENGTH_LONG).show()
            }
        } else {
            doSave()
        }
    }

    fun closeFile() {
        selectedUri = null
        selectedTrack = null
        recognition = null
        fileName = ""
        title = ""; artist = ""; album = ""; genre = ""; year = ""
        albumArtist = ""; composer = ""; track = ""; trackTotal = ""
        discNumber = ""; discTotal = ""; lyrics = ""; comment = ""
        cover = null; coverChanged = false
        status = "Arquivo fechado. Escolha outra música."
    }

    if (showAiOrganizer) {
        AiMetadataOrganizerScreen(
            modifier = modifier,
            tracks = libraryTracks,
            onBack = { showAiOrganizer = false },
            onApplied = onLibraryModified
        )
        return
    }

    Column(
        modifier.fillMaxSize().background(Color(0xFF0B0D12))
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column {
            Text("Editor de metadados", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text("MP3, FLAC, M4A, OGG", color = Color(0xFF9298A5), fontSize = 12.sp)
        }
        Column(
            Modifier.fillMaxWidth().background(Color(0xFF171A22), RoundedCornerShape(18.dp)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(fileName.ifBlank { "Nenhuma música selecionada" }, color = Color.White, fontWeight = FontWeight.SemiBold)
            Text("Escolha uma música da sua biblioteca ou abra um arquivo do dispositivo. O original só será alterado quando você tocar em Salvar.", color = Color(0xFF9298A5), fontSize = 12.sp)
            Button(onClick = { showLibraryPicker = true }, enabled = !busy && libraryTracks.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                Text("Escolher da biblioteca")
            }
            TextButton(onClick = { picker.launch(arrayOf("audio/*")) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text("Abrir arquivo do dispositivo")
            }
            TextButton(onClick = { showAiOrganizer = true }, enabled = !busy && libraryTracks.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                Text("Organizar com IA (todas as faixas com problema)")
            }
            if (selectedUri != null) {
                TextButton(onClick = { if (!busy) closeFile() }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text("Fechar arquivo")
                }
            }
            Text(status, color = Color(0xFF9298A5), fontSize = 12.sp)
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
                Button(onClick = ::suggestMetadata, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text("Sugerir metadados")
                }
                Button(onClick = ::save, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text("Salvar metadados")
                }
            }
            Column(
                Modifier.fillMaxWidth().background(Color(0xFF171A22), RoundedCornerShape(18.dp)).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Sugestão automática (opcional)", color = Color(0xFFB6F36B), fontWeight = FontWeight.Bold)
                Text("Sem chave, o botão Sugerir usa Deezer/iTunes e o gênero pelo artista (MusicBrainz). Se quiser usar IA, cadastre sua chave abaixo — ela fica salva só neste aparelho.", color = Color(0xFF9298A5), fontSize = 12.sp)
                OutlinedTextField(value = aiBaseUrl, onValueChange = { aiBaseUrl = it; secrets.write("ai_base", it) }, label = { Text("URL base da API de IA") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = aiModel, onValueChange = { aiModel = it; secrets.write("ai_model", it) }, label = { Text("Modelo de IA") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = aiApiKey, onValueChange = { aiApiKey = it; secrets.write("ai_key", it) }, label = { Text("Chave de API de IA") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
            }
            Column(
                Modifier.fillMaxWidth().background(Color(0xFF171A22), RoundedCornerShape(18.dp)).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Identificação musical", color = Color(0xFFB6F36B), fontWeight = FontWeight.Bold)
                Text("O áudio é analisado no aparelho; somente a impressão digital é consultada online.", color = Color(0xFF9298A5), fontSize = 12.sp)
                OutlinedTextField(value = appKey, onValueChange = { appKey = it; secrets.write("client", it) },
                    label = { Text("Chave de aplicação AcoustID") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = userKey, onValueChange = { userKey = it; secrets.write("user", it) },
                    label = { Text("Chave pessoal AcoustID") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                Text("A chave pessoal será obrigatória a partir de 01/01/2027.", color = Color(0xFF9298A5), fontSize = 11.sp)
                Button(onClick = ::identifyMusic, enabled = !busy && appKey.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                    Text("Identificar e sugerir metadados")
                }
            }
            recognition?.let { found ->
                val fields = listOf(
                    "title" to ("Título" to found.title), "artist" to ("Artista" to found.artist),
                    "album" to ("Álbum" to found.album), "year" to ("Ano" to found.year),
                    "genre" to ("Gênero" to found.genre), "albumArtist" to ("Artista do álbum" to found.albumArtist),
                    "composer" to ("Compositor" to found.composer), "track" to ("Número da faixa" to found.track),
                    "trackTotal" to ("Total de faixas" to found.trackTotal)
                )
                Column(Modifier.fillMaxWidth().background(Color(0xFF171A22), RoundedCornerShape(18.dp)).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Correspondência: ${(found.score * 100).toInt()}%", color = Color(0xFFB6F36B), fontWeight = FontWeight.Bold)
                    fields.forEach { (key, pair) ->
                        if (pair.second.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = key in chosenFields, onCheckedChange = { checked ->
                                chosenFields = if (checked) chosenFields + key else chosenFields - key
                            })
                            Column(Modifier.weight(1f)) {
                                Text(pair.first, color = Color(0xFF9298A5), fontSize = 11.sp)
                                Text(pair.second, color = Color.White, fontSize = 13.sp)
                            }
                        }
                    }
                    if (found.cover != null) Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = "cover" in chosenFields, onCheckedChange = { checked ->
                            chosenFields = if (checked) chosenFields + "cover" else chosenFields - "cover"
                        })
                        Text("Aplicar capa encontrada", color = Color.White, fontSize = 13.sp)
                    }
                    Button(onClick = ::applyRecognition, enabled = chosenFields.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                        Text("Aplicar campos selecionados")
                    }
                }
            }
        }
        if (busy) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(modifier = Modifier.height(22.dp), color = Color(0xFFB6F36B))
                Text(status, color = Color(0xFF9298A5), fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(12.dp))
        Text("Editor de áudio: informações principais, créditos, numeração, letras, comentários e capa.", color = Color(0xFF9298A5), fontSize = 11.sp)
    }

    if (showLibraryPicker) {
        AlertDialog(
            onDismissRequest = { showLibraryPicker = false },
            title = { Text("Escolher da biblioteca") },
            text = {
                Column(Modifier.fillMaxWidth().height(460.dp)) {
                    OutlinedTextField(value = libraryQuery, onValueChange = { libraryQuery = it }, label = { Text("Buscar título, artista ou álbum") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(8.dp))
                    val pickerQuery = libraryQuery.trim().lowercase()
                    val pickerTracks = remember(libraryTracks, pickerQuery) {
                        if (pickerQuery.isBlank()) libraryTracks.take(100)
                        else libraryTracks.filter { track -> "${track.title} ${track.artist} ${track.album}".lowercase().contains(pickerQuery) }.take(100)
                    }
                    if (pickerTracks.isEmpty()) {
                        Text(if (libraryTracks.isEmpty()) "Sua biblioteca ainda está carregando…" else "Nenhuma música encontrada.", color = Color(0xFF9298A5), fontSize = 12.sp)
                    } else {
                        LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                            items(pickerTracks, key = { it.id }) { track ->
                                Row(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                        .clickable { showLibraryPicker = false; loadUri(track.uri, track) }
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Rounded.MusicNote, null, tint = Color(0xFF9298A5))
                                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                                        Text(track.title, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${track.artist} • ${track.album}", color = Color(0xFF9298A5), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showLibraryPicker = false }) { Text("Fechar") } }
        )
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
    // Jaudiotagger detects the format from the file extension, but downloads
    // often lie about it (Opus/M4A audio saved as ".mp3"). Sniff the real
    // container from the first bytes first; fall back to name, then MIME.
    val input = context.contentResolver.openInputStream(uri)?.buffered()
        ?: error("Não foi possível abrir o arquivo selecionado.")
    input.use { buffered ->
        val header = ByteArray(16)
        buffered.mark(16)
        var read = 0
        while (read < header.size) {
            val count = buffered.read(header, read, header.size - read)
            if (count == -1) break
            read += count
        }
        buffered.reset()
        val extension = sniffAudioExtension(header)
            ?: displayName(context, uri)?.substringAfterLast('.', "")?.lowercase()
                ?.takeIf { it.matches(Regex("[a-z0-9]{2,5}")) }
            ?: when (context.contentResolver.getType(uri)) {
                "audio/flac", "audio/x-flac" -> "flac"
                "audio/mp4", "audio/x-m4a" -> "m4a"
                "audio/ogg" -> "ogg"
                "audio/opus" -> "opus"
                "audio/wav", "audio/x-wav" -> "wav"
                else -> "mp3"
            }
        val temp = File.createTempFile("nexus_tag_", ".$extension", context.cacheDir)
        temp.outputStream().use { output -> buffered.copyTo(output) }
        return temp
    }
}

private fun sniffAudioExtension(header: ByteArray): String? {
    fun ascii(offset: Int, length: Int): String =
        if (header.size >= offset + length) String(header, offset, length, Charsets.US_ASCII) else ""
    return when {
        ascii(0, 3) == "ID3" -> "mp3"
        header.size >= 2 && (header[0].toInt() and 0xFF) == 0xFF && (header[1].toInt() and 0xE0) == 0xE0 -> "mp3"
        ascii(0, 4) == "OggS" -> "ogg"
        ascii(0, 4) == "fLaC" -> "flac"
        ascii(4, 4) == "ftyp" -> "m4a"
        ascii(0, 4) == "RIFF" -> "wav"
        ascii(0, 4) == "FORM" -> "aif"
        else -> null
    }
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

private data class AiCorrection(
    val id: String,
    val trackId: Long,
    val trackTitle: String,
    val trackArtist: String,
    val field: String,
    val current: String,
    val proposed: String
)

private val TITLE_SUFFIX_PATTERN = Regex("(?i)\\s*[\\(\\[][^\\])]*(official|oficial|clipe|video|vídeo|audio|áudio|lyrics|legendado|legendas?)[^\\])]*[\\)\\]]\\s*$")
private val TITLE_PREFIX_PATTERN = Regex("^\\s*\\d{1,3}\\s*[-_.]\\s*")
private val WHITESPACE_PATTERN = Regex("\\s+")

private fun cleanTrackTitle(raw: String): String {
    var cleaned = raw.replace('_', ' ')
    cleaned = cleaned.replace(TITLE_SUFFIX_PATTERN, "")
    cleaned = cleaned.replace(TITLE_PREFIX_PATTERN, "")
    cleaned = cleaned.replace(WHITESPACE_PATTERN, " ").trim()
    return cleaned
}

private fun aiFieldLabel(field: String): String = when (field) {
    "title" -> "Título"
    "artist" -> "Artista"
    "album" -> "Álbum"
    "genre" -> "Gênero"
    "year" -> "Ano"
    else -> field
}

/**
 * Batch AI organizer, deliberately separate from the Deezer/iTunes lookup:
 * only the configured LLM analyzes the problematic tracks (in batches),
 * corrections land in a review list, and applying writes tags through the
 * same consent + temp-copy flow as the single-track editor. Nothing runs
 * in the background — everything happens on button taps.
 */
@Composable
private fun AiMetadataOrganizerScreen(
    modifier: Modifier = Modifier,
    tracks: List<MusicTrack>,
    onBack: () -> Unit,
    onApplied: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val secrets = remember { AcoustIdSecretsStore(context) }
    var aiBaseUrl by remember { mutableStateOf(secrets.read("ai_base").ifBlank { "https://generativelanguage.googleapis.com/v1beta/openai" }) }
    var aiModel by remember { mutableStateOf(secrets.read("ai_model").ifBlank { "gemini-3.8-flash" }) }
    var aiApiKey by remember { mutableStateOf(secrets.read("ai_key")) }
    var corrections by remember { mutableStateOf<List<AiCorrection>>(emptyList()) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var analyzing by remember { mutableStateOf(false) }
    var applying by remember { mutableStateOf(false) }
    var cancelRequested by remember { mutableStateOf(false) }
    var pendingApplyAfterWriteGrant by remember { mutableStateOf(false) }
    var progressText by remember { mutableStateOf("") }
    val tracksById = remember(tracks) { tracks.associateBy { it.id } }

    fun analyzeAllWithAi() {
        if (aiApiKey.isBlank()) {
            progressText = "Informe sua chave de API de IA acima."
            Toast.makeText(context, "Informe sua chave de API de IA.", Toast.LENGTH_LONG).show()
            return
        }
        val variantTrackIds = tracks.groupBy { MetadataLookupService.normalizeName(it.artist) }.values
            .flatMap { group ->
                val forms = group.groupingBy { it.artist }.eachCount().keys
                if (forms.size > 1) group.map { it.id } else emptyList()
            }
            .toSet()
        val targets = tracks.filter { track ->
            track.artist.isBlank() || track.artist == "Artista desconhecido" ||
                track.album.isBlank() || track.album == "Álbum desconhecido" ||
                track.year == 0 || MetadataLookupService.isGenericGenre(track.genre) ||
                cleanTrackTitle(track.title) != track.title || track.id in variantTrackIds
        }
        if (targets.isEmpty()) {
            progressText = "Nenhuma faixa com problema encontrada para a IA analisar."
            return
        }
        analyzing = true
        cancelRequested = false
        corrections = emptyList()
        selectedIds = emptySet()
        progressText = "IA analisando ${targets.size} faixas…"
        scope.launch {
            val additions = mutableListOf<AiCorrection>()
            val knownIds = mutableSetOf<String>()
            var failedBatches = 0
            var firstError: String? = null
            var analyzedCount = 0
            for (batch in targets.chunked(40)) {
                if (cancelRequested) break
                progressText = "IA analisando $analyzedCount/${targets.size}…"
                val batchResult = runCatching {
                    AiMetadataAnalyzer.analyze(
                        baseUrl = aiBaseUrl,
                        apiKey = aiApiKey.trim(),
                        model = aiModel.trim().ifBlank { "gemini-3.8-flash" },
                        tracks = batch
                    )
                }
                batchResult.onSuccess { proposals ->
                    batch.forEach { track ->
                        val proposed = proposals[track.id] ?: return@forEach
                        fun propose(field: String, current: String, value: String) {
                            if (value.isBlank() || value == current) return
                            val id = "${track.id}:$field"
                            if (id in knownIds) return
                            knownIds += id
                            additions += AiCorrection(id, track.id, track.title, track.artist, field, current, value)
                        }
                        propose("genre", track.genre, proposed.genre)
                        propose("artist", track.artist, proposed.artist)
                        propose("album", track.album, proposed.album)
                        propose("title", track.title, proposed.title)
                        propose("year", if (track.year > 0) track.year.toString() else "", proposed.year)
                    }
                    corrections = corrections + additions.takeLast(additions.size - (corrections.size))
                    selectedIds = corrections.map { it.id }.toSet()
                }.onFailure { error ->
                    failedBatches++
                    if (firstError == null) firstError = error.message
                    if (error.message?.contains("401") == true || error.message?.contains("403") == true) {
                        cancelRequested = true
                    }
                }
                analyzedCount += batch.size
                kotlinx.coroutines.delay(600L)
            }
            analyzing = false
            progressText = (if (cancelRequested) "Análise cancelada. " else "Análise concluída: ") +
                "${additions.size} sugestões da IA" +
                if (failedBatches > 0) " • $failedBatches lote(s) falharam${firstError?.let { " (ex.: $it)" } ?: ""}." else "."
        }
    }

    fun queryDataPath(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(android.provider.MediaStore.Audio.Media.DATA), null, null, null)?.use { cursor ->
            if (cursor.moveToNext()) cursor.getString(0) else null
        }
    }.getOrNull()

    fun doApplySelected() {
        val selected = corrections.filter { it.id in selectedIds }
        if (selected.isEmpty()) return
        applying = true
        cancelRequested = false
        progressText = "Aplicando correções…"
        scope.launch {
            val byTrack = selected.groupBy { it.trackId }
            var done = 0
            var failures = 0
            var firstFailureMessage: String? = null
            val appliedCorrectionIds = mutableSetOf<String>()
            val appliedPaths = mutableListOf<String>()
            for ((trackId, correctionsForTrack) in byTrack) {
                if (cancelRequested) break
                val track = tracksById[trackId]
                if (track == null) {
                    done++
                    continue
                }
                progressText = "Aplicando $done/${byTrack.size}: ${track.title}"
                val failureMessage = withContext(Dispatchers.IO) {
                    val result = runCatching {
                        val temp = copyToCache(context, track.uri)
                        try {
                            val audio = AudioFileIO.read(temp)
                            val tag = audio.tagOrCreateAndSetDefault
                            correctionsForTrack.forEach { correction ->
                                when (correction.field) {
                                    "title" -> writeField(tag, FieldKey.TITLE, correction.proposed)
                                    "artist" -> writeField(tag, FieldKey.ARTIST, correction.proposed)
                                    "album" -> writeField(tag, FieldKey.ALBUM, correction.proposed)
                                    "genre" -> writeField(tag, FieldKey.GENRE, correction.proposed)
                                    "year" -> writeField(tag, FieldKey.YEAR, correction.proposed)
                                }
                            }
                            audio.commit()
                            val output = context.contentResolver.openOutputStream(track.uri, "wt")
                                ?: error("O provedor do arquivo não permite gravação.")
                            output.use { stream -> temp.inputStream().use { it.copyTo(stream) } }
                        } finally { temp.delete() }
                    }
                    if (result.isSuccess) null else result.exceptionOrNull()?.message
                }
                if (failureMessage == null) {
                    appliedCorrectionIds += correctionsForTrack.map { it.id }
                    queryDataPath(track.uri)?.let { appliedPaths += it }
                } else {
                    failures++
                    if (firstFailureMessage == null) firstFailureMessage = failureMessage
                }
                done++
            }
            applying = false
            corrections = corrections.filter { it.id !in appliedCorrectionIds }
            selectedIds = selectedIds - appliedCorrectionIds
            val failureDetail = firstFailureMessage?.let { " (ex.: $it)" } ?: ""
            progressText = "Concluído: ${appliedCorrectionIds.size} correções aplicadas" +
                if (failures > 0) " • $failures faixas falharam$failureDetail." else "."
            if (failures > 0) {
                Toast.makeText(context, "$failures faixas falharam (formato ou permissão).", Toast.LENGTH_LONG).show()
            }
            if (appliedPaths.isNotEmpty()) {
                MediaScannerConnection.scanFile(context, appliedPaths.toTypedArray(), null) { _, _ -> onApplied() }
            }
        }
    }

    val organizerWriteRequestLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (pendingApplyAfterWriteGrant) {
            pendingApplyAfterWriteGrant = false
            if (result.resultCode == Activity.RESULT_OK) {
                doApplySelected()
            } else {
                progressText = "Permissão de escrita cancelada. Nada foi alterado."
            }
        }
    }

    fun applySelected() {
        val selected = corrections.filter { it.id in selectedIds }
        if (selected.isEmpty()) return
        val mediaUris = selected.mapNotNull { tracksById[it.trackId]?.uri }
            .filter { it.toString().startsWith("content://media/") }
            .distinct()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && mediaUris.isNotEmpty()) {
            val requested = runCatching {
                val request = MediaStore.createWriteRequest(context.contentResolver, mediaUris)
                pendingApplyAfterWriteGrant = true
                organizerWriteRequestLauncher.launch(IntentSenderRequest.Builder(request.intentSender).build())
                true
            }.getOrDefault(false)
            if (!requested) {
                progressText = "Não foi possível solicitar permissão de escrita."
            }
        } else {
            doApplySelected()
        }
    }

    Column(
        modifier.fillMaxSize().background(Color(0xFF0B0D12))
            .padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, "Voltar ao editor", tint = Color.White) }
            Column(Modifier.weight(1f)) {
                Text("Organizar com IA", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                Text("A IA analisa todas as faixas com problema e sugere as correções — sem Deezer/iTunes neste fluxo", color = Color(0xFF9298A5), fontSize = 12.sp)
            }
        }
        Column(
            Modifier.fillMaxWidth().background(Color(0xFF171A22), RoundedCornerShape(16.dp)).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(value = aiBaseUrl, onValueChange = { aiBaseUrl = it; secrets.write("ai_base", it) }, label = { Text("URL base da API") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = aiModel, onValueChange = { aiModel = it; secrets.write("ai_model", it) }, label = { Text("Modelo") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = aiApiKey, onValueChange = { aiApiKey = it; secrets.write("ai_key", it) }, label = { Text("Chave de API") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
            Button(onClick = ::analyzeAllWithAi, enabled = !analyzing && !applying && aiApiKey.isNotBlank() && tracks.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                Text("Analisar todas com IA")
            }
            if (aiApiKey.isBlank()) {
                Text("Cole sua chave para liberar a análise com IA. Ela fica salva só neste aparelho.", color = Color(0xFF9298A5), fontSize = 11.sp)
            }
        }
        if (analyzing || applying) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(modifier = Modifier.height(22.dp), color = Color(0xFFB6F36B))
                Text(progressText, color = Color(0xFF9298A5), fontSize = 12.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { cancelRequested = true }) { Text("Cancelar") }
            }
        } else if (progressText.isNotBlank()) {
            Text(progressText, color = Color(0xFF9298A5), fontSize = 12.sp)
        }
        if (corrections.isEmpty()) {
            Text(
                if (tracks.isEmpty()) "Sua biblioteca ainda está carregando…"
                else "Toque em “Analisar todas com IA” para a IA estudar as faixas com problema (gênero genérico/vazio, artista/álbum desconhecido, ano faltando, títulos sujos e grafias diferentes do mesmo artista) e montar a lista de correções para você revisar.",
                color = Color(0xFF9298A5), fontSize = 13.sp
            )
        } else {
            LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item(key = "ai_header") {
                    Text("Sugerido por IA (${corrections.size})", color = Color(0xFFB6F36B), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                items(corrections, key = { it.id }) { correction ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF171A22))
                            .clickable {
                                selectedIds = if (correction.id in selectedIds) selectedIds - correction.id else selectedIds + correction.id
                            }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = correction.id in selectedIds, onCheckedChange = { checked ->
                            selectedIds = if (checked) selectedIds + correction.id else selectedIds - correction.id
                        })
                        Column(Modifier.weight(1f)) {
                            val currentLabel = correction.current.ifBlank { "(vazio)" }
                            Text("${correction.trackTitle} — ${correction.trackArtist}", color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${aiFieldLabel(correction.field)}: \"$currentLabel\" → \"${correction.proposed}\"", color = Color(0xFF9298A5), fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            Button(onClick = ::applySelected, enabled = !analyzing && !applying && selectedIds.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                Text("Aplicar selecionados (${selectedIds.size})")
            }
        }
    }
}
