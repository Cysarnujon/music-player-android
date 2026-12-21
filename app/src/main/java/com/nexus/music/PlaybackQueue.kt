package com.nexus.music

import kotlin.random.Random

internal data class PlaybackQueueSelection<T>(
    val originalTracks: List<T>,
    val tracks: List<T>,
    val currentIndex: Int
)

/**
 * Creates a queue from the collection the user is currently viewing.
 * If the selected item is not in that collection, it is placed first rather
 * than silently switching to an unrelated global library queue.
 */
internal fun <T> selectPlaybackQueue(
    sourceTracks: List<T>,
    selectedTrack: T,
    shuffle: Boolean,
    random: Random = Random.Default
): PlaybackQueueSelection<T> {
    val originalTracks = if (sourceTracks.any { it == selectedTrack }) {
        sourceTracks.toList()
    } else {
        listOf(selectedTrack) + sourceTracks
    }
    val currentIndex = originalTracks.indexOf(selectedTrack)
    val orderedTracks = if (shuffle) {
        originalTracks.take(currentIndex + 1) +
            originalTracks.drop(currentIndex + 1).shuffled(random)
    } else {
        originalTracks
    }
    return PlaybackQueueSelection(
        originalTracks = originalTracks,
        tracks = orderedTracks,
        currentIndex = currentIndex
    )
}

/**
 * Bounds of the items sent to the player around [centerIndex]. Queues smaller
 * than a full 501-item window are loaded whole; at 501 and above, only the
 * sliding window is loaded so the logical queue can be much larger.
 */
internal fun queueWindowBounds(size: Int, centerIndex: Int, radius: Int): IntRange {
    if (size <= 0) return IntRange.EMPTY
    if (size < radius * 2 + 1) return 0 until size
    val safeCenter = centerIndex.coerceIn(0, size - 1)
    val start = (safeCenter - radius).coerceAtLeast(0)
    val endInclusive = (safeCenter + radius).coerceAtMost(size - 1)
    return start..endInclusive
}

/** Action resolved for a manual "next" tap; mirrors playNext() semantics. */
internal sealed interface ManualNextAction {
    data object SeekNextInWindow : ManualNextAction
    data class LoadIndex(val index: Int) : ManualNextAction
    data object SeekToZero : ManualNextAction
    data object NoOp : ManualNextAction
}

/**
 * Pure manual-next resolution over the logical queue and the player's
 * ±250 window, mirroring MainActivity.playNext():
 * - next inside the window: seek within it (repeat is not consulted, so
 *   repeat-one outside the end still advances);
 * - at the window edge but not the queue end: load currentIndex+1,
 *   rebuilding the window around it;
 * - at the queue end with repeat="all": LoadIndex(0) for queues using the
 *   sliding window (>=501), otherwise seek to window zero;
 * - at the queue end with any other/unknown repeat: NoOp.
 * Empty queue, invalid current index, or a window that (after clamping
 * start/count into the queue) does not contain the current index: NoOp.
 * The logical index wins over window has-next at the end with repeat-all
 * on large queues.
 */
internal fun resolveManualNext(
    queueSize: Int,
    currentIndex: Int,
    windowStart: Int,
    windowCount: Int,
    repeatMode: String
): ManualNextAction {
    if (queueSize <= 0 || currentIndex !in 0 until queueSize) return ManualNextAction.NoOp
    val start = windowStart.coerceIn(0, queueSize - 1)
    val count = windowCount.coerceIn(0, queueSize - start)
    if (currentIndex !in start until start + count) return ManualNextAction.NoOp
    val hasNextInWindow = currentIndex < start + count - 1
    val isAtQueueEnd = currentIndex == queueSize - 1
    return when {
        hasNextInWindow -> ManualNextAction.SeekNextInWindow
        !isAtQueueEnd -> ManualNextAction.LoadIndex(currentIndex + 1)
        repeatMode == "all" && queueSize >= 501 -> ManualNextAction.LoadIndex(0)
        repeatMode == "all" -> ManualNextAction.SeekToZero
        else -> ManualNextAction.NoOp
    }
}

/**
 * Target for automatic Repeat All when Media3 is playing a sliding window of
 * the logical queue. Native repeat would wrap to the window's first item, so
 * the service must reload logical index zero at queue end.
 */
internal fun resolveWindowedRepeatIndex(
    queueSize: Int,
    currentIndex: Int,
    repeatMode: String
): Int? = if (
    queueSize >= 501 && currentIndex == queueSize - 1 && repeatMode == "all"
) 0 else null

/**
 * Pure snapshot of the playback queue (ids only), in the v1 string format:
 * `v=1;q=<effective order ids>;o=<original order ids, omitted when shuf=0>;`
 * `cur=<current id>;idx=<queueIndex>;shuf=<0/1>;rep=<off|all|one>;pos=<ms>`.
 * No Android types here: persistence lives in PlaybackStateStore.
 */
