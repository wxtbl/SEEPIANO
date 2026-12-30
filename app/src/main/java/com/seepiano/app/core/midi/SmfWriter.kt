package com.seepiano.app.core.midi

import java.io.ByteArrayOutputStream

/**
 * SMF 写入器：将 [MidiFile] 序列化为标准 MIDI 字节流。
 */
object SmfWriter {
    fun encode(file: MidiFile): ByteArray {
        if (file.smpte) {
            throw MidiFormatException("SMPTE 时间格式暂不支持导出")
        }
        val out = ByteArrayOutputStream()

        fun u16(v: Int) {
            out.write((v shr 8) and 0xFF)
            out.write(v and 0xFF)
        }

        fun u32(v: Int) {
            out.write((v shr 24) and 0xFF)
            out.write((v shr 16) and 0xFF)
            out.write((v shr 8) and 0xFF)
            out.write(v and 0xFF)
        }

        val trackEvents: List<List<MidiEvent>> = if (file.format == 0) {
            val merged = mutableListOf<MidiEvent>()
            for (t in file.tracks) merged.addAll(t.events)
            merged.sortBy { it.tick }
            listOf(merged)
        } else {
            file.tracks.map { it.events }
        }

        u32(0x4D546864) // MThd
        u32(6)
        u16(file.format)
        u16(trackEvents.size)
        u16(file.ppq)

        for (events in trackEvents) {
            val body = ByteArrayOutputStream()
            var lastTick = 0
            for (e in events) {
                if (e.kind == MidiEventKind.UNKNOWN) continue
                val delta = if (e.tick < lastTick) 0 else e.tick - lastTick
                lastTick = e.tick
                writeVarLen(body, delta)
                writeEvent(body, e)
            }
            // EndOfTrack
            writeVarLen(body, 0)
            body.write(0xFF)
            body.write(0x2F)
            body.write(0x00)

            val trackBytes = body.toByteArray()
            u32(0x4D54726B) // MTrk
            u32(trackBytes.size)
            out.write(trackBytes)
        }
        return out.toByteArray()
    }

    private fun writeVarLen(out: ByteArrayOutputStream, value: Int) {
        var v = value.coerceAtLeast(0)
        val bytes = mutableListOf(v and 0x7F)
        v = v ushr 7
        while (v > 0) {
            bytes.add(0x80 or (v and 0x7F))
            v = v ushr 7
        }
        for (i in bytes.lastIndex downTo 0) {
            out.write(bytes[i])
        }
    }

    private fun writeEvent(out: ByteArrayOutputStream, e: MidiEvent) {
        when (e.kind) {
            MidiEventKind.NOTE_ON -> {
                out.write(0x90 or (e.channel and 0x0F))
                out.write(e.note and 0x7F)
                out.write(e.velocity and 0x7F)
            }
            MidiEventKind.NOTE_OFF -> {
                out.write(0x80 or (e.channel and 0x0F))
                out.write(e.note and 0x7F)
                out.write(e.velocity and 0x7F)
            }
            MidiEventKind.CONTROL_CHANGE -> {
                out.write(0xB0 or (e.channel and 0x0F))
                out.write(e.controlNumber and 0x7F)
                out.write(e.controlValue and 0x7F)
            }
            MidiEventKind.PROGRAM_CHANGE -> {
                out.write(0xC0 or (e.channel and 0x0F))
                out.write(e.program and 0x7F)
            }
            MidiEventKind.PITCH_BEND -> {
                val v = (e.pitchBend + 8192).coerceIn(0, 16383)
                out.write(0xE0 or (e.channel and 0x0F))
                out.write(v and 0x7F)
                out.write((v shr 7) and 0x7F)
            }
            MidiEventKind.META -> {
                out.write(0xFF)
                out.write(e.metaType and 0xFF)
                writeVarLen(out, e.metaData.size)
                out.write(e.metaData)
            }
            MidiEventKind.SYSEX -> {
                out.write(0xF0)
                writeVarLen(out, e.metaData.size)
                out.write(e.metaData)
            }
            MidiEventKind.UNKNOWN -> Unit
        }
    }
}
