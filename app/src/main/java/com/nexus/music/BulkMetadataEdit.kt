package com.nexus.music

/** An explicit per-field operation; KEEP is the safe default. */
internal enum class BulkEditMode { KEEP, SET, CLEAR }

internal data class BulkTextEdit(
    val mode: BulkEditMode = BulkEditMode.KEEP,
    val value: String = ""
) {
    fun applyTo(current: String): String = when (mode) {
        BulkEditMode.KEEP -> current
        BulkEditMode.SET -> value.trim()
        BulkEditMode.CLEAR -> ""
    }

    fun matches(actual: String): Boolean = when (mode) {
        BulkEditMode.KEEP -> true
        BulkEditMode.SET -> actual.trim() == value.trim()
        BulkEditMode.CLEAR -> actual.isBlank()
    }

    fun hasValidValue(): Boolean = mode != BulkEditMode.SET || value.isNotBlank()
}

internal enum class BulkCoverMode { KEEP, REPLACE, CLEAR }

internal data class BulkMetadataChanges(
    val album: BulkTextEdit = BulkTextEdit(),
    val albumArtist: BulkTextEdit = BulkTextEdit(),
    val genre: BulkTextEdit = BulkTextEdit(),
    val year: BulkTextEdit = BulkTextEdit(),
    val composer: BulkTextEdit = BulkTextEdit(),
    val cover: BulkCoverMode = BulkCoverMode.KEEP
) {
    val isEmpty: Boolean
        get() = listOf(album, albumArtist, genre, year, composer).all { it.mode == BulkEditMode.KEEP } &&
            cover == BulkCoverMode.KEEP

    val hasValidValues: Boolean
        get() = listOf(album, albumArtist, genre, year, composer).all(BulkTextEdit::hasValidValue)

    fun summaryLines(): List<String> = buildList {
        addTextSummary("Álbum", album)
        addTextSummary("Artista do álbum", albumArtist)
        addTextSummary("Gênero", genre)
        addTextSummary("Ano", year)
        addTextSummary("Compositor", composer)
        when (cover) {
            BulkCoverMode.KEEP -> Unit
            BulkCoverMode.REPLACE -> add("Capa: substituir em todas")
            BulkCoverMode.CLEAR -> add("Capa: limpar em todas")
        }
    }

    private fun MutableList<String>.addTextSummary(label: String, edit: BulkTextEdit) {
        when (edit.mode) {
            BulkEditMode.KEEP -> Unit
            BulkEditMode.SET -> add("$label: definir para todas — “${edit.value.trim()}”")
            BulkEditMode.CLEAR -> add("$label: limpar em todas")
        }
    }
}

internal data class BulkMetadataReadback(
    val album: String,
    val albumArtist: String,
    val genre: String,
    val year: String,
    val composer: String,
    val hasCover: Boolean
)

internal fun BulkMetadataChanges.readbackMismatch(readback: BulkMetadataReadback): String? {
    val textValues = listOf(
        "Álbum" to (album to readback.album),
        "Artista do álbum" to (albumArtist to readback.albumArtist),
        "Gênero" to (genre to readback.genre),
        "Ano" to (year to readback.year),
        "Compositor" to (composer to readback.composer)
    )
    textValues.firstOrNull { (_, pair) -> !pair.first.matches(pair.second) }?.first?.let { return it }
    return when {
        cover == BulkCoverMode.REPLACE && !readback.hasCover -> "Capa"
        cover == BulkCoverMode.CLEAR && readback.hasCover -> "Capa"
        else -> null
    }
}

internal enum class BulkTrackWriteStatus {
    READY,
    RUNNING,
    SUCCESS,
    FAILED,
    NOT_EDITABLE,
    PERMISSION_DENIED,
    NOT_PROCESSED
}

internal fun BulkTrackWriteStatus.canRetry(): Boolean =
    this == BulkTrackWriteStatus.FAILED || this == BulkTrackWriteStatus.PERMISSION_DENIED

