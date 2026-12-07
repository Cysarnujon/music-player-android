package com.nexus.music

import androidx.compose.runtime.mutableIntStateOf
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

object PlaybackAudioSession {
    val sessionId = mutableIntStateOf(0)
}

@OptIn(UnstableApi::class)
class MusicPlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(NexusDownloadStore.playbackDataSource(this)))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                PlaybackAudioSession.sessionId.intValue = audioSessionId
            }

            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                MusicWidgetProvider.updateWidgets(
                    this@MusicPlaybackService,
                    mediaItem?.mediaMetadata?.title?.toString(),
                    mediaItem?.mediaMetadata?.artist?.toString(),
                    player.isPlaying
                )
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                val metadata = player.currentMediaItem?.mediaMetadata
                MusicWidgetProvider.updateWidgets(
                    this@MusicPlaybackService,
                    metadata?.title?.toString(),
                    metadata?.artist?.toString(),
                    isPlaying
                )
            }
        })
        mediaSession = MediaSession.Builder(this, player).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    override fun onDestroy() {
        mediaSession?.let { session ->
            session.player.release()
            session.release()
        }
        mediaSession = null
        PlaybackAudioSession.sessionId.intValue = 0
        super.onDestroy()
    }
}
