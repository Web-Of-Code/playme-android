package com.beyondvision.playme

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class Tab(val label: Int) {
    Songs(R.string.tab_songs), Albums(R.string.tab_albums), Artists(R.string.tab_artists), Playlists(R.string.tab_playlists)
}

/** What the detail view shows: an album or an artist, by key, so it survives a rescan and rotation. */
private const val ALBUM = "album"
private const val ARTIST = "artist"
private const val PLAYLIST = "playlist"

@Composable
fun LibraryScreen() {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(LibraryRepository.hasPermission(context)) }
    var denied by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        denied = !ok
        if (ok) LibraryRepository.start()
    }
    // Access granted in system settings while the app was in the background.
    if (!granted && LibraryRepository.hasPermission(context)) granted = true

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (granted) Library()
        else PermissionScreen(
            denied = denied,
            onAllow = { launcher.launch(LibraryRepository.permission) },
            onSettings = {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                )
            },
        )
    }
}

@Composable
private fun PermissionScreen(denied: Boolean, onAllow: () -> Unit, onSettings: () -> Unit) {
    val activity = LocalContext.current as? Activity
    // After a second "Don't allow" Android stops showing the prompt: send the user to settings instead.
    val blocked = denied && activity?.shouldShowRequestPermissionRationale(LibraryRepository.permission) == false
    Message(
        title = stringResource(R.string.permission_title),
        body = stringResource(if (denied) R.string.permission_denied else R.string.permission_body),
    ) {
        if (blocked) Button(onClick = onSettings) { Text(stringResource(R.string.permission_settings)) }
        else {
            Button(onClick = onAllow) { Text(stringResource(R.string.permission_allow)) }
            if (denied) OutlinedButton(onClick = onSettings) { Text(stringResource(R.string.permission_settings)) }
        }
    }
}

