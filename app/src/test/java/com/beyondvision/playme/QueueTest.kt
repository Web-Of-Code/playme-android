package com.beyondvision.playme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class QueueTest {
    private val ids = listOf(10L, 11L, 12L, 13L, 14L)

    @Test
    fun repeatCyclesOffAllOne() {
        assertEquals(Repeat.All, Repeat.Off.next())
        assertEquals(Repeat.One, Repeat.All.next())
        assertEquals(Repeat.Off, Repeat.One.next())
    }

    @Test
    fun startWithoutShuffleKeepsOrderAndPick() {
        val q = QueueRules.start(ids, 2, shuffle = false)
        assertEquals(ids, q.entries.map { it.id })
        assertEquals(2, q.index)
        assertEquals(4, QueueRules.start(ids, 99, shuffle = false).index)
    }

    @Test
    fun startWithShufflePlaysThePickFirstAndKeepsEverySong() {
        repeat(20) { seed ->
            val q = QueueRules.start(ids, 3, shuffle = true, random = Random(seed))
            assertEquals(0, q.index)
            assertEquals(13L, q.entries.first().id)
            assertEquals(ids.toSet(), q.entries.map { it.id }.toSet())
            assertEquals(ids.size, q.entries.size)
        }
    }

    @Test
    fun shuffleThenUnshuffleRestoresOriginalOrderOnTheCurrentSong() {
        val start = QueueRules.start(ids, 1, shuffle = false)
        val shuffled = QueueRules.shuffle(start, Random(7))
        assertEquals(0, shuffled.index)
        assertEquals(11L, shuffled.entries[0].id)
        // Play on two songs, then turn shuffle off.
        val later = shuffled.copy(index = 2)
        val current = later.entries[2].id
        val back = QueueRules.unshuffle(later)
        assertEquals(ids, back.entries.map { it.id })
        assertEquals(current, back.entries[back.index].id)
    }

    @Test
    fun shuffleOfOneSongChangesNothing() {
        val q = QueueRules.start(listOf(5L), 0, shuffle = false)
        assertEquals(q, QueueRules.shuffle(q, Random(1)))
    }

    @Test
    fun seekStaysInsideTheSong() {
        assertEquals(0L, QueueRules.seekTarget(2_000, -QueueRules.SKIP_MS, 60_000))
        assertEquals(60_000L, QueueRules.seekTarget(58_000, QueueRules.SKIP_MS, 60_000))
        assertEquals(15_000L, QueueRules.seekTarget(10_000, QueueRules.SKIP_MS, 0)) // length not known yet
    }

    @Test
    fun aFailedSongSkipsForwardOnly() {
        assertEquals(3, QueueRules.afterFailure(2, 5))
        assertEquals(-1, QueueRules.afterFailure(4, 5))
    }

    @Test
    fun sessionRoundTrips() {
        val s = SessionState(listOf(QueueEntry(3, 1), QueueEntry(1, 0)), 1, 42_500, true, Repeat.One)
        assertEquals(s, SessionState.fromJson(s.toJson()))
    }

    @Test
    fun damagedSessionReadsAsNothing() {
        assertNull(SessionState.fromJson(""))
        assertNull(SessionState.fromJson("{not json"))
        assertNull(SessionState.fromJson("{\"index\":1}"))
        val odd = SessionState.fromJson("{\"ids\":[7,8],\"index\":9,\"positionMs\":-5,\"repeat\":\"Loud\"}")!!
        assertEquals(1, odd.index)
        assertEquals(0L, odd.positionMs)
        assertEquals(Repeat.Off, odd.repeat)
        assertEquals(listOf(0, 1), odd.entries.map { it.orig })
    }

    @Test
    fun restoreDropsMissingSongsAndKeepsTheSpot() {
        val s = SessionState(ids.mapIndexed { i, id -> QueueEntry(id, i) }, 2, 30_000, false, Repeat.All)
        val kept = s.restore(setOf(10L, 12L, 14L))!!
        assertEquals(listOf(10L, 12L, 14L), kept.entries.map { it.id })
        assertEquals(1, kept.index)
        assertEquals(30_000L, kept.positionMs)
        assertEquals(Repeat.All, kept.repeat)
    }

    @Test
    fun restoreWithCurrentSongGoneStartsTheFirstFromZero() {
        val s = SessionState(ids.mapIndexed { i, id -> QueueEntry(id, i) }, 2, 30_000, false, Repeat.Off)
        val kept = s.restore(setOf(11L, 13L))!!
        assertEquals(0, kept.index)
        assertEquals(0L, kept.positionMs)
        assertNull(s.restore(emptySet()))
    }
}
