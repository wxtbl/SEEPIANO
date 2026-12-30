package com.seepiano.app.core.document

import com.seepiano.app.core.midi.MidiEvent
import com.seepiano.app.core.midi.MidiEventKind
import com.seepiano.app.core.midi.MidiFile
import com.seepiano.app.core.time.TempoMap
import kotlin.math.roundToInt

enum class Hand { LEFT, RIGHT }

class Note(
    val id: Int,
    var track: Int,
    val channel: Int,
    var key: Int,
    var tickOn: Int,
    var tickOff: Int,
    var velocity: Int,
    var hand: Hand? = null,
    var finger: Int? = null,
) {
    val durationTicks: Double get() = (tickOff - tickOn).toDouble()

    fun copy(): Note = Note(
        id = id,
        track = track,
        channel = channel,
        key = key,
        tickOn = tickOn,
        tickOff = tickOff,
        velocity = velocity,
        hand = hand,
        finger = finger,
    )
}

data class SustainPedalEvent(
    val tick: Int,
    val channel: Int,
    val down: Boolean,
)

class Song(
    val ppq: Int,
    val tempoMap: TempoMap,
    val notes: MutableList<Note>,
    val midiFile: MidiFile,
    val pedals: List<SustainPedalEvent> = emptyList(),
) {
    private var pedalStarts: Map<Int, IntArray>? = null
    private var pedalEnds: Map<Int, IntArray>? = null
    private var endTickCache: Double? = null
    private var prefixMaxSoundingEnd: IntArray? = null
    private var cachedOnSeconds: DoubleArray? = null
    private var cachedOffSeconds: DoubleArray? = null

    private fun ensureRenderCache() {
        if (prefixMaxSoundingEnd != null && cachedOnSeconds != null && cachedOffSeconds != null) return
        val n = notes.size
        val pref = IntArray(n)
        val onSec = DoubleArray(n)
        val offSec = DoubleArray(n)
        var maxEnd = 0
        for (i in 0 until n) {
            val note = notes[i]
            val end = soundingEndTick(note)
            if (end > maxEnd) maxEnd = end
            pref[i] = maxEnd
            onSec[i] = tempoMap.tickToSeconds(note.tickOn)
            offSec[i] = tempoMap.tickToSeconds(note.tickOff)
        }
        prefixMaxSoundingEnd = pref
        cachedOnSeconds = onSec
        cachedOffSeconds = offSec
    }

    fun noteOnSecondsAt(index: Int): Double {
        ensureRenderCache()
        return cachedOnSeconds!![index]
    }

    fun noteOffSecondsAt(index: Int): Double {
        ensureRenderCache()
        return cachedOffSeconds!![index]
    }

    /**
     * 二分查找第一个 prefixMaxSoundingEnd[i] > minTick 的索引（O(log N)），避免每帧从 0 扫描整首曲子。
     */
    fun firstIndexEndingAfter(minTick: Int): Int {
        ensureRenderCache()
        val pref = prefixMaxSoundingEnd!!
        var lo = 0
        var hi = pref.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (pref[mid] <= minTick) lo = mid + 1 else hi = mid
        }
        return lo
    }

    /**
     * 二分查找第一个 tickOn > maxTick 的索引（O(log N)）。
     */
    fun firstIndexStartingAfter(maxTick: Int): Int {
        var lo = 0
        var hi = notes.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (notes[mid].tickOn <= maxTick) lo = mid + 1 else hi = mid
        }
        return lo
    }

    private fun buildPedalSegments() {
        val starts = mutableMapOf<Int, MutableList<Int>>()
        val ends = mutableMapOf<Int, MutableList<Int>>()
        val open = mutableMapOf<Int, Int>()
        for (p in pedals) {
            if (p.down) {
                open.putIfAbsent(p.channel, p.tick)
            } else {
                val s = open.remove(p.channel)
                if (s != null) {
                    starts.getOrPut(p.channel) { mutableListOf() }.add(s)
                    ends.getOrPut(p.channel) { mutableListOf() }.add(p.tick)
                }
            }
        }
        pedalStarts = starts.mapValues { it.value.toIntArray() }
        pedalEnds = ends.mapValues { it.value.toIntArray() }
    }

    /**
     * 含延音踏板（CC64）效果后的实际收音 tick。O(log S) 二分查找。
     */
    fun soundingEndTick(note: Note): Int {
        val t = note.tickOff
        if (pedals.isEmpty()) return t
        if (pedalStarts == null) buildPedalSegments()
        val starts = pedalStarts?.get(note.channel) ?: return t
        val ends = pedalEnds?.get(note.channel) ?: return t
        var lo = 0
        var hi = starts.size - 1
        var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (starts[mid] <= t) {
                ans = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        if (ans >= 0 && t < ends[ans]) return ends[ans]
        return t
    }

    val endTick: Double
        get() {
            endTickCache?.let { return it }
            if (notes.isEmpty()) {
                endTickCache = 0.0
                return 0.0
            }
            var maxEnd = 0
            for (n in notes) {
                val e = soundingEndTick(n)
                if (e > maxEnd) maxEnd = e
            }
            val result = maxEnd.toDouble()
            endTickCache = result
            return result
        }

    fun invalidateTimingCache() {
        endTickCache = null
        prefixMaxSoundingEnd = null
        cachedOnSeconds = null
        cachedOffSeconds = null
    }

    val durationSeconds: Double
        get() = tempoMap.tickToSeconds(endTick.roundToInt())

    fun nextNoteId(): Int = (notes.maxOfOrNull { it.id } ?: -1) + 1
}

