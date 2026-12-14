package com.beyondvision.playme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class LibraryTest {
    private val order = Library.collator(Locale.US)

    private fun raw(
        id: Long, title: String?, artist: String? = "A", album: String? = "Al", albumArtist: String? = null,
        track: Int = 0, durationMs: Long = 1000, displayName: String? = null, path: String = "Music/x.mp3",
    ) = RawTrack(id, title, displayName, artist, album, albumArtist, track, durationMs, 0, null, 0, path)

    private fun t(
        id: Long, title: String, artist: String = "A", album: String = "Al", albumArtist: String = "",
        track: Int = 0, disc: Int = 0, durationMs: Long = 1000,
    ) = Track(id, title, artist, album, albumArtist, track, disc, durationMs, 0, "", 0, "Music/$title.mp3")

    // ---- Cleaning MediaStore rows ----

    @Test
    fun blankAndMediaStoreUnknownTagsBecomeUnknownLabels() {
        val a = Library.toTrack(raw(1, "Song", artist = "<unknown>", album = "  "), "Unknown artist", "Unknown album")
        assertEquals("Unknown artist", a.artist)
        assertEquals("Unknown album", a.album)
        val b = Library.toTrack(raw(2, "Song", artist = null, album = null), "?", "??")
        assertEquals("?", b.artist)
        assertEquals("??", b.album)
    }

    @Test
    fun untaggedTitleFallsBackToTheFileName() {
        assertEquals("01 Intro", Library.toTrack(raw(1, " ", displayName = "01 Intro.mp3"), "", "").title)
        assertEquals("song.v2", Library.toTrack(raw(1, null, path = "Music/song.v2.flac"), "", "").title)
        assertEquals(".hidden", Library.fileTitle(".hidden", ""))
    }

    @Test
    fun mediaStoreTrackNumberSplitsIntoDiscAndTrack() {
        val one = Library.toTrack(raw(1, "x", track = 2014), "", "")
        assertEquals(14, one.trackNumber)
        assertEquals(2, one.disc)
        val plain = Library.toTrack(raw(2, "x", track = 7), "", "")
        assertEquals(7, plain.trackNumber)
        assertEquals(0, plain.disc)
        assertEquals(0, Library.toTrack(raw(3, "x", track = -1), "", "").trackNumber)
    }

    @Test
    fun albumArtistIsWhereATrackIsFiled() {
        assertEquals("Various", t(1, "x", artist = "Guest", albumArtist = "Various").groupArtist)
        assertEquals("Guest", t(1, "x", artist = "Guest").groupArtist)
    }

    // ---- Grouping and sorting (LibraryService.BuildAlbums / BuildArtists) ----

    @Test
    fun songsSortByTitleIgnoringCase() {
        val lib = Library.build(listOf(t(1, "beta"), t(2, "Alpha"), t(3, "Gamma")), order)
        assertEquals(listOf("Alpha", "beta", "Gamma"), lib.tracks.map { it.title })
    }

    @Test
    fun albumsGroupByAlbumArtistAndNameIgnoringCase() {
        val lib = Library.build(
            listOf(
                t(1, "One", artist = "X", album = "Hits"),
                t(2, "Two", artist = "x", album = "HITS"),
                t(3, "Three", artist = "Y", album = "Hits"), // same name, other artist: its own album
                t(4, "Four", artist = "Guest", album = "Hits", albumArtist = "X"),
            ),
            order,
        )
        assertEquals(2, lib.albums.size)
        val x = lib.albums.first { it.artist.equals("X", true) }
        assertEquals(3, x.tracks.size)
        assertEquals(setOf(1L, 2L, 4L), x.tracks.map { it.id }.toSet())
    }

    @Test
    fun albumTracksFollowDiscThenTrackWithUnnumberedLast() {
        val album = Library.buildAlbums(
            listOf(
                t(1, "No number"),
                t(2, "Disc2 Track1", track = 1, disc = 2),
                t(3, "Disc1 Track2", track = 2, disc = 1),
                t(4, "Disc1 Track1", track = 1, disc = 1),
                t(5, "Another unnumbered A"),
            ),
            order,
        ).single()
        assertEquals(listOf(5L, 1L, 4L, 3L, 2L), album.tracks.map { it.id })
        // Untagged discs (0) come first, but inside a disc unnumbered tracks go last, by title.
        assertEquals(listOf("Another unnumbered A", "No number"), album.tracks.take(2).map { it.title })
    }

    @Test
    fun albumsSortByNameAndCoverIsTheFirstTrack() {
        val albums = Library.buildAlbums(
            listOf(t(1, "b", album = "Zed", track = 2), t(2, "a", album = "Zed", track = 1), t(3, "c", album = "abc")),
            order,
        )
        assertEquals(listOf("abc", "Zed"), albums.map { it.name })
        assertEquals(2L, albums[1].artTrack.id)
    }

    @Test
    fun artistsCountTheirAlbumsAndOrderTracksByAlbumThenNumber() {
        val artists = Library.buildArtists(
            listOf(
                t(1, "s1", artist = "Bee", album = "Second", track = 1),
                t(2, "s2", artist = "Bee", album = "First", track = 2),
                t(3, "s3", artist = "bee", album = "first", track = 1),
                t(4, "s4", artist = "Ant"),
            ),
            order,
        )
        assertEquals(listOf("Ant", "Bee"), artists.map { it.name })
        val bee = artists[1]
        assertEquals(2, bee.albumCount)
        assertEquals(listOf(3L, 2L, 1L), bee.tracks.map { it.id })
    }

    @Test
    fun accentsAreKeptInSortingButCaseIsNot() {
        val lib = Library.build(listOf(t(1, "école"), t(2, "Ecole"), t(3, "eagle")), order)
        assertEquals(listOf("eagle", "Ecole", "école"), lib.tracks.map { it.title })
    }

    // ---- Search (SearchText.Fold + LibraryService.Search) ----

    @Test
    fun foldDropsAccentsAndCase() {
        assertEquals("beyonce", SearchText.fold("Beyoncé"))
        assertEquals("nino", SearchText.fold("NIÑO"))
        assertEquals("a\nb\nc", SearchText.fold("A", "B", "C"))
        assertEquals("", SearchText.fold(""))
    }

    @Test
    fun searchMatchesTitleArtistOrAlbumIgnoringAccents() {
        val lib = Library.build(
            listOf(
                t(1, "Déjà Vu", artist = "Beyoncé", album = "B'Day"),
                t(2, "Halo", artist = "Beyoncé", album = "I Am... Sasha Fierce"),
                t(3, "Other", artist = "Someone", album = "Elsewhere"),
            ),
            order,
        )
        val r = Library.search(lib, "  beyonce ")
        assertEquals(listOf("Déjà Vu", "Halo"), r.tracks.map { it.title })
        assertEquals(2, r.albums.size)
        assertEquals(listOf("Beyoncé"), r.artists.map { it.name })

        assertEquals(listOf(1L), Library.search(lib, "DEJA").tracks.map { it.id })
        assertEquals(listOf("Elsewhere"), Library.search(lib, "elsew").albums.map { it.name })
    }

    @Test
    fun searchDoesNotMatchAcrossFieldsAndHonoursTheLimit() {
        val lib = Library.build(listOf(t(1, "Love", artist = "Song")), order)
        // Fields are joined by a newline, so "love song" is not one run of text.
        assertTrue(Library.search(lib, "love song").isEmpty)
        assertTrue(Library.search(lib, "   ").isEmpty)

        val many = Library.build((1..60L).map { t(it, "Track %02d".format(it)) }, order)
        val r = Library.search(many, "track", limit = 40)
        assertEquals(40, r.tracks.size)
        assertEquals("Track 01", r.tracks.first().title)
        assertFalse(r.isEmpty)
    }

    // ---- Formatting and layout ----

    @Test
    fun timeFormatMatchesWindows() {
        assertEquals("0:00", TimeFormat.format(0))
        assertEquals("0:00", TimeFormat.format(-5000))
        assertEquals("3:07", TimeFormat.format(187_400))
        assertEquals("59:59", TimeFormat.format(3_599_000))
        assertEquals("1:00:05", TimeFormat.format(3_605_000))
    }

    @Test
    fun totalDurationAddsUp() {
        assertEquals(3_000L, Library.totalDurationMs(listOf(t(1, "a", durationMs = 1000), t(2, "b", durationMs = 2000))))
    }

    @Test
    fun layoutUsesTwoPanesOnlyWhenWide() {
        assertFalse(LayoutRules.twoPane(411)) // phone
        assertFalse(LayoutRules.twoPane(800)) // tablet portrait
        assertTrue(LayoutRules.twoPane(1280)) // tablet landscape
        assertEquals(2, LayoutRules.albumColumns(300))
        assertEquals(2, LayoutRules.albumColumns(411))
        assertEquals(4, LayoutRules.albumColumns(640))
        assertEquals(8, LayoutRules.albumColumns(1280))
    }
}
