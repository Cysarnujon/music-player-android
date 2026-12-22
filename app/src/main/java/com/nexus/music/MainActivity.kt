package com.nexus.music

import android.Manifest
import android.content.ContentUris
import android.content.Intent
import android.app.Activity
import android.database.ContentObserver
import android.content.ComponentName
import android.content.pm.PackageManager
import android.net.Uri
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Bundle
import android.widget.Toast
import android.util.LruCache
import android.provider.MediaStore
import android.provider.Settings
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.IntentSenderRequest
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.Immutable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.Executor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.NumberFormat
import org.json.JSONArray
import org.json.JSONObject
import com.nexus.music.data.LocalMusicRepository
import com.nexus.music.data.MusicLibraryDatabase
import com.nexus.music.data.MusicTrackDao
import com.nexus.music.data.GroupSort
import com.nexus.music.data.MusicGroupCount
import com.nexus.music.data.PlaylistDetailSort
import com.nexus.music.data.PlaylistSort
import com.nexus.music.data.TrackSort
import com.nexus.music.data.YearGroupSort
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey

private val Background = Color(0xFF0B0D12)
private val SurfaceDark = Color(0xFF171A22)
private val Accent = Color(0xFFB6F36B)
private val Muted = Color(0xFF9298A5)

// Minimalist thin-line tokens: hairline borders instead of filled cards, and
// the accent used only as a subtle tint/border (solid accent fills removed).
private val Hairline = Color(0x1FFFFFFF)
private val AccentTint = Color(0x14B6F36B)
private val AccentBorder = Color(0x4DB6F36B)

// Only this slice of the logical queue (around the current track) is loaded
// into the player as MediaItems; the window slides near its edges. Sending
// the whole library (up to ~12k items) on every play tap froze the UI.
private const val QUEUE_WINDOW_RADIUS = 250
private const val QUEUE_WINDOW_EDGE = 50

// Keep decoded album covers in memory so fast scrolling does not repeatedly
// reopen audio files and decode the same artwork. Sized as 1/8 of the heap
// (clamped to 8-64 MB): the previous fixed 8 MB held only ~30 covers, so
// scrolling a large library constantly re-decoded artwork from disk.
private val artworkCache = object : LruCache<String, Bitmap>(
    (Runtime.getRuntime().maxMemory() / 1024L / 8L).toInt().coerceIn(8 * 1024, 64 * 1024)
) {
    override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
}

@Immutable
data class MusicTrack(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val year: Int,
    val genre: String,
    val folder: String,
    val duration: Long,
    val uri: Uri,
    val albumId: Long = -1L,
    val dateAdded: Long = 0L,
)

/**
 * One-shot navigation request from Home (cards/search results) to the
 * collection screen. Carries a nonce so repeating the same request always
 * reapplies, and is consumed (cleared) once applied so re-entering the tab
 * never resurrects stale category/group/search state.
 */
private data class CollectionNavigationRequest(
    val category: String,
    val group: String?,
    val nonce: Long
)

class MainActivity : ComponentActivity() {
    @UnstableApi
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        setContent { NexusMusicApp() }
    }
}

