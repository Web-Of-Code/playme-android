package com.beyondvision.playme

import android.content.ComponentName
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import androidx.media3.session.SessionToken
import android.os.Bundle
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/** One row of the queue as the UI shows it. */
data class QueueRow(val id: Long, val title: String, val artist: String)

/**
 * The app's side of playback: a Media3 controller connected to [PlaybackService], with the player's state
 * mirrored into Compose state. Connected while the app is in front.
 */
object PlayerController {
    var currentId by mutableStateOf<Long?>(null)
        private set
    var title by mutableStateOf("")
        private set
    var artist by mutableStateOf("")
        private set
    var album by mutableStateOf("")
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var positionMs by mutableLongStateOf(0L)
        private set
    var durationMs by mutableLongStateOf(0L)
        private set
    var shuffle by mutableStateOf(false)
        private set
    var repeat by mutableStateOf(Repeat.Off)
        private set
    var queue by mutableStateOf<List<QueueRow>>(emptyList())
        private set
    var index by mutableIntStateOf(-1)
        private set

    /** Bumped when a song fails to play; [failedTitle] names it. */
    var failures by mutableIntStateOf(0)
        private set
    var failedTitle by mutableStateOf("")
        private set
    private var failuresShown = 0

    /** The title of a failure not yet shown, once; null when there is none (so a rebuilt screen does not repeat it). */
    fun takeFailure(): String? = if (failures > failuresShown) {
        failuresShown = failures
        failedTitle
    } else null

    private var future: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null

    fun connect(context: Context) {
        if (future != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val f = MediaController.Builder(context, token).setListener(commands).buildAsync()
        future = f
        f.addListener({
            val c = runCatching { f.get() }.getOrNull() ?: return@addListener
            if (future !== f) {
                c.release()
                return@addListener
            }
            controller = c
            c.addListener(listener)
            sync(c)
        }, context.mainExecutor)
    }

    fun disconnect() {
        future?.let { MediaController.releaseFuture(it) }
        future = null
        controller = null
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = sync(player)
    }

    /** The service reports a song that would not play; it has already moved on. */
    private val commands = object : MediaController.Listener {
        override fun onCustomCommand(
            controller: MediaController,
            command: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (command.customAction == COMMAND_FAILED) {
                failedTitle = args.getString(EXTRA_TITLE).orEmpty()
                failures++
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    private fun sync(p: Player) {
        val item = p.currentMediaItem
        currentId = item?.mediaId?.toLongOrNull()
        title = p.mediaMetadata.title?.toString() ?: item?.mediaMetadata?.title?.toString().orEmpty()
        artist = p.mediaMetadata.artist?.toString() ?: item?.mediaMetadata?.artist?.toString().orEmpty()
        album = p.mediaMetadata.albumTitle?.toString() ?: item?.mediaMetadata?.albumTitle?.toString().orEmpty()
        isPlaying = p.isPlaying
        positionMs = p.currentPosition
        durationMs = p.duration.takeIf { it != C.TIME_UNSET } ?: 0L
        shuffle = p.shuffleModeEnabled
        repeat = repeatOf(p.repeatMode)
        index = p.currentMediaItemIndex
        queue = (0 until p.mediaItemCount).map { i ->
            val m = p.getMediaItemAt(i)
            QueueRow(m.mediaId.toLongOrNull() ?: -1L, m.mediaMetadata.title?.toString().orEmpty(), m.mediaMetadata.artist?.toString().orEmpty())
        }
    }

    /** Called about twice a second while playing, so the time and progress move. */
    fun tick() {
        controller?.let { positionMs = it.currentPosition }
    }

    /** Plays [tracks] (the list the song was tapped in) from [start] (Windows `PlayItems`). */
    fun play(tracks: List<Track>, start: Track) {
        val c = controller ?: return
        if (tracks.isEmpty()) return
        val order = QueueRules.start(tracks.map { it.id }, tracks.indexOf(start).coerceAtLeast(0), c.shuffleModeEnabled)
        val byId = tracks.associateBy { it.id }
        c.setMediaItems(order.entries.map { byId.getValue(it.id).toMediaItem(it.orig) }, order.index, 0L)
        c.prepare()
        c.play()
    }

    /** Plays [tracks] with shuffle on, from a random song (Windows "Shuffle and play"). */
    fun playShuffled(tracks: List<Track>) {
        val c = controller ?: return
        if (tracks.isEmpty()) return
        c.shuffleModeEnabled = true
        play(tracks, tracks.random())
    }

    /** Adds songs to the end of the queue; with nothing loaded they start playing. */
    fun addToQueue(tracks: List<Track>) {
        val c = controller ?: return
        if (tracks.isEmpty()) return
        if (c.mediaItemCount == 0) {
            play(tracks, tracks.first())
            return
        }
        val first = c.mediaItemCount
        c.addMediaItems(tracks.mapIndexed { k, t -> t.toMediaItem(first + k) })
    }

    fun playAt(i: Int) {
        val c = controller ?: return
        c.seekTo(i, 0L)
        c.prepare()
        c.play()
    }

    fun toggle() {
        val c = controller ?: return
        if (c.isPlaying) c.pause()
        else {
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            if (c.playbackState == Player.STATE_ENDED) c.seekTo(c.currentMediaItemIndex, 0L)
            c.play()
        }
    }

    fun next() = controller?.seekToNext()
    fun previous() = controller?.seekToPrevious()

    fun skipBy(deltaMs: Long) {
        val c = controller ?: return
        val duration = c.duration.takeIf { it != C.TIME_UNSET } ?: 0L
        seekTo(QueueRules.seekTarget(c.currentPosition, deltaMs, duration))
    }

    fun seekTo(ms: Long) {
        controller?.seekTo(ms)
        positionMs = ms
    }

    fun toggleShuffle() {
        controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled }
    }

    fun cycleRepeat() {
        controller?.let { it.repeatMode = repeatOf(it.repeatMode).next().toPlayer() }
    }
}
