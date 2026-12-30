package com.seepiano.app.core.time

import com.seepiano.app.core.midi.MidiEventKind
import com.seepiano.app.core.midi.MidiFile
import kotlin.math.floor
import kotlin.math.roundToInt

data class TempoEvent(
    val tick: Int,
    val secondsPerQuarter: Double,
)

data class TimeSigEvent(
    val tick: Int,
    val numerator: Int,
    val denominator: Int,
) {
    val beatLengthInQuarters: Double get() = 4.0 / denominator
}

/**
 * Tempo Map：基于 Tempo / Time Signature 事件的分段线性积分换算（tick ↔ 秒）。
 */
class TempoMap(
    val ppq: Int,
    tempoList: List<TempoEvent> = emptyList(),
    timeSigList: List<TimeSigEvent> = emptyList(),
) {
    val tempos: List<TempoEvent>
    val timeSigs: List<TimeSigEvent>

    init {
        require(ppq > 0) { "PPQ 必须大于 0（SMPTE 时间格式不受支持）" }
        val sortedTempos = tempoList.sortedBy { it.tick }.toMutableList()
        if (sortedTempos.isEmpty()) {
            sortedTempos.add(TempoEvent(0, 0.5)) // 120 BPM
        } else if (sortedTempos.first().tick > 0) {
            sortedTempos.add(0, TempoEvent(0, 0.5))
        }
        tempos = sortedTempos

        val sortedTimeSigs = timeSigList.sortedBy { it.tick }.toMutableList()
        if (sortedTimeSigs.isEmpty()) {
            sortedTimeSigs.add(TimeSigEvent(0, 4, 4))
        } else if (sortedTimeSigs.first().tick > 0) {
            sortedTimeSigs.add(0, TimeSigEvent(0, 4, 4))
        }
        timeSigs = sortedTimeSigs
    }

    fun tickToSeconds(tick: Int): Double {
        if (tick <= 0) return 0.0
        var seconds = 0.0
        var lastTick = 0
        var spq = tempos.first().secondsPerQuarter
        for (t in tempos) {
            if (t.tick >= tick) break
            seconds += (t.tick - lastTick).toDouble() / ppq * spq
            lastTick = t.tick
            spq = t.secondsPerQuarter
        }
        return seconds + (tick - lastTick).toDouble() / ppq * spq
    }

    fun secondsToTick(seconds: Double): Int {
        if (seconds <= 0.0) return 0
        var remaining = seconds
        var lastTick = 0
        var spq = tempos.first().secondsPerQuarter
        for (t in tempos) {
            val segSeconds = (t.tick - lastTick).toDouble() / ppq * spq
            if (remaining < segSeconds) break
            remaining -= segSeconds
            lastTick = t.tick
            spq = t.secondsPerQuarter
        }
        return lastTick + (remaining / spq * ppq).roundToInt()
    }

    fun tickRangeToSeconds(tickStart: Int, tickEnd: Int): Double =
        tickToSeconds(tickEnd) - tickToSeconds(tickStart)

    fun barAtTick(tick: Int): Int {
        var bar = 0
        var lastTick = 0
        var beatsPerBar = 4.0
        for (ts in timeSigs) {
            if (ts.tick >= tick) break
            bar += floor((ts.tick - lastTick).toDouble() / ppq / beatsPerBar).toInt()
            beatsPerBar = ts.numerator * ts.beatLengthInQuarters
            lastTick = ts.tick
        }
        return bar + floor((tick - lastTick).toDouble() / ppq / beatsPerBar).toInt()
    }

    fun barStartTick(bar: Int): Int {
        var bars = 0
        var lastTick = 0
        var beatsPerBar = 4.0
        for (ts in timeSigs) {
            val barsInSeg = floor((ts.tick - lastTick).toDouble() / ppq / beatsPerBar).toInt()
            if (bars + barsInSeg > bar) break
            bars += barsInSeg
            beatsPerBar = ts.numerator * ts.beatLengthInQuarters
            lastTick = ts.tick
        }
        return lastTick + ((bar - bars) * beatsPerBar * ppq).roundToInt()
    }

    fun timeSigAt(tick: Int): TimeSigEvent {
        var current = timeSigs.first()
        for (ts in timeSigs) {
            if (ts.tick > tick) break
            current = ts
        }
        return current
    }

    fun tempoAtTick(tick: Int): TempoEvent {
        var current = tempos.first()
        for (t in tempos) {
            if (t.tick > tick) break
            current = t
        }
        return current
    }

    fun bpmAtTick(tick: Int): Double = 60.0 / tempoAtTick(tick).secondsPerQuarter

    companion object {
        fun fromMidi(file: MidiFile): TempoMap {
            val tempos = mutableListOf<TempoEvent>()
            val timeSigs = mutableListOf<TimeSigEvent>()
            for (e in file.allEvents()) {
                if (e.kind != MidiEventKind.META) continue
                if (e.metaType == 0x51 && e.metaData.size >= 3) {
                    val us = ((e.metaData[0].toInt() and 0xFF) shl 16) or
                        ((e.metaData[1].toInt() and 0xFF) shl 8) or
                        (e.metaData[2].toInt() and 0xFF)
                    if (us > 0) {
                        tempos.add(TempoEvent(e.tick, us / 1_000_000.0))
                    }
                } else if (e.metaType == 0x58 && e.metaData.size >= 2) {
                    val num = e.metaData[0].toInt() and 0xFF
                    val den = 1 shl (e.metaData[1].toInt() and 0xFF)
                    timeSigs.add(TimeSigEvent(e.tick, num, den))
                }
            }
            return TempoMap(ppq = file.ppq, tempoList = tempos, timeSigList = timeSigs)
        }
    }
}
