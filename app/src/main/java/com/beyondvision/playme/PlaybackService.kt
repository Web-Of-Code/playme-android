package com.beyondvision.playme

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.ShuffleOrder
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import java.io.File

/** Extras key: a queue item's place in the original, unshuffled order. */
const val EXTRA_ORIG = "orig"

/** Sent to the app when a song fails to play (it is skipped too fast for the app to see the error). */
const val COMMAND_FAILED = "com.beyondvision.playme.FAILED"
const val EXTRA_TITLE = "title"

/** A song as a media item. The URI is filled in by the service, since a controller does not pass URIs across. */
fun Track.toMediaItem(orig: Int): MediaItem = MediaItem.Builder()
    .setMediaId(id.toString())
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .setAlbumArtist(albumArtist.ifBlank { null })
            .setTrackNumber(trackNumber.takeIf { it > 0 })
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .setExtras(Bundle().apply { putInt(EXTRA_ORIG, orig) })
            .build(),
    )
    .build()

fun Repeat.toPlayer(): Int = when (this) {
    Repeat.Off -> Player.REPEAT_MODE_OFF
    Repeat.All -> Player.REPEAT_MODE_ALL
    Repeat.One -> Player.REPEAT_MODE_ONE
}

fun repeatOf(mode: Int): Repeat = when (mode) {
    Player.REPEAT_MODE_ALL -> Repeat.All
    Player.REPEAT_MODE_ONE -> Repeat.One
    else -> Repeat.Off
}

/** The queue as the player holds it, with each item's original place. */
fun Player.queueOrder(): QueueOrder = QueueOrder(
    (0 until mediaItemCount).map { i ->
        val item = getMediaItemAt(i)
        QueueEntry(item.mediaId.toLongOrNull() ?: -1L, item.mediaMetadata.extras?.getInt(EXTRA_ORIG, i) ?: i)
    },
    currentMediaItemIndex,
)

/** `session.json` in app storage: the last queue, position, shuffle and repeat. */
object SessionStore {
    private fun file(context: Context) = File(context.filesDir, "session.json")

    fun load(context: Context): SessionState? =
        file(context).takeIf { it.exists() }?.let { runCatching { SessionState.fromJson(it.readText()) }.getOrNull() }

    fun save(context: Context, state: SessionState) {
        val target = file(context)
        val tmp = File(target.parentFile, "session.json.tmp")
        runCatching {
            tmp.writeText(state.toJson())
            if (!tmp.renameTo(target)) {
                target.delete()
                tmp.renameTo(target)
            }
        }
    }
}

