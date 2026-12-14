package com.nexus.music

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

@OptIn(UnstableApi::class)
@UnstableApi
object NexusDownloadStore {
    private const val PREFS = "nexus_music_offline_downloads"
    private const val CHANNEL_ID = "nexus_music_downloads"
    private const val NOTIFICATION_ID = 4102
    private const val CACHE_DIRECTORY = "nexus_music_download_cache"

    @Volatile private var databaseProvider: StandaloneDatabaseProvider? = null
    @Volatile private var cache: SimpleCache? = null
    @Volatile private var manager: DownloadManager? = null

    @Synchronized
    fun downloadCache(context: Context): SimpleCache {
        cache?.let { return it }
        val app = context.applicationContext
        val database = databaseProvider ?: StandaloneDatabaseProvider(app).also { databaseProvider = it }
        val directory = File(app.filesDir, CACHE_DIRECTORY)
        return SimpleCache(directory, NoOpCacheEvictor(), database).also { cache = it }
    }

    @Synchronized
    fun manager(context: Context): DownloadManager {
        manager?.let { return it }
        val app = context.applicationContext
        val database = databaseProvider ?: StandaloneDatabaseProvider(app).also { databaseProvider = it }
        val instance = DownloadManager(
            app,
            database,
            downloadCache(app),
            DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true),
            Executors.newFixedThreadPool(2)
        ).apply { maxParallelDownloads = 2 }
        manager = instance
        return instance
    }

    fun playbackDataSource(context: Context): CacheDataSource.Factory =
        CacheDataSource.Factory()
            .setCache(downloadCache(context))
            .setUpstreamDataSourceFactory(
                androidx.media3.datasource.DefaultDataSource.Factory(
                    context.applicationContext,
                    DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
                )
            )
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

    fun add(context: Context, track: MusicTrack) {
        require(track.folder.startsWith("Servidor")) {
            "Somente músicas de servidores conectados podem ser baixadas nesta etapa."
        }
        val id = downloadId(track)
        val metadata = JSONObject().apply {
            put("trackId", track.id)
            put("title", track.title)
            put("artist", track.artist)
            put("album", track.album)
            put("year", track.year)
            put("genre", track.genre)
            put("folder", track.folder)
            put("duration", track.duration)
        }.toString().toByteArray(Charsets.UTF_8)
        val request = DownloadRequest.Builder(id, track.uri)
            .setCustomCacheKey(track.id.toString())
            .setData(metadata)
            .build()
        DownloadService.sendAddDownload(context, NexusDownloadService::class.java, request, false)
        rememberId(context, id)
    }

    // The pinned Media3 (1.5.1) has no STOP_REASON_USER_PAUSED constant on
    // Download (only STOP_REASON_NONE = 0); stop reasons are app-defined
    // ints, so our user-pause marker is a distinctive local constant.
    const val USER_PAUSED_STOP_REASON = 1001

    fun downloadActionsFor(state: Int, stopReason: Int): Set<DownloadAction> = when (state) {
        Download.STATE_QUEUED, Download.STATE_DOWNLOADING -> setOf(DownloadAction.Pause, DownloadAction.Remove)
        Download.STATE_COMPLETED -> setOf(DownloadAction.Play, DownloadAction.Remove)
        Download.STATE_FAILED -> setOf(DownloadAction.Retry, DownloadAction.Remove)
        Download.STATE_STOPPED -> if (stopReason == USER_PAUSED_STOP_REASON) {
            setOf(DownloadAction.Resume, DownloadAction.Remove)
        } else {
            setOf(DownloadAction.Remove)
        }
        Download.STATE_REMOVING -> emptySet()
        Download.STATE_RESTARTING -> setOf(DownloadAction.Pause, DownloadAction.Remove)
        else -> setOf(DownloadAction.Remove)
    }

    fun pause(context: Context, id: String) {
        DownloadService.sendSetStopReason(context, NexusDownloadService::class.java, id, USER_PAUSED_STOP_REASON, false)
    }

    fun resume(context: Context, id: String) {
        DownloadService.sendSetStopReason(context, NexusDownloadService::class.java, id, Download.STOP_REASON_NONE, false)
        DownloadService.sendResumeDownloads(context, NexusDownloadService::class.java, false)
    }

    // FAILED is terminal in DownloadManager: clearing the stop reason does
    // not restart it. Re-adding the original request merges into the same
    // contentId row and re-queues it (no duplicate item).
    fun retry(context: Context, request: DownloadRequest) {
        DownloadService.sendAddDownload(context, NexusDownloadService::class.java, request, false)
        rememberId(context, request.id)
    }

    fun remove(context: Context, id: String) {
        DownloadService.sendRemoveDownload(context, NexusDownloadService::class.java, id, false)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ids = prefs.getStringSet("ids", emptySet()).orEmpty().toMutableSet()
        ids.remove(id)
        prefs.edit().putStringSet("ids", ids).apply()
    }

    fun all(context: Context): List<OfflineTrack> {
        val ids = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet("ids", emptySet()).orEmpty().toList()
        return ids.mapNotNull { id ->
            runCatching { manager(context).downloadIndex.getDownload(id) }.getOrNull()?.let { download ->
                val json = runCatching { JSONObject(String(download.request.data, Charsets.UTF_8)) }.getOrNull()
                    ?: return@let null
                val trackId = json.optLong("trackId")
                val track = MusicTrack(
                    id = trackId,
                    title = json.optString("title"),
                    artist = json.optString("artist"),
                    album = json.optString("album"),
                    year = json.optInt("year"),
                    genre = json.optString("genre"),
                    folder = json.optString("folder"),
                    duration = json.optLong("duration"),
                    uri = download.request.uri
                )
                OfflineTrack(download, track)
            }
        }
    }

    fun downloadId(track: MusicTrack): String = "server-track-${track.id}"

    private fun rememberId(context: Context, id: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ids = prefs.getStringSet("ids", emptySet()).orEmpty().toMutableSet()
        ids.add(id)
        prefs.edit().putStringSet("ids", ids).apply()
    }

    internal fun ensureNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "Downloads do Nexus Music", NotificationManager.IMPORTANCE_LOW).apply {
                        description = "Progresso dos downloads de músicas para ouvir offline"
                    }
                )
            }
        }
    }

    internal fun notification(context: Context, downloads: List<Download>): Notification {
        ensureNotificationChannel(context)
        val active = downloads.count { it.state == Download.STATE_DOWNLOADING }
        val completed = downloads.count { it.state == Download.STATE_COMPLETED }
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(context, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(context)
        }
        return builder
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Nexus Music · Downloads")
            .setContentText("$active baixando · $completed concluídos")
            .setOngoing(active > 0)
            .setOnlyAlertOnce(true)
            .build()
    }
}

@UnstableApi
data class OfflineTrack(val download: Download, val track: MusicTrack)

enum class DownloadAction {
    Pause, Resume, Retry, Play, Remove
}

@OptIn(UnstableApi::class)
@UnstableApi
class NexusDownloadService : DownloadService(
    4102,
    DEFAULT_FOREGROUND_NOTIFICATION_UPDATE_INTERVAL
) {
    override fun onCreate() {
        NexusDownloadStore.ensureNotificationChannel(this)
        super.onCreate()
    }

    override fun getDownloadManager(): DownloadManager = NexusDownloadStore.manager(this)

    override fun getScheduler(): androidx.media3.exoplayer.scheduler.Scheduler? = null

    override fun getForegroundNotification(
        downloads: MutableList<Download>,
        notMetRequirements: Int
    ): Notification = NexusDownloadStore.notification(this, downloads)
}
