package com.beyondvision.playme

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The music library, read from MediaStore. Android indexes the files and their tags itself, so this replaces the
 * Windows app's folder list, scanner and SQLite cache: a scan is one query, rerun whenever MediaStore changes.
 */
object LibraryRepository {
    var contents by mutableStateOf(LibraryContents.EMPTY)
        private set

    /** False until the first scan finished, so the UI shows no empty state before it knows. */
    var loaded by mutableStateOf(false)
        private set

    var scanning by mutableStateOf(false)
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var app: Context
    private var observer: ContentObserver? = null
    private var pending: Job? = null

    val permission: String
        get() = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE

    fun hasPermission(context: Context): Boolean =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    fun init(context: Context) {
        app = context.applicationContext
    }

    /** Scans now, then again (debounced) whenever MediaStore reports a change to audio. */
    fun start() {
        if (!hasPermission(app)) return
        if (observer == null) {
            observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) = scheduleScan()
            }.also {
                app.contentResolver.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, it)
            }
        }
        refresh()
    }

    private fun scheduleScan() {
        pending?.cancel()
        pending = scope.launch {
            delay(1500) // a copy of many files sends many changes: scan once they settle
            refresh()
        }
    }

    fun refresh() {
        if (!hasPermission(app) || scanning) return
        scanning = true
        scope.launch {
            try {
                val built = withContext(Dispatchers.IO) { Library.build(loadTracks(app)) }
                // Same songs and tags: keep the shown lists, so nothing jumps.
                if (built.tracks != contents.tracks) contents = built
            } catch (_: SecurityException) {
                // Permission taken away while scanning; the UI asks again.
            } finally {
                scanning = false
                loaded = true
            }
        }
    }

    fun uriOf(track: Track): Uri = uriOf(track.id)

    fun uriOf(id: Long): Uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)

    /** Every song on the device, cleaned but not sorted. Blocking: call off the main thread. */
    fun loadTracks(context: Context): List<Track> {
        val unknownArtist = context.getString(R.string.unknown_artist)
        val unknownAlbum = context.getString(R.string.unknown_album)
        return query(context).map { Library.toTrack(it, unknownArtist, unknownAlbum) }
    }

    private fun query(context: Context): List<RawTrack> {
        val columns = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ARTIST,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.YEAR,
            MediaStore.Audio.Media.GENRE,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.RELATIVE_PATH,
        )
        val out = ArrayList<RawTrack>()
        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, columns,
            "${MediaStore.Audio.Media.IS_MUSIC} != 0", null, null,
        )?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(2)
                out += RawTrack(
                    id = c.getLong(0),
                    title = c.getString(1),
                    displayName = name,
                    artist = c.getString(3),
                    album = c.getString(4),
                    albumArtist = c.getString(5),
                    track = c.getInt(6),
                    durationMs = c.getLong(7),
                    year = c.getInt(8),
                    genre = c.getString(9),
                    albumId = c.getLong(10),
                    path = (c.getString(11).orEmpty()) + name.orEmpty(),
                )
            }
        }
        return out
    }
}
