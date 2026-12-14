package com.beyondvision.playme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaylistsTest {
    private fun track(id: Long, title: String, path: String = "Music/$title.mp3") =
        Track(id, title, "Artist", "Album", "", 0, 0, 1000, 0, "", 0, path)

    private val a = track(1, "A")
    private val b = track(2, "B")
    private val c = track(3, "C")

    private fun items(vararg t: Track) = t.map { it.toPlaylistItem() }

    @Test
    fun createTrimsNamesAndSortsIgnoringCase() {
        var book = PlaylistBook()
        val (b1, id1) = PlaylistRules.create(book, "  road trip ", items(a))
        val (b2, id2) = PlaylistRules.create(b1, "Chill")
        val (b3, id3) = PlaylistRules.create(b2, "abc")
        book = b3
        assertEquals(listOf(1L, 2L, 3L), listOf(id1, id2, id3))
        assertEquals("road trip", book.find(id1)!!.name)
        assertEquals(listOf("abc", "Chill", "road trip"), PlaylistRules.sorted(book).map { it.name })
        assertEquals(1, book.find(id1)!!.items.size)
    }

    @Test
    fun renameDeleteAppend() {
        val (start, id) = PlaylistRules.create(PlaylistBook(), "One", items(a))
        var book = PlaylistRules.rename(start, id, " Two ")
        assertEquals("Two", book.find(id)!!.name)
        book = PlaylistRules.append(book, id, items(b, c))
        assertEquals(listOf("A", "B", "C"), book.find(id)!!.items.map { it.title })
        book = PlaylistRules.delete(book, id)
        assertNull(book.find(id))
        // Ids are never reused.
        assertEquals(2L, PlaylistRules.create(book, "Next").second)
    }

    @Test
    fun removeAndMoveUseStoredPlaces() {
        val (start, id) = PlaylistRules.create(PlaylistBook(), "P", items(a, b, c))
        assertEquals(listOf("A", "C"), PlaylistRules.remove(start, id, 1).find(id)!!.items.map { it.title })
        assertEquals(listOf("B", "C", "A"), PlaylistRules.move(start, id, 0, 2).find(id)!!.items.map { it.title })
        assertEquals(listOf("A", "C", "B"), PlaylistRules.move(start, id, 2, 1).find(id)!!.items.map { it.title })
        // Out of range changes nothing.
        assertEquals(start, PlaylistRules.remove(start, id, 9))
        assertEquals(start, PlaylistRules.move(start, id, 0, 9))
    }

    @Test
    fun resolveMatchesByPathThenIdAndHidesMissingSongs() {
        val (book, id) = PlaylistRules.create(PlaylistBook(), "P", items(a, b, c))
        // After a MediaStore rebuild: A has a new id at the same path, B is gone, C keeps its id but moved.
        val newA = track(10, "A")
        val movedC = track(3, "C", path = "Music/Other/C.mp3")
        val library = listOf(newA, movedC)
        val resolved = PlaylistRules.resolve(
            book.find(id)!!, library.associateBy { it.path.lowercase() }, library.associateBy { it.id },
        )
        assertEquals(listOf(0 to newA, 2 to movedC), resolved.entries)
        // A different song that took over an old id is not matched.
        val other = track(2, "Not B", path = "Music/x.mp3")
        val r2 = PlaylistRules.resolve(book.find(id)!!, emptyMap(), mapOf(2L to other))
        assertEquals(emptyList<Pair<Int, Track>>(), r2.entries)
    }

    @Test
    fun pathMatchIgnoresCase() {
        val (book, id) = PlaylistRules.create(PlaylistBook(), "P", items(a))
        val renamed = track(50, "A", path = "music/a.MP3")
        val r = PlaylistRules.resolve(book.find(id)!!, mapOf(renamed.path.lowercase() to renamed), emptyMap())
        assertEquals(listOf(renamed), r.tracks)
    }

    @Test
    fun jsonRoundTripAndDamagedFiles() {
        val (b1, _) = PlaylistRules.create(PlaylistBook(), "Mix “ü”", items(a, b), now = 123)
        val (book, _) = PlaylistRules.create(b1, "Empty")
        assertEquals(book, PlaylistRules.fromJson(PlaylistRules.toJson(book)))
        assertNull(PlaylistRules.fromJson("{not json"))
        assertNull(PlaylistRules.fromJson("{\"playlists\": 5}"))
        // A missing nextId never hands out an id already in use.
        val noNext = PlaylistRules.fromJson("{\"playlists\":[{\"id\":7,\"name\":\"x\",\"items\":[]}]}")!!
        assertEquals(8L, noNext.nextId)
    }
}
