package com.nexus.music

import android.Manifest
import android.content.ContentUris
import android.content.ComponentName
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.snapshotFlow
import kotlin.math.abs
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import java.util.concurrent.Executor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private val Background = Color(0xFF0B0D12)
private val SurfaceDark = Color(0xFF171A22)
private val Accent = Color(0xFFB6F36B)
private val Muted = Color(0xFF9298A5)

data class MusicTrack(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val year: Int,
    val genre: String,
    val folder: String,
    val duration: Long,
    val uri: Uri
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { NexusMusicApp() }
    }
}

@Composable
private fun NexusMusicApp() {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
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
    var tracks by remember { mutableStateOf(emptyList<MusicTrack>()) }
    var genresLoaded by remember { mutableStateOf(false) }
    var currentTrack by remember { mutableStateOf<MusicTrack?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var showFullPlayer by rememberSaveable { mutableStateOf(false) }
    var playbackPosition by remember { mutableLongStateOf(0L) }
    var favoriteIds by remember { mutableStateOf(loadSavedIds(context, "favorites")) }
    var playlists by remember { mutableStateOf(loadSavedPlaylists(context)) }
    var openedPlaylist by rememberSaveable { mutableStateOf<String?>(null) }
    var trackToEditUri by remember { mutableStateOf<Uri?>(null) }

    BackHandler(enabled = showFullPlayer || openedPlaylist != null) {
        if (showFullPlayer) showFullPlayer = false else openedPlaylist = null
    }
    var permissionGranted by remember {
        mutableStateOf(hasAudioPermission(context))
    }
    var permissionDenied by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        permissionGranted = granted
        permissionDenied = !granted
        if (granted) coroutineScope.launch {
            tracks = emptyList()
            genresLoaded = false
            loadLocalMusicInBatches(context) { batch -> tracks = tracks + batch }
        }
    }

    fun requestAudioPermission() {
        if (hasAudioPermission(context)) {
            permissionGranted = true
            coroutineScope.launch {
                tracks = emptyList()
                genresLoaded = false
                loadLocalMusicInBatches(context) { batch -> tracks = tracks + batch }
            }
        } else {
            permissionLauncher.launch(audioPermission())
        }
    }

    LaunchedEffect(Unit) {
        if (permissionGranted) {
            tracks = emptyList()
            loadLocalMusicInBatches(context) { batch -> tracks = tracks + batch }
        } else permissionLauncher.launch(audioPermission())
    }

    LaunchedEffect(player) {
        val activePlayer = player
        while (activePlayer != null) {
            if (activePlayer.isPlaying) {
                playbackPosition = activePlayer.currentPosition.coerceAtLeast(0L)
            }
            kotlinx.coroutines.delay(if (activePlayer.isPlaying) 500L else 1000L)
        }
    }

    DisposableEffect(player) {
        val activePlayer = player
        if (activePlayer == null) {
            onDispose { }
        } else {
            val listener = object : Player.Listener {
                override fun onIsPlayingChanged(playing: Boolean) {
                    isPlaying = playing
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
                    track.copy(genre = genreMap[track.id] ?: "Gênero não informado")
                }
            }
        }
    }

    fun toggleFavorite(track: MusicTrack) {
        favoriteIds = if (track.id in favoriteIds) favoriteIds - track.id else favoriteIds + track.id
        saveIds(context, "favorites", favoriteIds)
    }

    fun addToPlaylist(name: String, track: MusicTrack) {
        playlists = playlists + (name to ((playlists[name] ?: emptySet()) + track.id))
        savePlaylists(context, playlists)
    }

    fun createPlaylist(name: String) {
        val cleanName = name.trim()
        if (cleanName.isNotEmpty() && cleanName !in playlists) {
            playlists = playlists + (cleanName to emptySet())
            savePlaylists(context, playlists)
        }
    }

    fun renamePlaylist(oldName: String, newName: String) {
        val clean = newName.trim()
        if (clean.isNotEmpty() && oldName in playlists && (clean == oldName || clean !in playlists)) {
            playlists = playlists - oldName + (clean to (playlists[oldName] ?: emptySet()))
            savePlaylists(context, playlists)
            if (openedPlaylist == oldName) openedPlaylist = clean
        }
    }

    fun deletePlaylist(name: String) {
        playlists = playlists - name
        savePlaylists(context, playlists)
        if (openedPlaylist == name) openedPlaylist = null
    }

    fun removeFromPlaylist(name: String, track: MusicTrack) {
        playlists = playlists + (name to ((playlists[name] ?: emptySet()) - track.id))
        savePlaylists(context, playlists)
    }

    fun playTrack(track: MusicTrack) {
        currentTrack = track
        player?.let { controller ->
            val queue = tracks.ifEmpty { listOf(track) }
            val startIndex = queue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
            controller.setMediaItems(queue.map { MediaItem.fromUri(it.uri) }, startIndex, 0L)
            controller.prepare()
            controller.play()
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(
        background = Background, surface = SurfaceDark, primary = Accent,
        onPrimary = Color(0xFF10130B), onBackground = Color.White,
        onSurface = Color.White
    )) {
        Scaffold(
            containerColor = Background,
            bottomBar = {
                if (!showFullPlayer) Column {
                    currentTrack?.let { track ->
                        MiniPlayer(
                            track = track,
                            playing = isPlaying,
                            onPlayPause = {
                                if (player?.isPlaying == true) player?.pause() else player?.play()
                            },
                            isFavorite = track.id in favoriteIds,
                            onToggleFavorite = { toggleFavorite(track) },
                            onNext = {
                                val index = tracks.indexOfFirst { it.id == track.id }
                                if (index >= 0 && index + 1 < tracks.size) playTrack(tracks[index + 1])
                            },
                            onOpen = { showFullPlayer = true }
                        )
                    }
                    NavigationBar(containerColor = Color(0xFF11141B), contentColor = Muted) {
                        listOf("Início", "Biblioteca", "Playlists", "Editor").forEach { tab ->
                            val icon = when (tab) {
                                "Início" -> Icons.Rounded.Home
                                "Biblioteca" -> Icons.Rounded.LibraryMusic
                                "Playlists" -> Icons.Rounded.QueueMusic
                                else -> Icons.Rounded.Edit
                            }
                            NavigationBarItem(
                                selected = selectedTab == tab,
                                onClick = {
                                    selectedTab = tab
                                    if (tab == "Biblioteca" && !permissionGranted) requestAudioPermission()
                                },
                                icon = { Icon(icon, contentDescription = tab) },
                                label = { Text(tab, fontSize = 10.sp) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = Accent, selectedTextColor = Accent,
                                    indicatorColor = Color(0xFF293322), unselectedIconColor = Muted,
                                    unselectedTextColor = Muted
                                )
                            )
                        }
                    }
                }
            }
        ) { padding ->
            if (showFullPlayer && currentTrack != null) {
                FullPlayerScreen(
                    track = currentTrack!!,
                    playing = isPlaying,
                    position = playbackPosition,
                    onClose = { showFullPlayer = false },
                    onPlayPause = { if (player?.isPlaying == true) player?.pause() else player?.play() },
                    onSeek = { position -> player?.seekTo(position); playbackPosition = position },
                    onPrevious = {
                        val index = tracks.indexOfFirst { it.id == currentTrack!!.id }
                        if (index > 0) playTrack(tracks[index - 1])
                    },
                    onNext = {
                        val index = tracks.indexOfFirst { it.id == currentTrack!!.id }
                        if (index >= 0 && index + 1 < tracks.size) playTrack(tracks[index + 1])
                    },
                    isFavorite = currentTrack!!.id in favoriteIds,
                    onToggleFavorite = { toggleFavorite(currentTrack!!) }
                )
            } else when (selectedTab) {
                "Início" -> HomeScreen(
                    modifier = Modifier.padding(padding),
                    trackCount = tracks.size,
                    currentTrack = currentTrack,
                    onOpenLibrary = { selectedTab = "Biblioteca"; if (!permissionGranted) requestAudioPermission() }
                )
                "Biblioteca" -> LibraryScreen(
                    modifier = Modifier.padding(padding),
                    tracks = tracks,
                    onLoadGenres = ::loadGenresIfNeeded,
                    permissionGranted = permissionGranted,
                    permissionDenied = permissionDenied,
                    onRequestPermission = ::requestAudioPermission,
                    onPlay = ::playTrack,
                    favoriteIds = favoriteIds,
                    playlists = playlists,
                    onOpenPlaylists = { selectedTab = "Playlists" },
                    onToggleFavorite = ::toggleFavorite,
                    onAddToPlaylist = ::addToPlaylist,
                    onEditMetadata = { track -> trackToEditUri = track.uri; selectedTab = "Editor" }
                )
                "Playlists" -> PlaylistScreen(
                    modifier = Modifier.padding(padding),
                    tracks = tracks, favoriteIds = favoriteIds, playlists = playlists,
                    openedPlaylist = openedPlaylist, onOpenPlaylist = { openedPlaylist = it },
                    onBack = { openedPlaylist = null }, onCreatePlaylist = ::createPlaylist,
                    onPlay = ::playTrack, onToggleFavorite = ::toggleFavorite,
                    onRenamePlaylist = ::renamePlaylist, onDeletePlaylist = ::deletePlaylist,
                    onRemoveFromPlaylist = ::removeFromPlaylist,
                    onEditMetadata = { track -> trackToEditUri = track.uri; selectedTab = "Editor" }
                )
                else -> MetadataEditorScreen(
                    modifier = Modifier.padding(padding),
                    initialUri = trackToEditUri,
                    onInitialUriConsumed = { trackToEditUri = null }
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

private fun loadSavedPlaylists(context: android.content.Context): Map<String, Set<Long>> {
    val raw = context.getSharedPreferences("nexus_music_library", android.content.Context.MODE_PRIVATE).getString("playlists", null) ?: return emptyMap()
    return runCatching {
        val json = JSONObject(raw)
        json.keys().asSequence().associateWith { name ->
            val array = json.getJSONArray(name)
            (0 until array.length()).mapNotNull { array.optLong(it).takeIf { id -> id > 0L } }.toSet()
        }
    }.getOrDefault(emptyMap())
}

private fun savePlaylists(context: android.content.Context, playlists: Map<String, Set<Long>>) {
    val json = JSONObject()
    playlists.forEach { (name, ids) ->
        val array = JSONArray()
        ids.forEach { id -> array.put(id) }
        json.put(name, array)
    }
    context.getSharedPreferences("nexus_music_library", android.content.Context.MODE_PRIVATE).edit().putString("playlists", json.toString()).apply()
}

@Composable
private fun PlaylistScreen(
    modifier: Modifier = Modifier,
    tracks: List<MusicTrack>, favoriteIds: Set<Long>, playlists: Map<String, Set<Long>>,
    openedPlaylist: String?, onOpenPlaylist: (String?) -> Unit, onBack: () -> Unit,
    onCreatePlaylist: (String) -> Unit, onPlay: (MusicTrack) -> Unit,
    onToggleFavorite: (MusicTrack) -> Unit,
    onEditMetadata: (MusicTrack) -> Unit,
    onRenamePlaylist: (String, String) -> Unit,
    onDeletePlaylist: (String) -> Unit,
    onRemoveFromPlaylist: (String, MusicTrack) -> Unit
) {
    var showCreate by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var renamingPlaylist by remember { mutableStateOf<String?>(null) }
    var renameValue by remember { mutableStateOf("") }
    var deleteCandidate by remember { mutableStateOf<String?>(null) }
    val isFavorites = openedPlaylist == "♥ Favoritas"
    val selectedIds = if (isFavorites) favoriteIds else if (openedPlaylist != null) playlists[openedPlaylist] ?: emptySet() else emptySet()
    val selectedTracks = tracks.filter { it.id in selectedIds }
    var visiblePlaylistTracks by remember(openedPlaylist) { mutableIntStateOf(100) }
    val playlistListState = rememberLazyListState()
    LaunchedEffect(openedPlaylist) {
        visiblePlaylistTracks = 100
        playlistListState.scrollToItem(0)
    }
    LaunchedEffect(playlistListState, visiblePlaylistTracks, selectedTracks.size) {
        snapshotFlow { playlistListState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { lastVisibleIndex ->
                if (lastVisibleIndex >= visiblePlaylistTracks - 20 && visiblePlaylistTracks < selectedTracks.size) {
                    visiblePlaylistTracks = (visiblePlaylistTracks + 100).coerceAtMost(selectedTracks.size)
                }
            }
    }
    Column(modifier.fillMaxSize().background(Background).padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(24.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (openedPlaylist != null) IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, "Voltar", tint = Color.White) }
            Column(Modifier.weight(1f)) {
                Text(if (openedPlaylist == null) "Suas playlists" else openedPlaylist, color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                Text(if (openedPlaylist == null) "Organize suas músicas" else "${selectedTracks.size} músicas", color = Muted, fontSize = 12.sp)
            }
            if (openedPlaylist == null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OverflowActionsMenu(actions = listOf("Criar playlist" to { showCreate = true }))
                    IconButton(onClick = { showCreate = true }) { Icon(Icons.Rounded.Add, "Criar playlist", tint = Accent) }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        if (openedPlaylist == null) {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item { PlaylistRow("♥ Favoritas", favoriteIds.size, true, onClick = { onOpenPlaylist("♥ Favoritas") }) }
                items(playlists.keys.toList()) { name ->
                    PlaylistRow(
                        name, playlists[name]?.size ?: 0, false,
                        onClick = { onOpenPlaylist(name) },
                        onRename = { renameValue = name; renamingPlaylist = name },
                        onDelete = { deleteCandidate = name }
                    )
                }
                if (playlists.isEmpty()) item { Text("Toque em + para criar sua primeira playlist.", color = Muted, fontSize = 13.sp) }
            }
        } else if (selectedTracks.isEmpty()) {
            Text("Esta playlist ainda não tem músicas. Abra a Biblioteca e use o botão de adicionar em uma faixa.", color = Muted, fontSize = 13.sp)
        } else {
            LazyColumn(
                state = playlistListState,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(selectedTracks.take(visiblePlaylistTracks), key = { it.id }) { track ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(SurfaceDark).clickable { onPlay(track) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.MusicNote, null, tint = Accent)
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(track.title, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(track.artist, color = Muted, fontSize = 11.sp)
                        }
                        OverflowActionsMenu(
                            actions = buildList {
                                add("Reproduzir agora" to { onPlay(track) })
                                add("Editar metadados" to { onEditMetadata(track) })
                                if (isFavorites) add("Remover dos favoritos" to { onToggleFavorite(track) })
                                else add("Remover desta playlist" to { onRemoveFromPlaylist(openedPlaylist!!, track) })
                            }
                        )
                    }
                }
                if (visiblePlaylistTracks < selectedTracks.size) {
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
        confirmButton = { TextButton(onClick = { onRenamePlaylist(renamingPlaylist!!, renameValue); renamingPlaylist = null }) { Text("Salvar") } },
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
        confirmButton = { TextButton(onClick = { onCreatePlaylist(newName); newName = ""; showCreate = false }) { Text("Criar") } },
        dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Cancelar") } }
    )
}

@Composable
private fun PlaylistRow(
    name: String, count: Int, favorite: Boolean, onClick: () -> Unit,
    onRename: () -> Unit = {}, onDelete: () -> Unit = {}
) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(SurfaceDark).padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable(onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (favorite) Icons.Rounded.Favorite else Icons.Rounded.QueueMusic, null, tint = Accent)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(name, color = Color.White, fontWeight = FontWeight.SemiBold)
                Text("$count músicas", color = Muted, fontSize = 11.sp)
            }
            Icon(Icons.Rounded.ChevronRight, null, tint = Muted)
        }
        if (!favorite) OverflowActionsMenu(
            actions = listOf("Abrir playlist" to onClick, "Renomear" to onRename, "Excluir playlist" to onDelete)
        )
    }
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

private suspend fun loadLocalMusicInBatches(
    context: android.content.Context,
    onBatchLoaded: (List<MusicTrack>) -> Unit
) {
    val batchSize = 300
    var offset = 0
    while (true) {
        val batch = withContext(Dispatchers.IO) {
            loadLocalMusic(context, offset, batchSize)
        }
        if (batch.isEmpty()) break
        onBatchLoaded(batch)
        offset += batch.size
        if (batch.size < batchSize) break
    }
}

private fun loadLocalMusic(
    context: android.content.Context,
    offset: Int = 0,
    limit: Int = 300
): List<MusicTrack> {
    val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    val projection = arrayOf(
        MediaStore.Audio.Media._ID,
        MediaStore.Audio.Media.TITLE,
        MediaStore.Audio.Media.ARTIST,
        MediaStore.Audio.Media.ALBUM,
        MediaStore.Audio.Media.DURATION,
        MediaStore.Audio.Media.YEAR,
        MediaStore.Audio.Media.DATA
    )
    val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
    val result = mutableListOf<MusicTrack>()
    val cursor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val queryArgs = Bundle().apply {
            putString(
                android.content.ContentResolver.QUERY_ARG_SQL_SELECTION,
                selection
            )
            putInt(android.content.ContentResolver.QUERY_ARG_LIMIT, limit)
            putInt(android.content.ContentResolver.QUERY_ARG_OFFSET, offset)
            putStringArray(
                android.content.ContentResolver.QUERY_ARG_SORT_COLUMNS,
                arrayOf(MediaStore.Audio.Media.TITLE)
            )
            putInt(
                android.content.ContentResolver.QUERY_ARG_SORT_DIRECTION,
                android.content.ContentResolver.QUERY_SORT_DIRECTION_ASCENDING
            )
        }
        context.contentResolver.query(collection, projection, queryArgs, null)
    } else {
        context.contentResolver.query(
            collection, projection, selection, null,
            "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
        )
    }
    cursor?.use {
        val idColumn = it.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
        val titleColumn = it.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
        val artistColumn = it.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
        val albumColumn = it.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
        val durationColumn = it.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
        val yearColumn = it.getColumnIndexOrThrow(MediaStore.Audio.Media.YEAR)
        val dataColumn = it.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
        var skipped = 0
        while (it.moveToNext()) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O && skipped++ < offset) continue
            if (result.size >= limit) break
            val id = it.getLong(idColumn)
            result += MusicTrack(
                id = id,
                title = it.getString(titleColumn) ?: "Faixa sem título",
                artist = it.getString(artistColumn)?.takeUnless { value -> value == "<unknown>" } ?: "Artista desconhecido",
                album = it.getString(albumColumn)?.takeUnless { value -> value == "<unknown>" } ?: "Álbum desconhecido",
                year = it.getInt(yearColumn),
                genre = "Gênero não informado",
                folder = it.getString(dataColumn)?.substringBeforeLast("/", "Pasta desconhecida")?.substringAfterLast("/") ?: "Pasta desconhecida",
                duration = it.getLong(durationColumn),
                uri = ContentUris.withAppendedId(collection, id)
            )
        }
    }
    return result
}

@Composable
private fun HomeScreen(
    modifier: Modifier = Modifier,
    trackCount: Int,
    currentTrack: MusicTrack?,
    onOpenLibrary: () -> Unit
) {
    LazyColumn(
        modifier = modifier.fillMaxSize().background(Background),
        contentPadding = PaddingValues(start = 22.dp, end = 22.dp, top = 28.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("NEXUS", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
                    Text("MUSIC", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp)
                }
                Box(Modifier.size(44.dp).clip(CircleShape).background(SurfaceDark), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Headphones, null, tint = Accent)
                }
            }
        }
        item {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(SurfaceDark)
                    .clickable(onClick = onOpenLibrary).padding(15.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Search, null, tint = Muted)
                Spacer(Modifier.width(10.dp))
                Text("Abrir sua biblioteca musical", color = Muted, fontSize = 13.sp)
                Spacer(Modifier.weight(1f))
                Icon(Icons.Rounded.ChevronRight, null, tint = Muted)
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("SUA COLEÇÃO", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    QuickCard("Músicas", Icons.Rounded.MusicNote, "$trackCount faixas", Modifier.weight(1f), onOpenLibrary)
                    QuickCard("Álbuns", Icons.Rounded.Album, "Biblioteca", Modifier.weight(1f), onOpenLibrary)
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("TOCANDO AGORA", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(SurfaceDark).padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(58.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF293322)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.GraphicEq, null, tint = Accent, modifier = Modifier.size(30.dp))
                    }
                    Column(Modifier.weight(1f).padding(start = 13.dp)) {
                        Text(currentTrack?.title ?: "Nada tocando ainda", color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(currentTrack?.artist ?: "Escolha uma música da biblioteca", color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        item {
            Text("Nexus Music • Sua música, em um só lugar.", color = Muted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun QuickCard(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    detail: String,
    modifier: Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).background(SurfaceDark).clickable(onClick = onClick).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(icon, null, tint = Accent, modifier = Modifier.size(23.dp))
        Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Text(detail, color = Muted, fontSize = 10.sp)
    }
}

@Composable
private fun rememberFastHorizontalFling(): FlingBehavior {
    val decay = rememberSplineBasedDecay<Float>()
    return remember(decay) {
        object : FlingBehavior {
            override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
                var previousValue = 0f
                AnimationState(initialValue = 0f, initialVelocity = initialVelocity * 1.4f)
                    .animateDecay(decay) {
                        val delta = value - previousValue
                        val consumed = scrollBy(delta)
                        previousValue = value
                        if (abs(delta - consumed) > 0.5f) cancelAnimation()
                    }
                return 0f
            }
        }
    }
}

@Composable
private fun LibraryScreen(
    modifier: Modifier,
    tracks: List<MusicTrack>,
    permissionGranted: Boolean,
    permissionDenied: Boolean,
    onRequestPermission: () -> Unit,
    onLoadGenres: () -> Unit,
    onPlay: (MusicTrack) -> Unit,
    favoriteIds: Set<Long>, playlists: Map<String, Set<Long>>,
    onToggleFavorite: (MusicTrack) -> Unit, onAddToPlaylist: (String, MusicTrack) -> Unit,
    onEditMetadata: (MusicTrack) -> Unit,
    onOpenPlaylists: () -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("Músicas") }
    var visibleTrackCount by remember(category, searchQuery) { mutableIntStateOf(100) }
    val libraryListState = rememberLazyListState()
    val fastHorizontalFling = rememberFastHorizontalFling()

    LaunchedEffect(category, searchQuery) {
        visibleTrackCount = 100
        libraryListState.scrollToItem(0)
    }
    var filteredTracks by remember { mutableStateOf(tracks) }
    LaunchedEffect(libraryListState, visibleTrackCount, filteredTracks.size) {
        snapshotFlow { libraryListState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { lastVisibleIndex ->
                if (lastVisibleIndex >= visibleTrackCount - 20 && visibleTrackCount < filteredTracks.size) {
                    visibleTrackCount = (visibleTrackCount + 100).coerceAtMost(filteredTracks.size)
                }
            }
    }
    val categories = listOf("Músicas", "Álbuns", "Artistas", "Pastas", "Gêneros", "Ano", "Fila", "Playlists", "Equalizador")
    LaunchedEffect(tracks, searchQuery) {
        kotlinx.coroutines.delay(120L)
        val query = searchQuery.trim()
        filteredTracks = withContext(Dispatchers.Default) {
            if (query.isBlank()) tracks else tracks.filter {
                it.title.contains(query, ignoreCase = true) ||
                    it.artist.contains(query, ignoreCase = true) ||
                    it.album.contains(query, ignoreCase = true) ||
                    it.folder.contains(query, ignoreCase = true) ||
                    it.genre.contains(query, ignoreCase = true) ||
                    it.year.toString().contains(query)
            }
        }
    }
    var groupedTracks by remember { mutableStateOf<Map<String, List<MusicTrack>>>(emptyMap()) }
    LaunchedEffect(category, filteredTracks) {
        groupedTracks = withContext(Dispatchers.Default) {
            when (category) {
                "Álbuns" -> filteredTracks.groupBy { it.album.ifBlank { "Álbum desconhecido" } }.toSortedMap()
                "Artistas" -> filteredTracks.groupBy { it.artist.ifBlank { "Artista desconhecido" } }.toSortedMap()
                "Pastas" -> filteredTracks.groupBy { it.folder.ifBlank { "Pasta desconhecida" } }.toSortedMap()
                "Gêneros" -> filteredTracks.groupBy { it.genre.ifBlank { "Gênero não informado" } }.toSortedMap()
                "Ano" -> filteredTracks.groupBy { if (it.year > 0) it.year.toString() else "Ano não informado" }
                    .toSortedMap(compareByDescending { it.toIntOrNull() ?: Int.MIN_VALUE })
                else -> emptyMap()
            }
        }
    }
    Column(modifier.fillMaxSize().background(Background).padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(22.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Sua biblioteca", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                Text("${tracks.size} músicas no dispositivo", color = Muted, fontSize = 12.sp)
            }
            OverflowActionsMenu(actions = listOf("Atualizar biblioteca" to onRequestPermission))
        }
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = searchQuery, onValueChange = { searchQuery = it },
            modifier = Modifier.fillMaxWidth(), singleLine = true,
            placeholder = { Text("Buscar música, artista, álbum ou pasta", color = Muted) },
            leadingIcon = { Icon(Icons.Rounded.Search, null, tint = Muted) },
            trailingIcon = { if (searchQuery.isNotEmpty()) IconButton(onClick = { searchQuery = "" }) { Icon(Icons.Rounded.Close, "Limpar", tint = Muted) } },
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Accent, unfocusedBorderColor = Color(0xFF343A46), focusedTextColor = Color.White, unfocusedTextColor = Color.White, cursorColor = Accent)
        )
        Spacer(Modifier.height(10.dp))
        androidx.compose.foundation.lazy.LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(vertical = 4.dp),
            flingBehavior = fastHorizontalFling
        ) {
            items(categories) { item ->
                FilterChip(
                    selected = category == item,
                    onClick = {
                        category = item
                        if (item == "Playlists") onOpenPlaylists()
                        if (item == "Gêneros") onLoadGenres()
                    },
                    label = { Text(item, fontSize = 12.sp) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Color(0xFF293322), selectedLabelColor = Accent, labelColor = Muted)
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        when {
            category == "Equalizador" -> EqualizerScreen(Modifier.fillMaxSize())
            category == "Playlists" -> {
                Text("Suas listas de reprodução", color = Color.White, fontWeight = FontWeight.SemiBold)
                Text("Abra a seção Playlists na navegação inferior para criar, organizar e editar suas listas.", color = Muted, fontSize = 12.sp)
            }
            !permissionGranted -> Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(SurfaceDark).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(Icons.Rounded.FolderOpen, null, tint = Accent, modifier = Modifier.size(36.dp))
                Spacer(Modifier.height(12.dp))
                Text("Permita o acesso às músicas", color = Color.White, fontWeight = FontWeight.Bold)
                Text(if (permissionDenied) "Sem essa permissão, o Nexus Music não consegue listar seus arquivos." else "O aplicativo precisa acessar seus arquivos de áudio.", color = Muted, fontSize = 12.sp)
                Spacer(Modifier.height(12.dp))
                Button(onClick = onRequestPermission) { Text("Permitir acesso") }
            }
            tracks.isEmpty() -> Text("Nenhuma música encontrada. Adicione arquivos de áudio e atualize a biblioteca.", color = Muted, fontSize = 13.sp)
            filteredTracks.isEmpty() -> Text("Nenhum resultado para essa busca.", color = Muted, fontSize = 13.sp)
            else -> {
                val grouped = groupedTracks
                LazyColumn(
                    state = libraryListState,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 18.dp)
                ) {
                    if (category in listOf("Álbuns", "Artistas", "Pastas", "Gêneros", "Ano")) {
                        var remaining = visibleTrackCount
                        grouped.forEach { (groupName, groupTracks) ->
                            val pageTracks = groupTracks.take(remaining)
                            if (pageTracks.isNotEmpty()) {
                                item(key = "header_$groupName") {
                                    Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(groupName, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                            Text("${groupTracks.size} faixas", color = Muted, fontSize = 11.sp)
                                        }
                                        if (category == "Álbuns" || category == "Artistas") Icon(Icons.Rounded.LibraryMusic, null, tint = Accent)
                                    }
                                }
                                items(pageTracks, key = { "$groupName-${it.id}" }) { track ->
                                    LibraryTrackRow(track, favoriteIds, playlists, onPlay, onToggleFavorite, onAddToPlaylist, onEditMetadata)
                                }
                                remaining -= pageTracks.size
                            }
                        }
                    } else {
                        items(filteredTracks.take(visibleTrackCount), key = { it.id }) { track ->
                            LibraryTrackRow(track, favoriteIds, playlists, onPlay, onToggleFavorite, onAddToPlaylist, onEditMetadata)
                        }
                    }
                    if (visibleTrackCount < filteredTracks.size) {
                        item(key = "load_more_indicator") {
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
    }
}

@Composable
private fun LibraryTrackRow(
    track: MusicTrack, favoriteIds: Set<Long>, playlists: Map<String, Set<Long>>,
    onPlay: (MusicTrack) -> Unit, onToggleFavorite: (MusicTrack) -> Unit,
    onAddToPlaylist: (String, MusicTrack) -> Unit, onEditMetadata: (MusicTrack) -> Unit
) {
    var showAddDialog by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(SurfaceDark)
            .clickable { onPlay(track) }.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(42.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF293322)), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.MusicNote, null, tint = Accent)
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(track.title, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${track.artist} • ${track.album}", color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(formatDuration(track.duration), color = Muted, fontSize = 10.sp)
        OverflowActionsMenu(actions = listOf(
            "Reproduzir agora" to { onPlay(track) },
            "Editar metadados" to { onEditMetadata(track) },
            (if (track.id in favoriteIds) "Remover dos favoritos" else "Adicionar aos favoritos") to { onToggleFavorite(track) },
            "Adicionar à playlist" to { showAddDialog = true }
        ))
        if (showAddDialog) AlertDialog(
            onDismissRequest = { showAddDialog = false }, title = { Text("Adicionar à playlist") },
            text = { Column { if (playlists.isEmpty()) Text("Crie uma playlist na aba Playlists primeiro."); playlists.keys.forEach { name -> TextButton(onClick = { onAddToPlaylist(name, track); showAddDialog = false }) { Text(name) } } } },
            confirmButton = { TextButton(onClick = { showAddDialog = false }) { Text("Fechar") } }
        )
    }
}

@Composable
private fun EqualizerScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var enabled by rememberSaveable { mutableStateOf(false) }
    var levels by remember { mutableStateOf(List(5) { 0f }) }
    var presets by remember { mutableStateOf(listOf("Personalizado", "Normal", "Bass boost", "Treble boost", "Vocal")) }
    val equalizer = remember {
        runCatching { android.media.audiofx.Equalizer(0, 0) }.getOrNull()
    }
    DisposableEffect(equalizer) {
        onDispose { runCatching { equalizer?.release() } }
    }
    Column(modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(8.dp)) {
        Text("Equalizador", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text("Ajuste o som da reprodução", color = Muted, fontSize = 12.sp)
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Equalizador", color = Color.White, fontWeight = FontWeight.SemiBold)
                Text(if (equalizer == null) "Não disponível neste dispositivo" else "Processamento de áudio do Android", color = Muted, fontSize = 11.sp)
            }
            Switch(checked = enabled && equalizer != null, onCheckedChange = {
                enabled = it
                runCatching { equalizer?.enabled = it }
            }, enabled = equalizer != null)
        }
        Spacer(Modifier.height(14.dp))
        Text("Predefinições", color = Color.White, fontWeight = FontWeight.SemiBold)
        androidx.compose.foundation.lazy.LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            flingBehavior = rememberFastHorizontalFling()
        ) {
            items(presets) { preset ->
                AssistChip(onClick = {
                    val values = when (preset) {
                        "Bass boost" -> listOf(800f, 500f, 0f, -200f, -300f)
                        "Treble boost" -> listOf(-300f, -100f, 100f, 500f, 800f)
                        "Vocal" -> listOf(-200f, 200f, 500f, 300f, -100f)
                        else -> List(5) { 0f }
                    }
                    levels = values
                    runCatching {
                        val eq = equalizer
                        if (eq != null) for (i in 0 until minOf(eq.numberOfBands.toInt(), 5)) eq.setBandLevel(i.toShort(), values[i].toInt().coerceIn(eq.bandLevelRange[0].toInt(), eq.bandLevelRange[1].toInt()).toShort())
                    }
                }, label = { Text(preset) })
            }
        }
        Spacer(Modifier.height(20.dp))
        val labels = listOf("60 Hz", "230 Hz", "910 Hz", "3,6 kHz", "14 kHz")
        labels.forEachIndexed { index, label ->
            Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(label, color = Color.White, fontSize = 12.sp)
                    Text("${levels[index].toInt()} dB", color = Muted, fontSize = 11.sp)
                }
                Slider(
                    value = levels[index], onValueChange = { value ->
                        levels = levels.toMutableList().also { it[index] = value }
                        runCatching {
                            val eq = equalizer
                            if (enabled && eq != null && index < eq.numberOfBands) {
                                val range = eq.bandLevelRange
                                eq.setBandLevel(index.toShort(), value.toInt().coerceIn(range[0].toInt(), range[1].toInt()).toShort())
                            }
                        }
                    }, valueRange = -1000f..1000f,
                    colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent)
                )
            }
        }
        Text("A disponibilidade do processamento depende do suporte de áudio do aparelho.", color = Muted, fontSize = 11.sp)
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
    onNext: () -> Unit
) {
    val duration = track.duration.coerceAtLeast(1L)
    Column(
        Modifier.fillMaxSize().background(Background).padding(horizontal = 24.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Rounded.KeyboardArrowDown, "Fechar player", tint = Color.White) }
            Spacer(Modifier.weight(1f))
            Text("TOCANDO AGORA", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            Spacer(Modifier.weight(1f))
            OverflowActionsMenu(
                actions = listOf(
                    (if (isFavorite) "Remover dos favoritos" else "Adicionar aos favoritos") to onToggleFavorite,
                    "Fechar player" to onClose
                )
            )
        }
        Spacer(Modifier.weight(0.6f))
        Box(
            Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(28.dp))
                .background(Color(0xFF202A1B)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.Album, null, tint = Accent, modifier = Modifier.fillMaxSize(0.42f))
        }
        Spacer(Modifier.weight(0.7f))
        Column(Modifier.fillMaxWidth()) {
            Text(track.title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artist, color = Muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(24.dp))
        Slider(
            value = position.coerceIn(0L, duration).toFloat(),
            onValueChange = { onSeek(it.toLong()) },
            valueRange = 0f..duration.toFloat(),
            colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent, inactiveTrackColor = Color(0xFF3A414D))
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatDuration(position), color = Muted, fontSize = 11.sp)
            Text(formatDuration(track.duration), color = Muted, fontSize = 11.sp)
        }
        Spacer(Modifier.height(22.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onPrevious) { Icon(Icons.Rounded.SkipPrevious, "Anterior", tint = Color.White, modifier = Modifier.size(34.dp)) }
            IconButton(
                onClick = onPlayPause,
                modifier = Modifier.size(68.dp).clip(CircleShape).background(Accent)
            ) {
                Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Reproduzir ou pausar", tint = Color(0xFF10130B), modifier = Modifier.size(38.dp))
            }
            IconButton(onClick = onNext) { Icon(Icons.Rounded.SkipNext, "Próxima", tint = Color.White, modifier = Modifier.size(34.dp)) }
        }
        Spacer(Modifier.weight(0.8f))
    }
}

@Composable
private fun MiniPlayer(
    track: MusicTrack, playing: Boolean, isFavorite: Boolean,
    onToggleFavorite: () -> Unit, onPlayPause: () -> Unit,
    onNext: () -> Unit, onOpen: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().background(Color(0xFF202630)).clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.MusicNote, null, tint = Accent)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(track.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artist, color = Muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = onPlayPause) {
            Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = Accent)
        }
        IconButton(onClick = onNext) {
            Icon(Icons.Rounded.SkipNext, null, tint = Color.White)
        }
        OverflowActionsMenu(
            actions = listOf(
                "Abrir player" to onOpen,
                (if (isFavorite) "Remover dos favoritos" else "Adicionar aos favoritos") to onToggleFavorite
            )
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