@Composable
internal fun Message(title: String, body: String, fill: Boolean = true, actions: @Composable () -> Unit = {}) {
    Column(
        (if (fill) Modifier.fillMaxSize() else Modifier.fillMaxWidth()).padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(PlayIcons.LibraryMusic, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(56.dp))
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text(
            body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(max = 420.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { actions() }
    }
}

@Composable
private fun Library() {
    val repo = LibraryRepository
    val contents = repo.contents
    var tab by rememberSaveable { mutableStateOf(Tab.Songs) }
    var query by rememberSaveable { mutableStateOf("") }
    var detailKind by rememberSaveable { mutableStateOf<String?>(null) }
    var detailKey by rememberSaveable { mutableStateOf<String?>(null) }
    val snackbar = remember { SnackbarHostState() }
    var showPlayer by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    val failedText = stringResource(R.string.play_failed)
    val scope = rememberCoroutineScope()
    val notify = { text: String ->
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(text)
        }
        Unit
    }

    // Playlists matched against the library, sorted by name.
    val book = PlaylistStore.book
    val playlists = remember(book, contents) {
        val byPath = contents.tracks.associateBy { it.path.lowercase() }
        PlaylistRules.sorted(book).map { PlaylistRules.resolve(it, byPath, contents.byId) }
    }
    var addTarget by remember { mutableStateOf<List<Track>?>(null) }
    var nameRequest by remember { mutableStateOf<NameRequest?>(null) }
    var deleteTarget by remember { mutableStateOf<Playlist?>(null) }
    val addedQueue = stringResource(R.string.added_queue)
    val addedPlaylist = stringResource(R.string.added_playlist)
    val addQueueLabel = stringResource(R.string.menu_add_queue)
    val addPlaylistLabel = stringResource(R.string.menu_add_playlist)
    val songMenu = remember(addQueueLabel, addPlaylistLabel) {
        { t: Track ->
            listOf(
                MenuAction(addQueueLabel) { PlayerController.addToQueue(listOf(t)); notify(addedQueue) },
                MenuAction(addPlaylistLabel) { addTarget = listOf(t) },
            )
        }
    }
    val newPlaylist = { tracks: List<Track> ->
        nameRequest = NameRequest(R.string.playlist_new, "", R.string.create) { name ->
            PlaylistStore.create(name, tracks)
            if (tracks.isNotEmpty()) notify(addedPlaylist.format(name))
        }
    }

    val album = if (detailKind == ALBUM) contents.albums.firstOrNull { it.key == detailKey } else null
    val artist = if (detailKind == ARTIST) contents.artists.firstOrNull { it.key == detailKey } else null
    val playlist = if (detailKind == PLAYLIST) playlists.firstOrNull { it.playlist.id.toString() == detailKey } else null
    val hasDetail = album != null || artist != null || playlist != null
    val closeDetail = { detailKind = null; detailKey = null }
    val openAlbum = { a: Album -> detailKind = ALBUM; detailKey = a.key }
    val openArtist = { a: Artist -> detailKind = ARTIST; detailKey = a.key }
    val openPlaylist = { p: ResolvedPlaylist -> detailKind = PLAYLIST; detailKey = p.playlist.id.toString() }
    // A tapped song plays the list it was tapped in, from that song (Windows `PlayItems`).
    val play = { list: List<Track>, t: Track -> PlayerController.play(list, t) }
    val hasSong = PlayerController.currentId != null

    // Keep the time and progress moving while music plays.
    LaunchedEffect(PlayerController.isPlaying) {
        while (PlayerController.isPlaying) {
            PlayerController.tick()
            delay(500)
        }
    }
    LaunchedEffect(PlayerController.failures) {
        PlayerController.takeFailure()?.let { title ->
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(failedText.format(title))
        }
    }

    // Dialogs are windows of their own, so they show over whichever screen is up.
    addTarget?.let { tracks ->
        AddToPlaylistDialog(
            PlaylistRules.sorted(book),
            onPick = { p ->
                PlaylistStore.add(p.id, tracks)
                addTarget = null
                notify(addedPlaylist.format(p.name))
            },
            onNew = { addTarget = null; newPlaylist(tracks) },
            onDismiss = { addTarget = null },
        )
    }
    nameRequest?.let { NameDialog(it) { nameRequest = null } }
    deleteTarget?.let { p ->
        DeletePlaylistDialog(p.name, onConfirm = { PlaylistStore.delete(p.id); closeDetail() }, onDismiss = { deleteTarget = null })
    }

    if (showSettings) {
        BackHandler { showSettings = false }
        SettingsScreen(onClose = { showSettings = false })
        return
    }

    if (showPlayer && hasSong) {
        BackHandler { showPlayer = false }
        Box(Modifier.fillMaxSize()) {
            FullPlayer(
                onClose = { showPlayer = false },
                onSaveQueue = {
                    val tracks = PlayerController.queue.mapNotNull { contents.byId[it.id] }
                    nameRequest = NameRequest(R.string.queue_save, "", R.string.save) { name ->
                        PlaylistStore.create(name, tracks)
                        notify(addedPlaylist.format(name))
                    }
                },
            )
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
        }
        return
    }

    BackHandler(hasDetail) { closeDetail() }
    BackHandler(!hasDetail && query.isNotEmpty()) { query = "" }

    CompositionLocalProvider(LocalSongMenu provides songMenu) {
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = { if (hasSong) MiniPlayer(onOpen = { showPlayer = true }) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val wide = LayoutRules.twoPane(maxWidth.value.toInt())
            val list = @Composable { mod: Modifier ->
                Column(mod) {
                    TopBar(query, { query = it }, repo.scanning, onRefresh = repo::refresh, onSettings = { showSettings = true })
                    if (query.isBlank()) {
                        PrimaryTabRow(selectedTabIndex = tab.ordinal, containerColor = Color.Transparent) {
                            Tab.entries.forEach { t ->
                                Tab(
                                    selected = tab == t, onClick = { tab = t },
                                    text = { Text(stringResource(t.label)) },
                                    unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    Box(Modifier.fillMaxSize()) {
                        when {
                            !repo.loaded -> {}
                            contents.tracks.isEmpty() ->
                                Message(stringResource(R.string.empty_title), stringResource(R.string.empty_body))
                            query.isNotBlank() -> SearchResultsList(
                                Library.search(contents, query), query, play, openAlbum, openArtist,
                            )
                            tab == Tab.Songs -> SongList(contents.tracks, { play(contents.tracks, it) }, wide = wide && !hasDetail)
                            tab == Tab.Albums -> AlbumGrid(contents.albums, album?.key, openAlbum)
                            tab == Tab.Artists -> ArtistList(contents.artists, artist?.key, openArtist)
                            tab == Tab.Playlists -> PlaylistList(
                                playlists, playlist?.playlist?.id, openPlaylist, onNew = { newPlaylist(emptyList()) },
                            )
                        }
                    }
                }
            }
            val detail = @Composable {
                if (playlist != null) PlaylistDetail(
                    playlist, closeDetail,
                    onRename = {
                        val id = playlist.playlist.id
                        nameRequest = NameRequest(R.string.playlist_rename, playlist.playlist.name, R.string.save) { name ->
                            PlaylistStore.rename(id, name)
                        }
                    },
                    onDelete = { deleteTarget = playlist.playlist },
                )
                else Detail(album, artist, { play(album?.tracks ?: artist!!.tracks, it) }, closeDetail)
            }
            when {
                !hasDetail -> list(Modifier.fillMaxSize())
                wide -> Row(Modifier.fillMaxSize()) {
                    list(Modifier.weight(1f).fillMaxHeight())
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    ) { detail() }
                }
                else -> detail()
            }
        }
    }
    }
}

@Composable
private fun TopBar(query: String, onQuery: (String) -> Unit, scanning: Boolean, onRefresh: () -> Unit, onSettings: () -> Unit) {
    val focus = LocalFocusManager.current
    Column {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                buildAnnotatedString {
                    append("Play")
                    withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary)) { append("ME") }
                },
                style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.width(16.dp))
            TextField(
                value = query,
                onValueChange = onQuery,
                singleLine = true,
                placeholder = { Text(stringResource(R.string.search_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(PlayIcons.Search, null) },
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton(onClick = { onQuery("") }) {
                        Icon(PlayIcons.Close, stringResource(R.string.clear))
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                shape = RoundedCornerShape(28.dp),
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
                modifier = Modifier.weight(1f).height(52.dp),
            )
            IconButton(onClick = onRefresh, enabled = !scanning) { Icon(PlayIcons.Refresh, stringResource(R.string.refresh)) }
            IconButton(onClick = onSettings) { Icon(PlayIcons.Settings, stringResource(R.string.settings)) }
        }
        Box(Modifier.fillMaxWidth().height(2.dp)) {
            if (scanning) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
}

// ---- Songs ----

@Composable
private fun SongList(tracks: List<Track>, onPlay: (Track) -> Unit, wide: Boolean) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 4.dp)) {
        items(tracks, key = { it.id }) { SongRow(it, onPlay, wide) }
    }
}

/**
 * A song: art, title and artist, and on a wide screen separate artist and album columns.
 * Touch and hold opens its menu ([menu], or the library's Add to queue / Add to playlist).
 */
@Composable
internal fun SongRow(
    track: Track, onPlay: (Track) -> Unit, wide: Boolean = false, number: Int? = null,
    menu: ((Track) -> List<MenuAction>)? = null,
) {
    val actions = menu ?: LocalSongMenu.current
    var open by remember { mutableStateOf(false) }
    Box {
    Row(
        Modifier.fillMaxWidth()
            .combinedClickable(onClick = { onPlay(track) }, onLongClick = { open = true })
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (number != null) {
            Text(
                if (number > 0) number.toString() else "", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(32.dp),
            )
        } else {
            Artwork(track, Modifier.size(48.dp).clip(RoundedCornerShape(6.dp)))
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(if (wide) 3f else 1f)) {
            Text(
                track.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (track.id == PlayerController.currentId) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface,
            )
            if (!wide) Text(
                if (number != null) track.artist else track.subtitle, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (wide) {
            Cell(track.artist, Modifier.weight(2f))
            Cell(track.album, Modifier.weight(2f))
        }
        Spacer(Modifier.width(12.dp))
        Text(track.durationText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        if (open) actions(track).forEach { a ->
            DropdownMenuItem(text = { Text(a.label) }, onClick = { open = false; a.run() })
        }
    }
    }
}

@Composable
private fun Cell(text: String, modifier: Modifier) = Text(
    text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier.padding(start = 12.dp),
)

// ---- Albums ----

@Composable
private fun AlbumGrid(albums: List<Album>, selected: String?, onOpen: (Album) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(LayoutRules.albumColumns(maxWidth.value.toInt())),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(albums, key = { it.key }) { album ->
                Column(
                    Modifier.clip(RoundedCornerShape(10.dp))
                        .background(if (album.key == selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                        .clickable { onOpen(album) }.padding(6.dp),
                ) {
                    Artwork(album.artTrack, Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(8.dp)))
                    Spacer(Modifier.height(6.dp))
                    Text(album.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(album.artist, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) { Spacer(Modifier.height(8.dp)) }
        }
    }
}

// ---- Artists ----

@Composable
private fun ArtistList(artists: List<Artist>, selected: String?, onOpen: (Artist) -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 4.dp)) {
        items(artists, key = { it.key }) { ArtistRow(it, it.key == selected, onOpen) }
    }
}

@Composable
private fun ArtistRow(artist: Artist, selected: Boolean, onOpen: (Artist) -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .clickable { onOpen(artist) }.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(artist.artTrack, Modifier.size(52.dp).clip(CircleShape), fallback = PlayIcons.Person)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(artist.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(artistSummary(artist), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun artistSummary(a: Artist) =
    pluralStringResource(R.plurals.count_album, a.albumCount, a.albumCount) + "  ·  " +
        pluralStringResource(R.plurals.count_song, a.tracks.size, a.tracks.size)

@Composable
private fun AlbumRow(album: Album, onOpen: (Album) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onOpen(album) }.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(album.artTrack, Modifier.size(52.dp).clip(RoundedCornerShape(6.dp)))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(album.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(album.artist + "  ·  " + pluralStringResource(R.plurals.count_song, album.tracks.size, album.tracks.size),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

// ---- Search ----

@Composable
private fun SearchResultsList(
    results: SearchResults, query: String, onPlay: (List<Track>, Track) -> Unit,
    onAlbum: (Album) -> Unit, onArtist: (Artist) -> Unit,
) {
    if (results.isEmpty) {
        Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.TopCenter) {
            Text(stringResource(R.string.search_none, query.trim()), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        section(R.string.search_songs, results.tracks) { SongRow(it, { t -> onPlay(results.tracks, t) }) }
        section(R.string.search_albums, results.albums) { AlbumRow(it, onAlbum) }
        section(R.string.search_artists, results.artists) { ArtistRow(it, false, onArtist) }
    }
}

private fun <T> LazyListScope.section(title: Int, items: List<T>, row: @Composable (T) -> Unit) {
    if (items.isEmpty()) return
    item {
        Text(
            stringResource(title), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
        )
    }
    items(items) { row(it) }
}

// ---- Album or artist ----

@Composable
private fun Detail(album: Album?, artist: Artist?, onPlay: (Track) -> Unit, onBack: () -> Unit) {
    val tracks = album?.tracks ?: artist?.tracks ?: return
    val title = album?.name ?: artist!!.name
    val subtitle = if (album != null) album.artist else artistSummary(artist!!)
    val count = pluralStringResource(R.plurals.count_song, tracks.size, tracks.size)
    val total = TimeFormat.format(Library.totalDurationMs(tracks))
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            IconButton(onClick = onBack, modifier = Modifier.padding(4.dp)) { Icon(PlayIcons.Back, stringResource(R.string.back)) }
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Artwork(
                    album?.artTrack ?: artist!!.artTrack,
                    Modifier.size(140.dp).clip(if (album != null) RoundedCornerShape(10.dp) else CircleShape),
                    fallback = if (album != null) PlayIcons.MusicNote else PlayIcons.Person,
                )
                Spacer(Modifier.width(18.dp))
                Column {
                    Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(if (album != null) "$count  ·  $total" else total, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(12.dp))
            HorizontalDivider()
        }
        items(tracks, key = { it.id }) { t ->
            if (album != null) SongRow(t, onPlay, number = t.trackNumber) else SongRow(t, onPlay)
        }
    }
}