internal fun BulkMetadataChanges.fieldsToWrite(): List<Pair<String, BulkTextEdit>> = buildList {
    if (album.mode != BulkEditMode.KEEP) add("Álbum" to album)
    if (albumArtist.mode != BulkEditMode.KEEP) add("Artista do álbum" to albumArtist)
    if (genre.mode != BulkEditMode.KEEP) add("Gênero" to genre)
    if (year.mode != BulkEditMode.KEEP) add("Ano" to year)
    if (composer.mode != BulkEditMode.KEEP) add("Compositor" to composer)
}

internal fun bulkTargetIndicesForRetry(statuses: List<BulkTrackWriteStatus>): List<Int> =
    statuses.indices.filter { statuses[it].canRetry() }

internal fun bulkTargetIndicesNotProcessed(statuses: List<BulkTrackWriteStatus>): List<Int> =
    statuses.indices.filter { statuses[it] == BulkTrackWriteStatus.NOT_PROCESSED }

internal fun <T> selectBulkItems(items: List<T>, selectedIds: Set<Long>, idOf: (T) -> Long): List<T> =
    items.filter { idOf(it) in selectedIds }

internal fun bulkSourceNotEditableReason(
    isMediaStoreUri: Boolean,
    isSafDocument: Boolean,
    hasWriteGrant: Boolean,
    supportsWrite: Boolean?
): String? = when {
    isMediaStoreUri -> null
    !isSafDocument -> "URI fora do MediaStore e sem documento SAF verificável; item não editável no lote."
    !hasWriteGrant -> "Permissão de gravação SAF ausente; item incluído no resultado como não editável."
    supportsWrite == null -> "O provedor SAF não confirmou suporte de gravação; item não editável no lote."
    !supportsWrite -> "O provedor SAF informa que este arquivo é somente leitura."
    else -> null
}

internal class BulkScanCompletionBarrier(
    expectedCallbacks: Int,
    private val onAllScansComplete: () -> Unit
) {
    private var remainingCallbacks = expectedCallbacks
    private var completed = false

    init {
        require(expectedCallbacks > 0)
    }

    @Synchronized
    fun onScanComplete() {
        if (completed) return
        remainingCallbacks -= 1
        if (remainingCallbacks == 0) {
            completed = true
            onAllScansComplete()
        }
    }
}

internal fun bulkRemainingIndexesAfterCancel(targets: List<Int>, completed: Set<Int>): List<Int> =
    targets.filterNot { it in completed }

internal data class BulkConsentResolution(
    val retryIndexes: List<Int> = emptyList(),
    val deniedIndexes: List<Int> = emptyList(),
    val notProcessedIndexes: List<Int> = emptyList(),
    val cancelled: Boolean = false
)

internal fun resolveBulkConsent(
    path: MediaWriteConsentPath,
    retryIndexes: List<Int>,
    granted: Boolean,
    cancelRequested: Boolean
): BulkConsentResolution = when {
    !granted && path == MediaWriteConsentPath.RECOVERABLE_API_29 -> BulkConsentResolution(
        deniedIndexes = retryIndexes.take(1),
        notProcessedIndexes = retryIndexes.drop(1)
    )
    !granted -> BulkConsentResolution(deniedIndexes = retryIndexes)
    cancelRequested -> BulkConsentResolution(notProcessedIndexes = retryIndexes, cancelled = true)
    else -> BulkConsentResolution(retryIndexes = retryIndexes)
}

internal data class BulkOutcomeCounts(
    val succeeded: Int,
    val failed: Int,
    val notEditable: Int,
    val notProcessed: Int,
    val allSuccessful: Boolean
)

internal fun summarizeBulkOutcomes(statuses: List<BulkTrackWriteStatus>): BulkOutcomeCounts = BulkOutcomeCounts(
    succeeded = statuses.count { it == BulkTrackWriteStatus.SUCCESS },
    failed = statuses.count { it == BulkTrackWriteStatus.FAILED || it == BulkTrackWriteStatus.PERMISSION_DENIED },
    notEditable = statuses.count { it == BulkTrackWriteStatus.NOT_EDITABLE },
    notProcessed = statuses.count { it == BulkTrackWriteStatus.NOT_PROCESSED },
    allSuccessful = statuses.isNotEmpty() && statuses.all { it == BulkTrackWriteStatus.SUCCESS }
)
