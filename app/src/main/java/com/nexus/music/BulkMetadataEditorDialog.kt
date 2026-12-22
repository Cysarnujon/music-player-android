package com.nexus.music

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Bitmap.CompressFormat
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.Tag
import org.jaudiotagger.tag.images.StandardArtwork
import java.io.File
import java.io.IOException

private val BulkEditorBackground = Color(0xFF0B0D12)
private val BulkEditorCard = Color(0xFF171A22)
private val BulkEditorTextMuted = Color(0xFF9298A5)
private val BulkEditorAccent = Color(0xFFB6F36B)
private val BulkEditorBorder = Color(0xFF343A46)

private data class BulkTrackResult(
    val status: BulkTrackWriteStatus = BulkTrackWriteStatus.READY,
    val detail: String = ""
)

private data class PendingBulkConsent(
    val path: MediaWriteConsentPath,
    val retryIndexes: List<Int>,
    val requestUris: List<Uri>,
    val promptUri: Uri,
    val error: Exception
)

private data class RecoveryExport(val file: File, val originalName: String)

/** Dialog launched only from the Library's selection toolbar. */
@Composable
internal fun BulkMetadataEditorDialog(
    tracks: List<MusicTrack>,
    onDismiss: () -> Unit,
    onLibraryModified: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val stableTracks = remember(tracks) { tracks.distinctBy { it.id } }

    var albumMode by remember { mutableStateOf(BulkEditMode.KEEP) }
    var albumValue by remember { mutableStateOf("") }
    var albumArtistMode by remember { mutableStateOf(BulkEditMode.KEEP) }
    var albumArtistValue by remember { mutableStateOf("") }
    var genreMode by remember { mutableStateOf(BulkEditMode.KEEP) }
    var genreValue by remember { mutableStateOf("") }
    var yearMode by remember { mutableStateOf(BulkEditMode.KEEP) }
    var yearValue by remember { mutableStateOf("") }
    var composerMode by remember { mutableStateOf(BulkEditMode.KEEP) }
    var composerValue by remember { mutableStateOf("") }
    var coverMode by remember { mutableStateOf(BulkCoverMode.KEEP) }
    var coverBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var coverName by remember { mutableStateOf("") }
    var fieldsLocked by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var cancelRequested by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf("") }
    var finalSummary by remember { mutableStateOf("") }
    var results by remember(stableTracks) {
        mutableStateOf(List(stableTracks.size) { BulkTrackResult() })
    }
    var activeRunIndexes by remember { mutableStateOf(emptyList<Int>()) }
    var activeRunDone by remember { mutableStateOf(emptySet<Int>()) }
    var consentedUris by remember { mutableStateOf(emptySet<String>()) }
    var pendingConsent by remember { mutableStateOf<PendingBulkConsent?>(null) }
    var operationJob by remember { mutableStateOf<Job?>(null) }
    var anyWriteCompleted by remember { mutableStateOf(false) }
    var fullRefreshRequired by remember { mutableStateOf(false) }
    var savedPaths by remember { mutableStateOf(emptyList<String>()) }
    var recoveryExports by remember { mutableStateOf(emptyList<RecoveryExport>()) }
    var pendingRecoveryExport by remember { mutableStateOf<RecoveryExport?>(null) }
    var launchConsent: (IntentSenderRequest) -> Unit = {}

    val changes = BulkMetadataChanges(
        album = BulkTextEdit(albumMode, albumValue),
        albumArtist = BulkTextEdit(albumArtistMode, albumArtistValue),
        genre = BulkTextEdit(genreMode, genreValue),
        year = BulkTextEdit(yearMode, yearValue),
        composer = BulkTextEdit(composerMode, composerValue),
        cover = coverMode
    )
    val yearIsValid = yearMode != BulkEditMode.SET || yearValue.trim().matches(Regex("\\d{4}"))
    val coverIsValid = coverMode != BulkCoverMode.REPLACE || coverBitmap != null
    val canApply = !changes.isEmpty && changes.hasValidValues && yearIsValid && coverIsValid
    val retryIndexes = bulkTargetIndicesForRetry(results.map { it.status })
    val notProcessedIndexes = bulkTargetIndicesNotProcessed(results.map { it.status })
    val succeededCount = results.count { it.status == BulkTrackWriteStatus.SUCCESS }
    val progress = if (activeRunIndexes.isEmpty()) 0f else {
        (activeRunDone.size.toFloat() / activeRunIndexes.size.toFloat()).coerceIn(0f, 1f)
    }

    fun updateResult(index: Int, result: BulkTrackResult) {
        if (index !in results.indices) return
        results = results.toMutableList().also { it[index] = result }
    }

    fun markDone(index: Int) {
        activeRunDone = activeRunDone + index
    }

    fun notifyLibraryAfterWrites() {
        if (!anyWriteCompleted) return
        val paths = savedPaths.distinct().filter { it.isNotBlank() }.toTypedArray()
        if (fullRefreshRequired || paths.isEmpty()) {
            onLibraryModified()
        } else {
            val refreshBarrier = BulkScanCompletionBarrier(paths.size, onLibraryModified)
            MediaScannerConnection.scanFile(context, paths, null) { _, _ -> refreshBarrier.onScanComplete() }
        }
    }

    fun finishOperation(cancelled: Boolean, detail: String = "") {
        val counts = summarizeBulkOutcomes(results.map { it.status })
        finalSummary = buildString {
            when {
                cancelled -> append("Aplicação cancelada: ${counts.succeeded} de ${stableTracks.size} faixas atualizadas e conferidas.")
                counts.allSuccessful && stableTracks.isNotEmpty() ->
                    append("Concluído: todas as ${stableTracks.size} faixas foram atualizadas e conferidas.")
                counts.succeeded > 0 -> append("Resultado parcial: ${counts.succeeded} de ${stableTracks.size} faixas atualizadas e conferidas.")
                else -> append("Nenhuma faixa foi confirmada como atualizada.")
            }
            if (counts.failed > 0) append(" ${counts.failed} falha(s) de gravação ou autorização.")
            if (counts.notEditable > 0) append(" ${counts.notEditable} item(ns) não editável(is).")
            if (counts.notProcessed > 0) append(" ${counts.notProcessed} faixa(s) não processada(s).")
            if (detail.isNotBlank()) append(" $detail")
        }
        statusMessage = finalSummary
        busy = false
        cancelRequested = false
        pendingConsent = null
        operationJob = null
        notifyLibraryAfterWrites()
    }

    fun markUnprocessed(indexes: List<Int>, message: String) {
        indexes.forEach { index ->
            if (index !in results.indices) return@forEach
            updateResult(index, BulkTrackResult(BulkTrackWriteStatus.NOT_PROCESSED, message))
            markDone(index)
        }
    }

    fun processTargets(indexes: List<Int>) {
        val targets = indexes.distinct().filter { it in stableTracks.indices }
        if (targets.isEmpty()) {
            finishOperation(cancelRequested)
            return
        }
        val requestedChanges = changes
        val requestedCover = coverBitmap
        busy = true
        cancelRequested = false
        finalSummary = ""
        statusMessage = "Gravando e relendo cada faixa…"
        activeRunIndexes = targets
        activeRunDone = emptySet()
        targets.forEach { updateResult(it, BulkTrackResult(BulkTrackWriteStatus.RUNNING, "Processando…")) }
        operationJob = scope.launch {
            var pausedForConsent = false
            var stoppedByUser = false
            val api30ConsentIndexes = mutableListOf<Int>()
            try {
                for ((position, index) in targets.withIndex()) {
                    if (cancelRequested) {
                        stoppedByUser = true
                        markUnprocessed(
                            bulkRemainingIndexesAfterCancel(targets, activeRunDone),
                            "Cancelada pelo usuário; esta faixa não foi processada."
                        )
                        break
                    }
                    val track = stableTracks[index]
                    statusMessage = "Faixa ${activeRunDone.size + 1} de ${targets.size}: ${track.title}"
                    try {
                        val savedPath = withContext(Dispatchers.IO) {
                            writeBulkTagChanges(context, track.uri, requestedChanges, requestedCover)
                        }
                        anyWriteCompleted = true
                        if (savedPath != null) savedPaths = savedPaths + savedPath else fullRefreshRequired = true
                        updateResult(index, BulkTrackResult(BulkTrackWriteStatus.SUCCESS, "Atualizada e conferida após releitura."))
                        markDone(index)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        if (error is RecoveryCopyAvailableException) {
                            anyWriteCompleted = true
                            fullRefreshRequired = true
                            val name = runCatching { displayName(context, track.uri) }.getOrNull()
                                ?: track.title.ifBlank { "audio.mp3" }
                            recoveryExports = recoveryExports.filterNot { it.file == error.originalFile } +
                                RecoveryExport(error.originalFile, name)
                        }
                        val accessError = findMediaWriteAccessException(error)?.securityException
                        val consentPath = if (track.uri.toString() in consentedUris) null else accessError?.let {
                            mediaWriteConsentPath(
                                apiLevel = Build.VERSION.SDK_INT,
                                isMediaStoreUri = isMediaStoreUri(track.uri),
                                isRecoverableSecurityException = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && Api29MediaWrite.isRecoverable(it),
                                isSecurityException = true
                            )
                        }
                        when (consentPath) {
                            MediaWriteConsentPath.RECOVERABLE_API_29 -> {
                                val request = PendingBulkConsent(
                                    path = consentPath,
                                    retryIndexes = targets.drop(position),
                                    requestUris = listOf(track.uri),
                                    promptUri = track.uri,
                                    error = error
                                )
                                if (launchBulkConsent(context, request, { pendingConsent = it }, launchConsent, { message ->
                                        updateResult(index, BulkTrackResult(BulkTrackWriteStatus.FAILED, message))
                                        markDone(index)
                                        markUnprocessed(targets.drop(position + 1), "Não processada porque não foi possível solicitar autorização.")
                                        statusMessage = message
                                    })) {
                                    pausedForConsent = true
                                    break
                                } else {
                                    break
                                }
                            }
                            MediaWriteConsentPath.MEDIASTORE_REQUEST_API_30_PLUS -> {
                                api30ConsentIndexes += index
                                updateResult(index, BulkTrackResult(BulkTrackWriteStatus.RUNNING, "Aguardando autorização do Android…"))
                            }
                            null -> {
                                val message = error.message?.take(180)?.ifBlank { null } ?: "Falha ao gravar ou conferir o arquivo."
                                updateResult(index, BulkTrackResult(BulkTrackWriteStatus.FAILED, message))
                                markDone(index)
                            }
                        }
                    }
                }
                if (cancelRequested && !stoppedByUser) {
                    stoppedByUser = true
                    markUnprocessed(
                        bulkRemainingIndexesAfterCancel(targets, activeRunDone),
                        "Cancelada pelo usuário; esta faixa não foi processada."
                    )
                }
                if (pausedForConsent) return@launch
                if (!stoppedByUser && !cancelRequested && api30ConsentIndexes.isNotEmpty()) {
                    val uris = api30ConsentIndexes.map { stableTracks[it].uri }.distinct()
                    val request = PendingBulkConsent(
                        path = MediaWriteConsentPath.MEDIASTORE_REQUEST_API_30_PLUS,
                        retryIndexes = api30ConsentIndexes,
                        requestUris = uris,
                        promptUri = uris.first(),
                        error = SecurityException("A gravação destes itens requer autorização do MediaStore.")
                    )
                    if (launchBulkConsent(context, request, { pendingConsent = it }, launchConsent, { message ->
                            api30ConsentIndexes.forEach { index ->
                                updateResult(index, BulkTrackResult(BulkTrackWriteStatus.FAILED, message))
                                markDone(index)
                            }
                            statusMessage = message
                        })) {
                        pausedForConsent = true
                        return@launch
                    }
                }
                finishOperation(cancelled = stoppedByUser, detail = if (stoppedByUser) "As faixas ainda não processadas podem ser continuadas separadamente." else "")
            } finally {
                operationJob = null
                if (!pausedForConsent) {
                    busy = false
                    cancelRequested = false
                }
            }
        }
    }

    fun beginFirstApply() {
        if (!canApply || busy || fieldsLocked || stableTracks.isEmpty()) return
        fieldsLocked = true
        busy = true
        finalSummary = ""
        statusMessage = "Verificando permissões e capacidade de gravação…"
        scope.launch {
            val eligibility = withContext(Dispatchers.IO) {
                stableTracks.mapIndexed { index, track ->
                    index to runCatching { bulkUriNotEditableReason(context, track.uri) }.getOrElse { error ->
                        "Não foi possível confirmar se a origem é gravável: ${error.message ?: "erro desconhecido"}."
                    }
                }
            }
            val editable = mutableListOf<Int>()
            eligibility.forEach { (index, reason) ->
                if (reason == null) {
                    editable += index
                } else {
                    updateResult(index, BulkTrackResult(BulkTrackWriteStatus.NOT_EDITABLE, reason))
                }
            }
            if (cancelRequested) {
                markUnprocessed(editable, "Cancelada antes de iniciar gravações; esta faixa não foi processada.")
                finishOperation(cancelled = true)
                return@launch
            }
            if (editable.isEmpty()) {
                busy = false
                finishOperation(cancelled = false, detail = "Revise as permissões SAF ou escolha arquivos editáveis.")
            } else {
                busy = false
                processTargets(editable)
            }
        }
    }

    fun retryFailed() {
        if (busy || retryIndexes.isEmpty()) return
        processTargets(retryIndexes)
    }

    fun continueNotProcessed() {
        if (busy || notProcessedIndexes.isEmpty()) return
        processTargets(notProcessedIndexes)
    }

    fun handleConsentResult(resultCode: Int) {
        val request = pendingConsent ?: return
        pendingConsent = null
        val granted = mediaWritePermissionGranted(resultCode, Activity.RESULT_OK)
        val resolution = resolveBulkConsent(request.path, request.retryIndexes, granted, cancelRequested)
        resolution.deniedIndexes.forEach { index ->
            updateResult(index, BulkTrackResult(BulkTrackWriteStatus.PERMISSION_DENIED, "Permissão de escrita recusada pelo Android."))
            markDone(index)
        }
        if (resolution.notProcessedIndexes.isNotEmpty()) {
            val message = if (resolution.cancelled) {
                "Cancelada; a autorização recebida não foi usada para gravar."
            } else {
                "Não processada após a recusa da autorização."
            }
            markUnprocessed(resolution.notProcessedIndexes, message)
        }
        if (resolution.cancelled || !granted) {
            finishOperation(cancelled = resolution.cancelled, detail = if (!granted) "A recusa não foi registrada como sucesso." else "")
            return
        }
        consentedUris = consentedUris + request.requestUris.map { it.toString() }
        statusMessage = "Autorizado pelo Android; retomando somente as faixas pendentes…"
        processTargets(resolution.retryIndexes)
    }

    val consentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result -> handleConsentResult(result.resultCode) }
    launchConsent = { request -> consentLauncher.launch(request) }

    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null && !fieldsLocked) {
            scope.launch {
                val decoded = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                    }.getOrNull()?.let(::resizeCover)
                }
                if (decoded == null) {
                    statusMessage = "Não foi possível abrir a imagem selecionada."
                } else {
                    coverBitmap = decoded
                    coverName = uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "Imagem selecionada"
                    coverMode = BulkCoverMode.REPLACE
                    statusMessage = "Capa pronta para aplicar às ${stableTracks.size} faixas."
                }
            }
        }
    }

    val recoveryExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("audio/*")
    ) { uri ->
        val recovery = pendingRecoveryExport
        pendingRecoveryExport = null
        if (uri != null && recovery != null) {
            scope.launch(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { output ->
                        recovery.file.inputStream().use { input -> input.copyTo(output) }
                    } ?: error("Não foi possível criar o arquivo de recuperação.")
                }.onSuccess {
                    withContext(Dispatchers.Main) { statusMessage = "Cópia de recuperação exportada." }
                }.onFailure { error ->
                    withContext(Dispatchers.Main) { statusMessage = "Falha ao exportar a cópia: ${error.message ?: "erro desconhecido"}." }
                }
            }
        } else if (uri == null && recovery != null) {
            statusMessage = "Exportação cancelada; a cópia de recuperação continua disponível nesta tela."
        }
    }

    BackHandler(enabled = busy) {
        cancelRequested = true
        statusMessage = "Cancelando após a faixa atual; o arquivo em gravação será conferido antes de parar."
    }

    Dialog(
        onDismissRequest = {
            if (busy) {
                cancelRequested = true
                statusMessage = "Cancelando após a faixa atual; aguarde a conferência do arquivo."
            } else {
                onDismiss()
            }
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            Modifier.fillMaxWidth(0.96f).fillMaxHeight(0.96f)
                .clip(RoundedCornerShape(20.dp))
                .background(BulkEditorBackground)
                .border(1.dp, BulkEditorBorder, RoundedCornerShape(20.dp))
                .padding(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Editar tags em lote", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 21.sp)
                    Text("${stableTracks.size} faixas selecionadas", color = BulkEditorTextMuted, fontSize = 12.sp)
                }
                IconButton(onClick = {
                    if (busy) {
                        cancelRequested = true
                        statusMessage = "Cancelando após a faixa atual; aguarde a conferência do arquivo."
                    } else onDismiss()
                }) {
                    Icon(Icons.Rounded.Close, contentDescription = if (busy) "Cancelar após a faixa atual" else "Fechar editor", tint = Color.White)
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                stableTracks.take(3).joinToString("\n") { "• ${it.title.ifBlank { "Sem título" }} — ${it.artist}" } +
                    if (stableTracks.size > 3) "\n… e mais ${stableTracks.size - 3}" else "",
                color = BulkEditorTextMuted, fontSize = 11.sp, maxLines = 4, overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            Text("Faixas não selecionadas e campos em ‘Não alterar’ permanecem intactos.", color = BulkEditorAccent, fontSize = 11.sp)
            Spacer(Modifier.height(10.dp))

            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                BulkTextEditCard("Álbum", albumMode, albumValue, fieldsEnabled = !fieldsLocked && !busy,
                    onModeChange = { albumMode = it }, onValueChange = { albumValue = it })
                BulkTextEditCard("Artista do álbum", albumArtistMode, albumArtistValue, fieldsEnabled = !fieldsLocked && !busy,
                    onModeChange = { albumArtistMode = it }, onValueChange = { albumArtistValue = it })
                BulkTextEditCard("Gênero", genreMode, genreValue, fieldsEnabled = !fieldsLocked && !busy,
                    onModeChange = { genreMode = it }, onValueChange = { genreValue = it })
                BulkTextEditCard("Ano", yearMode, yearValue, fieldsEnabled = !fieldsLocked && !busy,
                    onModeChange = { yearMode = it }, onValueChange = { yearValue = it })
                if (yearMode == BulkEditMode.SET && !yearIsValid) {
                    Text("Informe o ano com quatro dígitos.", color = Color(0xFFFFC266), fontSize = 11.sp)
                }
                BulkTextEditCard("Compositor", composerMode, composerValue, fieldsEnabled = !fieldsLocked && !busy,
                    onModeChange = { composerMode = it }, onValueChange = { composerValue = it })
                BulkCoverEditCard(
                    mode = coverMode,
                    image = coverBitmap,
                    imageName = coverName,
                    enabled = !fieldsLocked && !busy,
                    onModeChange = { coverMode = it },
                    onChooseImage = { coverPicker.launch("image/*") }
                )
                if (coverMode == BulkCoverMode.REPLACE && coverBitmap == null) {
                    Text("Escolha uma imagem antes de aplicar a capa.", color = Color(0xFFFFC266), fontSize = 11.sp)
                }

                if (changes.isEmpty) {
                    Text("Marque ‘Definir para todas’ ou ‘Limpar em todas’ em pelo menos um campo.", color = BulkEditorTextMuted, fontSize = 12.sp)
                } else {
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(BulkEditorCard).padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("Resumo do que será aplicado", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Text("${stableTracks.size} faixas", color = BulkEditorAccent, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                        changes.summaryLines().forEach { Text("• $it", color = BulkEditorTextMuted, fontSize = 11.sp) }
                    }
                }

                if (busy) {
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(BulkEditorCard).padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(statusMessage, color = Color.White, fontSize = 12.sp)
                        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                        Text("${activeRunDone.size} de ${activeRunIndexes.size} nesta etapa", color = BulkEditorTextMuted, fontSize = 11.sp)
                        if (cancelRequested) Text("Cancelamento solicitado; a faixa atual será verificada.", color = Color(0xFFFFC266), fontSize = 11.sp)
                    }
                } else if (finalSummary.isNotBlank()) {
                    Text(finalSummary, color = if (succeededCount == stableTracks.size) BulkEditorAccent else Color(0xFFFFC266), fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                }
                if (statusMessage.isNotBlank() && !busy && statusMessage != finalSummary) {
                    Text(statusMessage, color = BulkEditorTextMuted, fontSize = 11.sp)
                }

                if (results.any { it.status != BulkTrackWriteStatus.READY }) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Resultado por faixa", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        stableTracks.forEachIndexed { index, track ->
                            val result = results[index]
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(BulkEditorCard).padding(10.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(track.title.ifBlank { "Sem título" }, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${track.artist} • ${bulkStatusLabel(result.status)}", color = statusColor(result.status), fontSize = 10.sp)
                                    if (result.detail.isNotBlank()) Text(result.detail, color = BulkEditorTextMuted, fontSize = 10.sp)
                                }
                                if (result.status == BulkTrackWriteStatus.RUNNING) CircularProgressIndicator(Modifier.size(18.dp), color = BulkEditorAccent, strokeWidth = 2.dp)
                            }
                        }
                    }
                }

                if (recoveryExports.isNotEmpty()) {
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF302719)).padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("Cópia anterior preservada", color = Color(0xFFFFC266), fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                        Text("Exporte a cópia antes de fechar esta tela.", color = BulkEditorTextMuted, fontSize = 11.sp)
                        recoveryExports.forEach { recovery ->
                            TextButton(onClick = {
                                pendingRecoveryExport = recovery
                                recoveryExportLauncher.launch(recoveryDocumentNameForBulk(recovery.originalName))
                            }, enabled = !busy) {
                                Text("Exportar cópia — ${recovery.originalName}", color = BulkEditorAccent)
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            if (!fieldsLocked) {
                Button(
                    onClick = ::beginFirstApply,
                    enabled = !busy && canApply && stableTracks.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Aplicar em ${stableTracks.size} faixas") }
            } else if (busy) {
                OutlinedButton(
                    onClick = {
                        cancelRequested = true
                        statusMessage = "Cancelando após a faixa atual; aguarde a conferência do arquivo."
                    },
                    enabled = !cancelRequested,
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (cancelRequested) "Cancelamento solicitado…" else "Cancelar após a faixa atual") }
            } else {
                if (retryIndexes.isNotEmpty()) {
                    Button(onClick = ::retryFailed, modifier = Modifier.fillMaxWidth()) {
                        Text("Tentar novamente — ${retryIndexes.size} falha(s)")
                    }
                }
                if (notProcessedIndexes.isNotEmpty()) {
                    TextButton(onClick = ::continueNotProcessed, modifier = Modifier.fillMaxWidth()) {
                        Text("Continuar — ${notProcessedIndexes.size} não processada(s)", color = BulkEditorAccent)
                    }
                }
                TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Fechar") }
            }
        }
    }

}