@Composable
@UnstableApi
private fun NexusMusicApp() {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val musicDao = remember(context) { MusicLibraryDatabase.getInstance(context).musicTrackDao() }
    val musicRepository = remember(musicDao) {
        LocalMusicRepository(musicDao, context.getSharedPreferences("nexus_music_library", android.content.Context.MODE_PRIVATE))
    }
    val controllerFuture = remember {
        MediaController.Builder(
            context,
            SessionToken(context, ComponentName(context, MusicPlaybackService::class.java))
        ).buildAsync()
    }
    var player by remember { mutableStateOf<MediaController?>(null) }

    LaunchedEffect(controllerFuture) {
        controllerFuture.addListener(
            { runCatching { player = controllerFuture.get() } },
            Executor { command -> command.run() }
        )
    }

    DisposableEffect(controllerFuture) {
        onDispose { MediaController.releaseFuture(controllerFuture) }
    }
    var selectedTab by rememberSaveable { mutableStateOf("Início") }
    var sideDestination by rememberSaveable { mutableStateOf<String?>(null) }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val saveableStateHolder = rememberSaveableStateHolder()
    // SnapshotMutableStateList has no auto saver in runtime-saveable 1.7.5:
    // plain rememberSaveable on it threw IllegalArgumentException when the
    // system saved instance state (permission dialog/background/rotation),
    // closing the app on launch from run #193 onward. listSaver is required.
    val tabBackStack = rememberSaveable(
        saver = listSaver<SnapshotStateList<String>, String>(
            save = { it.toList() },
            restore = { saved -> mutableStateListOf<String>().apply { addAll(saved) } }
        )
    ) { mutableStateListOf("Início") }
    var collectionRequest by remember { mutableStateOf<CollectionNavigationRequest?>(null) }
    var collectionRequestNonce by remember { mutableLongStateOf(0L) }
    LaunchedEffect(selectedTab) {
        if (selectedTab == "Online") {
            selectedTab = "Início"
            tabBackStack.clear()
            tabBackStack.add("Início")
        } else if (selectedTab in listOf("Músicas", "Álbuns", "Artistas", "Gêneros", "Ano", "Coleção")) {
            collectionRequestNonce += 1
            collectionRequest = CollectionNavigationRequest(
                category = if (selectedTab == "Coleção") "Músicas" else selectedTab,
                group = null,
                nonce = collectionRequestNonce
            )
            selectedTab = "Biblioteca"
            tabBackStack.clear()
            tabBackStack.add("Início")
            tabBackStack.add("Biblioteca")
        }
    }
    fun navigateToTab(tab: String) {
        // Going home resets the stack: back from any tab lands on Início once,
        // instead of replaying an ever-growing Início<->tab ping-pong history.
        if (tab == "Início") {
            tabBackStack.clear()
            tabBackStack.add("Início")
        } else if (tabBackStack.lastOrNull() != tab) {
            tabBackStack.add(tab)
        }
        selectedTab = tab
    }
    fun returnToPreviousTab() { if (tabBackStack.size > 1) { tabBackStack.removeAt(tabBackStack.lastIndex); selectedTab = tabBackStack.last() } }
    fun requestCollection(category: String, group: String?) {
        collectionRequestNonce += 1
        val requestNonce = collectionRequestNonce
        fun openCollection(resolvedGroup: String?) {
            if (collectionRequestNonce != requestNonce) return
            collectionRequest = CollectionNavigationRequest(category, resolvedGroup, requestNonce)
            navigateToTab("Biblioteca")
        }
        val requestedGroup = group?.takeIf { it.isNotBlank() }
        if (category != "Artistas" || requestedGroup == null) {
            openCollection(requestedGroup)
            return
        }
        coroutineScope.launch {
            val canonicalGroup = try {
                withContext(Dispatchers.IO) {
                    ArtistNames.resolveCanonicalArtistName(
                        requestedGroup,
                        musicDao.artistNameCounts().map { it.name }
                    )
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            // A missing/stale spelling opens the canonical artist list rather
            // than a detail whose exact Room query would be empty.
            openCollection(canonicalGroup)
        }
    }
    var tracks by remember { mutableStateOf(emptyList<MusicTrack>()) }
    var libraryLoading by remember { mutableStateOf(true) }
    var libraryProgress by remember { mutableIntStateOf(0) }
    var libraryError by remember { mutableStateOf<String?>(null) }
    var genresLoaded by remember { mutableStateOf(false) }
    var currentTrack by remember { mutableStateOf<MusicTrack?>(null) }
    var queueTracks by remember { mutableStateOf(emptyList<MusicTrack>()) }
    var originalQueueTracks by remember { mutableStateOf(emptyList<MusicTrack>()) }
    var queueIndex by remember { mutableIntStateOf(-1) }
    var librarySelectedTrackIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    val restoredPlaybackState = remember { PlaybackStateStore.load(context) }
    var restoredPausedPending by remember { mutableStateOf(false) }
    var preservePositionOnNextTransition by remember { mutableStateOf(false) }
    var playbackRestorePending by remember { mutableStateOf(restoredPlaybackState != null) }
    var restoredQueueApplied by remember { mutableStateOf(false) }
    val queueSaveTracks = remember(queueTracks, tracks) {
        if (queueTracks.isNotEmpty()) {
            queueTracks
        } else {
            val byId = tracks.associateBy { it.id }
            PlaybackStateStore.load(context)?.queueIds.orEmpty().mapNotNull { byId[it] }
        }
    }
    var shuffleEnabled by remember { mutableStateOf(restoredPlaybackState?.shuffle ?: false) }
    var repeatMode by remember { mutableStateOf(restoredPlaybackState?.repeat ?: "off") }
    var isPlaying by remember { mutableStateOf(false) }
    var consecutivePlaybackErrors by remember { mutableIntStateOf(0) }
    var showFullPlayer by rememberSaveable { mutableStateOf(false) }
    var playbackPosition by remember { mutableLongStateOf(0L) }
    var favoriteIds by remember { mutableStateOf(loadSavedIds(context, "favorites")) }
    var playlists by remember { mutableStateOf(loadSavedPlaylists(context)) }
    val saveQueueAsPlaylist: (String, List<Long>) -> Boolean = { name, ids ->
        val cleanName = name.trim()
        if (cleanName.isNotEmpty() && cleanName !in playlists && !isReservedPlaylistName(cleanName)) {
            playlists = playlists + (cleanName to ids.toList())
            savePlaylists(context, playlists)
            true
        } else {
            false
        }
    }
    val nextTrackLabel = remember(queueTracks, queueIndex, repeatMode) {
        val nextTrack = when {
            queueTracks.isEmpty() -> null
            queueIndex in queueTracks.indices && queueIndex + 1 in queueTracks.indices -> queueTracks[queueIndex + 1]
            queueIndex in queueTracks.indices && repeatMode == "all" -> queueTracks.firstOrNull()
            else -> null
        }
        nextTrack?.let { "${it.title} • ${it.artist}" }
    }
    var openedPlaylist by rememberSaveable { mutableStateOf<String?>(null) }
    var trackToEdit by remember { mutableStateOf<MusicTrack?>(null) }
    var historyEntries by remember { mutableStateOf(emptyList<PlaybackHistoryEntry>()) }
    LaunchedEffect(Unit) {
        historyEntries = withContext(Dispatchers.IO) { PlaybackHistoryStore.entries(context) }
    }
    var replayGainEnabled by rememberSaveable {
        mutableStateOf(context.getSharedPreferences("nexus_music_extras", android.content.Context.MODE_PRIVATE).getBoolean("replay_gain_enabled", false))
    }
    var playbackSpeed by rememberSaveable {
        mutableFloatStateOf(context.getSharedPreferences("nexus_music_extras", android.content.Context.MODE_PRIVATE).getFloat("playback_speed", 1f))
    }
    var showSleepTimerDialog by remember { mutableStateOf(false) }
    var stopAfterCurrent by rememberSaveable { mutableStateOf(false) }
    var sleepTimerDeadlineMs by rememberSaveable {
        mutableLongStateOf(context.getSharedPreferences("nexus_music_extras", android.content.Context.MODE_PRIVATE).getLong("sleep_timer_deadline_epoch_ms", 0L))
    }
    var mediaStoreRefreshJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val libraryRefreshMutex = remember { Mutex() }

    BackHandler(enabled = drawerState.isOpen || sideDestination != null || showFullPlayer || (selectedTab == "Playlists" && openedPlaylist != null) || tabBackStack.size > 1) {
        when {
            drawerState.isOpen -> coroutineScope.launch { drawerState.close() }
            sideDestination != null -> sideDestination = null
            showFullPlayer -> showFullPlayer = false
            selectedTab == "Playlists" && openedPlaylist != null -> openedPlaylist = null
            else -> returnToPreviousTab()
        }
    }
    var permissionGranted by remember {
        mutableStateOf(hasAudioPermission(context))
    }
    var permissionDenied by remember { mutableStateOf(false) }

    suspend fun refreshLibrary(forceGenreRefresh: Boolean = false) {
        libraryRefreshMutex.withLock {
            libraryLoading = true
            libraryProgress = 0
            libraryError = null
            try {
                // Show the last complete local index immediately while MediaStore refreshes.
                val cachedTracks = withContext(Dispatchers.IO) {
                    runCatching { musicRepository.cachedTracks() }.getOrDefault(emptyList())
                }
                if (cachedTracks.isNotEmpty()) {
                    tracks = cachedTracks
                    libraryProgress = 10
                }

                val scannedTracks = withContext(Dispatchers.IO) {
                    loadLocalMusic(context) { progress ->
                        coroutineScope.launch { libraryProgress = (progress * 65 / 100).coerceIn(10, 65) }
                    }
                }
                libraryProgress = 72
                // Reuse genres already persisted in the local index when every scanned
                // track already has a known genre there. The MediaStore genre lookup
                // queries genre members once per genre, so repeating it on every warm
                // start was pure overhead. It still runs on a cold cache, when new or
                // genre-less tracks appear, and when the user taps "Atualizar coleção".
                val cachedGenreById = cachedTracks.associate { it.id to it.genre }
                val needsGenreRefresh = forceGenreRefresh || scannedTracks.any { track ->
                    val cachedGenre = cachedGenreById[track.id]
                    cachedGenre.isNullOrBlank() || cachedGenre == "Gênero não informado"
                }
                val genreMap = if (needsGenreRefresh) {
                    withContext(Dispatchers.IO) { loadAudioGenres(context) }
                } else {
                    cachedGenreById
                }
                libraryProgress = 88
                // A failed/empty genre query must never wipe genres already
                // persisted: fall back to the cached genre per track. But under
                // a forced refresh with a non-empty result the fresh map is
                // authoritative — a genre deleted in the editor must stay deleted.
                val refreshedTracks = scannedTracks.map { track ->
                    val fromMap = genreMap[track.id]?.takeIf { it.isNotBlank() }
                    val genre = if (forceGenreRefresh && genreMap.isNotEmpty()) {
                        fromMap
                    } else {
                        fromMap ?: cachedGenreById[track.id]?.takeIf { it.isNotBlank() }
                    }
                    track.copy(genre = genre ?: "Gênero não informado")
                }
                // Persist only a fully completed MediaStore scan; never replace the cache on failure.
                // Skip the delete-all/insert-all rewrite when the scan matches the cached
                // index exactly, instead of rewriting the whole table on every launch —
                // except right after the artist-index migration, when the index still
                // needs its one-time backfill from this scan.
                val needsArtistIndex = withContext(Dispatchers.IO) {
                    musicRepository.artistIndexNeedsRebuild()
                }
                if (refreshedTracks != cachedTracks || needsArtistIndex) {
                    withContext(Dispatchers.IO) {
                        musicRepository.synchronizeFromMediaStore(refreshedTracks)
                    }
                }
                tracks = refreshedTracks
                genresLoaded = true
                libraryProgress = 100
                libraryError = null
                kotlinx.coroutines.delay(250)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // Never let a MediaStore scan failure (provider hiccup, revoked
                // permission mid-scan, missing column on an OEM build) crash the
                // launch in a loop: keep whatever complete index we already had
                // on screen (cached tracks were assigned above when available).
                if (tracks.isEmpty()) libraryProgress = 100
                libraryError = "Não foi possível atualizar a biblioteca${e.message?.let { ": $it" }.orEmpty()}."
                Toast.makeText(
                    context,
                    "Não foi possível atualizar a biblioteca agora (${e.message ?: "erro desconhecido"}). Sua coleção salva foi mantida.",
                    Toast.LENGTH_LONG
                ).show()
            } finally {
                libraryLoading = false
            }
        }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) coroutineScope.launch(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use {
                    it.write(NexusBackup.export(context))
                } ?: error("Não foi possível criar o arquivo de backup.")
            }.onSuccess {
                withContext(Dispatchers.Main) { Toast.makeText(context, "Backup exportado com sucesso.", Toast.LENGTH_LONG).show() }
            }.onFailure { error ->
                withContext(Dispatchers.Main) { Toast.makeText(context, "Falha ao exportar backup: ${error.message}", Toast.LENGTH_LONG).show() }
            }
        }
    }
    val importBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) coroutineScope.launch(Dispatchers.IO) {
            val restored = runCatching {
                val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: error("Não foi possível ler o arquivo selecionado.")
                NexusBackup.restore(context, raw)
            }.getOrDefault(false)
            val restoredHistory = if (restored) {
                withContext(Dispatchers.IO) { PlaybackHistoryStore.entries(context) }
            } else emptyList()
            withContext(Dispatchers.Main) {
                if (restored) {
                    favoriteIds = loadSavedIds(context, "favorites")
                    playlists = loadSavedPlaylists(context)
                    historyEntries = restoredHistory
                    playbackSpeed = context.getSharedPreferences("nexus_music_extras", android.content.Context.MODE_PRIVATE).getFloat("playback_speed", 1f)
                    replayGainEnabled = context.getSharedPreferences("nexus_music_extras", android.content.Context.MODE_PRIVATE).getBoolean("replay_gain_enabled", replayGainEnabled)
                    stopAfterCurrent = context.getSharedPreferences("nexus_music_extras", android.content.Context.MODE_PRIVATE).getBoolean("stop_after_current", stopAfterCurrent)
                    Toast.makeText(context, "Backup restaurado.", Toast.LENGTH_LONG).show()
                } else Toast.makeText(context, "Arquivo de backup inválido ou incompatível.", Toast.LENGTH_LONG).show()
            }
        }
    }

    var pendingM3uExportName by remember { mutableStateOf<String?>(null) }
    var pendingM3uImport by remember { mutableStateOf<Pair<String, List<Long>>?>(null) }
    val exportM3uLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("audio/x-mpegurl")
    ) { uri ->
        val playlistName = pendingM3uExportName
        if (uri != null && playlistName != null) coroutineScope.launch(Dispatchers.IO) {
            val ids = if (playlistName == "♥ Favoritas") favoriteIds else playlists[playlistName] ?: emptyList()
            val tracksById = tracks.associateBy { it.id }
            val orderedTracks = ids.mapNotNull { tracksById[it] }
            runCatching {
                context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use {
                    it.write(M3uPlaylistIO.export(context, orderedTracks))
                } ?: error("Não foi possível criar o arquivo M3U.")
            }.onSuccess {
                withContext(Dispatchers.Main) { Toast.makeText(context, "Playlist exportada em M3U.", Toast.LENGTH_LONG).show() }
            }.onFailure { error ->
                withContext(Dispatchers.Main) { Toast.makeText(context, "Falha ao exportar: ${error.message}", Toast.LENGTH_LONG).show() }
            }
        }
    }
    val importM3uLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) coroutineScope.launch(Dispatchers.IO) {
            val imported = runCatching { M3uPlaylistIO.import(context, uri, tracks) }.getOrDefault(emptyList())
            val fileName = runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
            }.getOrNull()?.substringBeforeLast('.')?.takeIf { it.isNotBlank() } ?: "Playlist importada"
            withContext(Dispatchers.Main) {
                if (imported.isNotEmpty()) {
                    val importedIds = imported.map { it.id }.distinct()
                    if (isReservedPlaylistName(fileName)) {
                        Toast.makeText(context, "Esse nome é reservado.", Toast.LENGTH_SHORT).show()
                    } else if (fileName in playlists) {
                        pendingM3uImport = fileName to importedIds
                    } else {
                        playlists = playlists + (fileName to importedIds)
                        savePlaylists(context, playlists)
                        Toast.makeText(context, "${importedIds.size} músicas importadas.", Toast.LENGTH_LONG).show()
                    }
                } else Toast.makeText(context, "Não foram encontradas músicas locais correspondentes no M3U.", Toast.LENGTH_LONG).show()
            }
        }
    }

    val notificationsPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Media notification visibility is best-effort: denying is fine. */ }

    fun requestNotificationsIfNeeded() {
        // The media notification (and its controls) only shows on API 33+
        // when POST_NOTIFICATIONS is granted; the FGS itself still runs.
        // Ask at most once across cold starts — re-requesting a denied
        // permission on every launch just gets auto-dismissed by the system.
        val extrasPrefs = context.getSharedPreferences("nexus_music_extras", android.content.Context.MODE_PRIVATE)
        if (extrasPrefs.getBoolean("notif_permission_asked", false)) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            extrasPrefs.edit().putBoolean("notif_permission_asked", true).apply()
            notificationsPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        permissionGranted = granted
        permissionDenied = !granted
        if (granted) {
            requestNotificationsIfNeeded()
            coroutineScope.launch {
                genresLoaded = false
                refreshLibrary()
            }
        } else libraryLoading = false
    }

    val refreshAfterItemDeleted: () -> Unit = {
        coroutineScope.launch { refreshLibrary(forceGenreRefresh = true) }
    }

    fun requestAudioPermission() {
        if (hasAudioPermission(context)) {
            permissionGranted = true
            coroutineScope.launch {
                genresLoaded = false
                refreshLibrary(forceGenreRefresh = true)
            }
        } else {
            permissionLauncher.launch(audioPermission())
        }
    }

    LaunchedEffect(Unit) {
        if (permissionGranted) {
            requestNotificationsIfNeeded()
            refreshLibrary()
        } else { libraryLoading = false; permissionLauncher.launch(audioPermission()) }
    }

    // Re-check the audio permission on resume: granting it in system
    // Settings (e.g. from the Home card) must take effect without a restart.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && !permissionGranted && hasAudioPermission(context)) {
                permissionGranted = true
                permissionDenied = false
                genresLoaded = false
                requestNotificationsIfNeeded()
                coroutineScope.launch { refreshLibrary() }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(context, permissionGranted) {
        if (!permissionGranted) {
            onDispose { }
        } else {
            val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    mediaStoreRefreshJob?.cancel()
                    mediaStoreRefreshJob = coroutineScope.launch {
                        kotlinx.coroutines.delay(900L)
                        refreshLibrary()
                    }
                }
            }
            context.contentResolver.registerContentObserver(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                true,
                observer
            )
            onDispose {
                mediaStoreRefreshJob?.cancel()
                context.contentResolver.unregisterContentObserver(observer)
            }
        }
    }

    fun windowedMediaItems(centerIndex: Int): Pair<List<MediaItem>, Int> {
        val bounds = queueWindowBounds(queueTracks.size, centerIndex, QUEUE_WINDOW_RADIUS)
        if (bounds.isEmpty()) return emptyList<MediaItem>() to 0
        val items = bounds.map { queueIndexInWindow ->
            val track = queueTracks[queueIndexInWindow]
            MediaItem.Builder()
                .setUri(track.uri)
                .setMediaId(track.id.toString())
                .setMediaMetadata(MediaMetadata.Builder().setTitle(track.title).setArtist(track.artist).build())
                .build()
        }
        return items to (centerIndex.coerceIn(bounds) - bounds.first)
    }

    // Publishes the current logical queue to the service-side holder so a
    // widget "next" command can resolve against the full queue, not only
    // the ±250 window. Descriptors only; no MediaItems are stored.
    fun publishQueueHolder() {
        PlaybackQueueHolder.state = PlaybackQueueHolder.State(
            items = queueTracks.map {
                PlaybackQueueHolder.Descriptor(it.id, it.uri.toString(), it.title, it.artist)
            },
            currentIndex = queueIndex,
            currentId = currentTrack?.id,
            repeatMode = repeatMode
        )
    }

    // Snapshot restore (Phase 4): decide cold vs. live session as soon as the
    // library and/or the controller are available. Declared before the
    // autoplay effect below so a cold prepare is gated paused (never played).
    fun applyColdRestoredSnapshot() {
        val snapshot = restoredPlaybackState ?: return
        val byId = tracks.associateBy { it.id }
        val rebuilt = snapshot.rebuiltWithAvailable(byId.keys, tracks.associate { it.id to it.duration })
        if (rebuilt.isEmpty) {
            PlaybackStateStore.clear(context)
            queueTracks = emptyList()
            originalQueueTracks = emptyList()
            currentTrack = null
            queueIndex = -1
            playbackPosition = 0L
            restoredPausedPending = false
        } else {
            val mapped = rebuilt.queueIds.mapNotNull { byId[it] }
            queueTracks = mapped
            originalQueueTracks = if (rebuilt.shuffle) {
                rebuilt.originalIds.orEmpty().mapNotNull { byId[it] }
            } else {
                mapped
            }
            val restoredTrack = byId[rebuilt.currentId] ?: mapped.first()
            currentTrack = restoredTrack
            queueIndex = mapped.indexOfFirst { it.id == restoredTrack.id }
            val savedPosId = PlaybackStateStore.loadPositionId(context)
            val savedPosMs = PlaybackStateStore.loadPositionMs(context)
            val effectivePos = if (savedPosId == rebuilt.currentId && savedPosMs != null) savedPosMs else rebuilt.positionMs
            playbackPosition = if (restoredTrack.duration > 0L) {
                effectivePos.coerceIn(0L, restoredTrack.duration - 1L)
            } else {
                effectivePos.coerceAtLeast(0L)
            }
            restoredPausedPending = true
        }
        publishQueueHolder()
        restoredQueueApplied = true
    }

    fun applyRestoredPlaybackSnapshot() {
        if (!playbackRestorePending || restoredPlaybackState == null || tracks.isEmpty()) return
        val activePlayer = player
        if (activePlayer == null) {
            if (!restoredQueueApplied) applyColdRestoredSnapshot()
            return
        }
        if (activePlayer.mediaItemCount == 0) {
            if (!restoredQueueApplied) applyColdRestoredSnapshot() else restoredPausedPending = currentTrack != null
            playbackRestorePending = false
            return
        }
        // Live session: the player wins current/position/isPlaying/repeat.
        val snapshot = restoredPlaybackState
        val byId = tracks.associateBy { it.id }
        val liveId = activePlayer.currentMediaItem?.mediaId?.toLongOrNull()
        val rebuilt = snapshot.rebuiltWithAvailable(byId.keys, tracks.associate { it.id to it.duration })
        fun adoptSessionRepeat() {
            repeatMode = when (activePlayer.repeatMode) {
                Player.REPEAT_MODE_ALL -> "all"
                Player.REPEAT_MODE_ONE -> "one"
                else -> "off"
            }
        }
        if (liveId != null && liveId in rebuilt.queueIds) {
            val mapped = rebuilt.queueIds.mapNotNull { byId[it] }
            queueTracks = mapped
            originalQueueTracks = if (rebuilt.shuffle) {
                rebuilt.originalIds.orEmpty().mapNotNull { byId[it] }
            } else {
                mapped
            }
            currentTrack = byId[liveId]
            queueIndex = mapped.indexOfFirst { it.id == liveId }
            playbackPosition = activePlayer.currentPosition.coerceAtLeast(0L)
            isPlaying = activePlayer.isPlaying
            shuffleEnabled = rebuilt.shuffle
            adoptSessionRepeat()
        } else {
            val windowTracks = (0 until activePlayer.mediaItemCount).map { i ->
                activePlayer.getMediaItemAt(i).mediaId.toLongOrNull()?.let { byId[it] }
            }
            if (liveId != null && windowTracks.none { it == null } && windowTracks.any { it?.id == liveId }) {
                val mapped = windowTracks.filterNotNull()
                queueTracks = mapped
                originalQueueTracks = mapped
                currentTrack = byId[liveId]
                queueIndex = mapped.indexOfFirst { it.id == liveId }
                playbackPosition = activePlayer.currentPosition.coerceAtLeast(0L)
                isPlaying = activePlayer.isPlaying
                adoptSessionRepeat()
            } else {
                // Unsafe mapping (unknown mediaId): keep today's behavior,
                // i.e. no logical queue until the user selects a track.
                queueTracks = emptyList()
                originalQueueTracks = emptyList()
                currentTrack = null
                queueIndex = -1
                playbackPosition = 0L
                isPlaying = activePlayer.isPlaying
                adoptSessionRepeat()
            }
        }
        publishQueueHolder()
        restoredPausedPending = false
        restoredQueueApplied = true
        playbackRestorePending = false
    }

    LaunchedEffect(tracks, player) { applyRestoredPlaybackSnapshot() }

    LaunchedEffect(player, queueTracks, currentTrack) {
        val activePlayer = player ?: return@LaunchedEffect

        // Preserve selections made before MediaController finishes connecting,
        // independently from whether the full player screen is currently open.
        if (activePlayer.mediaItemCount == 0 && queueTracks.isNotEmpty() && currentTrack != null) {
            val pendingIndex = queueTracks.indexOfFirst { it.id == currentTrack?.id }
            if (pendingIndex >= 0) {
                val (pendingItems, pendingWindowIndex) = windowedMediaItems(pendingIndex)
                activePlayer.setMediaItems(pendingItems, pendingWindowIndex, playbackPosition.coerceAtLeast(0L))
                activePlayer.prepare()
                // Restored cold start stays paused; the gate is consumed by the
                // same-track transition below, by play, or by startQueueTrack.
                if (!restoredPausedPending) activePlayer.play()
            }
        }
    }

    // NOTE: session recovery after UI recreation was removed here. Both the
    // original effect (run #194) and the runCatching-guarded version (run
    // #195) closed on launch on Android 16, while run #193 (without it) opens.
    // Reintroduce only with a logcat stack trace in hand (see ESTADO_ATUAL.md).

    LaunchedEffect(player, showFullPlayer) {
        // Poll the position for both the full player and the mini-player
        // progress bar. Assigning only when the whole second changes keeps
        // recomposition to ~1/s instead of waking the tree every 500 ms.
        val activePlayer = player ?: return@LaunchedEffect
        var lastPositionSaveAtMs = 0L
        while (true) {
            if (activePlayer.isPlaying) {
                val pos = activePlayer.currentPosition.coerceAtLeast(0L)
                if (pos / 1000L != playbackPosition / 1000L) playbackPosition = pos
                val nowMs = System.currentTimeMillis()
                if (nowMs - lastPositionSaveAtMs >= 5_000L) {
                    currentTrack?.let { PlaybackStateStore.savePosition(context, it.id, pos) }
                    lastPositionSaveAtMs = nowMs
                }
            }
            kotlinx.coroutines.delay(if (activePlayer.isPlaying) 500L else 1000L)
        }
    }

    fun applyTrackGain(track: MusicTrack) {
        val controller = player ?: return
        if (!replayGainEnabled) {
            controller.volume = 1f
            return
        }
        controller.volume = 1f
        coroutineScope.launch {
            val gain = ReplayGainReader.volume(context, track)
            if (currentTrack?.id == track.id) player?.volume = gain
        }
    }

    // Snapshot persistence hook: call only from handlers/events after the
    // queue states above are updated, never during composition. Always the
    // full logical queue (queueTracks), never the ±250 player window.
    fun persistPlaybackSnapshot(positionMs: Long = playbackPosition) {
        PlaybackStateStore.save(
            context,
            PlaybackQueueSnapshot(
                queueIds = queueTracks.map { it.id },
                originalIds = if (shuffleEnabled) originalQueueTracks.map { it.id } else null,
                currentId = currentTrack?.id,
                queueIndex = queueIndex,
                shuffle = shuffleEnabled,
                repeat = repeatMode,
                positionMs = positionMs.coerceAtLeast(0L)
            )
        )
        publishQueueHolder()
    }

    // Applies a queue edit and rebuilds the player window from the full
    // logical queue, preserving current track, in-track position and
    // play/pause state (same setMediaItems+prepare pattern as window slide).
    fun applyQueueEdit(edit: QueueEditResult<MusicTrack>) {
        val controller = player
        val resumePosition = controller?.currentPosition?.coerceAtLeast(0L) ?: playbackPosition
        val wasPlaying = controller?.playWhenReady == true
        queueTracks = edit.queue
        originalQueueTracks = edit.original
        queueIndex = edit.currentIndex
        currentTrack = edit.queue.getOrNull(edit.currentIndex)
        playbackPosition = resumePosition
        persistPlaybackSnapshot(resumePosition)
        currentTrack?.let { PlaybackStateStore.savePosition(context, it.id, resumePosition) }
        controller?.let {
            preservePositionOnNextTransition = true
            val (windowItems, windowIndex) = windowedMediaItems(queueIndex)
            it.setMediaItems(windowItems, windowIndex, resumePosition)
            it.prepare()
            if (wasPlaying) it.play() else it.pause()
        }
    }

    fun recordHistory(track: MusicTrack) {
        coroutineScope.launch {
            historyEntries = PlaybackHistoryStore.recordAndGet(context, track)
        }
    }

    fun startQueueTrack(index: Int, startPositionMs: Long = 0L) {
        val selectedTrack = queueTracks.getOrNull(index) ?: return
        restoredPausedPending = false
        queueIndex = index
        currentTrack = selectedTrack
        applyTrackGain(selectedTrack)
        recordHistory(selectedTrack)
        playbackPosition = startPositionMs.coerceAtLeast(0L)
        persistPlaybackSnapshot(playbackPosition)
        PlaybackStateStore.savePosition(context, selectedTrack.id, playbackPosition)
        player?.let { controller ->
            val (windowItems, windowIndex) = windowedMediaItems(index)
            controller.setMediaItems(windowItems, windowIndex, playbackPosition)
            controller.prepare()
            controller.play()
        }
    }

    fun playNext() {
        val controller = player ?: return
        if (controller.hasNextMediaItem()) {
            controller.seekToNextMediaItem()
        } else if (queueIndex in 0 until queueTracks.lastIndex) {
            // At the edge of the player's timeline window: slide it forward.
            startQueueTrack(queueIndex + 1)
        } else if (repeatMode == "all" && queueTracks.isNotEmpty()) {
            if (queueTracks.size >= QUEUE_WINDOW_RADIUS * 2 + 1) startQueueTrack(0) else controller.seekTo(0, 0L)
        }
    }

    fun playPrevious() {
        val controller = player
        if (playbackPosition > 3_000L) {
            controller?.seekTo(0L)
            playbackPosition = 0L
            currentTrack?.let { PlaybackStateStore.savePosition(context, it.id, 0L) }
        } else if (controller?.hasPreviousMediaItem() == true) {
            controller.seekToPreviousMediaItem()
        } else if (queueIndex > 0) {
            // At the start edge of the player's timeline window: slide it back.
            startQueueTrack(queueIndex - 1)
        } else {
            controller?.seekTo(0L)
            playbackPosition = 0L
            currentTrack?.let { PlaybackStateStore.savePosition(context, it.id, 0L) }
        }
    }

    fun toggleShuffle() {
        val activeId = currentTrack?.id
        val resumePosition = player?.currentPosition?.coerceAtLeast(0L) ?: playbackPosition
        if (!shuffleEnabled) {
            val prefix = if (queueTracks.isEmpty()) emptyList() else queueTracks.take(queueIndex.coerceAtLeast(0) + 1)
            queueTracks = prefix + queueTracks.drop(prefix.size).shuffled()
            shuffleEnabled = true
        } else {
            queueTracks = originalQueueTracks
            shuffleEnabled = false
        }
        val restoredIndex = queueTracks.indexOfFirst { it.id == activeId }.takeIf { it >= 0 } ?: 0
        if (queueTracks.isNotEmpty()) startQueueTrack(restoredIndex, resumePosition)
        else persistPlaybackSnapshot(resumePosition)
    }

    fun cycleRepeatMode() {
        repeatMode = when (repeatMode) {
            "off" -> "all"
            "all" -> "one"
            else -> "off"
        }
        persistPlaybackSnapshot()
    }

    LaunchedEffect(player, playbackSpeed) {
        player?.setPlaybackSpeed(playbackSpeed)
    }

    LaunchedEffect(player, currentTrack, replayGainEnabled) {
        currentTrack?.let(::applyTrackGain)
    }

    LaunchedEffect(replayGainEnabled) {
        context.getSharedPreferences("nexus_music_extras", android.content.Context.MODE_PRIVATE)
            .edit().putBoolean("replay_gain_enabled", replayGainEnabled).apply()
    }

    fun cyclePlaybackSpeed() {
        playbackSpeed = when (playbackSpeed) {
            0.75f -> 1f
            1f -> 1.25f
            1.25f -> 1.5f
            1.5f -> 2f
            else -> 0.75f
        }
        context.getSharedPreferences("nexus_music_extras", android.content.Context.MODE_PRIVATE)
            .edit().putFloat("playback_speed", playbackSpeed).apply()
    }

    fun startSleepTimer(minutes: Int) {
        val deadlineMs = System.currentTimeMillis() + SleepTimerMath.minutesToMs(minutes)
        sleepTimerDeadlineMs = deadlineMs
        stopAfterCurrent = false
        context.getSharedPreferences("nexus_music_extras", android.content.Context.MODE_PRIVATE).edit()
            .putBoolean("stop_after_current", false)
            .putLong("sleep_timer_deadline_epoch_ms", deadlineMs)
            .commit()
    }

    fun stopAfterCurrentTrack() {
        sleepTimerDeadlineMs = 0L
        stopAfterCurrent = true
        context.getSharedPreferences("nexus_music_extras", android.content.Context.MODE_PRIVATE).edit()
            .remove("sleep_timer_deadline_epoch_ms")
            .putBoolean("stop_after_current", true)
            .commit()
    }

    fun cancelSleepTimer() {
        sleepTimerDeadlineMs = 0L
        stopAfterCurrent = false
        context.getSharedPreferences("nexus_music_extras", android.content.Context.MODE_PRIVATE).edit()
            .remove("sleep_timer_deadline_epoch_ms")
            .putBoolean("stop_after_current", false)
            .commit()
    }

    LaunchedEffect(player, repeatMode, queueTracks.size) {
        player?.repeatMode = when {
            repeatMode == "all" && queueTracks.size >= QUEUE_WINDOW_RADIUS * 2 + 1 -> Player.REPEAT_MODE_OFF
            repeatMode == "all" -> Player.REPEAT_MODE_ALL
            repeatMode == "one" -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    DisposableEffect(player, tracks, currentTrack, queueTracks, queueIndex, repeatMode, stopAfterCurrent) {
        val activePlayer = player
        if (activePlayer == null) {
            onDispose { }
        } else {
            val listener = object : Player.Listener {
                override fun onIsPlayingChanged(playing: Boolean) {
                    isPlaying = playing
                    if (playing) restoredPausedPending = false
                    if (!playing) {
                        currentTrack?.let {
                            PlaybackStateStore.savePosition(context, it.id, activePlayer.currentPosition.coerceAtLeast(0L))
                        }
                    }
                    MusicWidgetProvider.updateWidgets(context, currentTrack?.title, currentTrack?.artist, playing)
                }

                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    val transitionedId = mediaItem?.mediaId ?: return
                    val index = queueTracks.indexOfFirst { it.id.toString() == transitionedId }
                    if (index >= 0) {
                        val transitionedTrack = queueTracks[index]
                        val previousQueueIndex = queueIndex
                        val trackChanged = currentTrack?.id != transitionedTrack.id
                        // NOTE: consecutivePlaybackErrors is NOT reset here.
                        // Error -> skip -> transition would reset it every
                        // time and loop through a whole broken queue; it is
                        // reset only when a track actually reaches READY.
                        // With "stop after this track" the auto-advance into
                        // the next track only pauses on it — do not pollute
                        // history/smart playlists with a 0-second play.
                        if (currentTrack?.id != transitionedTrack.id && !stopAfterCurrent) {
                            recordHistory(transitionedTrack)
                        }
                        queueIndex = index
                        currentTrack = transitionedTrack
                        applyTrackGain(transitionedTrack)
                        if (trackChanged) {
                            playbackPosition = 0L
                            preservePositionOnNextTransition = false
                            persistPlaybackSnapshot(0L)
                            PlaybackStateStore.savePosition(context, transitionedTrack.id, 0L)
                        } else if (restoredPausedPending || preservePositionOnNextTransition) {
                            // Transition from preparing the restored paused
                            // window (or a queue-edit rebuild) for this same
                            // track: keep its position.
                            restoredPausedPending = false
                            preservePositionOnNextTransition = false
                        } else {
                            playbackPosition = 0L
                        }
                        MusicWidgetProvider.updateWidgets(context, transitionedTrack.title, transitionedTrack.artist, activePlayer.isPlaying)
                        if (stopAfterCurrent) {
                            activePlayer.pause()
                            stopAfterCurrent = false
                            context.getSharedPreferences("nexus_music_extras", android.content.Context.MODE_PRIVATE).edit().putBoolean("stop_after_current", false).apply()
                        }
                        // Slide the player's timeline window when playback gets near
                        // its edge, so auto-advance/next/previous keep working across
                        // the full queue without ever loading it all into the player.
                        // Skipped when the index did not change (e.g. repeat-one).
                        if (index != previousQueueIndex && queueTracks.size >= QUEUE_WINDOW_RADIUS * 2 + 1) {
                            val windowIndex = activePlayer.currentMediaItemIndex
                            val nearEdge = windowIndex < QUEUE_WINDOW_EDGE ||
                                windowIndex > activePlayer.mediaItemCount - 1 - QUEUE_WINDOW_EDGE
                            if (nearEdge) {
                                val (windowItems, newWindowIndex) = windowedMediaItems(index)
                                val resumePosition = activePlayer.currentPosition.coerceAtLeast(0L)
                                val wasPlayWhenReady = activePlayer.playWhenReady
                                activePlayer.setMediaItems(windowItems, newWindowIndex, resumePosition)
                                activePlayer.prepare()
                                if (wasPlayWhenReady) activePlayer.play()
                            }
                        }
                    }
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_READY) {
                        consecutivePlaybackErrors = 0
                    } else if (playbackState == Player.STATE_ENDED && !stopAfterCurrent) {
                        // Repeat All is disabled natively for windowed queues;
                        // restart at the logical queue start instead of the
                        // beginning of the last player window.
                        val repeatIndex = resolveWindowedRepeatIndex(
                            queueSize = queueTracks.size,
                            currentIndex = queueIndex,
                            repeatMode = repeatMode
                        )
                        if (repeatIndex != null) startQueueTrack(repeatIndex)
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    isPlaying = false
                    consecutivePlaybackErrors++
                    // Skip a broken/unavailable file instead of freezing the
                    // queue, but stop after a run of consecutive failures so
                    // a whole broken queue does not spin silently. At the
                    // edge of the ±250 timeline window, slide the window via
                    // startQueueTrack like playNext() does.
                    val canAdvanceInWindow = activePlayer.hasNextMediaItem()
                    val canAdvanceQueue = queueIndex + 1 < queueTracks.size
                    if (consecutivePlaybackErrors < 5 && (canAdvanceInWindow || canAdvanceQueue)) {
                        Toast.makeText(
                            context,
                            "Não foi possível reproduzir este arquivo. Pulando para a próxima faixa.",
                            Toast.LENGTH_LONG
                        ).show()
                        if (canAdvanceInWindow) activePlayer.seekToNextMediaItem()
                        else startQueueTrack(queueIndex + 1)
                    } else {
                        consecutivePlaybackErrors = 0
                        Toast.makeText(
                            context,
                            "Não foi possível reproduzir este arquivo. Verifique se ele ainda está disponível.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
            activePlayer.addListener(listener)
            onDispose { activePlayer.removeListener(listener) }
        }
    }

    fun loadGenresIfNeeded() {
        if (genresLoaded || tracks.isEmpty()) return
        genresLoaded = true
        coroutineScope.launch {
            val genreMap = withContext(Dispatchers.IO) { loadAudioGenres(context) }
            if (genreMap.isNotEmpty()) {
                tracks = tracks.map { track ->
                    // Preserve any genre a track already has when the fresh
                    // map does not mention it (partial/failed genre query).
                    val genre = genreMap[track.id]?.takeIf { it.isNotBlank() }
                        ?: track.genre.takeIf { it.isNotBlank() }
                    track.copy(genre = genre ?: "Gênero não informado")
                }
            }
        }
    }

    fun toggleFavorite(track: MusicTrack) {
        favoriteIds = if (track.id in favoriteIds) favoriteIds - track.id else favoriteIds + track.id
        saveIds(context, "favorites", favoriteIds)
    }

    fun addToPlaylist(name: String, track: MusicTrack) {
        playlists = playlists + (name to appendIfAbsent(playlists[name] ?: emptyList(), track.id))
        savePlaylists(context, playlists)
    }

    fun createPlaylist(name: String): Boolean {
        val cleanName = name.trim()
        if (cleanName.isNotEmpty() && cleanName !in playlists && !isReservedPlaylistName(cleanName)) {
            playlists = playlists + (cleanName to emptyList())
            savePlaylists(context, playlists)
            return true
        }
        return false
    }

    fun renamePlaylist(oldName: String, newName: String): Boolean {
        val clean = newName.trim()
        if (clean.isNotEmpty() && oldName in playlists && (clean == oldName || (clean !in playlists && !isReservedPlaylistName(clean)))) {
            playlists = playlists - oldName + (clean to (playlists[oldName] ?: emptyList()))
            savePlaylists(context, playlists)
            if (openedPlaylist == oldName) openedPlaylist = clean
            return true
        }
        return false
    }

    fun deletePlaylist(name: String) {
        playlists = playlists - name
        savePlaylists(context, playlists)
        if (openedPlaylist == name) openedPlaylist = null
    }

    fun removeFromPlaylist(name: String, track: MusicTrack) {
        playlists = playlists + (name to removeAllOccurrences(playlists[name] ?: emptyList(), track.id))
        savePlaylists(context, playlists)
    }

    fun playTrack(track: MusicTrack, sourceTracks: List<MusicTrack> = tracks) {
        val selection = selectPlaybackQueue(sourceTracks, track, shuffleEnabled)
        originalQueueTracks = selection.originalTracks
        queueTracks = selection.tracks
        startQueueTrack(selection.currentIndex)
    }

    MaterialTheme(colorScheme = darkColorScheme(
        background = Background, surface = SurfaceDark, primary = Accent,
        onPrimary = Color(0xFF10130B), onBackground = Color.White,
        onSurface = Color.White
    )) {
      ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = !showFullPlayer,
        drawerContent = {
            ModalDrawerSheet(drawerContainerColor = Background) {
              Column(Modifier.fillMaxHeight().verticalScroll(rememberScrollState())) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 24.dp)) {
                    Text("NEXUS MUSIC", color = Accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                    Text("Acesso rápido", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                }
                NavigationDrawerItem(
                    icon = { Icon(Icons.Rounded.QueueMusic, contentDescription = null) },
                    label = { Column { Text("Fila"); Text("Ordem e próximas músicas", color = Muted, fontSize = 11.sp, maxLines = 1) } },
                    selected = sideDestination == "Fila",
                    onClick = { sideDestination = "Fila"; coroutineScope.launch { drawerState.close() } },
                    modifier = Modifier.padding(horizontal = 12.dp),
                    colors = NavigationDrawerItemDefaults.colors(selectedContainerColor = AccentTint, selectedIconColor = Accent, selectedTextColor = Accent, unselectedIconColor = Muted, unselectedTextColor = Color.White)
                )
                NavigationDrawerItem(
                    icon = { Icon(Icons.Rounded.GraphicEq, contentDescription = null) },
                    label = { Column { Text("Equalizador"); Text("Bandas e perfil AutoEQ", color = Muted, fontSize = 11.sp, maxLines = 1) } },
                    selected = sideDestination == "Equalizador",
                    onClick = { sideDestination = "Equalizador"; coroutineScope.launch { drawerState.close() } },
                    modifier = Modifier.padding(horizontal = 12.dp),
                    colors = NavigationDrawerItemDefaults.colors(selectedContainerColor = AccentTint, selectedIconColor = Accent, selectedTextColor = Accent, unselectedIconColor = Muted, unselectedTextColor = Color.White)
                )
                NavigationDrawerItem(
                    icon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null) },
                    label = { Column { Text("Áudio espacial"); Text("Som espacial da música", color = Muted, fontSize = 11.sp, maxLines = 1) } },
                    selected = sideDestination == "Espacial",
                    onClick = { sideDestination = "Espacial"; coroutineScope.launch { drawerState.close() } },
                    modifier = Modifier.padding(horizontal = 12.dp),
                    colors = NavigationDrawerItemDefaults.colors(selectedContainerColor = AccentTint, selectedIconColor = Accent, selectedTextColor = Accent, unselectedIconColor = Muted, unselectedTextColor = Color.White)
                )
                NavigationDrawerItem(
                    icon = { Icon(Icons.Rounded.BlurOn, contentDescription = null) },
                    label = { Column { Text("Crossfade"); Text("Transição entre faixas", color = Muted, fontSize = 11.sp, maxLines = 1) } },
                    selected = sideDestination == "Crossfade",
                    onClick = { sideDestination = "Crossfade"; coroutineScope.launch { drawerState.close() } },
                    modifier = Modifier.padding(horizontal = 12.dp),
                    colors = NavigationDrawerItemDefaults.colors(selectedContainerColor = AccentTint, selectedIconColor = Accent, selectedTextColor = Accent, unselectedIconColor = Muted, unselectedTextColor = Color.White)
                )
                NavigationDrawerItem(
                    icon = { Icon(Icons.Rounded.History, contentDescription = null) },
                    label = { Column { Text("Histórico e estatísticas"); Text("Plays e mais tocadas", color = Muted, fontSize = 11.sp, maxLines = 1) } },
                    selected = sideDestination == "Histórico",
                    onClick = { sideDestination = "Histórico"; coroutineScope.launch { drawerState.close() } },
                    modifier = Modifier.padding(horizontal = 12.dp),
                    colors = NavigationDrawerItemDefaults.colors(selectedContainerColor = AccentTint, selectedIconColor = Accent, selectedTextColor = Accent, unselectedIconColor = Muted, unselectedTextColor = Color.White)
                )
                NavigationDrawerItem(
                    icon = { Icon(Icons.Rounded.Backup, contentDescription = null) },
                    label = { Column { Text("Backup e restauração"); Text("Cópia JSON dos dados", color = Muted, fontSize = 11.sp, maxLines = 1) } },
                    selected = sideDestination == "Backup",
                    onClick = { sideDestination = "Backup"; coroutineScope.launch { drawerState.close() } },
                    modifier = Modifier.padding(horizontal = 12.dp),
                    colors = NavigationDrawerItemDefaults.colors(selectedContainerColor = AccentTint, selectedIconColor = Accent, selectedTextColor = Accent, unselectedIconColor = Muted, unselectedTextColor = Color.White)
                )
                NavigationDrawerItem(
                    icon = { Icon(Icons.Rounded.CloudDownload, contentDescription = null) },
                    label = { Column { Text("Downloads offline"); Text("Faixas de servidor offline", color = Muted, fontSize = 11.sp, maxLines = 1) } },
                    selected = sideDestination == "Downloads",
                    onClick = { sideDestination = "Downloads"; coroutineScope.launch { drawerState.close() } },
                    modifier = Modifier.padding(horizontal = 12.dp),
                    colors = NavigationDrawerItemDefaults.colors(selectedContainerColor = AccentTint, selectedIconColor = Accent, selectedTextColor = Accent, unselectedIconColor = Muted, unselectedTextColor = Color.White)
                )
                NavigationDrawerItem(
                    icon = { Icon(Icons.Rounded.Cloud, contentDescription = null) },
                    label = { Column { Text("Servidores de música"); Text("Subsonic/Navidrome ou Jellyfin", color = Muted, fontSize = 11.sp, maxLines = 1) } },
                    selected = sideDestination == "Servidores",
                    onClick = { sideDestination = "Servidores"; coroutineScope.launch { drawerState.close() } },
                    modifier = Modifier.padding(horizontal = 12.dp),
                    colors = NavigationDrawerItemDefaults.colors(selectedContainerColor = AccentTint, selectedIconColor = Accent, selectedTextColor = Accent, unselectedIconColor = Muted, unselectedTextColor = Color.White)
                )
                NavigationDrawerItem(
                    icon = { Icon(Icons.Rounded.LibraryMusic, contentDescription = null) },
                    label = { Column { Text("Biblioteca"); Text("Todas as músicas locais", color = Muted, fontSize = 11.sp, maxLines = 1) } },
                    selected = sideDestination == "Biblioteca" || (sideDestination == null && selectedTab == "Biblioteca"),
                    onClick = {
                        sideDestination = null
                        navigateToTab("Biblioteca")
                        coroutineScope.launch { drawerState.close() }
                    },
                    modifier = Modifier.padding(horizontal = 12.dp),
                    colors = NavigationDrawerItemDefaults.colors(selectedContainerColor = AccentTint, selectedIconColor = Accent, selectedTextColor = Accent, unselectedIconColor = Muted, unselectedTextColor = Color.White)
                )
                NavigationDrawerItem(
                    icon = { Icon(Icons.Rounded.QueueMusic, contentDescription = null) },
                    label = { Column { Text("Playlists"); Text("Suas listas e inteligentes", color = Muted, fontSize = 11.sp, maxLines = 1) } },
                    selected = sideDestination == null && selectedTab == "Playlists",
                    onClick = {
                        sideDestination = null
                        openedPlaylist = null
                        navigateToTab("Playlists")
                        coroutineScope.launch { drawerState.close() }
                    },
                    modifier = Modifier.padding(horizontal = 12.dp),
                    colors = NavigationDrawerItemDefaults.colors(selectedContainerColor = AccentTint, selectedIconColor = Accent, selectedTextColor = Accent, unselectedIconColor = Muted, unselectedTextColor = Color.White)
                )
                NavigationDrawerItem(
                    icon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                    label = { Column { Text("Editor"); Text("Tags e capa da música", color = Muted, fontSize = 11.sp, maxLines = 1) } },
                    selected = sideDestination == null && selectedTab == "Editor",
                    onClick = {
                        sideDestination = null
                        navigateToTab("Editor")
                        coroutineScope.launch { drawerState.close() }
                    },
                    modifier = Modifier.padding(horizontal = 12.dp),
                    colors = NavigationDrawerItemDefaults.colors(selectedContainerColor = AccentTint, selectedIconColor = Accent, selectedTextColor = Accent, unselectedIconColor = Muted, unselectedTextColor = Color.White)
                )
              }
            }
        }
      ) {
        Scaffold(
            containerColor = Background,
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                if (!showFullPlayer) Row(
                    Modifier.fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                        .height(52.dp).background(Background).padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { coroutineScope.launch { drawerState.open() } }) {
                        Icon(Icons.Rounded.Menu, contentDescription = "Abrir menu lateral", tint = Color.White)
                    }
                    Text("NEXUS MUSIC", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                }
            },
            bottomBar = {
                if (!showFullPlayer) Column {
                    Box(Modifier.fillMaxWidth().height(1.dp).background(Hairline))
                    currentTrack?.let { track ->
                        MiniPlayer(
                            track = track,
                            playing = isPlaying,
                            position = playbackPosition,
                            onPlayPause = {
                                if (player?.isPlaying == true) player?.pause() else player?.play()
                            },
                            isFavorite = track.id in favoriteIds,
                            onToggleFavorite = { toggleFavorite(track) },
                            onNext = ::playNext,
                            onPrevious = ::playPrevious,
                            shuffleEnabled = shuffleEnabled,
                            onToggleShuffle = ::toggleShuffle,
                            onSeek = { position -> player?.seekTo(position); playbackPosition = position },
                            onOpen = { sideDestination = null; showFullPlayer = true }
                        )
                    }
                    NavigationBar(containerColor = Background, contentColor = Muted) {
                        NavigationBarItem(
                            selected = selectedTab == "Início",
                            onClick = { sideDestination = null; navigateToTab("Início") },
                            icon = { Icon(Icons.Rounded.Home, contentDescription = "Início") },
                            label = { Text("Início", fontSize = 10.sp) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Accent, selectedTextColor = Accent,
                                indicatorColor = AccentTint, unselectedIconColor = Muted,
                                unselectedTextColor = Muted
                            )
                        )
                    }
                }
            }
        ) { padding ->
            if (sideDestination == "Equalizador") {
                EqualizerScreen(Modifier.padding(padding).fillMaxSize())
            } else if (sideDestination == "Espacial") {
                SpatialAudioScreen(Modifier.padding(padding).fillMaxSize())
            } else if (sideDestination == "Crossfade") {
                CrossfadeSettingsScreen(Modifier.padding(padding).fillMaxSize())
            } else if (sideDestination == "Histórico") {
                PlaybackStatsScreen(
                    modifier = Modifier.padding(padding),
                    entries = historyEntries,
                    tracks = tracks,
                    onPlayTrack = { track, sourceTracks -> playTrack(track, sourceTracks) },
                    onClear = {
                        PlaybackHistoryStore.clear(context)
                        historyEntries = emptyList()
                    }
                )
            } else if (sideDestination == "Backup") {
                BackupScreen(
                    modifier = Modifier.padding(padding),
                    onExport = { exportBackupLauncher.launch("nexus-music-backup.json") },
                    onImport = { importBackupLauncher.launch(arrayOf("application/json", "text/json")) }
                )
            } else if (sideDestination == "Servidores") {
                RemoteServerScreen(
                    modifier = Modifier.padding(padding),
                    onPlay = { track, sourceTracks -> playTrack(track, sourceTracks) },
                    onDownload = { track ->
                        runCatching { NexusDownloadStore.add(context, track) }
                            .onSuccess { Toast.makeText(context, "Download adicionado à fila.", Toast.LENGTH_SHORT).show() }
                            .onFailure { Toast.makeText(context, it.message ?: "Falha ao iniciar download.", Toast.LENGTH_LONG).show() }
                    }
                )
            } else if (sideDestination == "Downloads") {
                OfflineDownloadsScreen(
                    modifier = Modifier.padding(padding),
                    onPlay = { track, sourceTracks -> playTrack(track, sourceTracks) }
                )
            } else if (sideDestination == "Letras" && currentTrack != null) {
                LyricsScreen(
                    track = currentTrack!!,
                    position = playbackPosition,
                    modifier = Modifier.padding(padding),
                    onBack = { sideDestination = null }
                )
            } else if (sideDestination == "Fila") {
                QueueScreen(
                    modifier = Modifier.padding(padding),
                    queueTracks = queueTracks,
                    favoriteIds = favoriteIds,
                    playlists = playlists,
                    onPlay = { track -> playTrack(track, queueTracks) },
                    onToggleFavorite = ::toggleFavorite,
                    onAddToPlaylist = ::addToPlaylist,
                    onEditMetadata = { track -> trackToEdit = track; sideDestination = null; navigateToTab("Editor") },
                    currentTrackId = currentTrack?.id,
                    isPlaying = isPlaying,
                    onRemoveFromQueue = { index ->
                        removeFromQueue(queueTracks, originalQueueTracks, queueIndex, index)?.let { applyQueueEdit(it) }
                    },
                    onMoveInQueue = { index, delta ->
                        moveInQueue(queueTracks, originalQueueTracks, queueIndex, index, delta, shuffleEnabled)?.let { applyQueueEdit(it) }
                    },
                    onMoveToIndex = { fromIndex, toIndex ->
                        moveToIndexInQueue(queueTracks, originalQueueTracks, queueIndex, fromIndex, toIndex, shuffleEnabled)?.let { applyQueueEdit(it) }
                    },
                    onKeepOnlyCurrent = {
                        applyQueueEdit(clearQueueKeepingCurrent(queueTracks, originalQueueTracks, queueIndex))
                    },
                    queueSaveTracks = queueSaveTracks,
                    onSaveQueueAsPlaylist = saveQueueAsPlaylist,
                    onLibraryItemDeleted = refreshAfterItemDeleted
                )
            } else if (showFullPlayer && currentTrack != null) {
                FullPlayerScreen(
                    track = currentTrack!!,
                    playing = isPlaying,
                    position = playbackPosition,
                    onClose = { showFullPlayer = false },
                    onPlayPause = { if (player?.isPlaying == true) player?.pause() else player?.play() },
                    onSeek = { position -> player?.seekTo(position); playbackPosition = position },
                    onPrevious = ::playPrevious,
                    onNext = ::playNext,
                    isFavorite = currentTrack!!.id in favoriteIds,
                    onToggleFavorite = { toggleFavorite(currentTrack!!) },
                    shuffleEnabled = shuffleEnabled,
                    repeatMode = repeatMode,
                    onToggleShuffle = ::toggleShuffle,
                    onCycleRepeat = ::cycleRepeatMode,
                    onOpenQueue = { sideDestination = "Fila" },
                    playbackSpeed = playbackSpeed,
                    onCycleSpeed = ::cyclePlaybackSpeed,
                    onOpenLyrics = { sideDestination = "Letras" },
                    onOpenEqualizer = { sideDestination = "Equalizador" },
                    onOpenSpatialAudio = { sideDestination = "Espacial" },
                    onOpenCrossfade = { sideDestination = "Crossfade" },
                    onOpenSleepTimer = { showSleepTimerDialog = true },
                    replayGainEnabled = replayGainEnabled,
                    nextTrackLabel = nextTrackLabel,
                    onSaveQueueAsPlaylist = if (queueSaveTracks.isNotEmpty()) saveQueueAsPlaylist else null,
                    saveQueueIds = queueSaveTracks.map { it.id },
                    saveQueueSuggestedName = suggestedQueuePlaylistName(playlists.keys),
                    onToggleReplayGain = {
                        val turningOn = !replayGainEnabled
                        replayGainEnabled = turningOn
                        if (turningOn) {
                            currentTrack?.let { track ->
                                coroutineScope.launch {
                                    if (!ReplayGainReader.hasReadableGain(context, track)) {
                                        Toast.makeText(context, "Esta faixa não tem ReplayGain.", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        }
                    }
                )
            } else saveableStateHolder.SaveableStateProvider(selectedTab) {
                when (selectedTab) {
                "Início" -> HomeScreen(
                    modifier = Modifier.padding(padding),
                    tracks = tracks,
                    musicDao = musicDao,
                    playlists = playlists,
                    currentTrack = currentTrack,
                    historyEntries = historyEntries,
                    favoriteIds = favoriteIds,
                    onOpenCollection = { category, group -> requestCollection(category, group.takeIf { it.isNotBlank() }); if (!permissionGranted) requestAudioPermission() },
                    onOpenPlaylists = { name -> openedPlaylist = name; navigateToTab("Playlists") },
                    onPlay = { track, sourceTracks -> playTrack(track, sourceTracks) },
                    loadingProgress = if (libraryLoading) libraryProgress else null,
                    libraryError = libraryError,
                    onRetryLibrary = { coroutineScope.launch { refreshLibrary() } },
                    permissionGranted = permissionGranted,
                    onRequestPermission = ::requestAudioPermission,
                    drawerOpen = drawerState.isOpen
                )
                "Biblioteca" -> CollectionScreen(
                    modifier = Modifier.padding(padding),
                    tracks = tracks,
                    libraryLoading = libraryLoading,
                    libraryError = libraryError,
                    onRetryLibrary = { coroutineScope.launch { refreshLibrary() } },
                    musicDao = musicDao,
                    onLoadGenres = ::loadGenresIfNeeded,
                    permissionGranted = permissionGranted,
                    permissionDenied = permissionDenied,
                    onRequestPermission = ::requestAudioPermission,
                    onPlay = { track, sourceTracks -> playTrack(track, sourceTracks) },
                    favoriteIds = favoriteIds,
                    playlists = playlists,
                    collectionRequest = collectionRequest,
                    onCollectionRequestConsumed = { collectionRequest = null },
                    onToggleFavorite = ::toggleFavorite,
                    onAddToPlaylist = ::addToPlaylist,
                    onEditMetadata = { track -> trackToEdit = track; navigateToTab("Editor") },
                    currentTrackId = currentTrack?.id,
                    isPlaying = isPlaying,
                    onLibraryItemDeleted = refreshAfterItemDeleted,
                    selectedTrackIds = librarySelectedTrackIds,
                    onSelectedTrackIdsChange = { librarySelectedTrackIds = it },
                    onLibraryModified = { coroutineScope.launch { refreshLibrary(forceGenreRefresh = true) } },
                    drawerOpen = drawerState.isOpen
                )
                "Playlists" -> PlaylistScreen(
                    modifier = Modifier.padding(padding),
                    tracks = tracks, favoriteIds = favoriteIds, playlists = playlists,
                    historyEntries = historyEntries,
                    openedPlaylist = openedPlaylist, onOpenPlaylist = { openedPlaylist = it },
                    onBack = { openedPlaylist = null }, onCreatePlaylist = ::createPlaylist,
                    onPlay = { track, sourceTracks -> playTrack(track, sourceTracks) }, onToggleFavorite = ::toggleFavorite,
                    onRenamePlaylist = ::renamePlaylist, onDeletePlaylist = ::deletePlaylist,
                    onRemoveFromPlaylist = ::removeFromPlaylist,
                    onImportM3u = { importM3uLauncher.launch(arrayOf("audio/x-mpegurl", "application/vnd.apple.mpegurl", "text/plain")) },
                    onExportM3u = { name -> pendingM3uExportName = name; exportM3uLauncher.launch("$name.m3u") },
                    onEditMetadata = { track -> trackToEdit = track; navigateToTab("Editor") },
                    currentTrackId = currentTrack?.id,
                    isPlaying = isPlaying
                )
                else -> MetadataEditorScreen(
                    modifier = Modifier.padding(padding),
                    initialUri = trackToEdit?.uri,
                    onInitialUriConsumed = { trackToEdit = null },
                    libraryTracks = tracks,
                    initialTrack = trackToEdit,
                    onLibraryModified = { coroutineScope.launch { refreshLibrary(forceGenreRefresh = true) } },
                    drawerOpen = drawerState.isOpen
                )
                }
            }
        }
        pendingM3uImport?.let { (playlistName, importedIds) ->
            AlertDialog(
                onDismissRequest = { pendingM3uImport = null },
                title = { Text("Playlist já existe") },
                text = {
                    Column {
                        Text("Já existe uma playlist chamada “$playlistName”. Você pode substituí-la ou salvar a importada como uma cópia.")
                        TextButton(onClick = { pendingM3uImport = null }) { Text("Cancelar importação") }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        playlists = playlists + (playlistName to importedIds)
                        savePlaylists(context, playlists)
                        pendingM3uImport = null
                        Toast.makeText(context, "Playlist substituída.", Toast.LENGTH_LONG).show()
                    }) { Text("Substituir") }
                },
                dismissButton = {
                    TextButton(onClick = {
                        val copyName = suggestedImportedPlaylistName(playlistName, playlists.keys)
                        playlists = playlists + (copyName to importedIds)
                        savePlaylists(context, playlists)
                        pendingM3uImport = null
                        Toast.makeText(context, "Importada como “$copyName”.", Toast.LENGTH_LONG).show()
                    }) { Text("Manter ambas") }
                }
            )
        }
        if (showSleepTimerDialog) {
            var nowTick by remember { mutableLongStateOf(System.currentTimeMillis()) }
            LaunchedEffect(showSleepTimerDialog, sleepTimerDeadlineMs) {
                while (true) {
                    nowTick = System.currentTimeMillis()
                    kotlinx.coroutines.delay(30_000L)
                }
            }
            AlertDialog(
                onDismissRequest = { showSleepTimerDialog = false },
                title = { Text("Temporizador de desligamento") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Escolha quando o Nexus Music deve pausar a reprodução.")
                        Text(
                            when {
                                sleepTimerDeadlineMs > nowTick -> "Temporizador ativo — restam ${SleepTimerMath.formatRemaining(SleepTimerMath.remainingMs(sleepTimerDeadlineMs, nowTick))}"
                                stopAfterCurrent -> "A reprodução para ao terminar esta música."
                                else -> "Nenhum temporizador ativo."
                            },
                            color = Muted, fontSize = 12.sp
                        )
                        listOf(5, 10, 15, 30, 45, 60).chunked(3).forEach { row ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                row.forEach { minutes ->
                                    OutlinedButton(
                                        onClick = { startSleepTimer(minutes); showSleepTimerDialog = false },
                                        modifier = Modifier.weight(1f)
                                    ) { Text("$minutes min") }
                                }
                            }
                        }
                        TextButton(onClick = { stopAfterCurrentTrack(); showSleepTimerDialog = false }) {
                            Text("Ao terminar esta música")
                        }
                        TextButton(
                            onClick = { cancelSleepTimer(); showSleepTimerDialog = false },
                            enabled = sleepTimerDeadlineMs > nowTick || stopAfterCurrent
                        ) {
                            Text("Cancelar temporizador")
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showSleepTimerDialog = false }) { Text("Fechar") }
                }
            )
        }
      }
    }
}

