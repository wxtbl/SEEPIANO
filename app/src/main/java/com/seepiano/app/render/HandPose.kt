package com.seepiano.app.render

import com.seepiano.app.core.document.Hand
import com.seepiano.app.core.document.Note
import com.seepiano.app.core.document.Song
import kotlin.math.abs

data class FingerPose(
    val key: Double?,
    val pressed: Boolean,
    val press: Float = 0f,
)

data class HandPose(
    val fingers: List<FingerPose>, // index 1..5 valid (0 placeholder)
    val anchorKey: Double,
)

/**
 * 计算指定手在 [nowTick] 时刻的姿态（含 50ms 按下缓动、80ms 抬指缓出、0.25–0.6s 预备滑移）。
 */
object HandPoseCalculator {
    fun handPoseAt(song: Song, nowTick: Int, hand: Hand): HandPose? {
        val tempo = song.tempoMap
        val tNow = tempo.tickToSeconds(nowTick)

        val byFinger = mutableMapOf<Int, MutableList<Note>>()
        for (n in song.notes) {
            if (n.hand != hand) continue
            val f = n.finger ?: continue
            if (f !in 1..5) continue
            byFinger.getOrPut(f) { mutableListOf() }.add(n)
        }
        for (list in byFinger.values) {
            list.sortWith(compareBy<Note> { it.tickOn }.thenBy { it.key })
        }

        val fingers = ArrayList<FingerPose>(6)
        fingers.add(FingerPose(null, false, 0f))
        var sum = 0.0
        var cnt = 0

        for (f in 1..5) {
            val list = byFinger[f] ?: emptyList()
            var i = 0
            while (i < list.size && list[i].tickOn <= nowTick) i++
            val prev = if (i > 0) list[i - 1] else null
            val next = if (i < list.size) list[i] else null
            val active = if (prev != null && prev.tickOff > nowTick) prev else null

            var key: Double? = null
            var pressed = false
            var press = 0f

            if (active != null) {
                key = active.key.toDouble()
                pressed = true
                val dt = tNow - tempo.tickToSeconds(active.tickOn)
                press = (dt / 0.05).coerceIn(0.0, 1.0).toFloat()
            } else if (next != null) {
                val prevKey = prev?.key?.toDouble()
                val tNext = tempo.tickToSeconds(next.tickOn)
                val dist = if (prev == null) 0 else abs(next.key - prev.key)
                val lead = (0.25 + 0.012 * dist).coerceIn(0.25, 0.6)
                var start = tNext - lead
                if (prev != null) {
                    val tPrevOff = tempo.tickToSeconds(prev.tickOff)
                    if (tPrevOff > start) start = tPrevOff
                }
                val span = tNext - start
                val raw = if (span <= 1e-9) 1.0 else ((tNow - start) / span).coerceIn(0.0, 1.0)
                val eased = easeInOutCubic(raw)
                key = if (prevKey == null) next.key.toDouble() else prevKey + (next.key - prevKey) * eased
                if (prev != null) {
                    val dt = tNow - tempo.tickToSeconds(prev.tickOff)
                    press = (1.0 - dt / 0.08).coerceIn(0.0, 1.0).toFloat()
                }
            } else if (prev != null) {
                key = prev.key.toDouble()
                val dt = tNow - tempo.tickToSeconds(prev.tickOff)
                press = (1.0 - dt / 0.08).coerceIn(0.0, 1.0).toFloat()
            }

            if (key != null) {
                sum += key
                cnt++
            }
            fingers.add(FingerPose(key, pressed, press))
        }

        if (cnt == 0) return null
        return HandPose(fingers, sum / cnt)
    }

    private fun easeInOutCubic(t: Double): Double {
        if (t < 0.5) return 4.0 * t * t * t
        val f = -2.0 * t + 2.0
        return 1.0 - f * f * f / 2.0
    }
}