/**
 * Plays music in the background. Media3 turns the session into the media notification and the lock-screen
 * controls (they replace the Windows taskbar buttons). Shuffle reorders the queue around the current song,
 * as on Windows; ExoPlayer's own shuffle flag mirrors it with an in-order shuffle, so system controls show it.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private lateinit var player: ExoPlayer
    private val handler = Handler(Looper.getMainLooper())

    /** True while the service itself changes shuffle or the list, so its own listener leaves them alone. */
    private var applying = false

    /** True until the saved session has been loaded, so an early save cannot overwrite it with nothing. */
    private var restoring = true

    private val saveTicker = object : Runnable {
        override fun run() {
            save()
            if (player.isPlaying) handler.postDelayed(this, 10_000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        Settings.init(this)
        // The Windows EQ runs on the decoded audio, before it reaches the device.
        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink = DefaultAudioSink.Builder(context)
                .setAudioProcessors(arrayOf(EqAudioProcessor()))
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .build()
        }
        player = ExoPlayer.Builder(this, renderers)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                true, // pause for calls and other apps' audio
            )
            .setHandleAudioBecomingNoisy(true) // pause when headphones are unplugged
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .setSeekBackIncrementMs(QueueRules.SKIP_MS)
            .setSeekForwardIncrementMs(QueueRules.SKIP_MS)
            .setMaxSeekToPreviousPositionMs(QueueRules.RESTART_AFTER_MS)
            .build()
        player.setShuffleOrder(ShuffleOrder.UnshuffledShuffleOrder(0))
        player.addListener(Events())

        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, player)
            .setCallback(Callback())
            .setSessionActivity(open)
            .build()
        restore()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Swiped away from recents: keep playing if music is on, otherwise stop the service.
        if (!player.playWhenReady || player.mediaItemCount == 0) {
            save()
            stopSelf()
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        save()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    // ---- Session (resume where you left off) ----

    private fun save() {
        if (restoring) return
        SessionStore.save(
            this,
            SessionState(
                entries = player.queueOrder().entries,
                index = maxOf(0, player.currentMediaItemIndex),
                positionMs = maxOf(0L, player.currentPosition),
                shuffle = player.shuffleModeEnabled,
                repeat = repeatOf(player.repeatMode),
            ),
        )
    }

    /** The saved session, its missing songs dropped, as media items. Blocking: reads MediaStore. */
    private fun loadSession(): Pair<SessionState, SessionState?>? {
        val saved = SessionStore.load(this) ?: return null
        if (!LibraryRepository.hasPermission(this)) return saved to null
        val tracks = LibraryRepository.loadTracks(this).associateBy { it.id }
        return saved to saved.restore(tracks.keys)?.also { cached = tracks }
    }

    private var cached: Map<Long, Track> = emptyMap()

    private fun itemsOf(state: SessionState): List<MediaItem> =
        state.entries.mapNotNull { e -> cached[e.id]?.toMediaItem(e.orig)?.let(::withUri) }

    /** Loads the last queue paused at its saved spot (Windows `RestoreSessionAsync`), unless something already plays. */
    private fun restore() {
        Thread {
            val loaded = runCatching { loadSession() }.getOrNull()
            handler.post {
                if (loaded != null && player.mediaItemCount == 0) {
                    val (saved, kept) = loaded
                    applying = true
                    player.shuffleModeEnabled = saved.shuffle
                    player.repeatMode = saved.repeat.toPlayer()
                    applying = false
                    if (kept != null) {
                        player.setMediaItems(itemsOf(kept), kept.index, kept.positionMs)
                        player.playWhenReady = false
                        player.prepare()
                    }
                }
                restoring = false
            }
        }.start()
    }

    private fun withUri(item: MediaItem): MediaItem {
        val id = item.mediaId.toLongOrNull() ?: return item
        return item.buildUpon().setUri(LibraryRepository.uriOf(id)).build()
    }

    /** Puts the player's list in [order] around the playing song, without interrupting it. */
    private fun applyOrder(order: QueueOrder) {
        val count = player.mediaItemCount
        val current = player.currentMediaItemIndex
        if (count < 2 || current !in 0 until count) return
        val byEntry = player.queueOrder().entries.mapIndexed { i, e -> e to player.getMediaItemAt(i) }.toMap()
        val before = order.entries.subList(0, order.index).mapNotNull { byEntry[it] }
        val after = order.entries.subList(order.index + 1, order.entries.size).mapNotNull { byEntry[it] }
        applying = true
        player.removeMediaItems(current + 1, count)
        player.removeMediaItems(0, current)
        player.addMediaItems(0, before)
        player.addMediaItems(player.mediaItemCount, after)
        applying = false
    }

    private inner class Events : Player.Listener {
        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            if (applying) return
            val now = player.queueOrder()
            applyOrder(if (shuffleModeEnabled) QueueRules.shuffle(now) else QueueRules.unshuffle(now))
            save()
        }

        override fun onRepeatModeChanged(repeatMode: Int) = save()

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = save()

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            handler.removeCallbacks(saveTicker)
            if (isPlaying) handler.postDelayed(saveTicker, 10_000) else save()
        }

        /** A file that will not play is skipped, so one bad file does not stall the queue (Windows rule). */
        override fun onPlayerError(error: PlaybackException) {
            val title = player.currentMediaItem?.mediaMetadata?.title?.toString().orEmpty()
            session?.broadcastCustomCommand(
                SessionCommand(COMMAND_FAILED, Bundle.EMPTY),
                Bundle().apply { putString(EXTRA_TITLE, title) },
            )
            val next = QueueRules.afterFailure(player.currentMediaItemIndex, player.mediaItemCount)
            if (next >= 0) {
                player.seekTo(next, 0)
                player.prepare()
                player.play()
            }
        }
    }

    private inner class Callback : MediaSession.Callback {
        /** Controllers send items without URIs: add them from the MediaStore id. */
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> =
            Futures.immediateFuture(mediaItems.map(::withUri).toMutableList())

        /** "Resume" from the system media controls or a headset after the app was closed. */
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val result = SettableFuture.create<MediaSession.MediaItemsWithStartPosition>()
            Thread {
                val kept = runCatching { loadSession()?.second }.getOrNull()
                if (kept == null) {
                    result.setException(UnsupportedOperationException("Nothing to resume"))
                } else {
                    handler.post {
                        applying = true
                        player.shuffleModeEnabled = kept.shuffle
                        player.repeatMode = kept.repeat.toPlayer()
                        applying = false
                        result.set(MediaSession.MediaItemsWithStartPosition(itemsOf(kept), kept.index, kept.positionMs))
                    }
                }
            }.start()
            return result
        }
    }
}