private fun loadSavedIds(context: android.content.Context, key: String): Set<Long> =
    context.getSharedPreferences("nexus_music_library", android.content.Context.MODE_PRIVATE)
        .getStringSet(key, emptySet())?.mapNotNull { it.toLongOrNull() }?.toSet() ?: emptySet()

private fun saveIds(context: android.content.Context, key: String, ids: Set<Long>) {
    context.getSharedPreferences("nexus_music_library", android.content.Context.MODE_PRIVATE)
        .edit().putStringSet(key, ids.map { it.toString() }.toSet()).apply()
}

private fun loadSavedPlaylists(context: android.content.Context): Map<String, List<Long>> {
    val preferences = context.getSharedPreferences("nexus_music_library", android.content.Context.MODE_PRIVATE)
    val raw = preferences.getString("playlists", null) ?: return emptyMap()
    val decoded = PlaylistCodec.decode(raw)
    if (decoded != null) return decoded
    if (!preferences.contains("playlists_corrupt_backup")) {
        preferences.edit().putString("playlists_corrupt_backup", raw).commit()
    }
    return emptyMap()
}

private fun savePlaylists(context: android.content.Context, playlists: Map<String, List<Long>>) {
    context.getSharedPreferences("nexus_music_library", android.content.Context.MODE_PRIVATE)
        .edit().putString("playlists", PlaylistCodec.encode(playlists)).apply()
}

@Composable
private fun <T> SortIconButtonMenu(
    options: List<Pair<T, String>>,
    current: T,
    contentDescription: String,
    onSelected: (T) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.Rounded.Sort, contentDescription, tint = Color.White)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (option, label) ->
                DropdownMenuItem(
                    text = { Text(label) },
                    onClick = {
                        onSelected(option)
                        expanded = false
                    },
                    trailingIcon = { if (current == option) Icon(Icons.Rounded.Check, null) }
                )
            }
        }
    }
}

@Composable
private fun DisplayModeIconButtonMenu(
    options: List<Pair<String, String>>,
    current: String,
    onSelected: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(
                when (current) {
                    "grade" -> Icons.Rounded.GridView
                    "compacta" -> Icons.Rounded.ViewModule
                    else -> Icons.Rounded.List
                },
                "Modo de exibição",
                tint = Color.White
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (mode, label) ->
                DropdownMenuItem(
                    text = { Text(label) },
                    onClick = {
                        onSelected(mode)
                        expanded = false
                    },
                    trailingIcon = { if (current == mode) Icon(Icons.Rounded.Check, null) }
                )
            }
        }
    }
}

@Composable
private fun PlaylistGridTile(
    name: String,
    count: Int,
    representative: MusicTrack?,
    fallbackIcon: androidx.compose.ui.graphics.vector.ImageVector?,
    monogram: String?,
    onClick: () -> Unit,
    overflowActions: List<Pair<String, () -> Unit>>? = null
) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(14.dp))) {
            if (representative != null) {
                TrackArtwork(representative, Modifier.fillMaxSize(), Icons.Rounded.QueueMusic, maxDimension = 256)
            } else {
                Box(
                    Modifier.fillMaxSize().background(AccentTint).border(1.dp, Hairline, RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        fallbackIcon != null -> Icon(fallbackIcon, null, tint = Accent, modifier = Modifier.size(40.dp))
                        monogram != null -> Box(Modifier.clearAndSetSemantics { }) {
                            Text(monogram, color = Accent, fontSize = 36.sp, fontWeight = FontWeight.SemiBold)
                        }
                        else -> Icon(Icons.Rounded.QueueMusic, null, tint = Accent, modifier = Modifier.size(40.dp))
                    }
                }
            }
            if (overflowActions != null) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(8.dp).size(40.dp).clip(CircleShape).background(Background),
                    contentAlignment = Alignment.Center
                ) {
                    OverflowActionsMenu(actions = overflowActions)
                }
            }
        }
        Text(name, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
        Text(if (count == 1) "1 música" else "$count músicas", color = Muted, fontSize = 11.sp)
    }
}

private fun sortTracksForPlaylistDetail(list: List<MusicTrack>, sort: PlaylistDetailSort): List<MusicTrack> {
    val byTitle = compareBy(String.CASE_INSENSITIVE_ORDER) { track: MusicTrack -> track.title }
    return when (sort) {
        PlaylistDetailSort.SAVED_ORDER -> list
        PlaylistDetailSort.TITLE -> list.sortedWith(byTitle.thenBy { it.id })
        PlaylistDetailSort.ARTIST -> list.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { track: MusicTrack -> track.artist }.thenBy(String.CASE_INSENSITIVE_ORDER) { track: MusicTrack -> track.title }.thenBy { it.id })
        PlaylistDetailSort.ALBUM -> list.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { track: MusicTrack -> track.album }.thenBy(String.CASE_INSENSITIVE_ORDER) { track: MusicTrack -> track.title }.thenBy { it.id })
        PlaylistDetailSort.YEAR -> list.sortedWith(compareByDescending<MusicTrack> { it.year }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }.thenBy { it.id })
        PlaylistDetailSort.DURATION -> list.sortedWith(compareBy<MusicTrack> { it.duration }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }.thenBy { it.id })
        PlaylistDetailSort.DATE_ADDED -> list.sortedWith(compareByDescending<MusicTrack> { it.dateAdded }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }.thenBy { it.id })
    }
}

