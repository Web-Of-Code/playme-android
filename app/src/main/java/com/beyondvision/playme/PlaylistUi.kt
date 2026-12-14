package com.beyondvision.playme

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** One entry of a song's touch-and-hold menu. */
class MenuAction(val label: String, val run: () -> Unit)

/** The touch-and-hold menu for songs in lists: Add to queue, Add to playlist. Provided by the library screen. */
val LocalSongMenu = staticCompositionLocalOf<(Track) -> List<MenuAction>> { { emptyList() } }

/** A request for a name: creating, renaming, or saving the queue as a playlist. */
class NameRequest(val title: Int, val initial: String, val confirm: Int, val onDone: (String) -> Unit)

// ---- Playlists tab ----

@Composable
fun PlaylistList(playlists: List<ResolvedPlaylist>, selected: Long?, onOpen: (ResolvedPlaylist) -> Unit, onNew: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 4.dp)) {
        item {
            FilledTonalButton(onClick = onNew, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Icon(PlayIcons.Add, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.playlist_new))
            }
        }
        if (playlists.isEmpty()) item {
            Message(stringResource(R.string.playlists_empty_title), stringResource(R.string.playlists_empty_msg), fill = false)
        }
        items(playlists, key = { it.playlist.id }) { p ->
            Row(
                Modifier.fillMaxWidth()
                    .background(if (p.playlist.id == selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                    .clickable { onOpen(p) }.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Artwork(p.tracks.firstOrNull(), Modifier.size(52.dp).clip(RoundedCornerShape(6.dp)), fallback = PlayIcons.QueueMusic)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(p.playlist.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(pluralStringResource(R.plurals.count_song, p.entries.size, p.entries.size),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

// ---- One playlist ----

@Composable
fun PlaylistDetail(p: ResolvedPlaylist, onBack: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit) {
    val id = p.playlist.id
    val tracks = p.tracks
    val songMenu = LocalSongMenu.current
    val removeLabel = stringResource(R.string.menu_remove)
    val upLabel = stringResource(R.string.menu_up)
    val downLabel = stringResource(R.string.menu_down)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            IconButton(onClick = onBack, modifier = Modifier.padding(4.dp)) { Icon(PlayIcons.Back, stringResource(R.string.back)) }
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Artwork(tracks.firstOrNull(), Modifier.size(140.dp).clip(RoundedCornerShape(10.dp)), fallback = PlayIcons.QueueMusic)
                Spacer(Modifier.width(18.dp))
                Column {
                    Text(p.playlist.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        pluralStringResource(R.plurals.count_song, tracks.size, tracks.size) + "  ·  " +
                            TimeFormat.format(Library.totalDurationMs(tracks)),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            FlowRow(
                Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Button(onClick = { PlayerController.play(tracks, tracks.first()) }, enabled = tracks.isNotEmpty()) {
                    Icon(PlayIcons.Play, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.play_all))
                }
                OutlinedButton(onClick = { PlayerController.playShuffled(tracks) }, enabled = tracks.isNotEmpty()) {
                    Icon(PlayIcons.Shuffle, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.shuffle))
                }
                TextButton(onClick = onRename) { Text(stringResource(R.string.rename)) }
                TextButton(onClick = onDelete) { Text(stringResource(R.string.delete)) }
            }
            HorizontalDivider()
        }
        if (tracks.isEmpty()) item {
            Message(stringResource(R.string.playlist_empty_title), stringResource(R.string.playlist_empty_msg), fill = false)
        }
        itemsIndexed(p.entries, key = { _, e -> e.first }) { shown, (stored, track) ->
            SongRow(track, { PlayerController.play(tracks, it) }, menu = {
                buildList {
                    addAll(songMenu(track))
                    add(MenuAction(removeLabel) { PlaylistStore.remove(id, stored) })
                    if (shown > 0) add(MenuAction(upLabel) { PlaylistStore.move(id, stored, p.entries[shown - 1].first) })
                    if (shown < p.entries.lastIndex) add(MenuAction(downLabel) { PlaylistStore.move(id, stored, p.entries[shown + 1].first) })
                }
            })
        }
    }
}

// ---- Dialogs ----

/** Asks for a playlist name, with the old name selected so typing replaces it. Confirm needs a name. */
@Composable
fun NameDialog(request: NameRequest, onDismiss: () -> Unit) {
    var field by remember(request) { mutableStateOf(TextFieldValue(request.initial, TextRange(0, request.initial.length))) }
    val name = field.text
    val focus = remember { FocusRequester() }
    LaunchedEffect(request) { runCatching { focus.requestFocus() } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(request.title)) },
        text = {
            OutlinedTextField(
                value = field, onValueChange = { field = it }, singleLine = true,
                label = { Text(stringResource(R.string.playlist_name)) },
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        confirmButton = {
            TextButton(onClick = { request.onDone(name.trim()); onDismiss() }, enabled = name.isNotBlank()) {
                Text(stringResource(request.confirm))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Picks a playlist to add songs to, or starts a new one. */
@Composable
fun AddToPlaylistDialog(playlists: List<Playlist>, onPick: (Playlist) -> Unit, onNew: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.menu_add_playlist)) },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                item {
                    DialogRow(PlayIcons.Add, stringResource(R.string.playlist_new_ellipsis), onNew)
                }
                items(playlists, key = { it.id }) { p -> DialogRow(PlayIcons.QueueMusic, p.name) { onPick(p) } }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun DialogRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(vertical = 12.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(14.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun DeletePlaylistDialog(name: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.playlist_delete_title)) },
        text = { Text(stringResource(R.string.playlist_delete_msg, name)) },
        confirmButton = { TextButton(onClick = { onConfirm(); onDismiss() }) { Text(stringResource(R.string.delete)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

