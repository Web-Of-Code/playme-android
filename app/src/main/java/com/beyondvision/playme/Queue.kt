package com.beyondvision.playme

import org.json.JSONArray
import org.json.JSONObject
import kotlin.random.Random

/**
 * The play queue's rules, ported from the Windows PlayME `PlaybackService.cs` and `SessionStore.cs`.
 * Pure: the media service applies the results to the player, and the tests run on the JVM.
 */

enum class Repeat {
    Off, All, One;

    /** Off → All → One → Off, as the Windows repeat button cycles. */
    fun next(): Repeat = when (this) {
        Off -> All
        All -> One
        One -> Off
    }
}

/** One song in the queue: its MediaStore id and its place in the original, unshuffled order. */
data class QueueEntry(val id: Long, val orig: Int)

/** A queue in play order and the index of the current song in it. */
data class QueueOrder(val entries: List<QueueEntry>, val index: Int)

object QueueRules {
    /** Previous restarts the song once it has played longer than this (given to ExoPlayer, whose rule is the same). */
    const val RESTART_AFTER_MS = 3_000L

    /** Rewind and fast forward jump this far. */
    const val SKIP_MS = 5_000L

    /**
     * A new queue from a list of songs, starting at [start]. With shuffle on, the picked song plays first and
     * the rest follow in random order (Windows `PlayItems`).
     */
    fun start(ids: List<Long>, start: Int, shuffle: Boolean, random: Random = Random): QueueOrder {
        require(ids.isNotEmpty())
        val first = start.coerceIn(0, ids.size - 1)
        val entries = ids.mapIndexed { i, id -> QueueEntry(id, i) }
        if (!shuffle || entries.size < 2) return QueueOrder(entries, first)
        val rest = entries.filterIndexed { i, _ -> i != first }.shuffled(random)
        return QueueOrder(listOf(entries[first]) + rest, 0)
    }

    /** Shuffle turned on: the current song stays and moves to the front, the rest are shuffled after it. */
    fun shuffle(queue: QueueOrder, random: Random = Random): QueueOrder {
        if (queue.entries.size < 2) return queue
        val current = queue.entries.getOrNull(queue.index) ?: return QueueOrder(queue.entries.shuffled(random), 0)
        val rest = queue.entries.filterIndexed { i, _ -> i != queue.index }.shuffled(random)
        return QueueOrder(listOf(current) + rest, 0)
    }

    /** Shuffle turned off: the original order comes back, still on the current song. */
    fun unshuffle(queue: QueueOrder): QueueOrder {
        val current = queue.entries.getOrNull(queue.index)
        val sorted = queue.entries.sortedBy { it.orig }
        return QueueOrder(sorted, if (current == null) 0 else sorted.indexOf(current))
    }

    /** Where a seek by [deltaMs] lands, kept inside the song. */
    fun seekTarget(positionMs: Long, deltaMs: Long, durationMs: Long): Long {
        val target = positionMs + deltaMs
        val capped = if (durationMs > 0) minOf(target, durationMs) else target
        return maxOf(0L, capped)
    }

    /** The next item to try after [index] fails to play, or -1 (Windows skips a bad file only forwards). */
    fun afterFailure(index: Int, size: Int): Int = if (index + 1 < size) index + 1 else -1
}

/** What is saved so the next launch resumes where the last one stopped. */
data class SessionState(
    val entries: List<QueueEntry>,
    val index: Int,
    val positionMs: Long,
    val shuffle: Boolean,
    val repeat: Repeat,
) {
    fun toJson(): String = JSONObject()
        .put("version", 1)
        .put("ids", JSONArray(entries.map { it.id }))
        .put("orig", JSONArray(entries.map { it.orig }))
        .put("index", index)
        .put("positionMs", positionMs)
        .put("shuffle", shuffle)
        .put("repeat", repeat.name)
        .toString()

    /**
     * The session with songs whose files are gone left out. If the current song is gone, the first remaining
     * song becomes current from its start (Windows `RestoreSessionAsync`). Null when nothing is left.
     */
    fun restore(existing: Set<Long>): SessionState? {
        val current = entries.getOrNull(index)
        val kept = entries.filter { it.id in existing }
        if (kept.isEmpty()) return null
        val at = if (current != null && current.id in existing) kept.indexOf(current) else -1
        return copy(entries = kept, index = maxOf(at, 0), positionMs = if (at >= 0) positionMs else 0L)
    }

    companion object {
        /** Reads a saved session; a damaged or unknown file gives null, never an exception. */
        fun fromJson(text: String): SessionState? = try {
            val o = JSONObject(text)
            val ids = o.getJSONArray("ids")
            val orig = o.optJSONArray("orig")
            val entries = (0 until ids.length()).map { i ->
                QueueEntry(ids.getLong(i), orig?.optInt(i, i) ?: i)
            }
            SessionState(
                entries = entries,
                index = o.optInt("index", 0).coerceIn(0, maxOf(0, entries.size - 1)),
                positionMs = maxOf(0L, o.optLong("positionMs", 0L)),
                shuffle = o.optBoolean("shuffle", false),
                repeat = Repeat.entries.firstOrNull { it.name == o.optString("repeat") } ?: Repeat.Off,
            )
        } catch (_: Exception) {
            null
        }
    }
}