@Composable
private fun PlaylistScreen(
    modifier: Modifier = Modifier,
    tracks: List<MusicTrack>, favoriteIds: Set<Long>, playlists: Map<String, List<Long>>,
    openedPlaylist: String?, onOpenPlaylist: (String?) -> Unit, onBack: () -> Unit,
    onCreatePlaylist: (String) -> Boolean, onPlay: (MusicTrack, List<MusicTrack>) -> Unit,
    onToggleFavorite: (MusicTrack) -> Unit,
    onEditMetadata: (MusicTrack) -> Unit,
    onRenamePlaylist: (String, String) -> Boolean,
    onDeletePlaylist: (String) -> Unit,
    onRemoveFromPlaylist: (String, MusicTrack) -> Unit,
    onImportM3u: () -> Unit,
    onExportM3u: (String) -> Unit,
    historyEntries: List<PlaybackHistoryEntry>,
    currentTrackId: Long?,
    isPlaying: Boolean
) {
    val context = LocalContext.current
    var playlistSort by remember {
        mutableStateOf(
            PlaylistSort.fromStoredValue(
                context.getSharedPreferences("nexus_music_library", android.content.Context.MODE_PRIVATE).getString("sort_playlists", null)
            )
        )
    }
    var playlistDetailSort by remember {
        mutableStateOf(
            PlaylistDetailSort.fromStoredValue(
                context.getSharedPreferences("nexus_music_library", android.content.Context.MODE_PRIVATE).getString("sort_playlist_tracks", null)
            )
        )
    }
    fun setPlaylistSort(sort: PlaylistSort) {
        playlistSort = sort
        context.getSharedPreferences("nexus_music_library", android.content.Context.MODE_PRIVATE).edit().putString("sort_playlists", sort.storedValue).apply()
    }
    fun setPlaylistDetailSort(sort: PlaylistDetailSort) {
        playlistDetailSort = sort
        context.getSharedPreferences("nexus_music_library", android.content.Context.MODE_PRIVATE).edit().putString("sort_playlist_tracks", sort.storedValue).apply()
    }
    var playlistsDisplayMode by remember {
        mutableStateOf(
            context.getSharedPreferences("nexus_music_library", android.content.Context.MODE_PRIVATE).getString("display_mode_playlists", null)
                ?.takeIf { it == "lista" || it == "grade" } ?: "lista"
        )
    }
    fun setPlaylistsDisplayMode(mode: String) {
        playlistsDisplayMode = mode
        context.getSharedPreferences("nexus_music_library", android.content.Context.MODE_PRIVATE).edit().putString("display_mode_playlists", mode).apply()
    }
    var playlistTracksDisplayMode by remember {
        mutableStateOf(
            context.getSharedPreferences("nexus_music_library", android.content.Context.MODE_PRIVATE).getString("display_mode_playlist_tracks", null)
                ?.takeIf { it == "lista" || it == "compacta" } ?: "lista"
        )
    }
    fun setPlaylistTracksDisplayMode(mode: String) {
        playlistTracksDisplayMode = mode
        context.getSharedPreferences("nexus_music_library", android.content.Context.MODE_PRIVATE).edit().putString("display_mode_playlist_tracks", mode).apply()
    }
    var showCreate by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var renamingPlaylist by remember { mutableStateOf<String?>(null) }
    var renameValue by remember { mutableStateOf("") }
    var deleteCandidate by remember { mutableStateOf<String?>(null) }
    val isFavorites = openedPlaylist == "♥ Favoritas"
    val selectedIds: Iterable<Long> = if (isFavorites) favoriteIds else if (openedPlaylist != null) playlists[openedPlaylist] ?: emptyList() else emptyList()
    val tracksById = remember(tracks) { tracks.associateBy { it.id } }
    val selectedTracks = remember(selectedIds, tracksById) { selectedIds.mapNotNull { tracksById[it] } }
    // Smart playlists derived from history/library (Pulsar-style), keyed by
    // internal ids so user playlists with the same display name never clash.
    val smartMostPlayed = remember(historyEntries, tracksById) {
        historyEntries.groupingBy { it.trackId }.eachCount()
            .entries.sortedByDescending { it.value }
            .mapNotNull { tracksById[it.key] }.take(100)
    }
    val smartRecent = remember(historyEntries, tracksById) {
        historyEntries.mapNotNull { tracksById[it.trackId] }.distinctBy { it.id }.take(100)
    }
    val smartLatest = remember(tracks) {
        tracks.sortedByDescending { it.dateAdded }.take(100)
    }
    val smartSelectedTracks: List<MusicTrack>? = when (openedPlaylist) {
        "smart:most" -> smartMostPlayed
        "smart:recent" -> smartRecent
        "smart:latest" -> smartLatest
        else -> null
    }
    val effectiveSelectedTracks = smartSelectedTracks ?: selectedTracks
    val sortedPlaylistNames = remember(playlists, playlistSort) {
        when (playlistSort) {
            PlaylistSort.INSERTION -> playlists.keys.toList()
            PlaylistSort.NAME_ASC -> playlists.keys.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it })
            PlaylistSort.NAME_DESC -> playlists.keys.sortedWith(compareByDescending(String.CASE_INSENSITIVE_ORDER) { it })
            PlaylistSort.COUNT_DESC -> playlists.entries.sortedWith(compareByDescending<Map.Entry<String, List<Long>>> { it.value.size }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.key }).map { it.key }
            PlaylistSort.COUNT_ASC -> playlists.entries.sortedWith(compareBy<Map.Entry<String, List<Long>>> { it.value.size }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.key }).map { it.key }
        }
    }
    val displayPlaylistTracks = remember(effectiveSelectedTracks, playlistDetailSort) {
        sortTracksForPlaylistDetail(effectiveSelectedTracks, playlistDetailSort)
    }
    val openedTitle = when (openedPlaylist) {
        "smart:most" -> "Mais tocadas"
        "smart:recent" -> "Tocadas recentemente"
        "smart:latest" -> "Últimas adições"
        null -> "Suas playlists"
        else -> openedPlaylist
    }
    var visiblePlaylistTracks by remember(openedPlaylist) { mutableIntStateOf(100) }
    val playlistListState = rememberLazyListState()
    val playlistRootListState = rememberLazyListState()
    val playlistGridState = rememberLazyGridState()
    LaunchedEffect(playlistSort) {
        if (playlistsDisplayMode == "grade") playlistGridState.scrollToItem(0) else playlistRootListState.scrollToItem(0)
    }
    LaunchedEffect(openedPlaylist, playlistDetailSort) {
        visiblePlaylistTracks = 100
        playlistListState.scrollToItem(0)
    }
    LaunchedEffect(playlistListState, visiblePlaylistTracks, effectiveSelectedTracks.size) {
        snapshotFlow { playlistListState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { lastVisibleIndex ->
                if (lastVisibleIndex >= visiblePlaylistTracks - 20 && visiblePlaylistTracks < effectiveSelectedTracks.size) {
                    visiblePlaylistTracks = (visiblePlaylistTracks + 100).coerceAtMost(effectiveSelectedTracks.size)
                }
            }
    }
    Column(modifier.fillMaxSize().background(Background).padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(24.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (openedPlaylist != null) IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, "Voltar", tint = Color.White) }
            Column(Modifier.weight(1f)) {
                Text(openedTitle, color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.SemiBold)
                Text(if (openedPlaylist == null) "Organize suas músicas" else "${effectiveSelectedTracks.size} músicas", color = Muted, fontSize = 12.sp)
            }
            if (openedPlaylist != null) {
                SortIconButtonMenu(
                    options = listOf(
                        PlaylistDetailSort.SAVED_ORDER to "Ordem salva",
                        PlaylistDetailSort.TITLE to "Título A–Z",
                        PlaylistDetailSort.ARTIST to "Artista",
                        PlaylistDetailSort.ALBUM to "Álbum",
                        PlaylistDetailSort.YEAR to "Ano mais recentes",
                        PlaylistDetailSort.DURATION to "Duração menor→maior",
                        PlaylistDetailSort.DATE_ADDED to "Adicionados recentemente"
                    ),
                    current = playlistDetailSort,
                    contentDescription = "Ordenar faixas da playlist",
                    onSelected = ::setPlaylistDetailSort
                )
                DisplayModeIconButtonMenu(
                    options = listOf("lista" to "Lista", "compacta" to "Compacta"),
                    current = playlistTracksDisplayMode,
                    onSelected = ::setPlaylistTracksDisplayMode
                )
            }
            if (openedPlaylist == null) {
                SortIconButtonMenu(
                    options = listOf(
                        PlaylistSort.INSERTION to "Ordem de inserção",
                        PlaylistSort.NAME_ASC to "Nome A–Z",
                        PlaylistSort.NAME_DESC to "Nome Z–A",
                        PlaylistSort.COUNT_DESC to "Quantidade maior→menor",
                        PlaylistSort.COUNT_ASC to "Quantidade menor→maior"
                    ),
                    current = playlistSort,
                    contentDescription = "Ordenar playlists",
                    onSelected = ::setPlaylistSort
                )
                DisplayModeIconButtonMenu(
                    options = listOf("lista" to "Lista", "grade" to "Grade"),
                    current = playlistsDisplayMode,
                    onSelected = ::setPlaylistsDisplayMode
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OverflowActionsMenu(actions = listOf(
                        "Criar playlist" to { showCreate = true },
                        "Importar M3U" to onImportM3u
                    ))
                    IconButton(onClick = { showCreate = true }) { Icon(Icons.Rounded.Add, "Criar playlist", tint = Accent) }
                }
            } else if (smartSelectedTracks == null) {
                OverflowActionsMenu(actions = listOf("Exportar M3U" to { onExportM3u(openedPlaylist) }))
            }
        }
        Spacer(Modifier.height(16.dp))
        if (openedPlaylist == null && playlistsDisplayMode == "grade") {
            LazyVerticalGrid(
                state = playlistGridState,
                columns = GridCells.Adaptive(140.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "grade_favorites") {
                    PlaylistGridTile("♥ Favoritas", favoriteIds.size, null, Icons.Rounded.Favorite, null, onClick = { onOpenPlaylist("♥ Favoritas") })
                }
                item(key = "grade_smart_most") {
                    PlaylistGridTile("Mais tocadas", smartMostPlayed.size, null, Icons.Rounded.AutoAwesome, null, onClick = { onOpenPlaylist("smart:most") })
                }
                item(key = "grade_smart_recent") {
                    PlaylistGridTile("Tocadas recentemente", smartRecent.size, null, Icons.Rounded.AutoAwesome, null, onClick = { onOpenPlaylist("smart:recent") })
                }
                item(key = "grade_smart_latest") {
                    PlaylistGridTile("Últimas adições", smartLatest.size, null, Icons.Rounded.AutoAwesome, null, onClick = { onOpenPlaylist("smart:latest") })
                }
                items(sortedPlaylistNames, key = { it }) { name ->
                    val ids = playlists[name].orEmpty()
                    val representative = ids.firstNotNullOfOrNull { tracksById[it] }
                    val monogramCodePoint = name.codePoints().filter { Character.isLetterOrDigit(it) }.findFirst()
                    val monogram = if (monogramCodePoint.isPresent) String(Character.toChars(monogramCodePoint.asInt)) else null
                    PlaylistGridTile(
                        name, ids.size, representative, null, monogram,
                        onClick = { onOpenPlaylist(name) },
                        overflowActions = listOf(
                            "Abrir playlist" to { onOpenPlaylist(name) },
                            "Renomear" to { renameValue = name; renamingPlaylist = name },
                            "Excluir playlist" to { deleteCandidate = name }
                        )
                    )
                }
                if (playlists.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "grade_empty") {
                        Text("Toque em + para criar sua primeira playlist.", color = Muted, fontSize = 13.sp)
                    }
                }
            }
        } else if (openedPlaylist == null) {
            LazyColumn(state = playlistRootListState, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item { PlaylistRow("♥ Favoritas", favoriteIds.size, true, onClick = { onOpenPlaylist("♥ Favoritas") }) }
                item { Text("INTELIGENTES", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp) }
                item { PlaylistRow("Mais tocadas", smartMostPlayed.size, true, smart = true, onClick = { onOpenPlaylist("smart:most") }) }
                item { PlaylistRow("Tocadas recentemente", smartRecent.size, true, smart = true, onClick = { onOpenPlaylist("smart:recent") }) }
                item { PlaylistRow("Últimas adições", smartLatest.size, true, smart = true, onClick = { onOpenPlaylist("smart:latest") }) }
                items(sortedPlaylistNames) { name ->
                    PlaylistRow(
                        name, playlists[name]?.size ?: 0, false,
                        onClick = { onOpenPlaylist(name) },
                        onRename = { renameValue = name; renamingPlaylist = name },
                        onDelete = { deleteCandidate = name }
                    )
                }
                if (playlists.isEmpty()) item { Text("Toque em + para criar sua primeira playlist.", color = Muted, fontSize = 13.sp) }
            }
        } else if (effectiveSelectedTracks.isEmpty()) {
            Text(
                if (smartSelectedTracks != null) "Nenhuma música aqui ainda. Conforme você ouvir, esta lista se atualiza sozinha."
                else "Esta playlist ainda não tem músicas. Abra a Biblioteca e use o botão de adicionar em uma faixa.",
                color = Muted, fontSize = 13.sp
            )
        } else {
            LazyColumn(
                state = playlistListState,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(displayPlaylistTracks.take(visiblePlaylistTracks), key = { index, track -> "playlist_${index}_${track.id}" }) { _, track ->
                    val compactPlaylistTrack = playlistTracksDisplayMode == "compacta"
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (track.id == currentTrackId) AccentTint else Color.Transparent).border(1.dp, if (track.id == currentTrackId) AccentBorder else Hairline, RoundedCornerShape(14.dp)).clickable { onPlay(track, displayPlaylistTracks) }.padding(if (compactPlaylistTrack) 8.dp else 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (track.id == currentTrackId) Icons.Rounded.GraphicEq else Icons.Rounded.MusicNote, null, tint = Accent)
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            if (compactPlaylistTrack) {
                                Text(track.title, color = if (track.id == currentTrackId) Accent else Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            } else {
                                Text(track.title, color = if (track.id == currentTrackId) Accent else Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (track.id == currentTrackId) Text(if (isPlaying) "TOCANDO AGORA" else "PAUSADA", color = Accent, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                            if (compactPlaylistTrack) {
                                Text(track.artist, color = Muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            } else {
                                Text(track.artist, color = Muted, fontSize = 11.sp)
                            }
                        }
                        OverflowActionsMenu(
                            actions = buildList {
                                add("Reproduzir agora" to { onPlay(track, displayPlaylistTracks) })
                                add("Editar metadados" to { onEditMetadata(track) })
                                add((if (track.id in favoriteIds) "Remover dos favoritos" else "Adicionar aos favoritos") to { onToggleFavorite(track) })
                                add("Compartilhar" to { shareTrack(context, track) })
                                add("Definir como toque" to { setTrackAsRingtone(context, track) })
                                if (!isFavorites && smartSelectedTracks == null) add("Remover desta playlist" to { onRemoveFromPlaylist(openedPlaylist!!, track) })
                            }
                        )
                    }
                }
                if (visiblePlaylistTracks < effectiveSelectedTracks.size) {
                    item(key = "playlist_load_more") {
                        Text(
                            "Carregando mais músicas…",
                            color = Muted,
                            fontSize = 11.sp,
                            modifier = Modifier.fillMaxWidth().padding(12.dp)
                        )
                    }
                }
            }
        }
    }
    if (renamingPlaylist != null) AlertDialog(
        onDismissRequest = { renamingPlaylist = null },
        title = { Text("Renomear playlist") },
        text = { OutlinedTextField(value = renameValue, onValueChange = { renameValue = it }, singleLine = true, label = { Text("Novo nome") }) },
        confirmButton = {
            TextButton(onClick = {
                if (onRenamePlaylist(renamingPlaylist!!, renameValue)) renamingPlaylist = null
                else Toast.makeText(context, when {
                    renameValue.isBlank() -> "Digite um nome para a playlist."
                    isReservedPlaylistName(renameValue.trim()) -> "Esse nome é reservado."
                    else -> "Já existe uma playlist com esse nome."
                }, Toast.LENGTH_SHORT).show()
            }) { Text("Salvar") }
        },
        dismissButton = { TextButton(onClick = { renamingPlaylist = null }) { Text("Cancelar") } }
    )
    if (deleteCandidate != null) AlertDialog(
        onDismissRequest = { deleteCandidate = null },
        title = { Text("Excluir playlist?") },
        text = { Text("A playlist será removida, mas os arquivos de música não serão apagados.") },
        confirmButton = { TextButton(onClick = { onDeletePlaylist(deleteCandidate!!); deleteCandidate = null }) { Text("Excluir") } },
        dismissButton = { TextButton(onClick = { deleteCandidate = null }) { Text("Cancelar") } }
    )
    if (showCreate) AlertDialog(
        onDismissRequest = { showCreate = false }, title = { Text("Nova playlist") },
        text = { OutlinedTextField(value = newName, onValueChange = { newName = it }, singleLine = true, label = { Text("Nome da playlist") }) },
        confirmButton = {
            TextButton(onClick = {
                if (onCreatePlaylist(newName)) { newName = ""; showCreate = false }
                else Toast.makeText(context, when {
                    newName.isBlank() -> "Digite um nome para a playlist."
                    isReservedPlaylistName(newName.trim()) -> "Esse nome é reservado."
                    else -> "Já existe uma playlist com esse nome."
                }, Toast.LENGTH_SHORT).show()
            }) { Text("Criar") }
        },
        dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Cancelar") } }
    )
}

@Composable
private fun PlaylistRow(
    name: String, count: Int, favorite: Boolean, onClick: () -> Unit,
    onRename: () -> Unit = {}, onDelete: () -> Unit = {}, smart: Boolean = false
) {
    val monogramCodePoint = name.codePoints().filter { Character.isLetterOrDigit(it) }.findFirst()
    val monogram = if (monogramCodePoint.isPresent) String(Character.toChars(monogramCodePoint.asInt)) else null
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.Transparent).border(1.dp, Hairline, RoundedCornerShape(14.dp)).padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable(onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(AccentTint)
                    .border(1.dp, Hairline, RoundedCornerShape(10.dp))
                    .clearAndSetSemantics { },
                contentAlignment = Alignment.Center
            ) {
                when {
                    favorite -> Icon(Icons.Rounded.Favorite, null, tint = Accent, modifier = Modifier.size(20.dp))
                    smart -> Icon(Icons.Rounded.AutoAwesome, null, tint = Accent, modifier = Modifier.size(20.dp))
                    monogram != null -> Text(monogram, color = Accent, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    else -> Icon(Icons.Rounded.QueueMusic, null, tint = Accent, modifier = Modifier.size(20.dp))
                }
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(name, color = Color.White, fontWeight = FontWeight.SemiBold)
                Text("$count músicas", color = Muted, fontSize = 11.sp)
            }
            Icon(Icons.Rounded.ChevronRight, null, tint = Muted)
        }
        if (!favorite && !smart) OverflowActionsMenu(
            actions = listOf("Abrir playlist" to onClick, "Renomear" to onRename, "Excluir playlist" to onDelete)
        )
    }
}

private fun shareTrack(context: android.content.Context, track: MusicTrack) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "audio/*"
        putExtra(Intent.EXTRA_STREAM, track.uri)
        putExtra(Intent.EXTRA_TEXT, "${track.artist} — ${track.title}")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching {
        context.startActivity(Intent.createChooser(intent, "Compartilhar música"))
    }.onFailure {
        Toast.makeText(context, "Não foi possível compartilhar este arquivo.", Toast.LENGTH_SHORT).show()
    }
}

private fun setTrackAsRingtone(context: android.content.Context, track: MusicTrack) {
    if (!Settings.System.canWrite(context)) {
        Toast.makeText(context, "Permita modificar as configurações do sistema e toque novamente.", Toast.LENGTH_LONG).show()
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}"))
            )
        }
        return
    }
    val success = runCatching {
        RingtoneManager.setActualDefaultRingtoneUri(context, RingtoneManager.TYPE_RINGTONE, track.uri)
        true
    }.getOrDefault(false)
    Toast.makeText(
        context,
        if (success) "Toque definido: ${track.title}" else "Não foi possível definir o toque.",
        Toast.LENGTH_SHORT
    ).show()
}

private fun audioPermission(): String =
    if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
    else Manifest.permission.READ_EXTERNAL_STORAGE

private fun hasAudioPermission(context: android.content.Context): Boolean =
    ContextCompat.checkSelfPermission(context, audioPermission()) == PackageManager.PERMISSION_GRANTED

private fun loadAudioGenres(context: android.content.Context): Map<Long, String> {
    val result = mutableMapOf<Long, String>()
    val genresUri = MediaStore.Audio.Genres.EXTERNAL_CONTENT_URI
    context.contentResolver.query(
        genresUri,
        arrayOf(MediaStore.Audio.Genres._ID, MediaStore.Audio.Genres.NAME),
        null, null, null
    )?.use { genres ->
        val idColumn = genres.getColumnIndexOrThrow(MediaStore.Audio.Genres._ID)
        val nameColumn = genres.getColumnIndexOrThrow(MediaStore.Audio.Genres.NAME)
        while (genres.moveToNext()) {
            val genreId = genres.getLong(idColumn)
            val genreName = genres.getString(nameColumn) ?: continue
            val membersUri = MediaStore.Audio.Genres.Members.getContentUri("external", genreId)
            context.contentResolver.query(
                membersUri,
                arrayOf(MediaStore.Audio.Genres.Members.AUDIO_ID),
                null, null, null
            )?.use { members ->
                val audioIdColumn = members.getColumnIndexOrThrow(MediaStore.Audio.Genres.Members.AUDIO_ID)
                while (members.moveToNext()) result[members.getLong(audioIdColumn)] = genreName
            }
        }
    }
    return result
}

private fun loadLocalMusic(
    context: android.content.Context,
    onProgress: (Int) -> Unit = {}
): List<MusicTrack> {
    val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    val projection = arrayOf(
        MediaStore.Audio.Media._ID,
        MediaStore.Audio.Media.TITLE,
        MediaStore.Audio.Media.ARTIST,
        MediaStore.Audio.Media.ALBUM,
        MediaStore.Audio.Media.DURATION,
        MediaStore.Audio.Media.YEAR,
        MediaStore.Audio.Media.DATA,
        MediaStore.Audio.Media.ALBUM_ID,
        MediaStore.Audio.Media.DATE_ADDED
    )
    val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
    val result = mutableListOf<MusicTrack>()
    val cursor = context.contentResolver.query(
        collection,
        projection,
        selection,
        null,
        "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
    )
    cursor?.use {
        val idColumn = it.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
        val titleColumn = it.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
        val artistColumn = it.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
        val albumColumn = it.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
        val durationColumn = it.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
        val yearColumn = it.getColumnIndexOrThrow(MediaStore.Audio.Media.YEAR)
        val dataColumn = it.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
        val albumIdColumn = it.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
        val dateAddedColumn = it.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
        val total = it.count.coerceAtLeast(1)
        var processed = 0
        var lastProgress = -1
        onProgress(0)
        while (it.moveToNext()) {
            val id = it.getLong(idColumn)
            val parentPath = it.getString(dataColumn)?.substringBeforeLast("/")?.takeIf { path -> path.isNotBlank() }
            // A file in a volume root must not become a folder named after
            // the volume id ("0", a UUID...). Internal storage roots are
            // /storage/emulated/<user>, removable roots are /storage/<uuid>;
            // below the root, keep the relative path so homonymous folders
            // under different parents do not merge into one group.
            val pathSegments = parentPath?.split("/")?.filter { segment -> segment.isNotEmpty() }
            val isInternalStorage = pathSegments?.getOrNull(1) == "emulated"
            val volumeRootDepth = if (isInternalStorage) 3 else 2
            val folderLabel = when {
                pathSegments.isNullOrEmpty() -> "Pasta desconhecida"
                pathSegments.firstOrNull() == "storage" && pathSegments.size <= volumeRootDepth ->
                    if (isInternalStorage) "Armazenamento interno" else "Cartão ou armazenamento removível"
                pathSegments.firstOrNull() == "storage" ->
                    pathSegments.drop(volumeRootDepth).joinToString("/")
                else -> pathSegments.last()
            }
            result += MusicTrack(
                id = id,
                title = it.getString(titleColumn) ?: "Faixa sem título",
                artist = it.getString(artistColumn)?.takeUnless { value -> value == "<unknown>" } ?: "Artista desconhecido",
                album = it.getString(albumColumn)?.takeUnless { value -> value == "<unknown>" } ?: "Álbum desconhecido",
                year = it.getInt(yearColumn),
                genre = "Gênero não informado",
                folder = folderLabel,
                duration = it.getLong(durationColumn),
                uri = ContentUris.withAppendedId(collection, id),
                albumId = it.getLong(albumIdColumn),
                dateAdded = it.getLong(dateAddedColumn)
            )
            processed++
            val progress = (processed * 100 / total).coerceIn(0, 100)
            if (progress != lastProgress) { lastProgress = progress; onProgress(progress) }
        }
    }
    return result
}


private fun decodeArtwork(bytes: ByteArray, maxDimension: Int = 256): Bitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sample = 1
    while (bounds.outWidth / sample > maxDimension || bounds.outHeight / sample > maxDimension) sample *= 2
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
}.getOrNull()

private fun suggestedAccentFromBitmap(bitmap: Bitmap): Color {
    val stepX = maxOf(1, bitmap.width / 24)
    val stepY = maxOf(1, bitmap.height / 24)
    var redSum = 0L
    var greenSum = 0L
    var blueSum = 0L
    var sampled = 0L
    var y = 0
    while (y < bitmap.height) {
        var x = 0
        while (x < bitmap.width) {
            val pixel = bitmap.getPixel(x, y)
            if (android.graphics.Color.alpha(pixel) >= 128) {
                val red = android.graphics.Color.red(pixel)
                val green = android.graphics.Color.green(pixel)
                val blue = android.graphics.Color.blue(pixel)
                val luminance = (0.299 * red + 0.587 * green + 0.114 * blue) / 255.0
                if (luminance in 0.12..0.88) {
                    redSum += red
                    greenSum += green
                    blueSum += blue
                    sampled++
                }
            }
            x += stepX
        }
        y += stepY
    }
    if (sampled == 0L) return Accent
    val avgRed = (redSum / sampled).toInt()
    val avgGreen = (greenSum / sampled).toInt()
    val avgBlue = (blueSum / sampled).toInt()
    val avgLuminance = (0.299 * avgRed + 0.587 * avgGreen + 0.114 * avgBlue) / 255.0
    return if (avgLuminance < 0.18 || avgLuminance > 0.85) Accent else Color(avgRed, avgGreen, avgBlue)
}

@Composable
private fun rememberCoverAccent(track: MusicTrack, maxDimension: Int): Color {
    var accent by remember(track.id, track.albumId, maxDimension) { mutableStateOf(Accent) }
    LaunchedEffect(track.id, track.albumId, maxDimension) {
        val key = if (track.albumId > 0L) "album:${track.albumId}@$maxDimension" else "track:${track.id}@$maxDimension"
        var attempts = 0
        while (attempts < 24) {
            val cached = artworkCache.get(key)
            if (cached != null) {
                accent = withContext(Dispatchers.Default) { suggestedAccentFromBitmap(cached) }
                break
            }
            attempts++
            kotlinx.coroutines.delay(250L)
        }
    }
    return accent
}

@Composable
private fun TrackArtwork(
    track: MusicTrack,
    modifier: Modifier = Modifier,
    fallbackIcon: androidx.compose.ui.graphics.vector.ImageVector,
    maxDimension: Int = 256
) {
    val context = LocalContext.current
    // The requested size is part of the key so a small list thumbnail never
    // replaces the larger artwork shown in the full player (and vice versa).
    val artworkKey = remember(track.id, track.albumId, maxDimension) {
        val base = if (track.albumId > 0L) "album:${track.albumId}" else "track:${track.id}"
        "$base@$maxDimension"
    }
    var artwork by remember(artworkKey) { mutableStateOf(artworkCache.get(artworkKey)) }
    LaunchedEffect(artworkKey, track.uri) {
        artwork = artworkCache.get(artworkKey) ?: withContext(Dispatchers.IO) {
            val embedded = runCatching {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, track.uri)
                    retriever.embeddedPicture?.let { decodeArtwork(it, maxDimension) }
                } finally { retriever.release() }
            }.getOrNull()
            val decoded = embedded ?: if (track.albumId > 0L) runCatching {
                val artUri = Uri.parse("content://media/external/audio/albumart/${track.albumId}")
                context.contentResolver.openInputStream(artUri)?.use { decodeArtwork(it.readBytes(), maxDimension) }
            }.getOrNull() else null
            decoded?.let { artworkCache.put(artworkKey, it) }
            decoded
        }
    }
    Box(
        modifier.clip(RoundedCornerShape(10.dp)).background(SurfaceDark).padding(1.dp)
            .border(1.dp, Hairline, RoundedCornerShape(10.dp)),
        contentAlignment = Alignment.Center
    ) {
        val image = artwork
        if (image != null) {
            Image(image.asImageBitmap(), contentDescription = "Capa de ${track.album}", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Icon(fallbackIcon, null, tint = Muted, modifier = Modifier.fillMaxSize(0.48f))
        }
    }
}


