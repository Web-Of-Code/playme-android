package com.beyondvision.playme

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/**
 * Playlists, ported from the Windows `PlaylistService.cs` and `PlaylistDatabase.cs`. They are durable user data,
 * kept in their own file and never touched by library rescans. The rules here are pure and unit-tested.
 */

/** A saved song. The path finds it again after MediaStore is rebuilt (new ids); the tags are kept for reference. */
data class PlaylistItem(val id: Long, val path: String, val title: String, val artist: String, val album: String)

fun Track.toPlaylistItem() = PlaylistItem(id, path, title, artist, album)

data class Playlist(val id: Long, val name: String, val created: Long, val items: List<PlaylistItem>)

/** All playlists, in the order made, and the next id to hand out. */
data class PlaylistBook(val playlists: List<Playlist> = emptyList(), val nextId: Long = 1) {
    fun find(id: Long): Playlist? = playlists.firstOrNull { it.id == id }
}

/** A playlist matched against the library: its songs that are on the device, with their place in the playlist. */
data class ResolvedPlaylist(val playlist: Playlist, val entries: List<Pair<Int, Track>>) {
    val tracks: List<Track> get() = entries.map { it.second }
}

object PlaylistRules {
    /** Playlists sorted by name, ignoring case (Windows `ORDER BY name COLLATE NOCASE`). */
    fun sorted(book: PlaylistBook): List<Playlist> =
        book.playlists.sortedWith(compareBy<Playlist, String>(String.CASE_INSENSITIVE_ORDER) { it.name }.thenBy { it.id })

    /** Adds a playlist named [name] (trimmed), optionally with songs in it. Returns the book and the new id. */
    fun create(book: PlaylistBook, name: String, items: List<PlaylistItem> = emptyList(), now: Long = 0): Pair<PlaylistBook, Long> {
        val id = book.nextId
        val playlist = Playlist(id, name.trim(), now, items)
        return book.copy(playlists = book.playlists + playlist, nextId = id + 1) to id
    }

    fun rename(book: PlaylistBook, id: Long, name: String): PlaylistBook = edit(book, id) { it.copy(name = name.trim()) }

    fun delete(book: PlaylistBook, id: Long): PlaylistBook = book.copy(playlists = book.playlists.filter { it.id != id })

    /** Appends songs to the end of a playlist. */
    fun append(book: PlaylistBook, id: Long, items: List<PlaylistItem>): PlaylistBook =
        if (items.isEmpty()) book else edit(book, id) { it.copy(items = it.items + items) }

    /** Removes the item at [index] (its place in the stored playlist). */
    fun remove(book: PlaylistBook, id: Long, index: Int): PlaylistBook = edit(book, id) { p ->
        if (index !in p.items.indices) p else p.copy(items = p.items.filterIndexed { i, _ -> i != index })
    }

    /** Moves the item at [from] to [to] (places in the stored playlist). */
    fun move(book: PlaylistBook, id: Long, from: Int, to: Int): PlaylistBook = edit(book, id) { p ->
        if (from !in p.items.indices || to !in p.items.indices || from == to) p
        else p.copy(items = p.items.toMutableList().apply { add(to, removeAt(from)) })
    }

    /**
     * Matches each item with a song on the device: by path (lower case) first, then by id when the title still
     * matches (MediaStore reuses ids after a rebuild). Items whose song is gone are
     * left out of the result but stay in the playlist, so copying the music back brings them back.
     */
    fun resolve(playlist: Playlist, byPath: Map<String, Track>, byId: Map<Long, Track>): ResolvedPlaylist =
        ResolvedPlaylist(
            playlist,
            playlist.items.mapIndexedNotNull { i, item ->
                val track = byPath[item.path.lowercase()] ?: byId[item.id]?.takeIf { it.title == item.title }
                track?.let { i to it }
            },
        )

    private fun edit(book: PlaylistBook, id: Long, change: (Playlist) -> Playlist) =
        book.copy(playlists = book.playlists.map { if (it.id == id) change(it) else it })

    fun toJson(book: PlaylistBook): String = JSONObject().apply {
        put("version", 1)
        put("nextId", book.nextId)
        put("playlists", JSONArray().apply {
            book.playlists.forEach { p ->
                put(JSONObject().apply {
                    put("id", p.id)
                    put("name", p.name)
                    put("created", p.created)
                    put("items", JSONArray().apply {
                        p.items.forEach { item ->
                            put(JSONObject().apply {
                                put("id", item.id)
                                put("path", item.path)
                                put("title", item.title)
                                put("artist", item.artist)
                                put("album", item.album)
                            })
                        }
                    })
                })
            }
        })
    }.toString()

    /** Reads the file; null when it is damaged, so the caller can keep the file rather than overwrite it. */
    fun fromJson(text: String): PlaylistBook? = runCatching {
        val root = JSONObject(text)
        val lists = root.getJSONArray("playlists")
        val playlists = (0 until lists.length()).map { i ->
            val p = lists.getJSONObject(i)
            val items = p.getJSONArray("items")
            Playlist(
                p.getLong("id"), p.getString("name"), p.optLong("created"),
                (0 until items.length()).map { j ->
                    val o = items.getJSONObject(j)
                    PlaylistItem(o.optLong("id", -1), o.optString("path"), o.optString("title"), o.optString("artist"), o.optString("album"))
                },
            )
        }
        val next = maxOf(root.optLong("nextId", 1), (playlists.maxOfOrNull { it.id } ?: 0) + 1)
        PlaylistBook(playlists, next)
    }.getOrNull()
}

/** `playlists.json` in app storage, held in Compose state. Changes apply at once and are written in the background. */
object PlaylistStore {
    var book by mutableStateOf(PlaylistBook())
        private set
    var loaded by mutableStateOf(false)
        private set

    private val io = Executors.newSingleThreadExecutor()
    private var file: File? = null

    fun init(context: Context) {
        if (file != null) return
        val f = File(context.applicationContext.filesDir, "playlists.json")
        file = f
        io.execute {
            val text = runCatching { f.takeIf { it.exists() }?.readText() }.getOrNull()
            val read = text?.let(PlaylistRules::fromJson)
            // A damaged file is kept aside, not overwritten, and the app starts with no playlists.
            if (text != null && read == null) f.renameTo(File(f.parentFile, "playlists.damaged-${System.currentTimeMillis()}.json"))
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                book = read ?: PlaylistBook()
                loaded = true
            }
        }
    }

    fun create(name: String, tracks: List<Track> = emptyList()): Long {
        val (next, id) = PlaylistRules.create(book, name, tracks.map { it.toPlaylistItem() }, System.currentTimeMillis() / 1000)
        commit(next)
        return id
    }

    fun rename(id: Long, name: String) = commit(PlaylistRules.rename(book, id, name))
    fun delete(id: Long) = commit(PlaylistRules.delete(book, id))
    fun add(id: Long, tracks: List<Track>) = commit(PlaylistRules.append(book, id, tracks.map { it.toPlaylistItem() }))
    fun remove(id: Long, index: Int) = commit(PlaylistRules.remove(book, id, index))
    fun move(id: Long, from: Int, to: Int) = commit(PlaylistRules.move(book, id, from, to))

    private fun commit(next: PlaylistBook) {
        if (!loaded) return
        book = next
        val f = file ?: return
        val text = PlaylistRules.toJson(next)
        io.execute {
            runCatching {
                val tmp = File(f.parentFile, "playlists.json.tmp")
                tmp.writeText(text)
                if (!tmp.renameTo(f)) {
                    f.delete()
                    tmp.renameTo(f)
                }
            }
        }
    }
}
