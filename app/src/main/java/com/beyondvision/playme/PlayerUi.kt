package com.beyondvision.playme

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private val player get() = PlayerController

/** The song now playing, from the library (for its cover). */
@Composable
private fun currentTrack(): Track? = player.currentId?.let { LibraryRepository.contents.byId[it] }

/** Bottom bar under the library: cover, title, play/pause and next, with a thin progress line. Tap to open. */
@Composable
fun MiniPlayer(onOpen: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.navigationBarsPadding()) {
            val d = player.durationMs
            LinearProgressIndicator(
                progress = { if (d > 0) (player.positionMs.toFloat() / d).coerceIn(0f, 1f) else 0f },
                modifier = Modifier.fillMaxWidth().height(2.dp),
                drawStopIndicator = {},
                gapSize = 0.dp,
            )
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Artwork(currentTrack(), Modifier.size(44.dp).clip(RoundedCornerShape(6.dp)))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(player.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(player.artist, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = player::toggle) {
                    Icon(if (player.isPlaying) PlayIcons.Pause else PlayIcons.Play,
                        stringResource(if (player.isPlaying) R.string.pause else R.string.play))
                }
                IconButton(onClick = { player.next() }) { Icon(PlayIcons.Next, stringResource(R.string.next)) }
            }
        }
    }
}

/** The full player. On a wide screen the queue sits beside it. */
@Composable
fun FullPlayer(onClose: () -> Unit, onSaveQueue: () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            val wide = LayoutRules.twoPane(maxWidth.value.toInt())
            if (wide) {
                Row(Modifier.fillMaxSize()) {
                    NowPlaying(onClose, onSaveQueue, Modifier.weight(1f).fillMaxHeight())
                    Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.weight(1f).fillMaxHeight()) {
                        QueueList()
                    }
                }
            } else {
                NowPlaying(onClose, onSaveQueue, Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
private fun NowPlaying(onClose: () -> Unit, onSaveQueue: () -> Unit, modifier: Modifier) {
    Column(modifier.padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth()) {
            IconButton(onClick = onClose, modifier = Modifier.align(Alignment.CenterStart)) {
                Icon(PlayIcons.ExpandMore, stringResource(R.string.close_player))
            }
            IconButton(onClick = onSaveQueue, modifier = Modifier.align(Alignment.CenterEnd)) {
                Icon(PlayIcons.PlaylistAdd, stringResource(R.string.queue_save))
            }
        }
        // The cover takes the room left over, as a square no bigger than 420 dp, so the controls always fit.
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val side = minOf(maxWidth, maxHeight, 420.dp)
            Artwork(currentTrack(), Modifier.size(side).clip(RoundedCornerShape(16.dp)))
        }
        Spacer(Modifier.height(20.dp))
        Column(Modifier.widthIn(max = 520.dp).fillMaxWidth()) {
            Text(player.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOf(player.artist, player.album).filter { it.isNotBlank() }.joinToString("  ·  "),
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(12.dp))
            SeekBar()
            Spacer(Modifier.height(8.dp))
            Controls()
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SeekBar() {
    val duration = player.durationMs
    var dragging by remember { mutableStateOf<Float?>(null) }
    val shown = dragging?.toLong() ?: player.positionMs
    Slider(
        value = shown.coerceIn(0L, maxOf(duration, 1L)).toFloat(),
        onValueChange = { dragging = it },
        onValueChangeFinished = {
            dragging?.let { player.seekTo(it.toLong()) }
            dragging = null
        },
        valueRange = 0f..maxOf(duration, 1L).toFloat(),
        enabled = duration > 0,
    )
    Row(Modifier.fillMaxWidth()) {
        Text(TimeFormat.format(shown), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.weight(1f))
        Text(TimeFormat.format(duration), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Controls() {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Toggle(PlayIcons.Shuffle, stringResource(R.string.shuffle), player.shuffle, player::toggleShuffle)
        IconButton(onClick = { player.previous() }) { Icon(PlayIcons.Previous, stringResource(R.string.previous)) }
        IconButton(onClick = { player.skipBy(-QueueRules.SKIP_MS) }) { Icon(PlayIcons.Rewind, stringResource(R.string.rewind)) }
        FilledIconButton(onClick = player::toggle, modifier = Modifier.size(64.dp)) {
            Icon(if (player.isPlaying) PlayIcons.Pause else PlayIcons.Play,
                stringResource(if (player.isPlaying) R.string.pause else R.string.play), Modifier.size(32.dp))
        }
        IconButton(onClick = { player.skipBy(QueueRules.SKIP_MS) }) { Icon(PlayIcons.Forward, stringResource(R.string.forward)) }
        IconButton(onClick = { player.next() }) { Icon(PlayIcons.Next, stringResource(R.string.next)) }
        val repeat = player.repeat
        Toggle(
            if (repeat == Repeat.One) PlayIcons.RepeatOne else PlayIcons.Repeat,
            stringResource(when (repeat) { Repeat.Off -> R.string.repeat_off; Repeat.All -> R.string.repeat_all; Repeat.One -> R.string.repeat_one }),
            repeat != Repeat.Off, player::cycleRepeat,
        )
    }
}

/** An on/off button: tinted with the accent and a soft backdrop when on. */
@Composable
private fun Toggle(icon: ImageVector, label: String, on: Boolean, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        colors = IconButtonDefaults.iconButtonColors(
            containerColor = if (on) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
            contentColor = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        ),
    ) { Icon(icon, label) }
}

@Composable
private fun QueueList() {
    val rows = player.queue
    val current = player.index
    val state = rememberLazyListState()
    LaunchedEffect(current) { if (current >= 0) state.scrollToItem(maxOf(0, current - 2)) }
    Column {
        Text(stringResource(R.string.up_next), style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 8.dp))
        LazyColumn(state = state, modifier = Modifier.fillMaxSize()) {
            itemsIndexed(rows, key = { i, row -> "$i/${row.id}" }) { i, row ->
                val now = i == current
                Row(
                    Modifier.fillMaxWidth()
                        .background(if (now) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                        .clickable { player.playAt(i) }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text((i + 1).toString(), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.End,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(28.dp))
                    Spacer(Modifier.width(12.dp))
                    Artwork(LibraryRepository.contents.byId[row.id], Modifier.size(40.dp).clip(RoundedCornerShape(4.dp)))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(row.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = if (now) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                        Text(row.artist, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
