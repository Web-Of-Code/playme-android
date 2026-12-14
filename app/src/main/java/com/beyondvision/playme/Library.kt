package com.beyondvision.playme

import java.text.Collator
import java.text.Normalizer
import java.util.Locale

/**
 * The library model and its pure logic, ported from the Windows PlayME app
 * (`play-me-app/PlayME/Services/LibraryModels.cs`, `LibraryService.cs` and `SearchText.cs`).
 * Nothing here touches Android, so all of it is unit-tested on the JVM.
 */

/** One row as MediaStore gives it, before any clean-up. */
data class RawTrack(
    val id: Long,
    val title: String?,
    val displayName: String?,
    val artist: String?,
    val album: String?,
    val albumArtist: String?,
    /** MediaStore's TRACK column: disc × 1000 + track, or 0 when untagged. */
    val track: Int,
    val durationMs: Long,
    val year: Int,
    val genre: String?,
    val albumId: Long,
    /** Folder and file name, for example `Music/Artist/01 Song.mp3`. */
    val path: String,
)

data class Track(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String,
    val trackNumber: Int,
    val disc: Int,
    val durationMs: Long,
    val year: Int,
    val genre: String,
    val albumId: Long,
    val path: String,
) {
    /** The artist this track is filed under: the album artist when tagged, else the track artist. */
    val groupArtist: String get() = albumArtist.ifBlank { artist }

    val subtitle: String get() = "$artist  ·  $album"

    val durationText: String get() = TimeFormat.format(durationMs)

    /** Title, artist and album folded for search (see [SearchText]). */
    val searchKey: String = SearchText.fold(title, artist, album)
}

data class Album(val name: String, val artist: String, val tracks: List<Track>) {
    /** Stable identity across rescans: artist and name, case-insensitive. */
    val key: String = Library.albumKey(artist, name)

    /** The track whose embedded picture is the cover. */
    val artTrack: Track get() = tracks.first()

    val searchKey: String = SearchText.fold(name, artist)
}

data class Artist(val name: String, val albumCount: Int, val tracks: List<Track>) {
    val key: String = name.lowercase(Locale.ROOT)

    /** Cover art for the artist: the first track that carries any. */
    val artTrack: Track get() = tracks.first()

    val searchKey: String = SearchText.fold(name)
}

data class LibraryContents(val tracks: List<Track>, val albums: List<Album>, val artists: List<Artist>) {
    /** Songs by MediaStore id, for the player and queue. */
    val byId: Map<Long, Track> by lazy { tracks.associateBy { it.id } }

    companion object {
        val EMPTY = LibraryContents(emptyList(), emptyList(), emptyList())
    }
}

data class SearchResults(val tracks: List<Track>, val albums: List<Album>, val artists: List<Artist>) {
    val isEmpty: Boolean get() = tracks.isEmpty() && albums.isEmpty() && artists.isEmpty()

    companion object {
        val EMPTY = SearchResults(emptyList(), emptyList(), emptyList())
    }
}

/** Case- and accent-insensitive search text, as in the Windows app. */
object SearchText {
    fun fold(text: String): String {
        if (text.isEmpty()) return text
        val decomposed = Normalizer.normalize(text, Normalizer.Form.NFD)
        val out = StringBuilder(decomposed.length)
        for (c in decomposed) {
            if (Character.getType(c) != Character.NON_SPACING_MARK.toInt()) out.append(c.lowercaseChar())
        }
        return out.toString()
    }

    fun fold(a: String, b: String): String = fold(a + "\n" + b)

    fun fold(a: String, b: String, c: String): String = fold(a + "\n" + b + "\n" + c)
}

object TimeFormat {
    /** m:ss, or h:mm:ss for an hour or longer. */
    fun format(ms: Long): String {
        val total = (if (ms < 0) 0 else ms) / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h >= 1) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }
}

object Library {
    /** MediaStore writes this for a missing artist or album tag. */
    private const val MEDIASTORE_UNKNOWN = "<unknown>"

    /** Ignores case, keeps accents: the Windows app's CurrentCultureIgnoreCase. */
    fun collator(locale: Locale = Locale.getDefault()): Comparator<String> {
        val c = Collator.getInstance(locale).apply { strength = Collator.SECONDARY }
        return Comparator { a, b -> c.compare(a, b) }
    }

    fun albumKey(artist: String, name: String): String = "$artist\u0001$name".lowercase(Locale.ROOT)

