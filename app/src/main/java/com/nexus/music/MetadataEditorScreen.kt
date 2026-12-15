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
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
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
    onLibraryModified: () -> Unit = {},
    drawerOpen: Boolean = false
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var selectedTrackId by rememberSaveable { mutableStateOf<Long?>(null) }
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
    // coverChanged must NOT be saveable: the Bitmap itself is not restored,
    // and a restored `true` with cover == null would delete the artwork on
    // save instead of applying the chosen cover.
    var coverChanged by remember { mutableStateOf(false) }
    // busy must NOT be saveable either: navigating away/rotating mid-load
    // saves busy=true while the finally-block runs on the cancelled scope
    // and never updates the saved copy — buttons stayed dead on return.
    var busy by remember { mutableStateOf(false) }
    var status by rememberSaveable { mutableStateOf("Escolha uma música da biblioteca para começar.") }
    var showLibraryPicker by remember { mutableStateOf(false) }
    var libraryQuery by rememberSaveable { mutableStateOf("") }
    var pendingSaveAfterWriteGrant by rememberSaveable { mutableStateOf(false) }
    // Snapshot of the field values as loaded (or last saved). Used to detect
    // unsaved edits before discarding them (close file / switch track).
    // Saveable (encoded, see snapshotSeparator) so the dirty-check still
    // works after tab switches/rotation restore the saveable fields.
    var loadedSnapshot by rememberSaveable { mutableStateOf<String?>(null) }
    var showDiscardDialog by remember { mutableStateOf(false) }
    var pendingTrackToLoad by remember { mutableStateOf<MusicTrack?>(null) }
    var pendingUriToLoad by remember { mutableStateOf<Uri?>(null) }
    var showBlankedWarning by remember { mutableStateOf(false) }
    var blankedLabels by remember { mutableStateOf<List<String>>(emptyList()) }
    // "Genre by artist" batch apply (see the card in the form below).
    var genreArtistTarget by rememberSaveable { mutableStateOf("") }
    var artistGenreInput by rememberSaveable { mutableStateOf("") }
    var showArtistPicker by remember { mutableStateOf(false) }
    var artistPickerQuery by rememberSaveable { mutableStateOf("") }
    var pendingArtistGenreAfterGrant by rememberSaveable { mutableStateOf(false) }
    var genreApplyJob by remember { mutableStateOf<Job?>(null) }
    var genreApplyProgress by remember { mutableStateOf(0 to 0) }
    var genreApplyResult by rememberSaveable { mutableStateOf("") }

    fun currentFieldValues(): List<String> = listOf(
        title, artist, album, genre, year, albumArtist, composer,
        track, trackTotal, discNumber, discTotal, lyrics, comment
    )

    fun snapshotOf(values: List<String>): String = values.joinToString(separator = snapshotSeparator)

    fun isDirty(): Boolean =
        loadedSnapshot != null && (loadedSnapshot != snapshotOf(currentFieldValues()) || coverChanged)

    BackHandler(enabled = !drawerOpen && isDirty()) {
        if (!busy) {
            pendingTrackToLoad = null
            pendingUriToLoad = null
            showDiscardDialog = true
        }
    }

    fun markLoadedSnapshot(values: List<String> = currentFieldValues()) {
        loadedSnapshot = snapshotOf(values)
    }

    // --- Genre-by-artist batch helpers -------------------------------------
    // Target defaults to the primary artist of the loaded track; choosing
    // an artist in the picker overrides it explicitly.
    fun effectiveGenreArtist(): String {
        if (genreArtistTarget.isNotBlank()) return genreArtistTarget
        val selectedTrack = libraryTracks.firstOrNull { it.id == selectedTrackId }
        if (selectedTrack != null) return ArtistNames.primaryArtistOf(selectedTrack)
        if (selectedUri != null) return ArtistNames.primaryArtistOf(artist, title)
        return ""
    }

    fun tracksOfGenreArtist(name: String): List<MusicTrack> =
        if (name.isBlank()) emptyList()
        else libraryTracks.filter { ArtistNames.primaryArtistOf(it) == name }

    fun suggestedGenreForArtist(name: String, artistTracks: List<MusicTrack>): String? =
        MetadataLookupService.curatedArtistGenres[MetadataLookupService.normalizeName(name)]
            ?: artistTracks.map { it.genre.trim() }
                .filter { it.isNotEmpty() && !MetadataLookupService.isGenericGenre(it) }
                .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key

    val genreTargetName = effectiveGenreArtist()
    val genreTargetTracks = remember(libraryTracks, genreTargetName) {
        tracksOfGenreArtist(genreTargetName)
    }
    val genreTargetSuggestion = remember(genreTargetName, genreTargetTracks) {
        suggestedGenreForArtist(genreTargetName, genreTargetTracks)
    }
    val genreTargetCurrentGenres = remember(genreTargetTracks) {
        genreTargetTracks.groupingBy { it.genre.ifBlank { "Gênero não informado" } }
            .eachCount().entries.sortedByDescending { it.value }.take(3)
    }
    val existingGenres = remember(libraryTracks) {
        libraryTracks.groupingBy { it.genre.trim() }.eachCount().entries
            .filter { it.key.isNotEmpty() && it.key != "Gênero não informado" }
            .sortedBy { it.key.lowercase() }
            .map { it.key to it.value }
    }
    val artistAnalysis = remember(libraryTracks) {
        ArtistNames.analyzeArtistCredits(
            libraryTracks.map { track -> ArtistNames.ArtistCreditInput(track.artist, ArtistNames.allArtistsOf(track)) }
        )
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            // Decode off the main thread: cover images can be huge. Capture
            // the current selection so a late decode cannot apply its cover
            // to a track the user has since switched to.
            val uriAtPick = selectedUri
            scope.launch {
                val decoded = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            BitmapFactory.decodeStream(input)
                        }
                    }
                }
                decoded.onSuccess { bitmap ->
                    if (selectedUri != uriAtPick) {
                        // User switched tracks while decoding: drop the result.
                    } else if (bitmap != null) {
                        cover = resizeCover(bitmap)
                        coverChanged = true
                    } else {
                        status = "Não foi possível abrir a imagem selecionada."
                    }
                }.onFailure { status = "Não foi possível abrir a imagem: ${it.message}" }
            }
        }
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
            try {
                val applied = mutableListOf<String>()
                run {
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
                if (applied.isEmpty()) {
                    status = "Nenhuma sugestão útil encontrada. Ajuste título/artista e tente de novo."
                    Toast.makeText(context, "Nenhuma sugestão encontrada.", Toast.LENGTH_LONG).show()
                } else {
                    status = "Sugestões aplicadas nos campos: ${applied.joinToString(", ")}. Revise e toque em Salvar metadados."
                }
            } finally {
                // finally (not a plain assignment after withContext): leaving
                // the screen/rotation cancels this scope mid-flight, and a
                // missing reset left every button dead with busy=true.
                busy = false
            }
        }
    }

    fun loadUri(uri: Uri, knownTrack: MusicTrack? = null) {
        selectedUri = uri
        selectedTrackId = knownTrack?.id
        busy = true
        status = "Lendo arquivo..."
        scope.launch {
          try {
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
                markLoadedSnapshot()
                status = "Arquivo carregado. Faça as alterações e salve."
            }.onFailure { error ->
                if (knownTrack != null) {
                    // Clear every field first: a partial prefill must never
                    // inherit credits/numbering/lyrics from the previous file.
                    fileName = knownTrack.title
                    title = knownTrack.title
                    artist = knownTrack.artist
                    album = knownTrack.album
                    genre = knownTrack.genre
                    year = if (knownTrack.year > 0) knownTrack.year.toString() else ""
                    albumArtist = ""
                    composer = ""
                    track = ""
                    trackTotal = ""
                    discNumber = ""
                    discTotal = ""
                    lyrics = ""
                    comment = ""
                    cover = null
                    coverChanged = false
                    markLoadedSnapshot()
                    status = "Este formato não pôde ser lido para edição de tags (${error.message ?: "erro desconhecido"}). Os dados da biblioteca foram carregados."
                    Toast.makeText(context, "Formato não suportado para edição de tags.", Toast.LENGTH_LONG).show()
                } else {
                    selectedUri = null
                    selectedTrackId = null
                    status = "Não foi possível ler o arquivo: ${error.message ?: "erro desconhecido"}"
                    Toast.makeText(context, "Não foi possível abrir este arquivo.", Toast.LENGTH_LONG).show()
                }
            }
          } finally {
            busy = false
          }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            // Persist the grant so the restored URI still works after reboot.
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            if (isDirty()) {
                pendingUriToLoad = uri
                pendingTrackToLoad = null
                showDiscardDialog = true
            } else {
                loadUri(uri)
            }
        }
    }

    LaunchedEffect(initialUri, initialTrack) {
        initialUri?.let { uri ->
            if (isDirty()) {
                pendingUriToLoad = uri
                pendingTrackToLoad = initialTrack
                showDiscardDialog = true
            } else {
                loadUri(uri, initialTrack)
            }
            onInitialUriConsumed()
        }
    }

    fun doSave() {
        val uri = selectedUri ?: return
        ArtistNames.canonicalCommaArtistField(artist).takeIf { it.isNotEmpty() }?.let { artist = it }
        // Capture values up-front: the IO block reads state sequentially, so
        // edits made during the save would otherwise be half-written and
        // then marked as saved by markLoadedSnapshot().
        val capturedValues = currentFieldValues()
        busy = true
        status = "Salvando alterações..."
        scope.launch {
          try {
            var committed = false
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val temp = copyToCache(context, uri)
                    try {
                        val audio = AudioFileIO.read(temp)
                        val tag = audio.tagOrCreateAndSetDefault
                        writeField(tag, FieldKey.TITLE, capturedValues[0])
                        writeField(tag, FieldKey.ARTIST, capturedValues[1])
                        writeField(tag, FieldKey.ALBUM, capturedValues[2])
                        writeField(tag, FieldKey.GENRE, capturedValues[3])
                        writeField(tag, FieldKey.YEAR, capturedValues[4])
                        writeField(tag, FieldKey.ALBUM_ARTIST, capturedValues[5])
                        writeField(tag, FieldKey.COMPOSER, capturedValues[6])
                        writeField(tag, FieldKey.TRACK, capturedValues[7])
                        writeField(tag, FieldKey.TRACK_TOTAL, capturedValues[8])
                        writeField(tag, FieldKey.DISC_NO, capturedValues[9])
                        writeField(tag, FieldKey.DISC_TOTAL, capturedValues[10])
                        writeField(tag, FieldKey.LYRICS, capturedValues[11])
                        writeField(tag, FieldKey.COMMENT, capturedValues[12])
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
                        writeTempBackToUri(context, uri, temp)
                        committed = true
                    } finally {
                        // Only discard the temp after a verified write-back.
                        // If it failed midway, "wt" may already have truncated
                        // the original — this temp is the last good copy.
                        if (committed) temp.delete()
                    }
                }
            }
            if (result.isSuccess) {
                coverChanged = false
                markLoadedSnapshot(capturedValues)
                status = "Metadados salvos no arquivo."
                Toast.makeText(context, "Metadados salvos com sucesso.", Toast.LENGTH_LONG).show()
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
                status = "Falha ao salvar: ${result.exceptionOrNull()?.message ?: "erro desconhecido"}. A cópia temporária foi preservada no cache para recuperação."
                Toast.makeText(context, "Falha ao salvar neste formato.", Toast.LENGTH_LONG).show()
            }
          } finally {
            busy = false
          }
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

    // Local functions cannot be called before their declaration point, so
    // save() (declared first) dispatches through this holder, assigned below.
    var performSave: () -> Unit = {}

    fun save() {
        // writeField deletes empty fields: warn once when a field that had a
        // value when loaded is now blank, so clearing is a choice, not a surprise.
        val snapshot = loadedSnapshot?.split(snapshotSeparator)
        if (snapshot != null) {
            val labels = listOf(
                "Título", "Artista", "Álbum", "Gênero", "Ano", "Artista do álbum",
                "Compositor", "Faixa nº", "Total de faixas", "Disco nº",
                "Total de discos", "Letra", "Comentários"
            )
            val blanked = labels.mapIndexedNotNull { index, label ->
                if (currentFieldValues()[index].isBlank() && snapshot.getOrNull(index)?.isNotBlank() == true) label else null
            }
            if (blanked.isNotEmpty()) {
                blankedLabels = blanked
                showBlankedWarning = true
                return
            }
        }
        performSave()
    }

    fun proceedSave() {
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
                pendingSaveAfterWriteGrant = false
                status = "Não foi possível solicitar permissão de escrita."
                Toast.makeText(context, "Não foi possível solicitar permissão de escrita.", Toast.LENGTH_LONG).show()
            }
        } else {
            doSave()
        }
    }

    performSave = { proceedSave() }

    // --- Genre-by-artist batch apply --------------------------------------
    // Holder indirection like performSave: the consent launcher (declared
    // first) dispatches here, assigned after performArtistGenreApply.
    var performArtistGenreApplyRef: () -> Unit = {}

    val artistGenreWriteLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (pendingArtistGenreAfterGrant) {
            pendingArtistGenreAfterGrant = false
            if (result.resultCode == Activity.RESULT_OK) {
                performArtistGenreApplyRef()
            } else {
                genreApplyResult = "Permissão de escrita cancelada. Nada foi alterado."
                status = genreApplyResult
                Toast.makeText(context, "Permissão de escrita cancelada.", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun requestArtistGenreApply() {
        val targetName = effectiveGenreArtist().trim()
        val desiredGenre = artistGenreInput.trim()
        if (targetName.isBlank() || desiredGenre.isBlank()) {
            genreApplyResult = "Escolha um artista e informe o gênero para aplicar."
            status = genreApplyResult
            return
        }
        val targets = tracksOfGenreArtist(targetName)
            .filter { !it.genre.equals(desiredGenre, ignoreCase = true) }
        if (targets.isEmpty()) {
            genreApplyResult =
                "Todas as ${tracksOfGenreArtist(targetName).size} músicas de $targetName já estão com o gênero “$desiredGenre”."
            status = genreApplyResult
            return
        }
        val mediaUris = targets.map { it.uri }
            .filter { it.toString().startsWith("content://media/") }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && mediaUris.isNotEmpty()) {
            val requested = runCatching {
                val request = MediaStore.createWriteRequest(context.contentResolver, mediaUris)
                pendingArtistGenreAfterGrant = true
                artistGenreWriteLauncher.launch(IntentSenderRequest.Builder(request.intentSender).build())
                true
            }.getOrDefault(false)
            if (!requested) {
                pendingArtistGenreAfterGrant = false
                genreApplyResult = "Não foi possível solicitar permissão de escrita para o lote."
                status = genreApplyResult
            }
        } else {
            performArtistGenreApplyRef()
        }
    }

    fun performArtistGenreApply() {
        val targetName = effectiveGenreArtist().trim()
        val desiredGenre = artistGenreInput.trim()
        if (targetName.isBlank() || desiredGenre.isBlank()) return
        val targets = tracksOfGenreArtist(targetName)
            .filter { !it.genre.equals(desiredGenre, ignoreCase = true) }
        if (targets.isEmpty()) return
        busy = true
        genreApplyProgress = 0 to targets.size
        genreApplyResult = ""
        genreApplyJob = scope.launch {
            try {
                var applied = 0
                val appliedUris = mutableListOf<Uri>()
                val savedPaths = mutableListOf<String>()
                val failures = mutableListOf<String>()
                var cancelled = false
                for ((index, track) in targets.withIndex()) {
                    genreApplyProgress = index to targets.size
                    if (!isActive) { cancelled = true; break }
                    var failureMessage: String? = null
                    var savedPath: String? = null
                    var success = false
                    try {
                        success = withContext(Dispatchers.IO) {
                            var temp: File? = null
                            var writeBackStarted = false
                            try {
                                temp = copyToCache(context, track.uri)
                                val audio = AudioFileIO.read(temp)
                                val tag = audio.tagOrCreateAndSetDefault
                                writeField(tag, FieldKey.GENRE, desiredGenre)
                                audio.commit()
                                writeBackStarted = true
                                writeTempBackToUri(context, track.uri, temp)
                                savedPath = runCatching {
                                    context.contentResolver.query(
                                        track.uri, arrayOf(MediaStore.Audio.Media.DATA), null, null, null
                                    )?.use { cursor ->
                                        if (cursor.moveToFirst()) cursor.getString(0) else null
                                    }
                                }.getOrNull()
                                temp.delete()
                                true
                            } catch (e: Exception) {
                                failureMessage =
                                    "${track.title} — ${e.message?.take(140) ?: "erro desconhecido"}"
                                // Before write-back the original is untouched,
                                // so the temp is disposable. Once write-back
                                // started the original may be truncated and
                                // the temp stays in cache as recovery copy.
                                if (!writeBackStarted) temp?.delete()
                                false
                            }
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        cancelled = true
                        break
                    }
                    if (success) {
                        applied++
                        appliedUris += track.uri
                        savedPath?.let { savedPaths += it }
                    } else if (failureMessage != null) {
                        failures += failureMessage!!
                    }
                    if (!isActive) { cancelled = true; break }
                }
                genreApplyProgress = targets.size to targets.size
                val summary = buildString {
                    if (cancelled) append("Aplicação cancelada: ")
                    append("Gênero “$desiredGenre” aplicado em $applied de ${targets.size} músicas de $targetName.")
                    if (failures.isNotEmpty()) {
                        append("\nFalhas (${failures.size}):")
                        failures.take(3).forEach { append("\n• $it") }
                        if (failures.size > 3) append("\n• …e mais ${failures.size - 3}")
                    }
                }
                genreApplyResult = summary
                status = summary.lineSequence().first()
                if (selectedUri != null && selectedUri in appliedUris) {
                    genre = desiredGenre
                }
                if (savedPaths.isNotEmpty()) {
                    MediaScannerConnection.scanFile(context, savedPaths.toTypedArray(), null) { _, _ ->
                        onLibraryModified()
                    }
                } else if (applied > 0) {
                    onLibraryModified()
                }
                Toast.makeText(
                    context,
                    if (cancelled) "Aplicação cancelada ($applied/${targets.size})"
                    else "Gêneros atualizados: $applied/${targets.size}",
                    Toast.LENGTH_LONG
                ).show()
            } finally {
                busy = false
                genreApplyJob = null
                genreApplyProgress = 0 to 0
            }
        }
    }

    performArtistGenreApplyRef = { performArtistGenreApply() }

    fun closeFile() {
        loadedSnapshot = null
        selectedUri = null
        selectedTrackId = null
        fileName = ""
        title = ""; artist = ""; album = ""; genre = ""; year = ""
        albumArtist = ""; composer = ""; track = ""; trackTotal = ""
        discNumber = ""; discTotal = ""; lyrics = ""; comment = ""
        cover = null; coverChanged = false
        status = "Arquivo fechado. Escolha outra música."
    }

    Column(
        modifier.fillMaxSize().background(Color(0xFF0B0D12))
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Column {
            Text("Editor de metadados", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text("MP3, FLAC, M4A, OGG, WAV e outros formatos legíveis", color = Color(0xFF9298A5), fontSize = 12.sp)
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
            if (libraryTracks.isEmpty()) {
                Text("A biblioteca ainda está carregando ou está vazia — aguarde o carregamento ou use “Abrir arquivo do dispositivo”.", color = Color(0xFF9298A5), fontSize = 11.sp)
            }
            TextButton(onClick = { picker.launch(arrayOf("audio/*")) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text("Abrir arquivo do dispositivo")
            }
            if (selectedUri != null) {
                TextButton(
                    onClick = { if (!busy && isDirty()) showDiscardDialog = true else if (!busy) closeFile() },
                    enabled = !busy, modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Fechar arquivo")
                }
            }
            Text(status, color = Color(0xFF9298A5), fontSize = 12.sp)
        }
        if (libraryTracks.isNotEmpty()) {
            val sortedVariantGroups = artistAnalysis.variantGroups.sortedWith(
                compareByDescending<ArtistNames.ArtistSpellingGroup> { it.totalTracks }.thenBy { it.key }
            )
            val analysisSummary = buildList {
                val variantCount = sortedVariantGroups.size
                add(
                    when {
                        variantCount == 0 -> "Nenhum artista com grafias diferentes"
                        variantCount == 1 -> "1 artista com grafia diferente"
                        else -> "$variantCount artistas com grafias diferentes"
                    }
                )
                if (artistAnalysis.unknownTracks > 0) {
                    add(if (artistAnalysis.unknownTracks == 1) "1 faixa desconhecida" else "${artistAnalysis.unknownTracks} faixas desconhecidas")
                }
                if (artistAnalysis.commaTracks > 0) {
                    add(if (artistAnalysis.commaTracks == 1) "1 faixa com vírgula" else "${artistAnalysis.commaTracks} faixas com vírgula")
                }
            }.joinToString(" · ")
            Column(
                Modifier.fillMaxWidth().background(Color(0xFF171A22), RoundedCornerShape(18.dp)).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Análise de artistas", color = Color(0xFFB6F36B), fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    IconButton(
                        onClick = {
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "Análise de artistas — Nexus Music")
                                putExtra(Intent.EXTRA_TEXT, ArtistNames.artistAnalysisReport(artistAnalysis))
                            }
                            runCatching { context.startActivity(Intent.createChooser(shareIntent, "Compartilhar análise")) }
                                .onFailure { Toast.makeText(context, "Não foi possível compartilhar a análise.", Toast.LENGTH_SHORT).show() }
                        },
                        enabled = !busy
                    ) {
                        Icon(Icons.Rounded.Share, "Compartilhar análise", tint = Color(0xFFB6F36B))
                    }
                }
                Text(analysisSummary, color = Color(0xFF9298A5), fontSize = 12.sp)
                if (sortedVariantGroups.isEmpty()) {
                    Text("Nenhuma divergência de grafia encontrada.", color = Color(0xFF9298A5), fontSize = 12.sp)
                } else {
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 216.dp)) {
                        items(sortedVariantGroups, key = { it.key }) { group ->
                            Text(
                                ArtistNames.formatArtistVariantLine(group),
                                color = Color.White, fontSize = 12.sp,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        if (libraryTracks.isNotEmpty()) {
            Column(
                Modifier.fillMaxWidth().background(Color(0xFF171A22), RoundedCornerShape(18.dp)).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Gênero por artista", color = Color(0xFFB6F36B), fontWeight = FontWeight.Bold)
                Text(
                    "Aplica um gênero a todas as músicas do mesmo artista principal. As participações (feat.) não são alteradas — cada faixa mantém seus outros créditos.",
                    color = Color(0xFF9298A5), fontSize = 12.sp
                )
                Text(
                    "Artista: ${genreTargetName.ifBlank { "—" }} • ${genreTargetTracks.size} músicas",
                    color = Color.White, fontWeight = FontWeight.SemiBold
                )
                if (genreTargetCurrentGenres.isNotEmpty()) {
                    Text(
                        "Gêneros atuais: " + genreTargetCurrentGenres.joinToString(", ") { "${it.key} (${it.value})" },
                        color = Color(0xFF9298A5), fontSize = 11.sp
                    )
                }
                OutlinedButton(
                    onClick = { showArtistPicker = true },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Escolher artista")
                }
                OutlinedTextField(
                    value = artistGenreInput,
                    onValueChange = { artistGenreInput = it },
                    label = { Text("Gênero para todas as músicas desse artista") },
                    singleLine = true,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth()
                )
                GenrePickerField(
                    genres = existingGenres,
                    enabled = !busy,
                    onPick = { artistGenreInput = it }
                )
                genreTargetSuggestion?.let { suggestion ->
                    TextButton(
                        onClick = { artistGenreInput = suggestion },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Usar sugestão: $suggestion", color = Color(0xFFB6F36B))
                    }
                }
                Button(
                    onClick = ::requestArtistGenreApply,
                    enabled = !busy && genreTargetName.isNotBlank() && artistGenreInput.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Aplicar gênero a todas as músicas do artista")
                }
                if (busy && genreApplyProgress.second > 0) {
                    LinearProgressIndicator(
                        progress = {
                            if (genreApplyProgress.second == 0) 0f
                            else genreApplyProgress.first.toFloat() / genreApplyProgress.second.toFloat()
                        },
                        modifier = Modifier.fillMaxWidth().height(3.dp),
                        color = Color(0xFFB6F36B),
                        trackColor = Color(0xFF343A45)
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${genreApplyProgress.first}/${genreApplyProgress.second} faixas…",
                            color = Color(0xFF9298A5), fontSize = 12.sp,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { genreApplyJob?.cancel() }) {
                            Text("Cancelar", color = Color(0xFFB6F36B))
                        }
                    }
                }
                if (genreApplyResult.isNotBlank()) {
                    Text(genreApplyResult, color = Color(0xFF9298A5), fontSize = 12.sp)
                }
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
                Text("Informações principais", color = Color(0xFFB6F36B), fontWeight = FontWeight.Bold)
                EditTagField("Título", title, enabled = !busy) { title = it }
                EditTagField("Artista", artist, enabled = !busy) { artist = it }
                val commaCredits = ArtistNames.splitCommaCredits(artist)
                if (commaCredits.isNotEmpty()) {
                    val genreSuggestionsByCredit = remember(commaCredits, libraryTracks) {
                        commaCredits.mapNotNull { credit ->
                            suggestedGenreForArtist(credit, tracksOfGenreArtist(credit))?.let { credit to it }
                        }
                    }
                    val genreGroups = remember(genreSuggestionsByCredit) {
                        genreSuggestionsByCredit.groupBy({ it.second }, { it.first })
                    }
                    Column(
                        Modifier.fillMaxWidth().heightIn(max = 136.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        commaCredits.forEach { credit ->
                            AssistChip(
                                onClick = {
                                    genreArtistTarget = credit
                                    genreSuggestionsByCredit.firstOrNull { it.first == credit }?.let { genre = it.second }
                                },
                                enabled = !busy,
                                label = { Text(credit) }
                            )
                        }
                        genreGroups.entries.take(3).forEach { (genreName, artists) ->
                            TextButton(
                                onClick = { genre = genreName },
                                enabled = !busy,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("$genreName: ${artists.joinToString(", ")}", color = Color(0xFFB6F36B))
                            }
                        }
                        if (genreGroups.size > 3) {
                            Text("(+${genreGroups.size - 3} gêneros)", color = Color(0xFF9298A5), fontSize = 11.sp)
                        }
                    }
                }
                EditTagField("Álbum", album, enabled = !busy) { album = it }
                EditTagField("Gênero", genre, enabled = !busy) { genre = it }
                GenrePickerField(
                    genres = existingGenres,
                    enabled = !busy,
                    onPick = { genre = it },
                    suggestion = genreTargetSuggestion,
                    suggestionLabel = "Sugestão para $genreTargetName"
                )
                EditTagField("Ano", year, enabled = !busy) { year = it }
                Text("Créditos e organização", color = Color(0xFFB6F36B), fontWeight = FontWeight.Bold)
                EditTagField("Artista do álbum", albumArtist, enabled = !busy) { albumArtist = it }
                EditTagField("Compositor", composer, enabled = !busy) { composer = it }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) { EditTagField("Faixa nº", track, enabled = !busy) { track = it } }
                    Column(Modifier.weight(1f)) { EditTagField("Total de faixas", trackTotal, enabled = !busy) { trackTotal = it } }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) { EditTagField("Disco nº", discNumber, enabled = !busy) { discNumber = it } }
                    Column(Modifier.weight(1f)) { EditTagField("Total de discos", discTotal, enabled = !busy) { discTotal = it } }
                }
                EditTagArea("Letra da música", lyrics, enabled = !busy) { lyrics = it }
                EditTagArea("Comentários", comment, enabled = !busy) { comment = it }
                Button(onClick = ::suggestMetadata, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text("Sugerir metadados")
                }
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
        }
        Spacer(Modifier.height(12.dp))
        Text("Editor de áudio: informações principais, créditos, numeração, letras, comentários e capa.", color = Color(0xFF9298A5), fontSize = 11.sp)
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = {
                showDiscardDialog = false
                pendingTrackToLoad = null
                pendingUriToLoad = null
            },
            title = { Text("Descartar alterações?") },
            text = { Text("Você editou${if (fileName.isNotBlank()) " “$fileName”" else " esta faixa"} e não salvou. Fechar ou trocar de música perde essas alterações.") },
            confirmButton = {
                TextButton(onClick = {
                    val trackToLoad = pendingTrackToLoad
                    val uriToLoad = pendingUriToLoad ?: trackToLoad?.uri
                    showDiscardDialog = false
                    pendingTrackToLoad = null
                    pendingUriToLoad = null
                    when {
                        uriToLoad != null && trackToLoad != null -> loadUri(uriToLoad, trackToLoad)
                        uriToLoad != null -> loadUri(uriToLoad)
                        else -> closeFile()
                    }
                }) { Text("Descartar e continuar") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showDiscardDialog = false
                    pendingTrackToLoad = null
                    pendingUriToLoad = null
                }) { Text("Continuar editando") }
            }
        )
    }

    if (showBlankedWarning) {
        AlertDialog(
            onDismissRequest = { showBlankedWarning = false },
            title = { Text("Apagar campos vazios?") },
            text = { Text("Estes campos estão vazios e serão apagados do arquivo ao salvar: ${blankedLabels.joinToString(", ")}. Continuar mesmo assim?") },
            confirmButton = {
                TextButton(onClick = {
                    showBlankedWarning = false
                    proceedSave()
                }) { Text("Salvar mesmo assim") }
            },
            dismissButton = {
                TextButton(onClick = { showBlankedWarning = false }) { Text("Voltar e revisar") }
            }
        )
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
                        Text(
                            if (pickerTracks.size >= 100) "Mostrando as 100 primeiras — digite para filtrar."
                            else "${pickerTracks.size} resultado(s)",
                            color = Color(0xFF9298A5), fontSize = 11.sp,
                            modifier = Modifier.padding(bottom = 6.dp)
                        )
                        LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                            items(pickerTracks, key = { it.id }) { track ->
                                Row(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                        .clickable {
                                            showLibraryPicker = false
                                            if (isDirty()) {
                                                pendingUriToLoad = track.uri
                                                pendingTrackToLoad = track
                                                showDiscardDialog = true
                                            } else {
                                                loadUri(track.uri, track)
                                            }
                                        }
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

    if (showArtistPicker) {
        AlertDialog(
            onDismissRequest = { showArtistPicker = false },
            title = { Text("Escolher artista") },
            text = {
                Column(Modifier.fillMaxWidth().height(460.dp)) {
                    OutlinedTextField(
                        value = artistPickerQuery,
                        onValueChange = { artistPickerQuery = it },
                        label = { Text("Buscar artista") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    val pickerQuery = artistPickerQuery.trim().lowercase()
                    val artistCounts = remember(libraryTracks, pickerQuery) {
                        libraryTracks.groupBy { ArtistNames.primaryArtistOf(it) }.entries
                            .filter { (name, _) -> pickerQuery.isBlank() || name.lowercase().contains(pickerQuery) }
                            .sortedWith(
                                compareByDescending<Map.Entry<String, List<MusicTrack>>> { it.value.size }
                                    .thenBy { it.key }
                            )
                            .take(100)
                            .map { (name, artistTracks) -> name to artistTracks.size }
                    }
                    if (artistCounts.isEmpty()) {
                        Text("Nenhum artista encontrado.", color = Color(0xFF9298A5), fontSize = 12.sp)
                    } else {
                        Text(
                            if (artistCounts.size >= 100) "Mostrando os 100 primeiros — digite para filtrar."
                            else "${artistCounts.size} artista(s)",
                            color = Color(0xFF9298A5), fontSize = 11.sp,
                            modifier = Modifier.padding(bottom = 6.dp)
                        )
                        LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                            items(artistCounts, key = { it.first }) { (name, count) ->
                                Row(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                        .clickable {
                                            genreArtistTarget = name
                                            if (artistGenreInput.isBlank()) {
                                                suggestedGenreForArtist(name, tracksOfGenreArtist(name))
                                                    ?.let { artistGenreInput = it }
                                            }
                                            showArtistPicker = false
                                        }
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(name, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("$count músicas", color = Color(0xFF9298A5), fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showArtistPicker = false }) { Text("Fechar") } }
        )
    }
}

@Composable
private fun GenrePickerField(
    genres: List<Pair<String, Int>>,
    enabled: Boolean,
    onPick: (String) -> Unit,
    suggestion: String? = null,
    suggestionLabel: String? = null,
    emptyText: String = "Nenhum gênero na biblioteca ainda. Digite um novo acima."
) {
    var expanded by remember { mutableStateOf(false) }
    TextButton(onClick = { expanded = !expanded }, enabled = enabled) {
        Text(if (expanded) "Recolher gêneros da biblioteca" else "Escolher gênero da biblioteca")
        Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null)
    }
    if (expanded) {
        if (suggestion != null) {
            TextButton(
                onClick = { onPick(suggestion); expanded = false },
                enabled = enabled,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("$suggestionLabel: $suggestion", color = Color(0xFFB6F36B))
            }
        }
        if (genres.isEmpty()) {
            Text(emptyText, color = Color(0xFF9298A5), fontSize = 12.sp)
        } else {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 216.dp)) {
                items(genres, key = { it.first }) { (name, count) ->
                    TextButton(
                        onClick = { onPick(name); expanded = false },
                        enabled = enabled,
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text("$name • $count faixas")
                    }
                }
            }
        }
    }
}

@Composable
private fun EditTagField(label: String, value: String, enabled: Boolean = true, onChange: (String) -> Unit) {
    OutlinedTextField(value = value, onValueChange = onChange, label = { Text(label) },
        singleLine = true, enabled = enabled, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun EditTagArea(label: String, value: String, enabled: Boolean = true, onChange: (String) -> Unit) {
    OutlinedTextField(value = value, onValueChange = onChange, label = { Text(label) },
        minLines = 3, enabled = enabled, modifier = Modifier.fillMaxWidth())
}

// Unit-separator for encoding the loaded-field snapshot into one saveable
// string; cannot plausibly appear inside a tag value.
private val snapshotSeparator: String = String(byteArrayOf(0x1F), Charsets.US_ASCII)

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

private fun writeTempBackToUri(context: Context, uri: Uri, temp: File) {
    // Writing back to a MediaStore URI rejects "wt" (truncate) on some builds
    // even after the write-consent grant. Try "wt" first; fall back to "w"
    // (write from offset 0) and then explicitly truncate any leftover tail.
    // Truncate errors are NOT swallowed: a leftover tail would silently
    // corrupt the original file while the UI reported success. After the
    // copy, verify the destination size matches the temp before returning.
    var lastError: Exception? = null
    for (mode in listOf("wt", "w")) {
        try {
            val output = context.contentResolver.openOutputStream(uri, mode)
                ?: throw IllegalStateException("O provedor do arquivo não permite gravação.")
            output.use { out ->
                temp.inputStream().use { it.copyTo(out) }
                out.flush()
            }
            if (mode == "w") {
                // "rw" (not "w"): some providers map "w" to MODE_TRUNCATE,
                // which would zero the file we just wrote before ftruncate
                // could restore anything but a sparse size.
                val pfd = context.contentResolver.openFileDescriptor(uri, "rw")
                    ?: throw IllegalStateException("Não foi possível ajustar o tamanho do arquivo gravado.")
                pfd.use { descriptor ->
                    // Single owner of the fd: ftruncate in place, no wrapper
                    // stream to double-close the descriptor.
                    android.system.Os.ftruncate(descriptor.fileDescriptor, temp.length())
                }
            }
            val writtenSize = context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: -1L
            if (writtenSize != temp.length()) {
                throw java.io.IOException(
                    "Arquivo gravado com tamanho divergente (esperado ${temp.length()}, gravado $writtenSize)."
                )
            }
            return
        } catch (e: Exception) {
            lastError = e
        }
    }
    throw lastError ?: IllegalStateException("O provedor do arquivo não permite gravação.")
}

private fun copyToCache(context: Context, uri: Uri): File {
    // Jaudiotagger detects the format from the file extension, but downloads
    // often lie about it (Opus/M4A audio saved as ".mp3"). Sniff the real
    // container from the first bytes first; fall back to name, then MIME.
    val input = context.contentResolver.openInputStream(uri)?.buffered()
        ?: error("Não foi possível abrir o arquivo selecionado.")
    input.use { buffered ->
        val header = ByteArray(128)
        buffered.mark(128)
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
        try {
            temp.outputStream().use { output -> buffered.copyTo(output) }
        } catch (e: Exception) {
            temp.delete()
            throw e
        }
        // Some files lie about their container (Opus audio saved as .mp3,
        // AAC frames in an .mp3 name...). If the tag library cannot parse
        // the sniffed extension, retry reading under the other candidates
        // and keep the first extension that actually parses.
        val candidates = (listOf(extension) + listOf("mp3", "ogg", "opus", "flac", "m4a", "wav")).distinct()
        val createdTemps = mutableListOf(temp)
        try {
            for (candidate in candidates) {
                val candidateFile = if (candidate == extension) {
                    temp
                } else {
                    File(temp.parentFile, temp.nameWithoutExtension + "." + candidate)
                }
                if (candidateFile != temp) {
                    // Register before copying so a partial candidate is
                    // still cleaned up if copyTo fails midway.
                    createdTemps += candidateFile
                    temp.copyTo(candidateFile, overwrite = true)
                }
                val readable = runCatching { AudioFileIO.read(candidateFile); true }.getOrDefault(false)
                if (readable) {
                    if (candidateFile != temp) temp.delete()
                    return candidateFile
                }
                if (candidateFile != temp) candidateFile.delete()
            }
            return temp
        } catch (e: Exception) {
            // A mid-loop copy failure must not orphan candidate temp files.
            createdTemps.forEach { runCatching { it.delete() } }
            throw e
        }
    }
}

internal fun sniffAudioExtension(header: ByteArray): String? {
    fun ascii(offset: Int, length: Int): String =
        if (header.size >= offset + length) String(header, offset, length, Charsets.US_ASCII) else ""
    return when {
        ascii(0, 3) == "ID3" -> "mp3"
        header.size >= 2 && (header[0].toInt() and 0xFF) == 0xFF && (header[1].toInt() and 0xE0) == 0xE0 -> "mp3"
        ascii(0, 4) == "OggS" -> if (String(header, Charsets.ISO_8859_1).contains("OpusHead")) "opus" else "ogg"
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