@Composable
private fun HomeScreen(
    modifier: Modifier = Modifier,
    tracks: List<MusicTrack>,
    musicDao: MusicTrackDao,
    playlists: Map<String, List<Long>>,
    currentTrack: MusicTrack?,
    historyEntries: List<PlaybackHistoryEntry>,
    favoriteIds: Set<Long>,
    onOpenCollection: (String, String) -> Unit,
    onOpenPlaylists: (String?) -> Unit,
    onPlay: (MusicTrack, List<MusicTrack>) -> Unit,
    loadingProgress: Int? = null,
    libraryError: String? = null,
    onRetryLibrary: () -> Unit = {},
    permissionGranted: Boolean = true,
    onRequestPermission: () -> Unit = {},
    drawerOpen: Boolean = false
) {
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var searchDropdownOpen by remember { mutableStateOf(false) }
    BackHandler(enabled = !drawerOpen && (searchDropdownOpen || searchQuery.isNotEmpty())) {
        if (searchDropdownOpen) {
            searchDropdownOpen = false
        } else {
            searchQuery = ""
        }
    }
    val query = searchQuery.trim()
    var canonicalArtistCounts by remember { mutableStateOf<List<Pair<String, Int>>>(emptyList()) }
    LaunchedEffect(musicDao, tracks) {
        canonicalArtistCounts = try {
            withContext(Dispatchers.IO) {
                musicDao.artistNameCounts().map { it.name to it.trackCount }
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }
    }
    // Built off the main thread: concatenating a lowercase search string for
    // every track (~12k) inside remember() janked the first composition.
    var searchableTracks by remember { mutableStateOf<List<Pair<MusicTrack, String>>>(emptyList()) }
    LaunchedEffect(tracks) {
        searchableTracks = withContext(Dispatchers.Default) {
            tracks.map { track -> track to "${track.title} ${track.artist} ${track.album} ${track.genre} ${track.year} ${track.folder}".lowercase() }
        }
    }
    val homeArtistGroups = remember(tracks, canonicalArtistCounts) {
        groupHomeArtistTracks(tracks, canonicalArtistCounts) { ArtistNames.allArtistsOf(it) }
    }
    var matchingTracks by remember { mutableStateOf<List<MusicTrack>>(emptyList()) }
    var matchingGroups by remember { mutableStateOf<List<Triple<String, String, List<MusicTrack>>>>(emptyList()) }
    var matchingPlaylists by remember { mutableStateOf<List<String>>(emptyList()) }
    var searchLoading by remember { mutableStateOf(false) }
    var visibleSearchResults by remember(query) { mutableIntStateOf(20) }
    val searchScrollState = rememberScrollState()

    LaunchedEffect(query, searchableTracks, playlists, homeArtistGroups) {
        if (query.length < 2) {
            matchingTracks = emptyList()
            matchingGroups = emptyList()
            matchingPlaylists = emptyList()
            searchLoading = false
        } else {
            searchLoading = true
            kotlinx.coroutines.delay(250L)
            val normalizedQuery = query.lowercase()
            val normalizedArtistQuery = LocalMetadata.normalizeName(query)
            val result = withContext(Dispatchers.Default) {
                val music = searchableTracks.asSequence()
                    .filter { (_, searchIndex) -> searchIndex.contains(normalizedQuery) }
                    .map { (track, _) -> track }
                    .toList()
                val lists = playlists.keys.filter { it.contains(query, ignoreCase = true) }

                // One concrete entry per matching artist/album/genre/year, so
                // choosing a result opens that exact group's list in Biblioteca.
                val groups = listOf(
                    "Artistas" to homeArtistGroups
                        .filter { normalizedArtistQuery.isNotEmpty() && LocalMetadata.normalizeName(it.artistName).contains(normalizedArtistQuery) }
                        .associate { it.artistName to it.tracks },
                    "Álbuns" to music.groupBy { it.album },
                    "Gêneros" to music.groupBy { it.genre },
                    "Ano" to music.filter { it.year > 0 }.groupBy { it.year.toString() }
                ).flatMap { (type, grouped) ->
                    grouped.entries
                        .filter { (name, _) ->
                            if (type == "Artistas") normalizedArtistQuery.isNotEmpty() &&
                                LocalMetadata.normalizeName(name).contains(normalizedArtistQuery)
                            else name.contains(query, ignoreCase = true)
                        }
                        .sortedBy { it.key.lowercase() }
                        .map { (name, tracksInGroup) -> Triple(type, name, tracksInGroup) }
                }
                music to (lists to groups)
            }
            matchingTracks = result.first
            matchingPlaylists = result.second.first
            matchingGroups = result.second.second
            searchLoading = false
        }
    }

    val totalSearchResults = matchingGroups.size + matchingTracks.size + matchingPlaylists.size
    LaunchedEffect(searchScrollState, visibleSearchResults, totalSearchResults) {
        snapshotFlow { searchScrollState.value }
            .collect { scrollPosition ->
                val remaining = searchScrollState.maxValue - scrollPosition
                if (remaining < 180 && visibleSearchResults < totalSearchResults) {
                    visibleSearchResults = (visibleSearchResults + 20).coerceAtMost(totalSearchResults)
                }
            }
    }
    var albumCount by remember { mutableIntStateOf(0) }
    var artistCount by remember { mutableIntStateOf(0) }
    var genreCount by remember { mutableIntStateOf(0) }
    var yearCount by remember { mutableIntStateOf(0) }
    LaunchedEffect(tracks, musicDao) {
        val counts = withContext(Dispatchers.IO) {
            intArrayOf(
                musicDao.countDistinctAlbums(),
                musicDao.countDistinctArtists(),
                musicDao.countDistinctGenres(),
                musicDao.countDistinctYears()
            )
        }
        albumCount = counts[0]
        artistCount = counts[1]
        genreCount = counts[2]
        yearCount = counts[3]
    }

    // Mixed home shelves (Spotify/YouTube-style), all derived locally from the
    // library and playback history — no online sources involved.
    val homeListState = rememberLazyListState()
    val homeScope = rememberCoroutineScope()
    var selectedChip by rememberSaveable { mutableStateOf("Tudo") }
    val greeting = remember {
        when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 0..11 -> "Bom dia"
            in 12..17 -> "Boa tarde"
            else -> "Boa noite"
        }
    }
    val formattedTrackCount = remember(tracks.size) {
        NumberFormat.getInstance(Locale("pt", "BR")).format(tracks.size)
    }
    val tracksById = remember(tracks) { tracks.associateBy { it.id } }
    val smartMostPlayed = remember(historyEntries, tracksById) {
        historyEntries.groupingBy { it.trackId }.eachCount()
            .entries.sortedByDescending { it.value }
            .mapNotNull { tracksById[it.key] }.take(100)
    }
    val smartRecent = remember(historyEntries, tracksById) {
        historyEntries.mapNotNull { tracksById[it.trackId] }.distinctBy { it.id }.take(100)
    }
    val smartLatest = remember(tracks) { tracks.sortedByDescending { it.dateAdded }.take(100) }
    val listenAgain = remember(historyEntries, tracksById) {
        historyEntries.mapNotNull { entry -> tracksById[entry.trackId]?.let { it to entry.playedAt } }
            .distinctBy { it.first.id }.take(15)
    }
    val listenAgainTracks = remember(listenAgain) { listenAgain.map { it.first } }
    val topArtists = remember(tracks, historyEntries, tracksById, homeArtistGroups) {
        // Every credited artist counts: plays of "A feat. B" credit both.
        val artistGroupByKey = homeArtistGroups.associateBy { LocalMetadata.normalizeName(it.artistName) }
        val playedCounts = linkedMapOf<String, Int>()
        historyEntries.forEach { entry ->
            tracksById[entry.trackId]?.let { track ->
                ArtistNames.allArtistsOf(track).map { LocalMetadata.normalizeName(it) }.distinct().forEach { key ->
                    artistGroupByKey[key]?.artistName?.let { name ->
                        playedCounts[name] = (playedCounts[name] ?: 0) + 1
                    }
                }
            }
        }
        val playedArtists = playedCounts.entries.sortedByDescending { it.value }.map { it.key }
        val byArtist = homeArtistGroups.associate { it.artistName to it.tracks }
        val libraryArtists = homeArtistGroups.sortedByDescending { it.tracks.size }.map { it.artistName }
        (playedArtists + libraryArtists).distinct().take(10).mapNotNull { artistName ->
            byArtist[artistName]?.firstOrNull()?.let { artistName to it }
        }
    }
    val mixOfTheDay = remember(tracks) {
        val calendar = Calendar.getInstance()
        val seed = calendar.get(Calendar.YEAR) * 372L + calendar.get(Calendar.DAY_OF_YEAR)
        tracks.shuffled(kotlin.random.Random(seed)).take(20)
    }
    val notHeardMix = remember(tracks, historyEntries) {
        val heardIds = historyEntries.mapTo(HashSet()) { it.trackId }
        val calendar = Calendar.getInstance()
        val seed = calendar.get(Calendar.YEAR) * 372L + calendar.get(Calendar.DAY_OF_YEAR) + 777L
        tracks.filter { it.id !in heardIds }.shuffled(kotlin.random.Random(seed)).take(20)
    }
    // Complete category mixes: one mix for EVERY artist, album, genre,
    // year and user playlist in the library (all of the group's tracks,
    // daily-seeded shuffle), displayed one shelf per category below. The
    // same song naturally appears in its artist, album, genre and year
    // mixes at once; repetition is only prevented inside a single mix
    // (see buildHomeMixes in HomeMixes.kt). Shelves are ordered by
    // relevance: groups with more tracks (albums: also play count) first,
    // years newest first.
    val homeMixes = remember(tracks, playlists, tracksById, historyEntries, homeArtistGroups) {
        val calendar = Calendar.getInstance()
        val daySeed = calendar.get(Calendar.YEAR) * 372L + calendar.get(Calendar.DAY_OF_YEAR)
        fun seededShuffle(seedPart: String): kotlin.random.Random =
            kotlin.random.Random(daySeed + seedPart.hashCode())

        // Featured artists get their own complete mix from the shared,
        // canonical identity groups used by the other Home artist paths.
        val artistCandidates = homeArtistGroups
            .sortedWith(compareByDescending<HomeArtistTrackGroup<MusicTrack>> { it.tracks.size }.thenBy { it.artistName })
            .map { group ->
                MixCandidate(
                    category = MixCategory.ARTISTA,
                    label = "Mix ${group.artistName}",
                    sourceTracks = group.tracks.shuffled(seededShuffle("artista:${group.artistName}")),
                    minTracks = 1
                )
            }
        val albumPlayCounts = historyEntries.groupingBy { entry -> tracksById[entry.trackId]?.let { ArtistNames.primaryArtistOf(it) to it.album } }.eachCount()
        val albumCandidates = tracks.groupBy { ArtistNames.primaryArtistOf(it) to it.album }.entries
            .sortedWith(
                compareByDescending<Map.Entry<Pair<String, String>, List<MusicTrack>>> {
                    albumPlayCounts[it.key] ?: 0
                }.thenByDescending { it.value.size }.thenBy { it.key.second }
            )
            .map { (artistAndAlbum, list) ->
                val (artistName, albumName) = artistAndAlbum
                MixCandidate(
                    category = MixCategory.ALBUM,
                    label = albumName,
                    subtitle = artistName,
                    sourceTracks = list.shuffled(seededShuffle("album:$artistName:$albumName")),
                    minTracks = 1
                )
            }
        val genreCandidates = tracks.groupBy { it.genre }.entries
            .sortedWith(compareByDescending<Map.Entry<String, List<MusicTrack>>> { it.value.size }.thenBy { it.key })
            .map { (genreName, list) ->
                MixCandidate(
                    category = MixCategory.GENERO,
                    label = "Mix $genreName",
                    sourceTracks = list.shuffled(seededShuffle("genero:$genreName")),
                    minTracks = 1
                )
            }
        val yearCandidates = tracks.filter { it.year > 0 }.groupBy { it.year }.entries
            .sortedByDescending { it.key }
            .map { (year, list) ->
                MixCandidate(
                    category = MixCategory.ANO,
                    label = year.toString(),
                    sourceTracks = list.shuffled(seededShuffle("ano:$year")),
                    minTracks = 1
                )
            }
        val playlistCandidates = playlists.entries.mapNotNull { (name, ids) ->
            val list = ids.mapNotNull { tracksById[it] }
            if (list.isNotEmpty()) {
                MixCandidate(
                    category = MixCategory.PLAYLIST,
                    label = "Mix $name",
                    sourceTracks = list.shuffled(seededShuffle("playlist:$name")),
                    minTracks = 1
                )
            } else {
                null
            }
        }
        buildHomeMixes(
            candidates = artistCandidates + albumCandidates + genreCandidates + yearCandidates + playlistCandidates
        )
    }

    LazyColumn(
        state = homeListState,
        modifier = modifier.fillMaxSize().background(Background),
        contentPadding = PaddingValues(start = 22.dp, end = 22.dp, top = 28.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp)
    ) {
        if (loadingProgress != null) {
            item {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color.Transparent).border(1.dp, Hairline, RoundedCornerShape(12.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Carregando sua coleção...", color = Color.White, fontSize = 12.sp)
                        Text("$loadingProgress%", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    LinearProgressIndicator(
                        progress = { loadingProgress / 100f },
                        modifier = Modifier.fillMaxWidth().height(2.dp).clip(CircleShape),
                        color = Accent,
                        trackColor = Color(0xFF343A45)
                    )
                }
            }
        }
        if (!permissionGranted && tracks.isEmpty()) {
            item {
                val homeContext = LocalContext.current
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(Color.Transparent)
                        .border(1.dp, Hairline, RoundedCornerShape(12.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Acesso à sua música", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "O Nexus Music precisa da sua permissão para ler os arquivos de áudio do aparelho. Sem isso, sua biblioteca fica vazia.",
                        color = Muted, fontSize = 12.sp
                    )
                    Button(onClick = onRequestPermission, modifier = Modifier.fillMaxWidth()) {
                        Text("Permitir acesso")
                    }
                    TextButton(
                        onClick = {
                            homeContext.startActivity(
                                Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", homeContext.packageName, null)
                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Abrir ajustes do app", color = Accent)
                    }
                }
            }
        }
        if (permissionGranted && loadingProgress == null && (libraryError != null || tracks.isEmpty())) {
            item {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(Color.Transparent)
                        .border(1.dp, Hairline, RoundedCornerShape(12.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        if (libraryError != null) "Não foi possível carregar a biblioteca"
                        else "Sua biblioteca está vazia",
                        color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        libraryError ?: "Adicione arquivos de áudio ao aparelho e atualize a coleção.",
                        color = Muted, fontSize = 12.sp
                    )
                    Button(onClick = onRetryLibrary, modifier = Modifier.fillMaxWidth()) {
                        Text(if (libraryError != null) "Tentar novamente" else "Atualizar biblioteca")
                    }
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("NEXUS MUSIC", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
                Text(greeting, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    if (tracks.isEmpty()) {
                        when {
                            !permissionGranted -> "Sua biblioteca está sem permissão de acesso"
                            loadingProgress != null -> "Sua biblioteca está carregando…"
                            libraryError != null -> "Não foi possível carregar sua biblioteca"
                            else -> "Sua biblioteca está vazia"
                        }
                    } else "$formattedTrackCount músicas na sua biblioteca",
                    color = Muted, fontSize = 12.sp
                )
            }
        }
        item {
            Box(Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it; searchDropdownOpen = true },
                    modifier = Modifier.fillMaxWidth().onFocusChanged { if (it.isFocused) searchDropdownOpen = true },
                    singleLine = true,
                    placeholder = { Text("Buscar músicas, artistas, álbuns...", color = Muted) },
                    leadingIcon = { Icon(Icons.Rounded.Search, null, tint = Muted) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = ""; searchDropdownOpen = false }) {
                                Icon(Icons.Rounded.Close, "Limpar busca", tint = Muted)
                            }
                        }
                    },
                    shape = RoundedCornerShape(18.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                        focusedBorderColor = AccentBorder, unfocusedBorderColor = Hairline,
                        focusedTextColor = Color.White, unfocusedTextColor = Color.White, cursorColor = Accent
                    )
                )
                DropdownMenu(
                    expanded = searchDropdownOpen && query.length >= 2,
                    onDismissRequest = { searchDropdownOpen = false },
                    modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                    properties = PopupProperties(focusable = false)
                ) {
                    Column(
                        Modifier.fillMaxWidth().heightIn(max = 320.dp)
                            .verticalScroll(searchScrollState).padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            if (searchLoading) "Pesquisando..." else "$totalSearchResults resultados",
                            color = Muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                        if (!searchLoading && totalSearchResults == 0) {
                            Text("Nenhum resultado encontrado para “$query”.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(8.dp))
                        }
                        matchingGroups.take(visibleSearchResults).forEach { (type, name, groupTracks) ->
                            Row(
                                Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(10.dp))
                                    .background(SurfaceDark)
                                    .clickable { searchQuery = ""; searchDropdownOpen = false; onOpenCollection(type, name) }
                                    .padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    when (type) {
                                        "Artistas" -> Icons.Rounded.Person
                                        "Álbuns" -> Icons.Rounded.Album
                                        "Gêneros" -> Icons.Rounded.Category
                                        else -> Icons.Rounded.CalendarMonth
                                    }, null, tint = Accent, modifier = Modifier.size(19.dp)
                                )
                                Column(Modifier.weight(1f).padding(horizontal = 9.dp)) {
                                    Text("$type — $name", color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${groupTracks.size} músicas", color = Muted, fontSize = 10.sp)
                                }
                                Icon(Icons.Rounded.ChevronRight, null, tint = Muted, modifier = Modifier.size(17.dp))
                            }
                        }
                        if (matchingGroups.isNotEmpty()) {
                            Text("MÚSICAS", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                        }
                        matchingTracks.take((visibleSearchResults - matchingGroups.size).coerceAtLeast(0)).forEach { track ->
                            Row(
                                Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(10.dp))
                                    .background(SurfaceDark).clickable {
                                        searchQuery = ""
                                        searchDropdownOpen = false
                                        onPlay(track, matchingTracks)
                                        onOpenCollection("Músicas", "__RELATED_SEARCH__:${track.title}")
                                    }.padding(horizontal = 9.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TrackArtwork(track, Modifier.size(36.dp), Icons.Rounded.MusicNote, maxDimension = 128)
                                Column(Modifier.weight(1f).padding(horizontal = 9.dp), verticalArrangement = Arrangement.Center) {
                                    Text(track.title, color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(track.artist, color = Muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Icon(Icons.Rounded.PlayArrow, "Reproduzir", tint = Accent, modifier = Modifier.size(18.dp))
                            }
                        }
                        matchingPlaylists.take((visibleSearchResults - matchingTracks.size - matchingGroups.size).coerceAtLeast(0)).forEach { name ->
                            Row(
                                Modifier.fillMaxWidth().height(42.dp).clip(RoundedCornerShape(10.dp))
                                    .background(SurfaceDark).clickable { searchQuery = ""; searchDropdownOpen = false; onOpenPlaylists(name) }.padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.QueueMusic, null, tint = Accent, modifier = Modifier.size(20.dp))
                                Text(name, color = Color.White, fontSize = 12.sp, modifier = Modifier.weight(1f).padding(horizontal = 9.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Icon(Icons.Rounded.ChevronRight, null, tint = Muted, modifier = Modifier.size(18.dp))
                            }
                        }
                        if (searchLoading || visibleSearchResults < totalSearchResults) {
                            Text(
                                if (searchLoading) "Atualizando resultados..." else "Role para carregar mais",
                                color = Muted, fontSize = 10.sp,
                                modifier = Modifier.fillMaxWidth().padding(8.dp)
                            )
                        }
                    }
                }
            }
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf("Tudo", "Recentes", "Mais tocadas", "Artistas", "Álbuns", "Últimas adições"), key = { it }) { chip ->
                    val chipSelected = selectedChip == chip
                    Box(
                        Modifier.clip(RoundedCornerShape(50.dp))
                            .background(if (chipSelected) AccentTint else Color.Transparent)
                            .border(1.dp, if (chipSelected) AccentBorder else Hairline, RoundedCornerShape(50.dp))
                            .clickable {
                                selectedChip = chip
                                when (chip) {
                                    "Recentes" -> onOpenPlaylists("smart:recent")
                                    "Mais tocadas" -> onOpenPlaylists("smart:most")
                                    "Últimas adições" -> onOpenPlaylists("smart:latest")
                                    "Artistas" -> onOpenCollection("Artistas", "")
                                    "Álbuns" -> onOpenCollection("Álbuns", "")
                                    else -> homeScope.launch { homeListState.animateScrollToItem(0) }
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text(chip, color = if (chipSelected) Accent else Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Escolhas rápidas", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    HomeQuickPick("Favoritas", "${favoriteIds.size} músicas", tracksById[favoriteIds.firstOrNull()], Icons.Rounded.Favorite, Modifier.weight(1f)) { onOpenPlaylists("♥ Favoritas") }
                    HomeQuickPick("Mais tocadas", "${smartMostPlayed.size} músicas", smartMostPlayed.firstOrNull(), Icons.Rounded.TrendingUp, Modifier.weight(1f)) { onOpenPlaylists("smart:most") }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    HomeQuickPick("Tocadas recentemente", "${smartRecent.size} músicas", smartRecent.firstOrNull(), Icons.Rounded.History, Modifier.weight(1f)) { onOpenPlaylists("smart:recent") }
                    HomeQuickPick("Últimas adições", "${smartLatest.size} músicas", smartLatest.firstOrNull(), Icons.Rounded.NewReleases, Modifier.weight(1f)) { onOpenPlaylists("smart:latest") }
                }
                HomeQuickPick("Mix do dia", "${mixOfTheDay.size} músicas • muda todo dia", mixOfTheDay.firstOrNull(), Icons.Rounded.AutoAwesome, Modifier.fillMaxWidth()) {
                    mixOfTheDay.firstOrNull()?.let { onPlay(it, mixOfTheDay) }
                }
            }
        }
        if (listenAgain.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Ouvir de novo", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        TextButton(onClick = { onOpenPlaylists("smart:recent") }) { Text("Ver tudo", color = Accent, fontSize = 12.sp) }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(listenAgain, key = { it.first.id }) { (track, playedAt) ->
                            Column(Modifier.width(132.dp).clickable { onPlay(track, listenAgainTracks) }) {
                                TrackArtwork(track, Modifier.fillMaxWidth().aspectRatio(1f), Icons.Rounded.MusicNote, maxDimension = 256)
                                Spacer(Modifier.height(8.dp))
                                Text(track.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(track.artist, color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(relativePlayedLabel(playedAt), color = Muted, fontSize = 10.sp)
                            }
                        }
                    }
                }
            }
        }
        if (topArtists.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Seus artistas", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        items(topArtists, key = { it.first }) { (artistName, representative) ->
                            Column(
                                Modifier.width(84.dp).clickable { onOpenCollection("Artistas", artistName) },
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Box(
                                    Modifier.size(84.dp).clip(CircleShape).background(SurfaceDark)
                                        .border(1.dp, Hairline, CircleShape)
                                ) {
                                    TrackArtwork(representative, Modifier.fillMaxSize(), Icons.Rounded.Person, maxDimension = 128)
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(artistName, color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
        if (mixOfTheDay.isNotEmpty() || notHeardMix.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Feito para você", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (mixOfTheDay.isNotEmpty()) {
                            HomeMixCard("Mix do dia", "Muda todo dia", mixOfTheDay.first(), Modifier.weight(1f)) { onPlay(mixOfTheDay.first(), mixOfTheDay) }
                        }
                        if (notHeardMix.isNotEmpty()) {
                            HomeMixCard("Não ouvidas há tempo", "Fora do seu histórico", notHeardMix.first(), Modifier.weight(1f)) { onPlay(notHeardMix.first(), notHeardMix) }
                        }
                    }
                }
            }
        }
        // One shelf per mix category, in display order: artists, albums,
        // genres, years, playlists — each with every group in the library.
        // Repetition is prevented inside each mix (see HomeMixes.kt).
        MixCategory.entries.forEach { category ->
            val categoryMixes = homeMixes.filter { it.category == category }
            if (categoryMixes.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(category.shelfTitle, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(categoryMixes, key = { "${it.subtitle}|${it.label}" }) { mix ->
                                Column(Modifier.width(140.dp).clickable {
                                    homeMixPlaybackRequest(mix.tracks)?.let { request ->
                                        onPlay(request.selectedTrack, request.sourceTracks)
                                    }
                                }) {
                                    TrackArtwork(mix.tracks.first(), Modifier.fillMaxWidth().aspectRatio(1f), Icons.Rounded.AutoAwesome, maxDimension = 256)
                                    Spacer(Modifier.height(8.dp))
                                    Text(mix.label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        if (mix.subtitle.isNotBlank()) "${mix.subtitle} • ${mix.tracks.size} faixas"
                                        else "${mix.tracks.size} faixas",
                                        color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        if (playlists.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Suas playlists", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        TextButton(onClick = { onOpenPlaylists(null) }) { Text("Ver tudo", color = Accent, fontSize = 12.sp) }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(playlists.entries.toList(), key = { it.key }) { (name, ids) ->
                            val firstTrack = ids.firstOrNull()?.let { tracksById[it] }
                            Column(Modifier.width(132.dp).clickable { onOpenPlaylists(name) }) {
                                if (firstTrack != null) {
                                    TrackArtwork(firstTrack, Modifier.fillMaxWidth().aspectRatio(1f), Icons.Rounded.QueueMusic, maxDimension = 256)
                                } else {
                                    Box(
                                        Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(16.dp)).background(AccentTint)
                                            .border(1.dp, Hairline, RoundedCornerShape(16.dp)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Rounded.QueueMusic, null, tint = Accent)
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(name, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${ids.size} músicas", color = Muted, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }
        item {
            val collectionCards = listOf(
                CollectionShelfCard("Músicas", Icons.Rounded.MusicNote, "${tracks.size} faixas", tracks.firstOrNull()) { onOpenCollection("Músicas", "") },
                CollectionShelfCard("Álbuns", Icons.Rounded.Album, "$albumCount álbuns", homeMixes.firstOrNull { it.category == MixCategory.ALBUM }?.tracks?.firstOrNull() ?: tracks.firstOrNull()) { onOpenCollection("Álbuns", "") },
                CollectionShelfCard("Artistas", Icons.Rounded.Person, "$artistCount artistas", topArtists.firstOrNull()?.second ?: tracks.firstOrNull(), circular = true) { onOpenCollection("Artistas", "") },
                CollectionShelfCard("Gêneros", Icons.Rounded.Category, "$genreCount gêneros", homeMixes.firstOrNull { it.category == MixCategory.GENERO }?.tracks?.firstOrNull() ?: tracks.firstOrNull()) { onOpenCollection("Gêneros", "") },
                CollectionShelfCard("Ano", Icons.Rounded.CalendarMonth, "$yearCount anos", homeMixes.firstOrNull { it.category == MixCategory.ANO }?.tracks?.firstOrNull() ?: tracks.firstOrNull()) { onOpenCollection("Ano", "") },
                CollectionShelfCard(
                    "Playlists", Icons.Rounded.QueueMusic, "${playlists.size} playlists",
                    playlists.values.firstNotNullOfOrNull { ids -> ids.firstNotNullOfOrNull { tracksById[it] } }
                ) { onOpenPlaylists(null) }
            )
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("SUA COLEÇÃO", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(collectionCards, key = { it.label }) { card ->
                        Column(Modifier.width(140.dp).clickable { card.onClick() }) {
                            val representative = card.representative
                            if (representative != null) {
                                if (card.circular) {
                                    Box(Modifier.fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
                                        Box(
                                            Modifier.size(84.dp).clip(CircleShape).background(SurfaceDark)
                                                .border(1.dp, Hairline, CircleShape)
                                        ) {
                                            TrackArtwork(representative, Modifier.fillMaxSize(), card.icon, maxDimension = 256)
                                        }
                                    }
                                } else {
                                    TrackArtwork(representative, Modifier.fillMaxWidth().aspectRatio(1f), card.icon, maxDimension = 256)
                                }
                            } else if (card.circular) {
                                Box(Modifier.fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
                                    Box(
                                        Modifier.size(84.dp).clip(CircleShape).background(AccentTint)
                                            .border(1.dp, Hairline, CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(card.icon, null, tint = Accent, modifier = Modifier.size(40.dp))
                                    }
                                }
                            } else {
                                Box(
                                    Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(10.dp)).background(AccentTint)
                                        .border(1.dp, Hairline, RoundedCornerShape(10.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(card.icon, null, tint = Accent, modifier = Modifier.size(40.dp))
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(card.label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(card.detail, color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("TOCANDO AGORA", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color.Transparent).border(1.dp, Hairline, RoundedCornerShape(20.dp)).padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(58.dp).clip(RoundedCornerShape(14.dp)).background(AccentTint), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.GraphicEq, null, tint = Accent, modifier = Modifier.size(30.dp))
                    }
                    Column(Modifier.weight(1f).padding(start = 13.dp)) {
                        Text(currentTrack?.title ?: "Nada tocando ainda", color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(currentTrack?.artist ?: "Escolha uma música da sua coleção", color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        item { Text("Nexus Music • Sua música, em um só lugar.", color = Muted, fontSize = 12.sp) }
    }
}

private data class CollectionShelfCard(
    val label: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val detail: String,
    val representative: MusicTrack?,
    val circular: Boolean = false,
    val onClick: () -> Unit
)

@Composable
private fun HomeQuickPick(
    label: String,
    detail: String,
    track: MusicTrack?,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Row(
        modifier.clip(RoundedCornerShape(14.dp)).background(Color.Transparent)
            .border(1.dp, Hairline, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (track != null) {
            TrackArtwork(track, Modifier.size(44.dp), icon, maxDimension = 128)
        } else {
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(AccentTint)
                    .border(1.dp, Hairline, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, null, tint = Accent, modifier = Modifier.size(20.dp))
            }
        }
        Column(Modifier.weight(1f)) {
            Text(label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun HomeMixCard(
    label: String,
    detail: String,
    track: MusicTrack,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).background(Color.Transparent)
            .border(1.dp, Hairline, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick).padding(10.dp)
    ) {
        TrackArtwork(track, Modifier.fillMaxWidth().aspectRatio(1.4f), Icons.Rounded.AutoAwesome, maxDimension = 256)
        Spacer(Modifier.height(10.dp))
        Text(label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(detail, color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun relativePlayedLabel(playedAtMs: Long): String {
    val diffMs = (System.currentTimeMillis() - playedAtMs).coerceAtLeast(0L)
    val minutes = diffMs / 60_000L
    val hours = minutes / 60L
    val days = hours / 24L
    return when {
        minutes < 1L -> "agora"
        minutes < 60L -> "há $minutes min"
        hours < 24L -> "há $hours h"
        days < 30L -> if (days == 1L) "há 1 dia" else "há $days dias"
        else -> {
            val months = days / 30L
            if (months == 1L) "há 1 mês" else "há $months meses"
        }
    }
}

@Composable
private fun CollectionScreen(
    modifier: Modifier,
    tracks: List<MusicTrack>,
    libraryLoading: Boolean,
    libraryError: String?,
    onRetryLibrary: () -> Unit,
    musicDao: MusicTrackDao,
    permissionGranted: Boolean,
    permissionDenied: Boolean,
    onRequestPermission: () -> Unit,
    onLoadGenres: () -> Unit,
    onPlay: (MusicTrack, List<MusicTrack>) -> Unit,
    favoriteIds: Set<Long>, playlists: Map<String, List<Long>>,
    onToggleFavorite: (MusicTrack) -> Unit, onAddToPlaylist: (String, MusicTrack) -> Unit,
    onEditMetadata: (MusicTrack) -> Unit,
    collectionRequest: CollectionNavigationRequest?,
    onCollectionRequestConsumed: () -> Unit,
    currentTrackId: Long?,
    isPlaying: Boolean,
    onLibraryItemDeleted: (() -> Unit)? = null,
    selectedTrackIds: Set<Long>,
    onSelectedTrackIdsChange: (Set<Long>) -> Unit,
    onLibraryModified: () -> Unit,
    drawerOpen: Boolean = false
) {
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var debouncedSearchQuery by remember { mutableStateOf("") }
    LaunchedEffect(searchQuery) {
        kotlinx.coroutines.delay(250L)
        debouncedSearchQuery = searchQuery.trim()
    }
    val context = LocalContext.current
    var trackSort by remember {
        mutableStateOf(
            TrackSort.fromStoredValue(
                context.getSharedPreferences("nexus_music_library", android.content.Context.MODE_PRIVATE).getString("sort_tracks", null)
            )
        )
    }
    fun setTrackSort(sort: TrackSort) {
        trackSort = sort
        context.getSharedPreferences("nexus_music_library", android.content.Context.MODE_PRIVATE).edit().putString("sort_tracks", sort.storedValue).apply()
        onSelectedTrackIdsChange(emptySet())
    }
    var groupSort by remember {
        mutableStateOf(
            GroupSort.fromStoredValue(
                context.getSharedPreferences("nexus_music_library", android.content.Context.MODE_PRIVATE).getString("sort_groups", null)
            )
        )
    }
    fun setGroupSort(sort: GroupSort) {
        groupSort = sort
        context.getSharedPreferences("nexus_music_library", android.content.Context.MODE_PRIVATE).edit().putString("sort_groups", sort.storedValue).apply()
        onSelectedTrackIdsChange(emptySet())
    }
    var yearGroupSort by remember {
        mutableStateOf(
            YearGroupSort.fromStoredValue(
                context.getSharedPreferences("nexus_music_library", android.content.Context.MODE_PRIVATE).getString("sort_years", null)
            )
        )
    }
    // The paged Ano root defaults to YEAR_DESC, but the unified search has
    // always been name ASC; until the user explicitly picks a year sort, the
    // search keeps NAME_ASC so neither current default changes.
    var yearGroupSortExplicit by remember {
        mutableStateOf(
            context.getSharedPreferences("nexus_music_library", android.content.Context.MODE_PRIVATE).getString("sort_years", null)
                ?.let { raw -> YearGroupSort.entries.any { it.storedValue.equals(raw.trim(), ignoreCase = true) } } == true
        )
    }
    fun setYearGroupSort(sort: YearGroupSort) {
        yearGroupSort = sort
        yearGroupSortExplicit = true
        context.getSharedPreferences("nexus_music_library", android.content.Context.MODE_PRIVATE).edit().putString("sort_years", sort.storedValue).apply()
        onSelectedTrackIdsChange(emptySet())
    }
    val effectiveYearSearchSort = if (yearGroupSortExplicit) yearGroupSort else YearGroupSort.NAME_ASC
    val musicPagingFlow = remember(debouncedSearchQuery, musicDao, trackSort) {
        Pager(
            config = PagingConfig(
                pageSize = 50,
                initialLoadSize = 50,
                prefetchDistance = 15,
                enablePlaceholders = false
            )
        ) { musicDao.searchPagingSource(debouncedSearchQuery, trackSort.ordinal) }.flow
    }
    val pagedMusic = musicPagingFlow.collectAsLazyPagingItems()
    var category by rememberSaveable { mutableStateOf("Músicas") }
    var selectedGroup by rememberSaveable { mutableStateOf<String?>(null) }
    var tracksDisplayMode by remember {
        mutableStateOf(
            if (context.getSharedPreferences("nexus_music_library", android.content.Context.MODE_PRIVATE).getString("display_mode_tracks", null) == "compacta") {
                "compacta"
            } else {
                "lista"
            }
        )
    }
    val compactTracks = tracksDisplayMode == "compacta"
    var showDisplayModeMenu by remember { mutableStateOf(false) }
    var showBulkPlaylistDialog by remember { mutableStateOf(false) }
    var showBulkMetadataDialog by remember { mutableStateOf(false) }
    var bulkMetadataTracks by remember { mutableStateOf<List<MusicTrack>>(emptyList()) }
    val selectedTracksForBatch = remember(tracks, selectedTrackIds) {
        selectBulkItems(tracks, selectedTrackIds) { it.id }
    }
    fun toggleTrackSelection(track: MusicTrack) {
        onSelectedTrackIdsChange(
            if (track.id in selectedTrackIds) selectedTrackIds - track.id else selectedTrackIds + track.id
        )
    }
    // One-shot navigation requests from Home (cards/search results). Applied
    // once and consumed, so re-entering this tab never resurrects stale
    // category/group/search, and tapping the same card always works.
    LaunchedEffect(collectionRequest) {
        val request = collectionRequest ?: return@LaunchedEffect
        val relatedQuery = request.group
            ?.takeIf { it.startsWith("__RELATED_SEARCH__:") }
            ?.removePrefix("__RELATED_SEARCH__:")
        category = request.category
        selectedGroup = request.group?.takeUnless { it.startsWith("__RELATED_SEARCH__:") }
        searchQuery = relatedQuery ?: ""
        if (request.category == "Gêneros") onLoadGenres()
        onCollectionRequestConsumed()
    }
    val groupCategories = listOf("Álbuns", "Artistas", "Gêneros", "Ano", "Pastas")
    // Group lists and the tracks inside a group come from SQL paging, like the
    // "Músicas" list already did, instead of grouping/filtering the library in memory.
    val pagedGroupsFlow = remember(category, musicDao, groupSort, yearGroupSort) {
        Pager(
            config = PagingConfig(pageSize = 50, initialLoadSize = 50, prefetchDistance = 15, enablePlaceholders = false)
        ) {
            when (category) {
                "Artistas" -> musicDao.artistGroupsPagingSource(groupSort.ordinal)
                "Gêneros" -> musicDao.genreGroupsPagingSource(groupSort.ordinal)
                "Ano" -> musicDao.yearGroupsPagingSource(yearGroupSort.ordinal)
                "Pastas" -> musicDao.folderGroupsPagingSource(groupSort.ordinal)
                // "Álbuns"; also the unused placeholder while on "Músicas".
                else -> musicDao.albumGroupsPagingSource(groupSort.ordinal)
            }
        }.flow
    }
    val pagedGroups = pagedGroupsFlow.collectAsLazyPagingItems()
    fun groupDisplayModeKey(cat: String): String = when (cat) {
        "Álbuns" -> "display_mode_albums"
        "Artistas" -> "display_mode_artists"
        "Gêneros" -> "display_mode_genres"
        "Ano" -> "display_mode_years"
        else -> "display_mode_folders"
    }
    fun defaultGroupDisplayMode(cat: String): String = when (cat) {
        "Álbuns" -> "grade"
        "Artistas" -> "bolinhas"
        else -> "lista"
    }
    fun validGroupDisplayModes(cat: String): List<String> =
        if (cat == "Artistas") listOf("lista", "grade", "compacta", "bolinhas")
        else listOf("lista", "grade", "compacta")
    var groupDisplayModes by remember {
        mutableStateOf(
            groupCategories.associateWith { cat ->
                context.getSharedPreferences("nexus_music_library", android.content.Context.MODE_PRIVATE).getString(groupDisplayModeKey(cat), null)
                    ?.takeIf { it in validGroupDisplayModes(cat) } ?: defaultGroupDisplayMode(cat)
            }
        )
    }
    fun setGroupDisplayMode(cat: String, mode: String) {
        groupDisplayModes = groupDisplayModes + (cat to mode)
        context.getSharedPreferences("nexus_music_library", android.content.Context.MODE_PRIVATE).edit().putString(groupDisplayModeKey(cat), mode).apply()
    }
    val groupDisplayMode = groupDisplayModes[category] ?: defaultGroupDisplayMode(category)
    var showGroupDisplayModeMenu by remember { mutableStateOf(false) }
    val pagedGroupTracksFlow = remember(category, selectedGroup, musicDao, trackSort) {
        Pager(
            config = PagingConfig(pageSize = 50, initialLoadSize = 50, prefetchDistance = 15, enablePlaceholders = false)
        ) {
            when (category) {
                "Álbuns" -> musicDao.albumTracksPagingSource(selectedGroup ?: "", trackSort.ordinal)
                "Artistas" -> musicDao.artistTracksPagingSource(selectedGroup ?: "", trackSort.ordinal)
                "Gêneros" -> musicDao.genreTracksPagingSource(selectedGroup ?: "", trackSort.ordinal)
                "Ano" -> musicDao.yearTracksPagingSource(selectedGroup ?: "", trackSort.ordinal)
                "Pastas" -> musicDao.folderTracksPagingSource(selectedGroup ?: "", trackSort.ordinal)
                else -> musicDao.pagingSource(trackSort.ordinal)
            }
        }.flow
    }
    val pagedGroupTracks = pagedGroupTracksFlow.collectAsLazyPagingItems()
    var visibleTrackCount by remember(category, searchQuery, selectedGroup) { mutableIntStateOf(100) }
    val libraryListState = rememberLazyListState()

    var selectionClearPrimed by remember { mutableStateOf(false) }
    LaunchedEffect(category, searchQuery, selectedGroup, trackSort, groupSort, yearGroupSort) {
        visibleTrackCount = 100
        if (selectionClearPrimed) onSelectedTrackIdsChange(emptySet())
        selectionClearPrimed = true
        libraryListState.scrollToItem(0)
    }

    BackHandler(enabled = !drawerOpen && (selectedTrackIds.isNotEmpty() || selectedGroup != null || searchQuery.isNotEmpty())) {
        when {
            selectedTrackIds.isNotEmpty() -> onSelectedTrackIdsChange(emptySet())
            selectedGroup != null -> selectedGroup = null
            else -> searchQuery = ""
        }
    }

    // Built off the main thread for the same reason as in HomeScreen.
    var searchableTracks by remember { mutableStateOf<List<Pair<MusicTrack, String>>>(emptyList()) }
    LaunchedEffect(tracks) {
        searchableTracks = withContext(Dispatchers.Default) {
            tracks.map { track -> track to "${track.title} ${track.artist} ${track.album} ${track.genre} ${track.year} ${track.folder}".lowercase() }
        }
    }
    var filteredTracks by remember { mutableStateOf(tracks) }
    fun sortedTracksBySort(list: List<MusicTrack>, sort: TrackSort): List<MusicTrack> {
        val byTitle = compareBy(String.CASE_INSENSITIVE_ORDER) { track: MusicTrack -> track.title }
        return when (sort) {
            TrackSort.TITLE_ASC -> list.sortedWith(byTitle.thenBy { it.id })
            TrackSort.TITLE_DESC -> list.sortedWith(compareByDescending(String.CASE_INSENSITIVE_ORDER) { track: MusicTrack -> track.title }.thenBy { it.id })
            TrackSort.ARTIST -> list.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { track: MusicTrack -> track.artist }.thenBy(String.CASE_INSENSITIVE_ORDER) { track: MusicTrack -> track.title }.thenBy { it.id })
            TrackSort.ALBUM -> list.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { track: MusicTrack -> track.album }.thenBy(String.CASE_INSENSITIVE_ORDER) { track: MusicTrack -> track.title }.thenBy { it.id })
            TrackSort.YEAR_DESC -> list.sortedWith(compareByDescending<MusicTrack> { it.year }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }.thenBy { it.id })
            TrackSort.YEAR_ASC -> list.sortedWith(compareBy<MusicTrack> { it.year }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }.thenBy { it.id })
            TrackSort.RECENT -> list.sortedWith(compareByDescending<MusicTrack> { it.dateAdded }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }.thenBy { it.id })
            TrackSort.OLDEST -> list.sortedWith(compareBy<MusicTrack> { it.dateAdded }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }.thenBy { it.id })
            TrackSort.DURATION_ASC -> list.sortedWith(compareBy<MusicTrack> { it.duration }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }.thenBy { it.id })
            TrackSort.DURATION_DESC -> list.sortedWith(compareByDescending<MusicTrack> { it.duration }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }.thenBy { it.id })
        }
    }
    val displayTracks = remember(filteredTracks, trackSort) {
        sortedTracksBySort(filteredTracks, trackSort)
    }

    LaunchedEffect(searchableTracks, searchQuery) {
        kotlinx.coroutines.delay(120L)
        val query = searchQuery.trim().lowercase()
        filteredTracks = withContext(Dispatchers.Default) {
            if (query.isBlank()) tracks else searchableTracks.asSequence()
                .filter { (_, searchIndex) -> searchIndex.contains(query) }
                .map { (track, _) -> track }
                .toList()
        }
    }

    val isUnifiedSearch = debouncedSearchQuery.isNotBlank()
    // Search groups come from SQL GROUP BY counts on the Room index, instead of
    // grouping the whole in-memory library on each debounced query.
    fun groupCountComparator(sort: GroupSort): Comparator<MusicGroupCount> = when (sort) {
        GroupSort.NAME_ASC -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        GroupSort.NAME_DESC -> compareByDescending(String.CASE_INSENSITIVE_ORDER) { it.name }
        GroupSort.COUNT_DESC -> compareByDescending<MusicGroupCount> { it.trackCount }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        GroupSort.COUNT_ASC -> compareBy<MusicGroupCount> { it.trackCount }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
    }
    fun yearGroupCountComparator(sort: YearGroupSort): Comparator<MusicGroupCount> = when (sort) {
        YearGroupSort.YEAR_DESC -> compareByDescending<MusicGroupCount> { it.name.toIntOrNull() ?: 0 }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        YearGroupSort.YEAR_ASC -> compareBy<MusicGroupCount> { it.name.toIntOrNull() ?: 0 }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        YearGroupSort.NAME_ASC -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        YearGroupSort.NAME_DESC -> compareByDescending(String.CASE_INSENSITIVE_ORDER) { it.name }
        YearGroupSort.COUNT_DESC -> compareByDescending<MusicGroupCount> { it.trackCount }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        YearGroupSort.COUNT_ASC -> compareBy<MusicGroupCount> { it.trackCount }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
    }
    var unifiedSearchGroups by remember { mutableStateOf<List<Triple<String, String, Int>>>(emptyList()) }
    LaunchedEffect(debouncedSearchQuery, musicDao, groupSort, effectiveYearSearchSort) {
        val query = debouncedSearchQuery.trim()
        unifiedSearchGroups = if (query.isBlank()) emptyList() else withContext(Dispatchers.IO) {
            musicDao.searchArtistGroups(query).sortedWith(groupCountComparator(groupSort)).map { Triple("Artistas", it.name, it.trackCount) } +
                musicDao.searchAlbumGroups(query).sortedWith(groupCountComparator(groupSort)).map { Triple("Álbuns", it.name, it.trackCount) } +
                musicDao.searchGenreGroups(query).sortedWith(groupCountComparator(groupSort)).map { Triple("Gêneros", it.name, it.trackCount) } +
                musicDao.searchYearGroups(query).sortedWith(yearGroupCountComparator(effectiveYearSearchSort)).map { Triple("Ano", it.name, it.trackCount) }
        }
    }
    // Tap-time source for playing from a group detail screen. The detail list
    // itself is SQL-paged; this runs once per tap, not per recomposition.
    // (Artist matching is now exact, consistent with the paged detail query.)
    fun tracksOfGroup(group: String?): List<MusicTrack> {
        if (group == null) return emptyList()
        return tracks.filter { track ->
            when (category) {
                "Álbuns" -> track.album.ifBlank { "Álbum desconhecido" } == group
                "Artistas" -> ArtistNames.containsCanonicalArtist(ArtistNames.allArtistsOf(track), group)
                "Gêneros" -> track.genre.ifBlank { "Gênero não informado" } == group
                "Ano" -> (if (track.year > 0) track.year.toString() else "Ano não informado") == group
                "Pastas" -> track.folder.ifBlank { "Pasta desconhecida" } == group
                else -> false
            }
        }
    }
    fun categoryGroupIcon() = when (category) {
        "Álbuns" -> Icons.Rounded.Album
        "Artistas" -> Icons.Rounded.Person
        "Gêneros" -> Icons.Rounded.Category
        "Ano" -> Icons.Rounded.CalendarMonth
        "Pastas" -> Icons.Rounded.FolderOpen
        else -> Icons.Rounded.LibraryMusic
    }
    // One representative per group name, built once from the already-loaded
    // library using exactly the grouping rules tracksOfGroup uses above
    // (artists via allArtistsOf, matching the track_artists detail query).
    val groupRepresentatives = remember(tracks, category) {
        when (category) {
            "Álbuns" -> tracks.groupBy { it.album.ifBlank { "Álbum desconhecido" } }.mapValues { it.value.first() }
            "Artistas" -> {
                val byArtist = linkedMapOf<String, MusicTrack>()
                for (track in tracks) {
                    for (artistName in ArtistNames.allArtistsOf(track)) byArtist.putIfAbsent(artistName, track)
                }
                byArtist
            }
            "Gêneros" -> tracks.groupBy { it.genre.ifBlank { "Gênero não informado" } }.mapValues { it.value.first() }
            "Ano" -> tracks.groupBy { if (it.year > 0) it.year.toString() else "Ano não informado" }.mapValues { it.value.first() }
            "Pastas" -> tracks.groupBy { it.folder.ifBlank { "Pasta desconhecida" } }.mapValues { it.value.first() }
            else -> emptyMap()
        }
    }
    val itemCount = when {
        category in groupCategories && selectedGroup == null -> pagedGroups.itemCount
        category in groupCategories -> pagedGroupTracks.itemCount
        else -> displayTracks.size
    }
    val activePagingRefresh = when {
        category == "Músicas" || isUnifiedSearch -> pagedMusic.loadState.refresh
        category in groupCategories && selectedGroup == null -> pagedGroups.loadState.refresh
        category in groupCategories -> pagedGroupTracks.loadState.refresh
        else -> LoadState.NotLoading(endOfPaginationReached = true)
    }
    val activePagingAppend = when {
        category == "Músicas" || isUnifiedSearch -> pagedMusic.loadState.append
        category in groupCategories && selectedGroup == null -> pagedGroups.loadState.append
        category in groupCategories -> pagedGroupTracks.loadState.append
        else -> LoadState.NotLoading(endOfPaginationReached = true)
    }
    val activePagingItemCount = when {
        category == "Músicas" || isUnifiedSearch -> pagedMusic.itemCount
        category in groupCategories && selectedGroup == null -> pagedGroups.itemCount
        category in groupCategories -> pagedGroupTracks.itemCount
        else -> displayTracks.size
    }
    val activePagingRefreshError = activePagingRefresh as? LoadState.Error
    val retryActivePaging: () -> Unit = {
        when {
            category == "Músicas" || isUnifiedSearch -> pagedMusic.retry()
            category in groupCategories && selectedGroup == null -> pagedGroups.retry()
            category in groupCategories -> pagedGroupTracks.retry()
        }
    }

    LaunchedEffect(libraryListState, visibleTrackCount, itemCount, category) {
        // Group lists/details are SQL-paged now; manual windowing remains only
        // as a fallback for non-group categories.
        if (category == "Músicas" || category in groupCategories) return@LaunchedEffect
        snapshotFlow { libraryListState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { lastVisibleIndex ->
                if (lastVisibleIndex >= visibleTrackCount - 20 && visibleTrackCount < itemCount) {
                    visibleTrackCount = (visibleTrackCount + 100).coerceAtMost(itemCount)
                }
            }
    }

    Column(modifier.fillMaxSize().background(Background).padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(22.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(category, color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    when (category) {
                        "Músicas" -> "${tracks.size} músicas"
                        "Álbuns" -> "${itemCount} álbuns"
                        "Artistas" -> "${itemCount} artistas"
                        "Gêneros" -> "${itemCount} gêneros"
                        "Ano" -> "${itemCount} anos"
                        "Pastas" -> "${itemCount} pastas"
                        else -> "${tracks.size} músicas"
                    },
                    color = Muted, fontSize = 12.sp
                )
            }
            if (selectedTrackIds.isEmpty() && searchQuery.isEmpty() && (category == "Músicas" || selectedGroup != null)) {
                Box {
                    IconButton(onClick = { showDisplayModeMenu = true }) {
                        Icon(
                            if (compactTracks) Icons.Rounded.ViewModule else Icons.Rounded.List,
                            "Modo de exibição",
                            tint = Color.White
                        )
                    }
                    DropdownMenu(expanded = showDisplayModeMenu, onDismissRequest = { showDisplayModeMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("Lista") },
                            onClick = {
                                tracksDisplayMode = "lista"
                                context.getSharedPreferences("nexus_music_library", android.content.Context.MODE_PRIVATE).edit().putString("display_mode_tracks", "lista").apply()
                                showDisplayModeMenu = false
                            },
                            trailingIcon = { if (!compactTracks) Icon(Icons.Rounded.Check, null) }
                        )
                        DropdownMenuItem(
                            text = { Text("Compacta") },
                            onClick = {
                                tracksDisplayMode = "compacta"
                                context.getSharedPreferences("nexus_music_library", android.content.Context.MODE_PRIVATE).edit().putString("display_mode_tracks", "compacta").apply()
                                showDisplayModeMenu = false
                            },
                            trailingIcon = { if (compactTracks) Icon(Icons.Rounded.Check, null) }
                        )
                    }
                }
            }
            if (selectedTrackIds.isEmpty() && searchQuery.isEmpty() && (category == "Músicas" || selectedGroup != null)) {
                SortIconButtonMenu(
                    options = listOf(
                        TrackSort.TITLE_ASC to "Título A–Z",
                        TrackSort.TITLE_DESC to "Título Z–A",
                        TrackSort.ARTIST to "Artista",
                        TrackSort.ALBUM to "Álbum",
                        TrackSort.YEAR_DESC to "Ano mais recentes",
                        TrackSort.YEAR_ASC to "Ano mais antigos",
                        TrackSort.RECENT to "Adicionados recentemente",
                        TrackSort.OLDEST to "Adicionados antigamente",
                        TrackSort.DURATION_ASC to "Duração menor→maior",
                        TrackSort.DURATION_DESC to "Duração maior→menor"
                    ),
                    current = trackSort,
                    contentDescription = "Ordenar faixas",
                    onSelected = ::setTrackSort
                )
            }
            if (selectedTrackIds.isEmpty() && searchQuery.isEmpty() && selectedGroup == null && category in groupCategories) {
                if (category == "Ano") {
                    SortIconButtonMenu(
                        options = listOf(
                            YearGroupSort.YEAR_DESC to "Ano mais recentes",
                            YearGroupSort.YEAR_ASC to "Ano mais antigos",
                            YearGroupSort.NAME_ASC to "Nome A–Z",
                            YearGroupSort.NAME_DESC to "Nome Z–A",
                            YearGroupSort.COUNT_DESC to "Quantidade maior→menor",
                            YearGroupSort.COUNT_ASC to "Quantidade menor→maior"
                        ),
                        current = yearGroupSort,
                        contentDescription = "Ordenar anos",
                        onSelected = ::setYearGroupSort
                    )
                } else {
                    SortIconButtonMenu(
                        options = listOf(
                            GroupSort.NAME_ASC to "Nome A–Z",
                            GroupSort.NAME_DESC to "Nome Z–A",
                            GroupSort.COUNT_DESC to "Quantidade maior→menor",
                            GroupSort.COUNT_ASC to "Quantidade menor→maior"
                        ),
                        current = groupSort,
                        contentDescription = "Ordenar grupos",
                        onSelected = ::setGroupSort
                    )
                }
            }
            if (selectedTrackIds.isEmpty() && searchQuery.isEmpty() && selectedGroup == null && category in groupCategories) {
                Box {
                    IconButton(onClick = { showGroupDisplayModeMenu = true }) {
                        Icon(
                            when (groupDisplayMode) {
                                "grade" -> Icons.Rounded.GridView
                                "compacta" -> Icons.Rounded.ViewModule
                                "bolinhas" -> Icons.Rounded.Circle
                                else -> Icons.Rounded.List
                            },
                            "Modo de exibição",
                            tint = Color.White
                        )
                    }
                    DropdownMenu(expanded = showGroupDisplayModeMenu, onDismissRequest = { showGroupDisplayModeMenu = false }) {
                        validGroupDisplayModes(category).forEach { mode ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        when (mode) {
                                            "grade" -> "Grade"
                                            "compacta" -> "Compacta"
                                            "bolinhas" -> "Bolinhas"
                                            else -> "Lista"
                                        }
                                    )
                                },
                                onClick = {
                                    setGroupDisplayMode(category, mode)
                                    showGroupDisplayModeMenu = false
                                },
                                trailingIcon = { if (groupDisplayMode == mode) Icon(Icons.Rounded.Check, null) }
                            )
                        }
                    }
                }
            }
            OverflowActionsMenu(actions = listOf("Atualizar coleção" to onRequestPermission))
        }
        if (selectedTrackIds.isNotEmpty()) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(AccentTint).border(1.dp, AccentBorder, RoundedCornerShape(12.dp)).padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text("${selectedTracksForBatch.size} selecionadas", color = Color.White, fontSize = 10.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        selectedTracksForBatch.filter { it.id !in favoriteIds }.forEach(onToggleFavorite)
                        onSelectedTrackIdsChange(emptySet())
                    }) { Text("Favoritar", color = Accent, fontSize = 10.sp) }
                    TextButton(onClick = { showBulkPlaylistDialog = true }) { Text("Playlist", color = Accent, fontSize = 10.sp) }
                    TextButton(onClick = {
                        selectedTracksForBatch.firstOrNull()?.let { onPlay(it, selectedTracksForBatch) }
                        onSelectedTrackIdsChange(emptySet())
                    }) { Text("Tocar", color = Accent, fontSize = 10.sp) }
                    IconButton(onClick = { onSelectedTrackIdsChange(emptySet()) }) {
                        Icon(Icons.Rounded.Close, "Cancelar seleção", tint = Color.White)
                    }
                }
                if (selectedTracksForBatch.size >= 2) {
                    TextButton(onClick = {
                        bulkMetadataTracks = selectedTracksForBatch.toList()
                        showBulkMetadataDialog = true
                    }, modifier = Modifier.align(Alignment.End)) { Text("Editar tags", color = Accent, fontSize = 11.sp) }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("Músicas", "Álbuns", "Artistas", "Gêneros", "Ano", "Pastas").forEach { item ->
                FilterChip(
                    selected = category == item,
                    onClick = {
                        if (category != item) {
                            category = item
                            selectedGroup = null
                            searchQuery = ""
                            if (item == "Gêneros") onLoadGenres()
                        }
                    },
                    label = { Text(item, fontSize = 12.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = AccentTint,
                        selectedLabelColor = Accent,
                        labelColor = Muted
                    )
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = searchQuery, onValueChange = { searchQuery = it },
            modifier = Modifier.fillMaxWidth(), singleLine = true,
            placeholder = { Text("Buscar música, artista, álbum ou gênero", color = Muted) },
            leadingIcon = { Icon(Icons.Rounded.Search, null, tint = Muted) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) IconButton(onClick = { searchQuery = "" }) {
                    Icon(Icons.Rounded.Close, "Limpar", tint = Muted)
                }
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                focusedBorderColor = AccentBorder, unfocusedBorderColor = Hairline,
                focusedTextColor = Color.White, unfocusedTextColor = Color.White, cursorColor = Accent
            )
        )
        Spacer(Modifier.height(14.dp))
        if ((libraryError != null && tracks.isNotEmpty() && !libraryLoading) ||
            (activePagingRefreshError != null && activePagingItemCount > 0)) {
            LoadErrorCard(
                activePagingRefreshError?.error?.localizedMessage ?: libraryError
                    ?: "O conteúdo da biblioteca não pôde ser atualizado.",
                if (activePagingRefreshError != null) retryActivePaging else onRetryLibrary
            )
            Spacer(Modifier.height(8.dp))
        }
        when {
            !permissionGranted -> Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.Transparent).border(1.dp, Hairline, RoundedCornerShape(18.dp)).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(Icons.Rounded.FolderOpen, null, tint = Accent, modifier = Modifier.size(36.dp))
                Spacer(Modifier.height(12.dp))
                Text("Permita o acesso às músicas", color = Color.White, fontWeight = FontWeight.Bold)
                Text(
                    if (permissionDenied) "Sem essa permissão, o Nexus Music não consegue listar seus arquivos."
                    else "O aplicativo precisa acessar seus arquivos de áudio.",
                    color = Muted, fontSize = 12.sp
                )
                Spacer(Modifier.height(12.dp))
                Button(onClick = onRequestPermission) { Text("Permitir acesso") }
            }
            libraryLoading && tracks.isEmpty() -> {
                Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Accent)
                }
            }
            libraryError != null && tracks.isEmpty() -> LoadErrorCard(libraryError, onRetryLibrary)
            activePagingRefreshError != null && activePagingItemCount == 0 -> LoadErrorCard(
                activePagingRefreshError.error.localizedMessage ?: "O conteúdo da biblioteca não pôde ser carregado.",
                retryActivePaging
            )
            (category == "Músicas" || isUnifiedSearch) && pagedMusic.loadState.refresh is LoadState.Loading -> {
                Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Accent)
                }
            }
            !isUnifiedSearch && category in groupCategories && selectedGroup == null &&
                pagedGroups.loadState.refresh is LoadState.Loading -> {
                Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Accent)
                }
            }
            !isUnifiedSearch && category in groupCategories && selectedGroup != null &&
                pagedGroupTracks.loadState.refresh is LoadState.Loading -> {
                Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Accent)
                }
            }
            tracks.isEmpty() -> Text(
                "Nenhuma música encontrada. Adicione arquivos de áudio e atualize a coleção.",
                color = Muted, fontSize = 13.sp
            )
            isUnifiedSearch && unifiedSearchGroups.isEmpty() && pagedMusic.itemCount == 0 &&
                pagedMusic.loadState.refresh !is LoadState.Loading -> Text(
                "Nenhum resultado para essa busca.",
                color = Muted, fontSize = 13.sp
            )
            !isUnifiedSearch && category == "Músicas" && pagedMusic.itemCount == 0 -> Text(
                if (searchQuery.isNotBlank()) "Nenhum resultado para essa busca."
                else "Nenhuma música encontrada.",
                color = Muted, fontSize = 13.sp
            )
            !isUnifiedSearch && itemCount == 0 -> Text(
                if (searchQuery.isNotBlank()) "Nenhum resultado para essa busca."
                else if (selectedGroup != null) "Nenhuma música encontrada neste item."
                else "Nenhum item encontrado nesta categoria.",
                color = Muted, fontSize = 13.sp
            )
            !isUnifiedSearch && category in groupCategories && selectedGroup == null && groupDisplayMode == "grade" -> {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(140.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 18.dp)
                ) {
                    items(
                        count = pagedGroups.itemCount,
                        key = pagedGroups.itemKey { "group_${category}_${it.name}" },
                        contentType = { "library_group" }
                    ) { index ->
                        pagedGroups[index]?.let { group ->
                            val name = group.name
                            val count = group.trackCount
                            Column(Modifier.fillMaxWidth().clickable { selectedGroup = name }) {
                                if (category == "Álbuns") {
                                    val representative = groupRepresentatives[name]
                                    if (representative != null) {
                                        TrackArtwork(representative, Modifier.fillMaxWidth().aspectRatio(1f), Icons.Rounded.Album, maxDimension = 256)
                                    } else {
                                        Box(
                                            Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(14.dp)).background(AccentTint).border(1.dp, Hairline, RoundedCornerShape(14.dp)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(Icons.Rounded.Album, null, tint = Accent, modifier = Modifier.size(36.dp))
                                        }
                                    }
                                } else {
                                    Box(
                                        Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(14.dp)).background(AccentTint).border(1.dp, Hairline, RoundedCornerShape(14.dp)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(categoryGroupIcon(), null, tint = Accent, modifier = Modifier.size(36.dp))
                                    }
                                }
                                Text(name, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                                Text(if (count == 1) "1 música" else "$count músicas", color = Muted, fontSize = 11.sp)
                            }
                        }
                    }
                    if (pagedGroups.loadState.append is LoadState.Loading) {
                        item(key = "group_append_loading") {
                            Box(Modifier.fillMaxWidth().padding(14.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = Accent, modifier = Modifier.size(22.dp))
                            }
                        }
                    }
                    (pagedGroups.loadState.append as? LoadState.Error)?.let { appendError ->
                        item(key = "group_append_error") {
                            LoadErrorCard(
                                appendError.error.localizedMessage ?: "Não foi possível carregar mais itens.",
                                onRetry = { pagedGroups.retry() },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
            !isUnifiedSearch && category in groupCategories && selectedGroup == null && groupDisplayMode == "bolinhas" -> {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(84.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 18.dp)
                ) {
                    items(
                        count = pagedGroups.itemCount,
                        key = pagedGroups.itemKey { "group_${category}_${it.name}" },
                        contentType = { "library_group" }
                    ) { index ->
                        pagedGroups[index]?.let { group ->
                            val name = group.name
                            val count = group.trackCount
                            val representative = groupRepresentatives[name]
                            Column(
                                Modifier.fillMaxWidth().clickable { selectedGroup = name },
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Box(
                                    Modifier.size(84.dp).clip(CircleShape)
                                        .background(if (representative != null) SurfaceDark else AccentTint)
                                        .border(1.dp, Hairline, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (representative != null) {
                                        TrackArtwork(representative, Modifier.fillMaxSize(), Icons.Rounded.Person, maxDimension = 128)
                                    } else {
                                        Icon(Icons.Rounded.Person, null, tint = Accent, modifier = Modifier.size(36.dp))
                                    }
                                }
                                Text(name, color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
                                Text(if (count == 1) "1 música" else "$count músicas", color = Muted, fontSize = 11.sp, textAlign = TextAlign.Center)
                            }
                        }
                    }
                    if (pagedGroups.loadState.append is LoadState.Loading) {
                        item(key = "group_append_loading") {
                            Box(Modifier.fillMaxWidth().padding(14.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = Accent, modifier = Modifier.size(22.dp))
                            }
                        }
                    }
                    (pagedGroups.loadState.append as? LoadState.Error)?.let { appendError ->
                        item(key = "group_append_error") {
                            LoadErrorCard(
                                appendError.error.localizedMessage ?: "Não foi possível carregar mais itens.",
                                onRetry = { pagedGroups.retry() },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
            else -> {
                LazyColumn(
                    state = libraryListState,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 18.dp)
                ) {
                    if (isUnifiedSearch) {
                        if (unifiedSearchGroups.isNotEmpty()) {
                            item(key = "unified_search_categories_header") {
                                Text(
                                    "Artistas, álbuns, gêneros e anos",
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
                                )
                            }
                            items(
                                unifiedSearchGroups,
                                key = { "unified_${it.first}_${it.second}" },
                                contentType = { "search_group" }
                            ) { result ->
                                val (type, name, trackCount) = result
                                Row(
                                    Modifier.fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Color.Transparent)
                                        .border(1.dp, Hairline, RoundedCornerShape(12.dp))
                                        .clickable {
                                            category = type
                                            selectedGroup = name
                                            searchQuery = ""
                                        }
                                        .padding(horizontal = 13.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(AccentTint),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            when (type) {
                                                "Artistas" -> Icons.Rounded.Person
                                                "Álbuns" -> Icons.Rounded.Album
                                                "Gêneros" -> Icons.Rounded.Category
                                                else -> Icons.Rounded.CalendarMonth
                                            },
                                            contentDescription = null,
                                            tint = Accent
                                        )
                                    }
                                    Column(Modifier.weight(1f).padding(horizontal = 11.dp)) {
                                        Text(name, color = Color.White, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            type + " · " + trackCount + " " + if (trackCount == 1) "música" else "músicas",
                                            color = Muted, fontSize = 11.sp
                                        )
                                    }
                                    Icon(Icons.Rounded.ChevronRight, null, tint = Muted)
                                }
                            }
                        }
                        if (pagedMusic.itemCount > 0) {
                            item(key = "unified_search_tracks_header") {
                                Text(
                                    "Músicas",
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(top = 12.dp, bottom = 2.dp)
                                )
                            }
                            items(
                                count = pagedMusic.itemCount,
                                key = pagedMusic.itemKey { "search_track_${it.id}" },
                                contentType = { "track" }
                            ) { index ->
                                pagedMusic[index]?.let { entity ->
                                    val track = MusicTrack(
                                        id = entity.id,
                                        title = entity.title,
                                        artist = entity.artist,
                                        album = entity.album,
                                        year = entity.year,
                                        genre = entity.genre,
                                        folder = entity.folder,
                                        duration = entity.duration,
                                        uri = Uri.parse(entity.uri),
                                        albumId = entity.albumId,
                                        dateAdded = entity.dateAdded
                                    )
                                    CollectionTrackRow(
                                        track, favoriteIds, playlists,
                                        { selectedTrack -> onPlay(selectedTrack, displayTracks.ifEmpty { tracks }) },
                                        onToggleFavorite, onAddToPlaylist, onEditMetadata,
                                        track.id == currentTrackId, isPlaying,
                                        selectionMode = selectedTrackIds.isNotEmpty(),
                                        isSelected = track.id in selectedTrackIds,
                                        onToggleSelection = ::toggleTrackSelection, onLibraryItemDeleted = onLibraryItemDeleted
                                    )
                                }
                            }
                            if (pagedMusic.loadState.append is LoadState.Loading) {
                                item(key = "unified_search_loading") {
                                    Box(Modifier.fillMaxWidth().padding(14.dp), contentAlignment = Alignment.Center) {
                                        CircularProgressIndicator(color = Accent, modifier = Modifier.size(22.dp))
                                    }
                                }
                            }
                        }
                    } else if (category in groupCategories && selectedGroup == null) {
                        items(
                            count = pagedGroups.itemCount,
                            key = pagedGroups.itemKey { "group_${category}_${it.name}" },
                            contentType = { "library_group" }
                        ) { index ->
                            pagedGroups[index]?.let { group ->
                            val name = group.name
                            val count = group.trackCount
                            val compactGroup = groupDisplayMode == "compacta"
                            Row(
                                Modifier.fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color.Transparent)
                                    .border(1.dp, Hairline, RoundedCornerShape(14.dp))
                                    .clickable { selectedGroup = name }
                                    .padding(horizontal = 14.dp, vertical = if (compactGroup) 8.dp else 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    Modifier.size(if (compactGroup) 32.dp else 44.dp)
                                        .clip(RoundedCornerShape(if (compactGroup) 9.dp else 11.dp))
                                        .background(AccentTint)
                                        .then(if (compactGroup) Modifier.border(1.dp, Hairline, RoundedCornerShape(9.dp)) else Modifier),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        if (compactGroup) categoryGroupIcon() else Icons.Rounded.LibraryMusic,
                                        null,
                                        tint = Accent,
                                        modifier = Modifier.size(if (compactGroup) 18.dp else 24.dp)
                                    )
                                }
                                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                    if (compactGroup) {
                                        Text(name, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    } else {
                                        Text(name, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Text(
                                        if (count == 1) "1 música" else "$count músicas",
                                        color = Muted, fontSize = if (compactGroup) 10.sp else 11.sp
                                    )
                                }
                                Icon(Icons.Rounded.ChevronRight, null, tint = Muted, modifier = Modifier.size(if (compactGroup) 20.dp else 24.dp))
                            }
                            }
                        }
                        if (pagedGroups.loadState.append is LoadState.Loading) {
                            item(key = "group_append_loading") {
                                Box(Modifier.fillMaxWidth().padding(14.dp), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(color = Accent, modifier = Modifier.size(22.dp))
                                }
                            }
                        }
                    } else if (category == "Músicas") {
                        items(
                            count = pagedMusic.itemCount,
                            key = pagedMusic.itemKey { "track_${it.id}" },
                            contentType = { "track" }
                        ) { index ->
                            pagedMusic[index]?.let { entity ->
                                val track: MusicTrack = MusicTrack(
                                    id = entity.id,
                                    title = entity.title,
                                    artist = entity.artist,
                                    album = entity.album,
                                    year = entity.year,
                                    genre = entity.genre,
                                    folder = entity.folder,
                                    duration = entity.duration,
                                    uri = Uri.parse(entity.uri),
                                    albumId = entity.albumId,
                                    dateAdded = entity.dateAdded
                                )
                                CollectionTrackRow(
                                    track, favoriteIds, playlists,
                                    { selectedTrack -> onPlay(selectedTrack, displayTracks.ifEmpty { tracks }) },
                                    onToggleFavorite, onAddToPlaylist, onEditMetadata,
                                    track.id == currentTrackId, isPlaying,
                                        selectionMode = selectedTrackIds.isNotEmpty(),
                                        isSelected = track.id in selectedTrackIds,
                                        onToggleSelection = ::toggleTrackSelection, onLibraryItemDeleted = onLibraryItemDeleted,
                                        compact = compactTracks
                                )
                            }
                        }
                        if (pagedMusic.loadState.append is LoadState.Loading) {
                            item(key = "paged_loading") {
                                Box(Modifier.fillMaxWidth().padding(14.dp), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(color = Accent, modifier = Modifier.size(22.dp))
                                }
                            }
                        }
                    } else {
                        if (category in groupCategories && selectedGroup != null) {
                            item(key = "group_detail_header") {
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconButton(onClick = { selectedGroup = null }) {
                                        Icon(Icons.Rounded.ArrowBack, "Voltar à lista", tint = Accent)
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Text(selectedGroup ?: "", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                                        Text(
                                            if (pagedGroupTracks.itemCount == 1) "1 música" else "${pagedGroupTracks.itemCount} músicas",
                                            color = Muted, fontSize = 11.sp
                                        )
                                    }
                                }
                            }
                            items(
                                count = pagedGroupTracks.itemCount,
                                key = pagedGroupTracks.itemKey { "detail_${selectedGroup}_${it.id}" },
                                contentType = { "track" }
                            ) { index ->
                                pagedGroupTracks[index]?.let { entity ->
                                val track = entity.toMusicTrack()
                                CollectionTrackRow(
                                    track, favoriteIds, playlists,
                                    { selectedTrack -> onPlay(selectedTrack, sortedTracksBySort(tracksOfGroup(selectedGroup), trackSort)) },
                                    onToggleFavorite, onAddToPlaylist, onEditMetadata,
                                    track.id == currentTrackId, isPlaying,
                                    selectionMode = selectedTrackIds.isNotEmpty(),
                                    isSelected = track.id in selectedTrackIds,
                                    onToggleSelection = ::toggleTrackSelection, onLibraryItemDeleted = onLibraryItemDeleted,
                                    compact = compactTracks
                                )
                                }
                            }
                        } else {
                            items(
                                displayTracks.take(visibleTrackCount),
                                key = { "track_${it.id}" },
                                contentType = { "track" }
                            ) { track ->
                                CollectionTrackRow(
                                    track, favoriteIds, playlists,
                                    { selectedTrack -> onPlay(selectedTrack, displayTracks) },
                                    onToggleFavorite, onAddToPlaylist, onEditMetadata,
                                    track.id == currentTrackId, isPlaying,
                                    selectionMode = selectedTrackIds.isNotEmpty(),
                                    isSelected = track.id in selectedTrackIds,
                                    onToggleSelection = ::toggleTrackSelection, onLibraryItemDeleted = onLibraryItemDeleted
                                )
                            }
                        }
                    }
                    if (category !in groupCategories && visibleTrackCount < itemCount) {
                        item(key = "load_more_indicator") {
                            Text(
                                "Carregando mais músicas…",
                                color = Muted, fontSize = 11.sp,
                                modifier = Modifier.fillMaxWidth().padding(12.dp)
                            )
                        }
                    }
                    if (category in groupCategories && selectedGroup != null &&
                        pagedGroupTracks.loadState.append is LoadState.Loading) {
                        item(key = "group_detail_append_loading") {
                            Box(Modifier.fillMaxWidth().padding(14.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = Accent, modifier = Modifier.size(22.dp))
                            }
                        }
                    }
                    (activePagingAppend as? LoadState.Error)?.let { appendError ->
                        item(key = "library_paging_append_error") {
                            LoadErrorCard(
                                appendError.error.localizedMessage ?: "Não foi possível carregar mais itens.",
                                onRetry = retryActivePaging,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
    }
    if (showBulkPlaylistDialog) {
        AlertDialog(
            onDismissRequest = { showBulkPlaylistDialog = false },
            title = { Text("Adicionar seleção à playlist") },
            text = {
                Column {
                    if (playlists.isEmpty()) Text("Crie uma playlist antes de adicionar músicas.")
                    playlists.keys.forEach { name ->
                        TextButton(onClick = {
                            selectedTracksForBatch.forEach { onAddToPlaylist(name, it) }
                            onSelectedTrackIdsChange(emptySet())
                            showBulkPlaylistDialog = false
                        }) { Text(name) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showBulkPlaylistDialog = false }) { Text("Fechar") } }
        )
    }
    if (showBulkMetadataDialog) {
        BulkMetadataEditorDialog(
            tracks = bulkMetadataTracks,
            onDismiss = {
                showBulkMetadataDialog = false
                bulkMetadataTracks = emptyList()
            },
            onLibraryModified = onLibraryModified
        )
    }
}

@Composable
private fun LoadErrorCard(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(Color.Transparent).border(1.dp, Hairline, RoundedCornerShape(12.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("Não foi possível carregar", color = Color.White, fontWeight = FontWeight.SemiBold)
        Text(message, color = Muted, fontSize = 12.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
        Button(onClick = onRetry, modifier = Modifier.fillMaxWidth()) { Text("Tentar novamente") }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CollectionTrackRow(
    track: MusicTrack, favoriteIds: Set<Long>, playlists: Map<String, List<Long>>,
    onPlay: (MusicTrack) -> Unit, onToggleFavorite: (MusicTrack) -> Unit,
    onAddToPlaylist: (String, MusicTrack) -> Unit, onEditMetadata: (MusicTrack) -> Unit,
    isCurrentTrack: Boolean = false, isPlaying: Boolean = false,
    selectionMode: Boolean = false,
    isSelected: Boolean = false,
    onToggleSelection: (MusicTrack) -> Unit = {},
    onRemoveFromQueue: (() -> Unit)? = null,
    onMoveUpInQueue: (() -> Unit)? = null,
    onMoveDownInQueue: (() -> Unit)? = null,
    onLibraryItemDeleted: (() -> Unit)? = null,
    compact: Boolean = false
) {
    var showAddDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val deleteFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            Toast.makeText(context, "Arquivo excluído. A biblioteca será atualizada.", Toast.LENGTH_SHORT).show()
            onLibraryItemDeleted?.invoke()
        }
    }
    fun deleteTrackFile() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                val request = MediaStore.createDeleteRequest(context.contentResolver, listOf(track.uri))
                deleteFileLauncher.launch(IntentSenderRequest.Builder(request.intentSender).build())
            }.onFailure {
                Toast.makeText(context, "Não foi possível excluir este arquivo.", Toast.LENGTH_SHORT).show()
            }
        } else {
            val deleted = runCatching { context.contentResolver.delete(track.uri, null, null) > 0 }.getOrDefault(false)
            Toast.makeText(context, if (deleted) "Arquivo excluído." else "Exclusão não permitida neste Android para este arquivo.", Toast.LENGTH_LONG).show()
            if (deleted) onLibraryItemDeleted?.invoke()
        }
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(if (isSelected || isCurrentTrack) AccentTint else Color.Transparent)
            .border(1.dp, if (isSelected || isCurrentTrack) AccentBorder else Hairline, RoundedCornerShape(14.dp))
            .combinedClickable(
                onClick = { if (selectionMode) onToggleSelection(track) else onPlay(track) },
                onLongClick = { onToggleSelection(track) }
            ).padding(horizontal = 12.dp, vertical = if (compact) 8.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TrackArtwork(
            track, Modifier.size(if (compact) 32.dp else 42.dp),
            if (isCurrentTrack) Icons.Rounded.GraphicEq else Icons.Rounded.MusicNote,
            maxDimension = if (compact) 96 else 128
        )
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            if (compact) {
                Text(track.title, color = if (isCurrentTrack) Accent else Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else {
                Text(track.title, color = if (isCurrentTrack) Accent else Color.White, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (isCurrentTrack) Text(if (isPlaying) "TOCANDO AGORA" else "PAUSADA", color = Accent, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            Text("${track.artist} • ${track.album}", color = Muted, fontSize = if (compact) 10.sp else 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (selectionMode) {
            Checkbox(
                checked = isSelected,
                onCheckedChange = { onToggleSelection(track) },
                colors = CheckboxDefaults.colors(checkedColor = Accent, uncheckedColor = Muted)
            )
        } else {
            Text(formatDuration(track.duration), color = Muted, fontSize = 10.sp)
        }
        OverflowActionsMenu(actions = buildList {
            add("Reproduzir agora" to { onPlay(track) })
            add("Editar metadados" to { onEditMetadata(track) })
            add((if (track.id in favoriteIds) "Remover dos favoritos" else "Adicionar aos favoritos") to { onToggleFavorite(track) })
            add("Compartilhar" to { shareTrack(context, track) })
            add("Definir como toque" to { setTrackAsRingtone(context, track) })
            add("Excluir arquivo" to { deleteTrackFile() })
            add("Adicionar à playlist" to { showAddDialog = true })
            if (!isCurrentTrack) {
                onRemoveFromQueue?.let { add("Remover da fila" to it) }
                onMoveUpInQueue?.let { add("Mover para cima" to it) }
                onMoveDownInQueue?.let { add("Mover para baixo" to it) }
            }
        })
        if (showAddDialog) AlertDialog(
            onDismissRequest = { showAddDialog = false }, title = { Text("Adicionar à playlist") },
            text = { Column { if (playlists.isEmpty()) Text("Crie uma playlist na aba Playlists primeiro."); playlists.keys.forEach { name -> TextButton(onClick = { onAddToPlaylist(name, track); showAddDialog = false }) { Text(name) } } } },
            confirmButton = { TextButton(onClick = { showAddDialog = false }) { Text("Fechar") } }
        )
    }
}

@Composable
private fun SaveQueueAsPlaylistDialog(
    initialName: String,
    onConfirm: (String) -> Boolean,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var name by remember { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Salvar como playlist") },
        text = { OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text("Nome da playlist") }) },
        confirmButton = {
            TextButton(onClick = {
                if (onConfirm(name)) {
                    onDismiss()
                } else Toast.makeText(context, when {
                    name.isBlank() -> "Digite um nome para a playlist."
                    isReservedPlaylistName(name.trim()) -> "Esse nome é reservado."
                    else -> "Já existe uma playlist com esse nome."
                }, Toast.LENGTH_SHORT).show()
            }) { Text("Salvar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

@Composable
private fun QueueScreen(
    modifier: Modifier,
    queueTracks: List<MusicTrack>,
    favoriteIds: Set<Long>,
    playlists: Map<String, List<Long>>,
    onPlay: (MusicTrack) -> Unit,
    onToggleFavorite: (MusicTrack) -> Unit,
    onAddToPlaylist: (String, MusicTrack) -> Unit,
    onEditMetadata: (MusicTrack) -> Unit,
    currentTrackId: Long?,
    isPlaying: Boolean,
    onRemoveFromQueue: ((Int) -> Unit)? = null,
    onMoveInQueue: ((Int, Int) -> Unit)? = null,
    onMoveToIndex: ((Int, Int) -> Unit)? = null,
    onKeepOnlyCurrent: (() -> Unit)? = null,
    onLibraryItemDeleted: (() -> Unit)? = null,
    queueSaveTracks: List<MusicTrack> = emptyList(),
    onSaveQueueAsPlaylist: ((String, List<Long>) -> Boolean)? = null
) {
    val context = LocalContext.current
    var showSaveQueueDialog by remember { mutableStateOf(false) }
    var saveQueueName by remember { mutableStateOf("") }
    val queueListState = rememberLazyListState()
    var dragIndex by remember { mutableStateOf<Int?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    val currentQueueIndex = queueTracks.indexOfFirst { it.id == currentTrackId }
    LaunchedEffect(currentTrackId, queueTracks) {
        val currentIndex = queueTracks.indexOfFirst { it.id == currentTrackId }
        if (currentIndex >= 0) queueListState.animateScrollToItem(currentIndex)
    }
    Column(modifier.fillMaxSize().background(Background).padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(18.dp))
        Text("Fila de reprodução", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
        Text("${queueTracks.size} músicas na sequência", color = Muted, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (onKeepOnlyCurrent != null && currentQueueIndex in queueTracks.indices && queueTracks.size > 1) {
                TextButton(onClick = onKeepOnlyCurrent) { Text("Manter só a atual") }
            }
            if (onSaveQueueAsPlaylist != null && queueSaveTracks.isNotEmpty()) {
                TextButton(onClick = {
                    saveQueueName = suggestedQueuePlaylistName(playlists.keys)
                    showSaveQueueDialog = true
                }) { Text("Salvar como playlist") }
            }
        }
        Spacer(Modifier.height(14.dp))
        if (queueTracks.isEmpty()) {
            EmptySection("Fila vazia", "Toque em uma música da coleção para iniciar a reprodução.")
        } else {
            LazyColumn(state = queueListState, verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 18.dp)) {
                itemsIndexed(queueTracks, key = { index, track -> "queue_${index}_${track.id}" }, contentType = { _, _ -> "track" }) { index, track ->
                    Box(
                        Modifier.fillMaxWidth()
                            .zIndex(if (dragIndex == index) 1f else 0f)
                            .graphicsLayer { translationY = if (dragIndex == index) dragOffsetY else 0f }
                            .then(
                                if (onMoveToIndex != null) Modifier.pointerInput(index) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = {
                                            dragIndex = index
                                            dragOffsetY = 0f
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            dragOffsetY += dragAmount.y
                                        },
                                        onDragEnd = {
                                            val fromIndex = dragIndex
                                            if (fromIndex != null) {
                                                val visibleItems = queueListState.layoutInfo.visibleItemsInfo
                                                val draggedItem = visibleItems.firstOrNull { it.index == fromIndex }
                                                val targetIndex = draggedItem?.let { dragged ->
                                                    val draggedCenter = dragged.offset + dragged.size / 2f + dragOffsetY
                                                    visibleItems.minByOrNull {
                                                        kotlin.math.abs((it.offset + it.size / 2f) - draggedCenter)
                                                    }?.index
                                                }
                                                if (targetIndex != null && targetIndex in queueTracks.indices && targetIndex != fromIndex) {
                                                    onMoveToIndex.invoke(fromIndex, targetIndex)
                                                }
                                            }
                                            dragIndex = null
                                            dragOffsetY = 0f
                                        },
                                        onDragCancel = {
                                            dragIndex = null
                                            dragOffsetY = 0f
                                        }
                                    )
                                } else Modifier
                            )
                    ) {
                        CollectionTrackRow(
                            track, favoriteIds, playlists, onPlay, onToggleFavorite, onAddToPlaylist, onEditMetadata, track.id == currentTrackId, isPlaying,
                            onRemoveFromQueue = if (index == currentQueueIndex) null else onRemoveFromQueue?.let { callback -> { callback(index) } },
                            onMoveUpInQueue = if (index == currentQueueIndex) null else onMoveInQueue?.let { callback -> { callback(index, -1) } },
                            onMoveDownInQueue = if (index == currentQueueIndex) null else onMoveInQueue?.let { callback -> { callback(index, 1) } },
                            onLibraryItemDeleted = onLibraryItemDeleted
                        )
                    }
                }
            }
        }
    }
    if (showSaveQueueDialog && onSaveQueueAsPlaylist != null) {
        SaveQueueAsPlaylistDialog(
            initialName = saveQueueName,
            onConfirm = { name -> onSaveQueueAsPlaylist(name, queueSaveTracks.map { it.id }) },
            onDismiss = { showSaveQueueDialog = false }
        )
    }
}

@Composable
private fun EqualizerScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val preferences = remember(context) {
        context.getSharedPreferences("nexus_music_equalizer", android.content.Context.MODE_PRIVATE)
    }
    val audioSessionId = PlaybackAudioSession.sessionId.intValue
    // Temporary effect used only to query bands/frequencies for this editor
    // screen; playback application is owned by MusicPlaybackService.
    val equalizer = remember(audioSessionId) {
        if (audioSessionId > 0) runCatching {
            android.media.audiofx.Equalizer(0, audioSessionId)
        }.getOrNull() else null
    }
    val bandCount = equalizer?.numberOfBands?.toInt() ?: 0
    val bandRange = equalizer?.bandLevelRange
    val minLevel = bandRange?.getOrNull(0)?.toFloat() ?: -1500f
    val maxLevel = bandRange?.getOrNull(1)?.toFloat() ?: 1500f
    var enabled by remember {
        mutableStateOf(preferences.getBoolean("enabled", false))
    }
    var levels by remember(bandCount) {
        mutableStateOf(List(bandCount) { index ->
            val storedLevel = preferences.getFloat("band_$index", Float.NaN)
            if (!storedLevel.isNaN()) storedLevel
            else runCatching { equalizer?.getBandLevel(index.toShort())?.toFloat() ?: 0f }.getOrDefault(0f)
        })
    }

    val profileScope = rememberCoroutineScope()
    var profileMessage by remember { mutableStateOf<String?>(null) }
    val autoEqProfileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) profileScope.launch {
            val raw = runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        ?: error("Não foi possível abrir o arquivo.")
                }
            }.getOrElse {
                profileMessage = "Falha ao ler o perfil: ${it.message}"
                return@launch
            }
            val profile = AutoEqProfileParser.parse(raw)
            if (profile == null) {
                profileMessage = "Formato não reconhecido. Importe um arquivo AutoEQ GraphicEQ ou APO com filtros PK."
            } else if (equalizer == null || bandCount == 0) {
                profileMessage = "Inicie uma música para conectar o equalizador do aparelho."
            } else {
                val frequencies = List(bandCount) { index ->
                    runCatching { equalizer.getCenterFreq(index.toShort()).toDouble() / 1000.0 }.getOrDefault(1000.0)
                }
                levels = AutoEqProfileParser.gainsForFrequencies(profile, frequencies)
                    .map { it.coerceIn(minLevel, maxLevel) }
                enabled = true
                profileMessage = "Perfil ${profile.name} aplicado às ${bandCount} bandas disponíveis. A adaptação depende do equalizador do aparelho."
            }
        }
    }

    LaunchedEffect(enabled) {
        preferences.edit().putBoolean("enabled", enabled).apply()
    }
    LaunchedEffect(levels) {
        if (levels.isNotEmpty()) {
            preferences.edit().also { editor ->
                levels.forEachIndexed { index, level -> editor.putFloat("band_$index", level) }
            }.apply()
        }
    }

    DisposableEffect(equalizer) {
        onDispose { runCatching { equalizer?.release() } }
    }

    val presets = listOf("Personalizado", "Normal", "Bass boost", "Treble boost", "Vocal")
    Column(modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(16.dp)) {
        Text("Equalizador", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text("Ajuste as frequências de áudio disponíveis no aparelho", color = Muted, fontSize = 12.sp)
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = { autoEqProfileLauncher.launch(arrayOf("text/plain", "application/octet-stream")) },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Importar perfil AutoEQ") }
        profileMessage?.let { Text(it, color = Muted, fontSize = 11.sp) }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Equalizador", color = Color.White, fontWeight = FontWeight.SemiBold)
                Text(
                    when {
                        audioSessionId <= 0 -> "Inicie uma música para conectar o equalizador"
                        equalizer == null -> "Equalizador não disponível neste dispositivo"
                        else -> "$bandCount bandas conectadas ao player"
                    },
                    color = Muted,
                    fontSize = 11.sp
                )
            }
            Switch(checked = enabled && equalizer != null, onCheckedChange = { enabled = it }, enabled = equalizer != null)
        }
        if (equalizer != null && bandCount > 0) {
            Spacer(Modifier.height(14.dp))
            Text("Predefinições", color = Color.White, fontWeight = FontWeight.SemiBold)
            androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(presets) { preset ->
                    AssistChip(onClick = {
                        // "Personalizado" é o perfil atual editado pelo usuário: não aplica nem zera bandas.
                        if (preset != "Personalizado") levels = List(bandCount) { index ->
                            val position = if (bandCount <= 1) 0f else index.toFloat() / (bandCount - 1)
                            val value = when (preset) {
                                "Bass boost" -> 700f - position * 1100f
                                "Treble boost" -> -300f + position * 1100f
                                "Vocal" -> 350f - kotlin.math.abs(position - 0.5f) * 700f
                                else -> 0f
                            }
                            value.coerceIn(minLevel, maxLevel)
                        }
                    }, label = { Text(preset) })
                }
            }
            Spacer(Modifier.height(20.dp))
            repeat(bandCount) { index ->
                val centerHz = runCatching { equalizer.getCenterFreq(index.toShort()) / 1000 }.getOrDefault(0)
                val frequencyLabel = if (centerHz >= 1000) "${centerHz / 1000f} kHz" else "$centerHz Hz"
                val value = levels.getOrElse(index) { 0f }.coerceIn(minLevel, maxLevel)
                Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(frequencyLabel, color = Color.White, fontSize = 12.sp)
                        Text("${"%.1f".format(value / 100f)} dB", color = Muted, fontSize = 11.sp)
                    }
                    Slider(value = value, onValueChange = { newValue ->
                        levels = levels.toMutableList().also { it[index] = newValue }
                    }, valueRange = minLevel..maxLevel,
                        colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent))
                }
            }
        } else {
            Spacer(Modifier.height(16.dp))
            Text(
                if (audioSessionId <= 0) "Aguardando a sessão de áudio do player."
                else "O aparelho não disponibilizou bandas de equalização para esta sessão.",
                color = Muted,
                fontSize = 13.sp
            )
        }
        Text("As bandas, frequências e limites são lidos do equalizador disponível no Android.", color = Muted, fontSize = 11.sp)
    }
}

@Composable
private fun ThinProgressSlider(
    position: Long,
    duration: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    accent: Color = Accent
) {
    val safeDuration = duration.coerceAtLeast(1L)
    val progress = (position.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    BoxWithConstraints(
        modifier = modifier.fillMaxWidth().height(24.dp)
            .pointerInput(safeDuration) {
                fun seekAt(x: Float) {
                    val fraction = (x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                    onSeek((safeDuration * fraction).toLong())
                }
                detectTapGestures { seekAt(it.x) }
            }
            .pointerInput(safeDuration) {
                fun seekAt(x: Float) {
                    val fraction = (x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                    onSeek((safeDuration * fraction).toLong())
                }
                detectDragGestures(
                    onDragStart = { seekAt(it.x) },
                    onDrag = { change, _ ->
                        change.consume()
                        seekAt(change.position.x)
                    }
                )
            },
        contentAlignment = Alignment.CenterStart
    ) {
        Box(Modifier.fillMaxWidth().height(2.dp).clip(CircleShape).background(Color(0xFF343A43)))
        Box(Modifier.fillMaxWidth(progress).height(2.dp).clip(CircleShape).background(accent))
        Box(
            Modifier.offset(x = (maxWidth * progress - 3.dp).coerceIn(0.dp, (maxWidth - 6.dp).coerceAtLeast(0.dp)))
                .size(6.dp).clip(CircleShape).background(accent)
        )
    }
}

@Composable
private fun FullPlayerScreen(
    track: MusicTrack,
    playing: Boolean,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    position: Long,
    onClose: () -> Unit,
    onPlayPause: () -> Unit,
    onSeek: (Long) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    shuffleEnabled: Boolean,
    repeatMode: String,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onOpenQueue: () -> Unit,
    playbackSpeed: Float,
    onCycleSpeed: () -> Unit,
    onOpenLyrics: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenSpatialAudio: () -> Unit,
    onOpenCrossfade: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    replayGainEnabled: Boolean,
    onToggleReplayGain: () -> Unit,
    nextTrackLabel: String? = null,
    onSaveQueueAsPlaylist: ((String, List<Long>) -> Boolean)? = null,
    saveQueueIds: List<Long> = emptyList(),
    saveQueueSuggestedName: String = "Fila atual"
) {
    val duration = track.duration.coerceAtLeast(1L)
    val context = LocalContext.current
    val coverAccent = rememberCoverAccent(track, 256)
    var showTrackInfo by remember { mutableStateOf(false) }
    var showSaveQueueDialog by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
            .background(Background).padding(horizontal = 24.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Rounded.KeyboardArrowDown, "Fechar player", tint = Color.White) }
            Spacer(Modifier.weight(1f))
            Text("TOCANDO AGORA", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onOpenQueue) {
                Icon(Icons.Rounded.QueueMusic, contentDescription = "Abrir fila", tint = Accent)
            }
            OverflowActionsMenu(
                actions = buildList {
                    add((if (isFavorite) "Remover dos favoritos" else "Adicionar aos favoritos") to onToggleFavorite)
                    add("Compartilhar" to { shareTrack(context, track) })
                    add("Definir como toque" to { setTrackAsRingtone(context, track) })
                    add("Informações" to { showTrackInfo = true })
                    if (onSaveQueueAsPlaylist != null && saveQueueIds.isNotEmpty()) {
                        add("Salvar como playlist" to { showSaveQueueDialog = true })
                    }
                    add("Letras sincronizadas" to onOpenLyrics)
                    add("Equalizador" to onOpenEqualizer)
                    add("Áudio espacial" to onOpenSpatialAudio)
                    add("Crossfade" to onOpenCrossfade)
                    add("Velocidade: ${playbackSpeed}x" to onCycleSpeed)
                    add("Temporizador de desligamento" to onOpenSleepTimer)
                    add((if (replayGainEnabled) "Desativar normalização de volume" else "Ativar ReplayGain") to onToggleReplayGain)
                    add("Fechar player" to onClose)
                }
            )
        }
        Spacer(Modifier.weight(0.6f))
        TrackArtwork(track, Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(28.dp)), Icons.Rounded.Album)
        Spacer(Modifier.weight(0.7f))
        Column(Modifier.fillMaxWidth()) {
            Text(track.title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artist, color = Muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(24.dp))
        ThinProgressSlider(
            position = position,
            duration = duration,
            onSeek = onSeek,
            accent = coverAccent
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatDuration(position), color = Muted, fontSize = 11.sp)
            Text(formatDuration(track.duration), color = Muted, fontSize = 11.sp)
        }
        Spacer(Modifier.height(22.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onToggleShuffle) {
                Icon(
                    Icons.Rounded.Shuffle,
                    if (shuffleEnabled) "Aleatório ligado" else "Aleatório desligado",
                    tint = if (shuffleEnabled) Accent else Muted,
                    modifier = Modifier.size(23.dp)
                )
            }
            IconButton(onClick = onPrevious) { Icon(Icons.Rounded.SkipPrevious, "Anterior", tint = Color.White, modifier = Modifier.size(34.dp)) }
            IconButton(
                onClick = onPlayPause,
                modifier = Modifier.size(68.dp).clip(CircleShape).background(coverAccent)
            ) {
                Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (playing) "Pausar" else "Reproduzir", tint = if (coverAccent.luminance() > 0.5f) Color(0xFF10130B) else Color.White, modifier = Modifier.size(38.dp))
            }
            IconButton(onClick = onNext) { Icon(Icons.Rounded.SkipNext, "Próxima", tint = Color.White, modifier = Modifier.size(34.dp)) }
            IconButton(onClick = onCycleRepeat) {
                Icon(
                    if (repeatMode == "one") Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                    contentDescription = when (repeatMode) { "all" -> "Repetir lista"; "one" -> "Repetir música"; else -> "Repetição desligada" },
                    tint = if (repeatMode == "off") Muted else Accent,
                    modifier = Modifier.size(23.dp)
                )
            }
        }
        if (nextTrackLabel != null) {
            Spacer(Modifier.height(10.dp))
            Text("Próxima: $nextTrackLabel", color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.weight(0.8f))
    }
    if (showSaveQueueDialog && onSaveQueueAsPlaylist != null) {
        SaveQueueAsPlaylistDialog(
            initialName = saveQueueSuggestedName,
            onConfirm = { name -> onSaveQueueAsPlaylist(name, saveQueueIds) },
            onDismiss = { showSaveQueueDialog = false }
        )
    }
    if (showTrackInfo) {
        AlertDialog(
            onDismissRequest = { showTrackInfo = false },
            title = { Text("Informações") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Título: ${track.title}")
                    Text("Artista: ${track.artist}")
                    Text("Álbum: ${track.album}")
                    Text("Gênero: ${track.genre}")
                    Text("Ano: ${if (track.year > 0) track.year.toString() else "—"}")
                    Text("Duração: ${formatDuration(track.duration)}")
                    Text("Pasta: ${track.folder}")
                    Text("Uri: ${track.uri}", maxLines = 4)
                }
            },
            confirmButton = {
                TextButton(onClick = { showTrackInfo = false }) { Text("Fechar") }
            }
        )
    }
}

@Composable
private fun MiniPlayer(
    track: MusicTrack, playing: Boolean, isFavorite: Boolean,
    position: Long,
    onToggleFavorite: () -> Unit, onPlayPause: () -> Unit,
    onNext: () -> Unit, onPrevious: () -> Unit,
    shuffleEnabled: Boolean, onToggleShuffle: () -> Unit, onSeek: (Long) -> Unit,
    onOpen: () -> Unit
) {
    val coverAccent = rememberCoverAccent(track, 128)
    Column(Modifier.fillMaxWidth().background(Background).clickable(onClick = onOpen)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TrackArtwork(track, Modifier.size(38.dp).clip(RoundedCornerShape(7.dp)), Icons.Rounded.MusicNote, maxDimension = 128)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(track.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(track.artist, color = Muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = onToggleShuffle) {
                Icon(
                    Icons.Rounded.Shuffle,
                    if (shuffleEnabled) "Aleatório ligado" else "Aleatório desligado",
                    tint = if (shuffleEnabled) Accent else Muted
                )
            }
            IconButton(onClick = onPrevious) {
                Icon(Icons.Rounded.SkipPrevious, "Anterior", tint = Color.White)
            }
            IconButton(onClick = onPlayPause) {
                Icon(
                    if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    if (playing) "Pausar ${track.title}" else "Reproduzir ${track.title}",
                    tint = Accent
                )
            }
            IconButton(onClick = onNext) {
                Icon(Icons.Rounded.SkipNext, "Próxima faixa", tint = Color.White)
            }
            OverflowActionsMenu(
                actions = listOf(
                    "Abrir player" to onOpen,
                    (if (isFavorite) "Remover dos favoritos" else "Adicionar aos favoritos") to onToggleFavorite
                )
            )
        }
        ThinProgressSlider(
            position = position,
            duration = track.duration,
            onSeek = onSeek,
            modifier = Modifier.semantics { contentDescription = "Barra de progresso" },
            accent = coverAccent
        )
    }
}

@Composable
private fun OverflowActionsMenu(actions: List<Pair<String, () -> Unit>>) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.Rounded.MoreVert, contentDescription = "Mais opções", tint = Color.White)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            actions.forEach { (label, action) ->
                DropdownMenuItem(
                    text = { Text(label) },
                    onClick = { expanded = false; action() }
                )
            }
        }
    }
}

private fun formatDuration(durationMs: Long): String {
    val totalSeconds = durationMs / 1000
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}

@Composable
private fun EmptySection(title: String, subtitle: String) {
    Column(
        Modifier.fillMaxSize().background(Background).padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.Rounded.LibraryMusic, null, tint = Accent, modifier = Modifier.size(48.dp))
        Spacer(Modifier.height(18.dp))
        Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(subtitle, color = Muted, fontSize = 13.sp)
    }
}
