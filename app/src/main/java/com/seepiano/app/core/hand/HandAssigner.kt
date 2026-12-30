package com.seepiano.app.core.hand

import com.seepiano.app.core.document.Hand
import com.seepiano.app.core.document.Note
import com.seepiano.app.core.document.Song
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class HandFinger(
    val hand: Hand,
    val finger: Int,
)

data class HandAssignResult(
    val splitKey: Int,
    val assignment: Map<Int, HandFinger>,
)

/**
 * 确定性左右手/手指启发式自动分配器。
 */
object HandAssigner {
    private val homeRight = intArrayOf(0, 60, 62, 64, 65, 67)
    private val homeLeft = intArrayOf(0, 55, 53, 52, 50, 48)

    fun chooseSplitKey(notes: List<Note>, fallback: Int = 60): Int {
        if (notes.isEmpty()) return fallback
        var minKey = 127
        var maxKey = 0
        var totalDur = 0.0
        for (n in notes) {
            minKey = min(minKey, n.key)
            maxKey = max(maxKey, n.key)
            totalDur += n.durationTicks
        }
        if (maxKey - minKey < 12 || totalDur <= 0.0) return fallback

        val chordMin = mutableMapOf<Int, Int>()
        val chordMax = mutableMapOf<Int, Int>()
        for (n in notes) {
            chordMin[n.tickOn] = min(chordMin[n.tickOn] ?: 127, n.key)
            chordMax[n.tickOn] = max(chordMax[n.tickOn] ?: 0, n.key)
        }

        var best = fallback
        var bestScore = Double.POSITIVE_INFINITY
        for (s in (minKey + 1)..maxKey) {
            var leftDur = 0.0
            var rightDur = 0.0
            var crossing = 0
            for (n in notes) {
                if (n.key < s) leftDur += n.durationTicks else rightDur += n.durationTicks
            }
            for (t in chordMin.keys) {
                if ((chordMin[t] ?: 127) < s && (chordMax[t] ?: 0) >= s) crossing++
            }
            val score = abs(leftDur - rightDur) / totalDur + crossing * 0.5
            if (score < bestScore) {
                bestScore = score
                best = s
            }
        }
        return best
    }

    fun assign(song: Song, splitKey: Int? = null): HandAssignResult {
        val left = mutableListOf<Note>()
        val right = mutableListOf<Note>()
        val chosenSplit: Int

        if (splitKey == null && tryAssignByTrack(song.notes)) {
            for (n in song.notes) {
                if (n.hand == Hand.LEFT) left.add(n) else right.add(n)
            }
            chosenSplit = right.minOfOrNull { it.key } ?: chooseSplitKey(song.notes)
        } else {
            chosenSplit = splitKey ?: chooseSplitKey(song.notes)
            for (n in song.notes) {
                if (n.key < chosenSplit) {
                    n.hand = Hand.LEFT
                    left.add(n)
                } else {
                    n.hand = Hand.RIGHT
                    right.add(n)
                }
            }
        }

        assignFingers(left, Hand.LEFT)
        assignFingers(right, Hand.RIGHT)

        val assignment = mutableMapOf<Int, HandFinger>()
        for (n in song.notes) {
            val h = n.hand ?: continue
            val f = n.finger ?: continue
            assignment[n.id] = HandFinger(h, f)
        }
        return HandAssignResult(chosenSplit, assignment)
    }

    private fun tryAssignByTrack(notes: List<Note>): Boolean {
        if (notes.isEmpty()) return false
        val byTrack = notes.groupBy { it.track }
        if (byTrack.size != 2) return false
        val tracks = byTrack.values.toList()
        val aMin = tracks[0].minOf { it.key }
        val aMax = tracks[0].maxOf { it.key }
        val bMin = tracks[1].minOf { it.key }
        val bMax = tracks[1].maxOf { it.key }

        val (low, high) = when {
            aMax < bMin -> tracks[0] to tracks[1]
            bMax < aMin -> tracks[1] to tracks[0]
            else -> return false
        }
        for (n in low) n.hand = Hand.LEFT
        for (n in high) n.hand = Hand.RIGHT
        return true
    }

    private fun assignFingers(notes: MutableList<Note>, hand: Hand) {
        if (notes.isEmpty()) return
        notes.sortWith(compareBy<Note> { it.tickOn }.thenBy { it.key })
        val groups = notes.groupBy { it.tickOn }
        val ticks = groups.keys.sorted()

        val lastKey = arrayOfNulls<Int>(6)
        val freeAt = IntArray(6)
        val home = if (hand == Hand.RIGHT) homeRight else homeLeft

        for (t in ticks) {
            val sorted = groups[t]!!.sortedBy { it.key }
            if (sorted.size > 1) {
                val order = if (hand == Hand.RIGHT) intArrayOf(1, 2, 3, 4, 5) else intArrayOf(5, 4, 3, 2, 1)
                for (i in sorted.indices) {
                    val finger = order[i % order.size]
                    sorted[i].finger = finger
                    lastKey[finger] = sorted[i].key
                    freeAt[finger] = sorted[i].tickOff
                }
            } else {
                val n = sorted.single()
                var bestFinger = 1
                var bestCost = Double.POSITIVE_INFINITY
                for (f in 1..5) {
                    val last = lastKey[f]
                    var cost = if (last == null) {
                        abs(n.key - home[f]) * 1.5
                    } else {
                        abs(n.key - last).toDouble()
                    }
                    if (freeAt[f] > n.tickOn) cost += 100.0
                    cost += if (hand == Hand.RIGHT) f * 0.01 else (6 - f) * 0.01
                    if (cost < bestCost) {
                        bestCost = cost
                        bestFinger = f
                    }
                }
                n.finger = bestFinger
                lastKey[bestFinger] = n.key
                freeAt[bestFinger] = n.tickOff
            }
        }
    }
}
