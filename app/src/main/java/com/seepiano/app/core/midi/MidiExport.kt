package com.seepiano.app.core.midi

import com.seepiano.app.core.document.Song

/**
 * 导出编辑后的 MIDI：以 Song.notes 为准重建 note on/off 事件，
 * 保留原 midiFile 的其它事件（Tempo Map / 拍号 / 轨道名 / 控制器等）。
 * 导出始终为 Format 1、恰好 2 个轨道（音符按 note.track 0/1 分轨）。
 */
object MidiExport {
    fun buildEditedMidiFile(song: Song): MidiFile {
        val original = song.midiFile
        val out = arrayOf(mutableListOf<MidiEvent>(), mutableListOf<MidiEvent>())

        val keepPerTrack = original.tracks.size == 2
        for (t in original.tracks.indices) {
            val dest = if (keepPerTrack) t else 0
            for (e in original.tracks[t].events) {
                if (e.kind == MidiEventKind.NOTE_ON || e.kind == MidiEventKind.NOTE_OFF) continue
                if (e.kind == MidiEventKind.META && e.metaType == 0x2F) continue
                out[dest].add(e)
            }
        }

        for (n in song.notes) {
            val t = if (n.track == 1) 1 else 0
            out[t].add(
                MidiEvent(
                    tick = n.tickOn,
                    kind = MidiEventKind.NOTE_ON,
                    channel = n.channel,
                    note = n.key,
                    velocity = n.velocity,
                    track = t,
                )
            )
            out[t].add(
                MidiEvent(
                    tick = n.tickOff,
                    kind = MidiEventKind.NOTE_OFF,
                    channel = n.channel,
                    note = n.key,
                    velocity = 0,
                    track = t,
                )
            )
        }

        val sortedTracks = out.map { MidiTrack(sortedEvents(it).toMutableList()) }
        return MidiFile(format = 1, ppq = original.ppq, tracks = sortedTracks)
    }

    private fun sortedEvents(events: List<MidiEvent>): List<MidiEvent> {
        fun rank(e: MidiEvent): Int = when (e.kind) {
            MidiEventKind.NOTE_OFF -> 0
            MidiEventKind.NOTE_ON -> 2
            else -> 1
        }
        return events.withIndex()
            .sortedWith(compareBy<IndexedValue<MidiEvent>> { it.value.tick }
                .thenBy { rank(it.value) }
                .thenBy { it.index })
            .map { it.value }
    }

    fun exportEditedMidiBytes(song: Song): ByteArray =
        SmfWriter.encode(buildEditedMidiFile(song))

    fun suggestedExportName(sourceName: String?): String {
        if (sourceName.isNullOrBlank()) return "seepiano_export.mid"
        val lower = sourceName.lowercase()
        return when {
            lower.endsWith(".midi") -> "${sourceName.dropLast(5)}.edited.midi"
            lower.endsWith(".mid") -> "${sourceName.dropLast(4)}.edited.mid"
            else -> "$sourceName.edited.mid"
        }
    }
}
