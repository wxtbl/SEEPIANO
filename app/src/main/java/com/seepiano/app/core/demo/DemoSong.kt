package com.seepiano.app.core.demo

import com.seepiano.app.core.document.Song
import com.seepiano.app.core.document.SongBuilder
import com.seepiano.app.core.midi.MidiEvent
import com.seepiano.app.core.midi.MidiEventKind
import com.seepiano.app.core.midi.MidiFile
import com.seepiano.app.core.midi.MidiTrack

/**
 * 内置演示曲（程序化生成）：欢乐颂开头 + 左手分解和弦伴奏（PPQ=480，120 BPM，约 8 秒）。
 */
object DemoSong {
    fun build(): Song {
        val melodyEvents = mutableListOf<MidiEvent>()
        val melody = intArrayOf(64, 64, 65, 67, 67, 65, 64, 62, 60, 60, 62, 64, 64, 62, 62)
        var tick = 0
        for (key in melody) {
            melodyEvents.add(
                MidiEvent(tick = tick, kind = MidiEventKind.NOTE_ON, channel = 0, note = key, velocity = 96, track = 1)
            )
            melodyEvents.add(
                MidiEvent(tick = tick + 400, kind = MidiEventKind.NOTE_OFF, channel = 0, note = key, track = 1)
            )
            tick += 480
        }

        val bassEvents = mutableListOf<MidiEvent>()
        val bass = arrayOf(
            intArrayOf(48, 52, 55),
            intArrayOf(43, 47, 50),
            intArrayOf(45, 48, 52),
            intArrayOf(41, 45, 48),
        )
        for (bar in bass.indices) {
            for (i in 0 until 3) {
                val key = bass[bar][i]
                val t = bar * 1920 + i * 640
                bassEvents.add(
                    MidiEvent(tick = t, kind = MidiEventKind.NOTE_ON, channel = 1, note = key, velocity = 80, track = 2)
                )
                bassEvents.add(
                    MidiEvent(tick = t + 560, kind = MidiEventKind.NOTE_OFF, channel = 1, note = key, track = 2)
                )
            }
        }

        val file = MidiFile(
            format = 1,
            ppq = 480,
            tracks = listOf(
                MidiTrack(
                    mutableListOf(
                        MidiEvent(
                            tick = 0,
                            kind = MidiEventKind.META,
                            metaType = 0x51,
                            metaData = byteArrayOf(0x07, 0xA1.toByte(), 0x20), // 120 BPM
                        )
                    )
                ),
                MidiTrack(melodyEvents),
                MidiTrack(bassEvents),
            ),
        )
        return SongBuilder.build(file)
    }
}