@Composable
private fun BulkTextEditCard(
    label: String,
    mode: BulkEditMode,
    value: String,
    fieldsEnabled: Boolean,
    onModeChange: (BulkEditMode) -> Unit,
    onValueChange: (String) -> Unit
) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(BulkEditorCard).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(label, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        BulkModeRadio("Não alterar", mode == BulkEditMode.KEEP, fieldsEnabled) { onModeChange(BulkEditMode.KEEP) }
        BulkModeRadio("Definir para todas", mode == BulkEditMode.SET, fieldsEnabled) { onModeChange(BulkEditMode.SET) }
        BulkModeRadio("Limpar em todas", mode == BulkEditMode.CLEAR, fieldsEnabled) { onModeChange(BulkEditMode.CLEAR) }
        if (mode == BulkEditMode.SET) {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                enabled = fieldsEnabled,
                label = { Text("Novo valor") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun BulkCoverEditCard(
    mode: BulkCoverMode,
    image: Bitmap?,
    imageName: String,
    enabled: Boolean,
    onModeChange: (BulkCoverMode) -> Unit,
    onChooseImage: () -> Unit
) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(BulkEditorCard).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text("Capa", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        BulkModeRadio("Não alterar", mode == BulkCoverMode.KEEP, enabled) { onModeChange(BulkCoverMode.KEEP) }
        BulkModeRadio("Substituir em todas", mode == BulkCoverMode.REPLACE, enabled) { onModeChange(BulkCoverMode.REPLACE) }
        BulkModeRadio("Limpar em todas", mode == BulkCoverMode.CLEAR, enabled) { onModeChange(BulkCoverMode.CLEAR) }
        if (mode == BulkCoverMode.REPLACE) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (image != null) {
                    Image(
                        bitmap = image.asImageBitmap(), contentDescription = "Prévia da capa",
                        modifier = Modifier.size(52.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(imageName.ifBlank { "Nenhuma imagem selecionada" }, color = BulkEditorTextMuted, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    OutlinedButton(onClick = onChooseImage, enabled = enabled) { Text("Escolher imagem") }
                }
            }
        }
    }
}

@Composable
private fun BulkModeRadio(label: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = onClick, enabled = enabled, modifier = Modifier.size(34.dp))
        Text(label, color = if (selected) BulkEditorAccent else BulkEditorTextMuted, fontSize = 11.sp)
    }
}

private fun bulkStatusLabel(status: BulkTrackWriteStatus): String = when (status) {
    BulkTrackWriteStatus.READY -> "Aguardando"
    BulkTrackWriteStatus.RUNNING -> "Em andamento"
    BulkTrackWriteStatus.SUCCESS -> "Sucesso conferido"
    BulkTrackWriteStatus.FAILED -> "Falha"
    BulkTrackWriteStatus.NOT_EDITABLE -> "Não editável"
    BulkTrackWriteStatus.PERMISSION_DENIED -> "Permissão recusada"
    BulkTrackWriteStatus.NOT_PROCESSED -> "Não processada"
}

private fun statusColor(status: BulkTrackWriteStatus): Color = when (status) {
    BulkTrackWriteStatus.SUCCESS -> BulkEditorAccent
    BulkTrackWriteStatus.FAILED, BulkTrackWriteStatus.NOT_EDITABLE, BulkTrackWriteStatus.PERMISSION_DENIED -> Color(0xFFFFC266)
    BulkTrackWriteStatus.RUNNING -> BulkEditorAccent
    else -> BulkEditorTextMuted
}

private fun launchBulkConsent(
    context: Context,
    request: PendingBulkConsent,
    setPending: (PendingBulkConsent?) -> Unit,
    launch: (IntentSenderRequest) -> Unit,
    onFailure: (String) -> Unit
): Boolean = try {
    val sender = when (request.path) {
        MediaWriteConsentPath.RECOVERABLE_API_29 ->
            writeConsentIntentSender(context, request.promptUri, request.error, request.path)
        MediaWriteConsentPath.MEDIASTORE_REQUEST_API_30_PLUS ->
            mediaStoreWriteIntentSender(context, request.requestUris)
    }
    setPending(request)
    launch(IntentSenderRequest.Builder(sender).build())
    true
} catch (error: Exception) {
    setPending(null)
    onFailure("Não foi possível solicitar autorização do Android: ${error.message ?: "erro desconhecido"}.")
    false
}

private fun bulkUriNotEditableReason(context: Context, uri: Uri): String? {
    if (isMediaStoreUri(uri)) return null
    if (uri.scheme != "content") return bulkSourceNotEditableReason(false, false, false, null)
    val isDocument = runCatching { DocumentsContract.isDocumentUri(context, uri) }.getOrDefault(false)
    val granted = context.checkUriPermission(
        uri, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    ) == PackageManager.PERMISSION_GRANTED || context.contentResolver.persistedUriPermissions.any { permission ->
        permission.uri == uri && permission.isWritePermission
    }
    val flags = runCatching {
        if (!isDocument || !granted) null else {
            context.contentResolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_FLAGS), null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) null else {
                    val index = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_FLAGS)
                    if (index < 0) null else cursor.getLong(index).toInt()
                }
            }
        }
    }.getOrNull()
    val supportsWrite = flags?.let { it and DocumentsContract.Document.FLAG_SUPPORTS_WRITE != 0 }
    return bulkSourceNotEditableReason(false, isDocument, granted, supportsWrite)
}

