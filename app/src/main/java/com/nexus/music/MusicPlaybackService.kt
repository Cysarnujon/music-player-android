package com.nexus.music

import android.content.SharedPreferences
import android.media.audiofx.Equalizer
import android.media.audiofx.Virtualizer
import android.net.Uri
import android.os.Bundle
import androidx.compose.runtime.mutableIntStateOf
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.SessionCommand
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

object PlaybackAudioSession {
    val sessionId = mutableIntStateOf(0)
}

internal const val WIDGET_NEXT_COMMAND = "com.nexus.music.WIDGET_NEXT"

/**
 * Latest logical queue published by the Activity (descriptors only, no
 * prebuilt MediaItems) so the service can resolve a widget "next" tap
 * against the full queue instead of only the ±250 player window.
 */
object PlaybackQueueHolder {
    data class Descriptor(
        val id: Long,
        val uri: String,
        val title: String,
        val artist: String
    )

    data class State(
        val items: List<Descriptor>,
        val currentIndex: Int,
        val currentId: Long?,
        val repeatMode: String = "off"
    )

    @Volatile
    var state: State? = null
}

@OptIn(UnstableApi::class)
@UnstableApi
class MusicPlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private var activePlayer: ExoPlayer? = null
    private var standbyPlayer: ExoPlayer? = null
    private var activeListener: Player.Listener? = null
    private var listenerPlayer: ExoPlayer? = null
    private var crossfadeJob: Job? = null
    private var crossfadeLoop: Job? = null
    private var equalizer: Equalizer? = null
    private var virtualizer: Virtualizer? = null
    private var effectsSessionId: Int = 0
    private var equalizerPreferences: SharedPreferences? = null
    private var spatialPreferences: SharedPreferences? = null
    private val sessionCallback = object : MediaSession.Callback {
        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            command: SessionCommand,
            args: Bundle
        ): ListenableFuture<SessionResult> {
            runCatching {
                if (command.customAction == WIDGET_NEXT_COMMAND && controller.packageName == packageName) {
                    handleWidgetNext()
                }
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }
    private val audioEffectsPrefsListener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, _ ->
        if (prefs === equalizerPreferences || prefs === spatialPreferences) {
            runCatching { applyAudioEffects() }
        }
    }
    private var transitionInProgress = false
    private var standbyTargetMediaId: String? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audioAttributes = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
        .build()

    override fun onCreate() {
        super.onCreate()
        val player = buildPlayer(handleAudioFocus = true)
        activePlayer = player
        attachActiveListener(player)
        mediaSession = MediaSession.Builder(this, player)
            .setCallback(sessionCallback)
            .build()
        equalizerPreferences = getSharedPreferences("nexus_music_equalizer", MODE_PRIVATE)
        spatialPreferences = getSharedPreferences("nexus_music_spatial_audio", MODE_PRIVATE)
        equalizerPreferences?.registerOnSharedPreferenceChangeListener(audioEffectsPrefsListener)
        spatialPreferences?.registerOnSharedPreferenceChangeListener(audioEffectsPrefsListener)
        applyAudioEffects()
        crossfadeLoop = serviceScope.launch {
            while (isActive) {
                runCatching { updateCrossfadeState() }
                delay(180L)
            }
        }
    }

    private fun buildPlayer(handleAudioFocus: Boolean): ExoPlayer =
        ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(NexusDownloadStore.playbackDataSource(this)))
            .setAudioAttributes(audioAttributes, handleAudioFocus)
            .setHandleAudioBecomingNoisy(handleAudioFocus)
            .setWakeMode(if (handleAudioFocus) C.WAKE_MODE_LOCAL else C.WAKE_MODE_NONE)
            .build()

    private fun attachActiveListener(player: ExoPlayer) {
        activeListener?.let { listener -> listenerPlayer?.removeListener(listener) }
        val listener = object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                if (activePlayer === player) PlaybackAudioSession.sessionId.intValue = audioSessionId
                if (activePlayer === player) runCatching { applyAudioEffects() }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (activePlayer !== player) return
                PlaybackQueueHolder.state?.let { holderState ->
                    val transitionedId = mediaItem?.mediaId?.toLongOrNull()
                    val remappedIndex = transitionedId?.let { id -> holderState.items.indexOfFirst { it.id == id } } ?: -1
                    if (remappedIndex >= 0 && remappedIndex != holderState.currentIndex) {
                        PlaybackQueueHolder.state = holderState.copy(currentIndex = remappedIndex, currentId = transitionedId)
                    }
                }
                if (transitionInProgress && reason != Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) {
                    crossfadeJob?.cancel()
                } else if (!transitionInProgress) {
                    discardStandby()
                }
                MusicWidgetProvider.updateWidgets(
                    this@MusicPlaybackService,
                    mediaItem?.mediaMetadata?.title?.toString(),
                    mediaItem?.mediaMetadata?.artist?.toString(),
                    player.isPlaying
                )
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (activePlayer !== player) return
                val metadata = player.currentMediaItem?.mediaMetadata
                MusicWidgetProvider.updateWidgets(
                    this@MusicPlaybackService,
                    metadata?.title?.toString(),
                    metadata?.artist?.toString(),
                    isPlaying
                )
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (activePlayer !== player || playbackState != Player.STATE_ENDED) return
                val holder = PlaybackQueueHolder.state ?: return
                val targetIndex = resolveWindowedRepeatIndex(
                    queueSize = holder.items.size,
                    currentIndex = holder.currentIndex,
                    repeatMode = holder.repeatMode
                ) ?: return
                loadFromHolder(player, holder, targetIndex)
                player.play()
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady && !transitionInProgress && activePlayer === player) {
                    discardStandby()
                }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK && activePlayer === player) {
                    if (transitionInProgress) crossfadeJob?.cancel() else discardStandby()
                }
            }
        }
        activeListener = listener
        listenerPlayer = player
        player.addListener(listener)
        PlaybackAudioSession.sessionId.intValue = player.audioSessionId
        runCatching { applyAudioEffects() }
        val metadata = player.currentMediaItem?.mediaMetadata
        MusicWidgetProvider.updateWidgets(this, metadata?.title?.toString(), metadata?.artist?.toString(), player.isPlaying)
    }

    private fun legacyWidgetNext(player: ExoPlayer) {
        if (player.hasNextMediaItem()) player.seekToNextMediaItem()
    }

    // Completes a widget-driven track change launched from the service
    // (LoadIndex/SeekToZero): persist the new snapshot/position and apply
    // ReplayGain when enabled. History stays with the Activity listener:
    // PlaybackHistoryStore.record only takes a full MusicTrack and does not
    // dedupe, so registering here could duplicate when the Activity is alive.
    private fun completeWidgetTrackChange(player: ExoPlayer, holder: PlaybackQueueHolder.State, targetIndex: Int) {
        if (targetIndex !in holder.items.indices || targetIndex == holder.currentIndex) return
        val target = holder.items[targetIndex]
        val repeatMode = holder.repeatMode
        runCatching {
            val loaded = runCatching { PlaybackStateStore.load(this) }.getOrNull()
            PlaybackStateStore.save(
                this,
                PlaybackQueueSnapshot(
                    queueIds = holder.items.map { it.id },
                    originalIds = loaded?.originalIds ?: holder.items.map { it.id },
                    currentId = target.id,
                    queueIndex = targetIndex,
                    shuffle = loaded?.shuffle ?: false,
                    repeat = repeatMode,
                    positionMs = 0L
                )
            )
            PlaybackStateStore.savePosition(this, target.id, 0L)
        }
        runCatching {
            if (getSharedPreferences("nexus_music_extras", MODE_PRIVATE).getBoolean("replay_gain_enabled", false)) {
                serviceScope.launch {
                    runCatching {
                        val gain = ReplayGainReader.volumeFor(this@MusicPlaybackService, target.id, Uri.parse(target.uri))
                        if (activePlayer === player && player.currentMediaItem?.mediaId == target.id.toString()) {
                            player.volume = gain
                        }
                    }
                }
            }
        }
    }

    private fun loadFromHolder(player: ExoPlayer, holder: PlaybackQueueHolder.State, targetIndex: Int) {
        if (targetIndex !in holder.items.indices) return
        discardStandby()
        val wasPlaying = player.playWhenReady
        val bounds = queueWindowBounds(holder.items.size, targetIndex, 250)
        val items = bounds.map { index ->
            val descriptor = holder.items[index]
            MediaItem.Builder()
                .setUri(Uri.parse(descriptor.uri))
                .setMediaId(descriptor.id.toString())
                .setMediaMetadata(MediaMetadata.Builder().setTitle(descriptor.title).setArtist(descriptor.artist).build())
                .build()
        }
        player.setMediaItems(items, targetIndex - bounds.first, 0L)
        player.prepare()
        if (wasPlaying) player.play() else player.pause()
        PlaybackQueueHolder.state = holder.copy(currentIndex = targetIndex, currentId = holder.items[targetIndex].id)
        completeWidgetTrackChange(player, holder, targetIndex)
    }

    private fun handleWidgetNext() {
        val player = activePlayer ?: return
        try {
            val holder = PlaybackQueueHolder.state
            val currentMediaId = player.currentMediaItem?.mediaId
            if (player.mediaItemCount == 0 || holder == null || holder.currentId == null || holder.currentId.toString() != currentMediaId) {
                legacyWidgetNext(player)
                return
            }
            val firstMediaId = player.getMediaItemAt(0).mediaId.toLongOrNull()
            val windowStart = firstMediaId?.let { id -> holder.items.indexOfFirst { it.id == id } } ?: -1
            if (windowStart < 0) {
                legacyWidgetNext(player)
                return
            }
            val repeatMode = holder.repeatMode
            when (val action = resolveManualNext(holder.items.size, holder.currentIndex, windowStart, player.mediaItemCount, repeatMode)) {
                ManualNextAction.SeekNextInWindow -> player.seekToNextMediaItem()
                is ManualNextAction.LoadIndex -> loadFromHolder(player, holder, action.index)
                ManualNextAction.SeekToZero -> {
                    player.seekTo(0, 0L)
                    if (windowStart in holder.items.indices) {
                        PlaybackQueueHolder.state = holder.copy(currentIndex = windowStart, currentId = holder.items[windowStart].id)
                        completeWidgetTrackChange(player, holder, windowStart)
                    }
                }
                ManualNextAction.NoOp -> Unit
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            runCatching { legacyWidgetNext(player) }
        }
    }

    private fun releaseAudioEffects() {
        runCatching { equalizer?.release() }
        runCatching { virtualizer?.release() }
        equalizer = null
        virtualizer = null
    }

    /**
     * The service owns the playback effects so EQ/spatial keep applying with
     * their screens closed. Reads exactly the prefs the screens write;
     * unavailable effects simply stay null/inactive.
     */
    private fun applyAudioEffects() {
        val player = activePlayer ?: return
        val sessionId = runCatching { player.audioSessionId }.getOrDefault(0)
        if (sessionId <= 0) {
            releaseAudioEffects()
            effectsSessionId = 0
            return
        }
        if (sessionId != effectsSessionId) {
            releaseAudioEffects()
            effectsSessionId = sessionId
        }
        if (equalizer == null) {
            equalizer = runCatching { Equalizer(0, sessionId) }.getOrNull()
        }
        if (virtualizer == null) {
            virtualizer = runCatching { Virtualizer(0, sessionId) }.getOrNull()
        }
        equalizer?.let { effect ->
            runCatching {
                val prefs = getSharedPreferences("nexus_music_equalizer", MODE_PRIVATE)
                val safeRange = effect.bandLevelRange
                if (safeRange.size >= 2) {
                    effect.enabled = prefs.getBoolean("enabled", false)
                    for (index in 0 until effect.numberOfBands) {
                        val level = if (prefs.contains("band_$index")) {
                            prefs.getFloat("band_$index", 0f)
                        } else {
                            runCatching { effect.getBandLevel(index.toShort()).toFloat() }.getOrDefault(0f)
                        }
                        effect.setBandLevel(
                            index.toShort(),
                            level.toInt().coerceIn(safeRange[0].toInt(), safeRange[1].toInt()).toShort()
                        )
                    }
                }
            }
        }
        virtualizer?.let { effect ->
            runCatching {
                val prefs = getSharedPreferences("nexus_music_spatial_audio", MODE_PRIVATE)
                val supported = effect.strengthSupported
                effect.enabled = prefs.getBoolean("enabled", false) && supported
                if (supported) {
                    effect.setStrength(
                        prefs.getInt("strength", 350).coerceIn(0, 1000).toShort()
                    )
                }
            }
        }
    }

    private fun updateCrossfadeState() {
        val extrasPreferences = getSharedPreferences("nexus_music_extras", MODE_PRIVATE)
        val sleepDeadlineMs = extrasPreferences.getLong("sleep_timer_deadline_epoch_ms", 0L)
        if (SleepTimerMath.isExpired(sleepDeadlineMs, System.currentTimeMillis())) {
            extrasPreferences.edit().remove("sleep_timer_deadline_epoch_ms").commit()
            val wasPlaying = activePlayer?.let { it.isPlaying || it.playWhenReady } == true
            if (wasPlaying) {
                crossfadeJob?.cancel()
                discardStandby()
                standbyPlayer?.pause()
                activePlayer?.pause()
            }
            return
        }
        val outgoing = activePlayer ?: return
        val preferences = getSharedPreferences("nexus_music_crossfade", MODE_PRIVATE)
        val enabled = preferences.getBoolean("enabled", false)
        val stopAfterCurrent = getSharedPreferences("nexus_music_extras", MODE_PRIVATE).getBoolean("stop_after_current", false)
        if (!enabled || stopAfterCurrent || !outgoing.isPlaying || outgoing.repeatMode == Player.REPEAT_MODE_ONE ||
            transitionInProgress || outgoing.mediaItemCount < 2
        ) {
            if (!enabled) discardStandby()
            return
        }
        val duration = outgoing.duration
        if (duration <= 0L || duration == C.TIME_UNSET) return
        val remaining = duration - outgoing.currentPosition
        val requestedFadeMs = preferences.getInt("duration_seconds", 5).coerceIn(2, 12) * 1000L
        val fadeMs = requestedFadeMs.coerceAtMost((duration / 2L).coerceAtLeast(500L))
        val nextIndex = outgoing.nextMediaItemIndex
        if (nextIndex == C.INDEX_UNSET) return
        val nextId = outgoing.getMediaItemAt(nextIndex).mediaId
        if (remaining > fadeMs + 12_000L && standbyPlayer == null) return
        if (standbyTargetMediaId != nextId) {
            discardStandby()
            prepareStandby(outgoing, nextIndex, nextId)
        }
        val incoming = standbyPlayer ?: return
        if (remaining <= fadeMs && incoming.playbackState == Player.STATE_READY) {
            beginCrossfade(outgoing, incoming, remaining.coerceAtLeast(250L))
        } else if (remaining <= 250L && incoming.playbackState != Player.STATE_READY) {
            discardStandby()
        }
    }

    private fun prepareStandby(outgoing: ExoPlayer, nextIndex: Int, nextId: String) {
        if (nextIndex !in 0 until outgoing.mediaItemCount) return
        val incoming = runCatching { buildPlayer(handleAudioFocus = false) }.getOrNull() ?: return
        incoming.volume = 0f
        incoming.repeatMode = outgoing.repeatMode
        incoming.shuffleModeEnabled = outgoing.shuffleModeEnabled
        incoming.setPlaybackParameters(outgoing.playbackParameters)
        val items = (0 until outgoing.mediaItemCount).map(outgoing::getMediaItemAt)
        runCatching {
            incoming.setMediaItems(items, nextIndex, 0L)
            incoming.prepare()
        }.onFailure {
            incoming.release()
            return
        }
        standbyPlayer = incoming
        standbyTargetMediaId = nextId
    }

    private fun beginCrossfade(outgoing: ExoPlayer, incoming: ExoPlayer, durationMs: Long) {
        if (transitionInProgress || activePlayer !== outgoing || standbyPlayer !== incoming) return
        transitionInProgress = true
        incoming.volume = 0f
        incoming.play()
        crossfadeJob?.cancel()
        crossfadeJob = serviceScope.launch {
            val steps = (durationMs / 50L).coerceAtLeast(1L).toInt()
            var completed = false
            try {
                for (step in 0..steps) {
                    if (!isActive || activePlayer !== outgoing || standbyPlayer !== incoming || !outgoing.isPlaying) break
                    val fraction = step.toFloat() / steps.toFloat()
                    outgoing.volume = cos(fraction * PI.toFloat() / 2f)
                    incoming.volume = sin(fraction * PI.toFloat() / 2f)
                    if (step < steps) delay((durationMs / steps).coerceAtLeast(20L))
                }
                completed = activePlayer === outgoing && standbyPlayer === incoming && outgoing.isPlaying
            } finally {
                if (completed) {
                    incoming.volume = 1f
                    incoming.setAudioAttributes(audioAttributes, true)
                    mediaSession?.setPlayer(incoming)
                    activePlayer = incoming
                    standbyPlayer = null
                    standbyTargetMediaId = null
                    attachActiveListener(incoming)
                    outgoing.pause()
                    outgoing.release()
                } else {
                    outgoing.volume = 1f
                    incoming.pause()
                    incoming.release()
                    if (standbyPlayer === incoming) standbyPlayer = null
                    standbyTargetMediaId = null
                }
                transitionInProgress = false
                crossfadeJob = null
            }
        }
    }

    private fun discardStandby() {
        if (transitionInProgress) {
            crossfadeJob?.cancel()
            return
        }
        standbyPlayer?.let { player ->
            runCatching { player.stop() }
            runCatching { player.release() }
        }
        standbyPlayer = null
        standbyTargetMediaId = null
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    override fun onDestroy() {
        equalizerPreferences?.unregisterOnSharedPreferenceChangeListener(audioEffectsPrefsListener)
        spatialPreferences?.unregisterOnSharedPreferenceChangeListener(audioEffectsPrefsListener)
        releaseAudioEffects()
        effectsSessionId = 0
        crossfadeLoop?.cancel()
        crossfadeJob?.cancel()
        discardStandby()
        mediaSession?.release()
        mediaSession = null
        activePlayer?.let { player ->
            runCatching { player.pause() }
            runCatching { player.release() }
        }
        activePlayer = null
        PlaybackAudioSession.sessionId.intValue = 0
        serviceScope.cancel()
        super.onDestroy()
    }
}