internal data class PlaybackQueueSnapshot(
    val queueIds: List<Long>,
    val originalIds: List<Long>? = null,
    val currentId: Long? = null,
    val queueIndex: Int = -1,
    val shuffle: Boolean = false,
    val repeat: String = "off",
    val positionMs: Long = 0L
) {
    val isEmpty: Boolean get() = queueIds.isEmpty()
}

internal object PlaybackSnapshotCodec {
    private const val MAX_IDS = 50_000
    private val repeatModes = setOf("off", "all", "one")

    fun encode(snapshot: PlaybackQueueSnapshot): String {
        val parts = mutableListOf(
            "v=1",
            "q=${snapshot.queueIds.joinToString(",")}"
        )
        if (snapshot.shuffle) {
            parts += "o=${(snapshot.originalIds ?: snapshot.queueIds).joinToString(",")}"
        }
        parts += "cur=${snapshot.currentId?.toString() ?: ""}"
        parts += "idx=${snapshot.queueIndex}"
        parts += "shuf=${if (snapshot.shuffle) 1 else 0}"
        parts += "rep=${snapshot.repeat.takeIf { it in repeatModes } ?: "off"}"
        parts += "pos=${snapshot.positionMs.coerceAtLeast(0L)}"
        return parts.joinToString(";")
    }

    fun decode(raw: String?): PlaybackQueueSnapshot? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val fields = raw.split(";").mapNotNull { part ->
                val eq = part.indexOf('=').takeIf { it > 0 } ?: return@mapNotNull null
                part.substring(0, eq) to part.substring(eq + 1)
            }.toMap()
            require(fields["v"] == "1")
            val queueIds = parseIds(requireNotNull(fields["q"]))
            val originalIds = fields["o"]?.let { parseIds(it) }
            val curRaw = requireNotNull(fields["cur"])
            val currentId: Long? = if (curRaw.isEmpty()) {
                null
            } else {
                curRaw.toLong().also { require(it >= 0L) }
            }
            require(queueIds.isEmpty() == (currentId == null))
            val shuffle = when (requireNotNull(fields["shuf"])) {
                "0" -> false
                "1" -> true
                else -> error("invalid shuf")
            }
            val repeat = requireNotNull(fields["rep"]).takeIf { it in repeatModes }
                ?: error("invalid rep")
            PlaybackQueueSnapshot(
                queueIds = queueIds,
                originalIds = originalIds,
                currentId = currentId,
                queueIndex = requireNotNull(fields["idx"]).toInt(),
                shuffle = shuffle,
                repeat = repeat,
                positionMs = requireNotNull(fields["pos"]).toLong().coerceAtLeast(0L)
            )
        }.getOrNull()
    }

    private fun parseIds(raw: String): List<Long> {
        if (raw.isEmpty()) return emptyList()
        val ids = raw.split(",").map { it.toLong() }
        require(ids.size <= MAX_IDS)
        return ids
    }
}

/**
 * Rebuilds a snapshot against the ids still available (e.g. tracks that still
 * exist in the library). Duplicate/negative ids are dropped keeping first
 * occurrence; when the current track is gone the next survivor in the saved
 * effective order wins, else the previous one, else an empty snapshot. The
 * index is always recalculated and the position is reset when the track
 * changes, otherwise clamped to the supplied duration when known.
 */
internal fun PlaybackQueueSnapshot.rebuiltWithAvailable(
    availableIds: Set<Long>,
    durationsMs: Map<Long, Long> = emptyMap()
): PlaybackQueueSnapshot {
    val available = availableIds.filter { it >= 0L }.toSet()
    fun survivors(ids: List<Long>): List<Long> =
        ids.filter { it >= 0L && it in available }.distinct()

    val effective = survivors(queueIds)
    if (effective.isEmpty()) {
        return copy(
            queueIds = emptyList(),
            originalIds = emptyList(),
            currentId = null,
            queueIndex = -1,
            positionMs = 0L
        )
    }
    val surviving = effective.toSet()
    val chosen: Long = when {
        currentId != null && currentId in surviving -> currentId
        else -> {
            val rawIndex = currentId?.let { queueIds.indexOf(it) } ?: -1
            val next = if (rawIndex >= 0) queueIds.drop(rawIndex + 1).firstOrNull { it in surviving } else null
            val previous = if (rawIndex > 0) queueIds.take(rawIndex).lastOrNull { it in surviving } else null
            next ?: previous ?: effective.first()
        }
    }
    val position = if (chosen != currentId) {
        0L
    } else {
        val clamped = positionMs.coerceAtLeast(0L)
        val duration = durationsMs[chosen]
        if (duration != null && duration >= 0L) clamped.coerceAtMost(duration) else clamped
    }
    return copy(
        queueIds = effective,
        originalIds = if (shuffle) survivors(originalIds ?: queueIds) else null,
        currentId = chosen,
        queueIndex = effective.indexOf(chosen),
        positionMs = position
    )
}