private fun writeBulkTagChanges(
    context: Context,
    uri: Uri,
    changes: BulkMetadataChanges,
    coverBitmap: Bitmap?
): String? = writeEditedTagFile(context, uri, verify = { tag ->
    verifyBulkTagChanges(tag, changes)
}) { tag ->
    writeBulkTextField(tag, FieldKey.ALBUM, changes.album)
    writeBulkTextField(tag, FieldKey.ALBUM_ARTIST, changes.albumArtist)
    writeBulkTextField(tag, FieldKey.GENRE, changes.genre)
    writeBulkTextField(tag, FieldKey.YEAR, changes.year)
    writeBulkTextField(tag, FieldKey.COMPOSER, changes.composer)
    when (changes.cover) {
        BulkCoverMode.KEEP -> Unit
        BulkCoverMode.CLEAR -> tag.deleteArtworkField()
        BulkCoverMode.REPLACE -> {
            val bitmap = coverBitmap ?: error("Escolha uma capa antes de aplicar as alterações.")
            val imageFile = File.createTempFile("nexus_bulk_cover_", ".jpg", context.cacheDir)
            try {
                val compressed = imageFile.outputStream().use { bitmap.compress(CompressFormat.JPEG, 92, it) }
                check(compressed) { "Não foi possível preparar a capa selecionada." }
                val artwork = StandardArtwork.createArtworkFromFile(imageFile).apply {
                    pictureType = 3
                    mimeType = "image/jpeg"
                }
                tag.deleteArtworkField()
                tag.setField(tag.createField(artwork))
            } finally {
                imageFile.delete()
            }
        }
    }
}

private fun writeBulkTextField(tag: Tag, key: FieldKey, edit: BulkTextEdit) {
    if (edit.mode != BulkEditMode.KEEP) writeField(tag, key, edit.applyTo(""))
}

private fun verifyBulkTagChanges(tag: Tag, changes: BulkMetadataChanges) {
    val readback = BulkMetadataReadback(
        album = tag.getFirst(FieldKey.ALBUM),
        albumArtist = tag.getFirst(FieldKey.ALBUM_ARTIST),
        genre = tag.getFirst(FieldKey.GENRE),
        year = tag.getFirst(FieldKey.YEAR),
        composer = tag.getFirst(FieldKey.COMPOSER),
        hasCover = tag.firstArtwork != null
    )
    changes.readbackMismatch(readback)?.let { field ->
        throw IOException("A releitura de $field não corresponde ao valor pedido.")
    }
}

private fun recoveryDocumentNameForBulk(originalName: String): String {
    val name = originalName.substringAfterLast('/').ifBlank { "audio.mp3" }
    val dot = name.lastIndexOf('.')
    return if (dot > 0) "${name.substring(0, dot)}-copia-anterior${name.substring(dot)}" else "$name-copia-anterior.mp3"
}