object SongBuilder {
    private class OpenNote(
        val id: Int,
        val track: Int,
        val event: MidiEvent,
    )

    fun build(file: MidiFile): Song {
        val tempoMap = TempoMap.fromMidi(file)
        val open = mutableMapOf<Int, MutableList<OpenNote>>()
        val notes = mutableListOf<Note>()
        var nextId = 0

        for (t in file.tracks.indices) {
            val track = file.tracks[t]
            for (e in track.events) {
                val k = (e.channel shl 8) or e.note
                if (e.kind == MidiEventKind.NOTE_ON && e.velocity > 0) {
                    open.getOrPut(k) { mutableListOf() }.add(OpenNote(nextId++, t, e))
                } else if (e.kind == MidiEventKind.NOTE_OFF) {
                    val list = open[k]
                    if (!list.isNullOrEmpty()) {
                        val o = list.removeAt(0)
                        notes.add(
                            Note(
                                id = o.id,
                                track = o.track,
                                channel = e.channel,
                                key = e.note,
                                tickOn = o.event.tick,
                                tickOff = e.tick,
                                velocity = o.event.velocity,
                            )
                        )
                    }
                }
            }
            val lastTick = track.events.lastOrNull()?.tick ?: 0
            for (list in open.values) {
                val toClose = list.filter { it.track == t }
                for (o in toClose) {
                    notes.add(
                        Note(
                            id = o.id,
                            track = o.track,
                            channel = o.event.channel,
                            key = o.event.note,
                            tickOn = o.event.tick,
                            tickOff = lastTick,
                            velocity = o.event.velocity,
                        )
                    )
                    list.remove(o)
                }
            }
        }

        notes.sortWith(compareBy<Note> { it.tickOn }.thenBy { it.id })

        val pedals = mutableListOf<SustainPedalEvent>()
        for (track in file.tracks) {
            for (e in track.events) {
                if (e.kind == MidiEventKind.CONTROL_CHANGE && e.controlNumber == 64) {
                    pedals.add(SustainPedalEvent(e.tick, e.channel, e.controlValue >= 64))
                }
            }
        }
        pedals.sortBy { it.tick }

        return Song(
            ppq = file.ppq,
            tempoMap = tempoMap,
            notes = notes,
            midiFile = file,
            pedals = pedals,
        )
    }
}