/** Result of a queue edit: new effective order, new original order, new current index. */
internal data class QueueEditResult<T>(
    val queue: List<T>,
    val original: List<T>,
    val currentIndex: Int
)

/**
 * Removes the item at [removeIndex] from the effective queue and the first
 * corresponding occurrence from the original order. Returns null (no-op)
 * for an invalid index or when trying to remove the current item. Duplicate
 * values in the effective queue are removed by index, not by value.
 */
internal fun <T> removeFromQueue(
    queue: List<T>,
    original: List<T>,
    currentIndex: Int,
    removeIndex: Int
): QueueEditResult<T>? {
    if (removeIndex !in queue.indices || removeIndex == currentIndex) return null
    val removed = queue[removeIndex]
    val newQueue = queue.toMutableList().also { it.removeAt(removeIndex) }
    val newOriginal = original.toMutableList()
    val originalIndex = newOriginal.indexOf(removed)
    if (originalIndex >= 0) newOriginal.removeAt(originalIndex)
    return QueueEditResult(
        queue = newQueue,
        original = newOriginal,
        currentIndex = if (removeIndex < currentIndex) currentIndex - 1 else currentIndex
    )
}

/**
 * Swaps the non-current item at [fromIndex] with its neighbor ([delta] is
 * -1 up or +1 down), adjusting the current index when the swap crosses it.
 * Returns null (no-op) for an invalid index/delta, at the limits, or when
 * trying to move the current item. With shuffle off the same swap is
 * mirrored in the original order (the two lists are the same order then);
 * with shuffle on the original order is the unshuffle restore point and
 * stays untouched.
 */
internal fun <T> moveInQueue(
    queue: List<T>,
    original: List<T>,
    currentIndex: Int,
    fromIndex: Int,
    delta: Int,
    shuffle: Boolean
): QueueEditResult<T>? {
    if (delta != -1 && delta != 1) return null
    if (fromIndex !in queue.indices || fromIndex == currentIndex) return null
    val targetIndex = fromIndex + delta
    if (targetIndex !in queue.indices) return null
    val newQueue = queue.toMutableList().also { it[fromIndex] = queue[targetIndex]; it[targetIndex] = queue[fromIndex] }
    val newOriginal = if (!shuffle && original.size == queue.size) {
        original.toMutableList().also { it[fromIndex] = original[targetIndex]; it[targetIndex] = original[fromIndex] }
    } else {
        original
    }
    val newCurrentIndex = when (currentIndex) {
        targetIndex -> fromIndex
        else -> currentIndex
    }
    return QueueEditResult(queue = newQueue, original = newOriginal, currentIndex = newCurrentIndex)
}

/**
 * Moves the item at [fromIndex] to [toIndex] (standard reorder semantics:
 * after removal it occupies [toIndex]), adjusting the current index when
 * the move crosses it; moving the current item itself is allowed here
 * (unlike the ±1 menu move) and the current index follows to [toIndex].
 * Returns null for invalid indices; from == to returns an equal result.
 * With shuffle off, the same move is mirrored in the original order;
 * with shuffle on the original order stays untouched. Duplicates are
 * preserved and operated on by index.
 */
internal fun <T> moveToIndexInQueue(
    queue: List<T>,
    original: List<T>,
    currentIndex: Int,
    fromIndex: Int,
    toIndex: Int,
    shuffle: Boolean
): QueueEditResult<T>? {
    if (fromIndex !in queue.indices || toIndex !in queue.indices) return null
    if (fromIndex == toIndex) return QueueEditResult(queue, original, currentIndex)
    val moved = queue[fromIndex]
    val newQueue = queue.toMutableList().also {
        it.removeAt(fromIndex)
        it.add(toIndex, moved)
    }
    val newOriginal = if (!shuffle && original.size == queue.size) {
        original.toMutableList().also {
            val movedOriginal = it.removeAt(fromIndex)
            it.add(toIndex, movedOriginal)
        }
    } else {
        original
    }
    val newCurrentIndex = when {
        fromIndex == currentIndex -> toIndex
        fromIndex < currentIndex && currentIndex <= toIndex -> currentIndex - 1
        toIndex <= currentIndex && currentIndex < fromIndex -> currentIndex + 1
        else -> currentIndex
    }
    return QueueEditResult(queue = newQueue, original = newOriginal, currentIndex = newCurrentIndex)
}

/**
 * Keeps only the current track, dropping every other item before and
 * after it. With no valid current item the result is a safe empty edit.
 * The original order collapses to the same single track so unshuffle
 * cannot resurrect dropped items.
 */
internal fun <T> clearQueueKeepingCurrent(
    queue: List<T>,
    original: List<T>,
    currentIndex: Int
): QueueEditResult<T> {
    if (currentIndex !in queue.indices) {
        return QueueEditResult(emptyList(), emptyList(), -1)
    }
    val current = queue[currentIndex]
    return QueueEditResult(listOf(current), listOf(current), 0)
}