    private fun clean(s: String?): String {
        val t = s?.trim().orEmpty()
        return if (t.equals(MEDIASTORE_UNKNOWN, ignoreCase = true)) "" else t
    }

    /** The file name without its extension: the title of an untagged file. */
    fun fileTitle(displayName: String?, path: String): String {
        val name = displayName?.takeIf { it.isNotBlank() } ?: path.substringAfterLast('/')
        val dot = name.lastIndexOf('.')
        return if (dot > 0) name.substring(0, dot) else name
    }

    /** Cleans one MediaStore row; blank artist and album become the given "unknown" labels. */
    fun toTrack(raw: RawTrack, unknownArtist: String, unknownAlbum: String): Track {
        val track = if (raw.track > 0) raw.track % 1000 else 0
        val disc = if (raw.track >= 1000) raw.track / 1000 else 0
        return Track(
            id = raw.id,
            title = clean(raw.title).ifEmpty { fileTitle(raw.displayName, raw.path) },
            artist = clean(raw.artist).ifEmpty { unknownArtist },
            album = clean(raw.album).ifEmpty { unknownAlbum },
            albumArtist = clean(raw.albumArtist),
            trackNumber = track,
            disc = disc,
            durationMs = maxOf(0L, raw.durationMs),
            year = maxOf(0, raw.year),
            genre = clean(raw.genre),
            albumId = raw.albumId,
            path = raw.path,
        )
    }

    /** Untagged track numbers (0) go after the numbered ones, as on Windows. */
    private fun trackOrder(t: Track): Long = if (t.trackNumber == 0) Long.MAX_VALUE else t.trackNumber.toLong()

    /** Builds songs (by title), albums (by name) and artists (by name) from cleaned tracks. */
    fun build(tracks: List<Track>, order: Comparator<String> = collator()): LibraryContents {
        val sorted = tracks.sortedWith(compareBy(order) { it: Track -> it.title })
        return LibraryContents(sorted, buildAlbums(sorted, order), buildArtists(sorted, order))
    }

    fun buildAlbums(tracks: List<Track>, order: Comparator<String> = collator()): List<Album> =
        tracks.groupBy { albumKey(it.groupArtist, it.album) }.values
            .map { group ->
                val first = group.first()
                val ordered = group.sortedWith(
                    compareBy<Track> { it.disc }.thenBy { trackOrder(it) }.thenBy(order) { it.title },
                )
                Album(first.album, first.groupArtist, ordered)
            }
            .sortedWith(compareBy(order) { it: Album -> it.name })

    fun buildArtists(tracks: List<Track>, order: Comparator<String> = collator()): List<Artist> =
        tracks.groupBy { it.groupArtist.lowercase(Locale.ROOT) }.values
            .map { group ->
                val ordered = group.sortedWith(
                    compareBy(order) { it: Track -> it.album }
                        .thenBy { it.disc }.thenBy { trackOrder(it) }.thenBy(order) { it.title },
                )
                val albums = group.map { it.album.lowercase(Locale.ROOT) }.distinct().size
                Artist(group.first().groupArtist, albums, ordered)
            }
            .sortedWith(compareBy(order) { it: Artist -> it.name })

    /** Length of a list of songs, for an album or artist header. */
    fun totalDurationMs(tracks: List<Track>): Long = tracks.sumOf { it.durationMs }

    /**
     * Items whose text contains [query], ignoring case and accents, in list order, at most [limit] of each kind.
     * The Windows app adds a trigram index for very large libraries; a phone library is small enough to scan.
     */
    fun search(contents: LibraryContents, query: String, limit: Int = 40): SearchResults {
        val q = SearchText.fold(query.trim())
        if (q.isEmpty()) return SearchResults.EMPTY
        return SearchResults(
            contents.tracks.asSequence().filter { q in it.searchKey }.take(limit).toList(),
            contents.albums.asSequence().filter { q in it.searchKey }.take(limit).toList(),
            contents.artists.asSequence().filter { q in it.searchKey }.take(limit).toList(),
        )
    }
}

/** Layout choices by window width, so the tablet uses its width and a phone gets a single list. */
object LayoutRules {
    /** At this width and above, the list and the open album or artist sit side by side. */
    const val TWO_PANE_MIN_DP = 840

    fun twoPane(widthDp: Int): Boolean = widthDp >= TWO_PANE_MIN_DP

    /** Album grid columns: about 160 dp per cover, at least two. */
    fun albumColumns(widthDp: Int): Int = maxOf(2, widthDp / 160)
}
