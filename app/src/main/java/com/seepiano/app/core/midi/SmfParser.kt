package com.seepiano.app.core.midi

/**
 * Standard MIDI File (SMF) 解析器（纯 Kotlin）。
 * 支持 Format 0/1/2、多轨、running status、Note On（vel=0 视为 Note Off）、
 * Meta 事件（tempo / time signature / track name 等）与 sysex 跳过。
 */
object SmfParser {
    private const val HEADER_ID = 0x4D546864 // 'MThd'
    private const val TRACK_ID = 0x4D54726B  // 'MTrk'

    fun parse(bytes: ByteArray): MidiFile {
        val r = Reader(bytes)
        val headerId = r.readU32()
        if (headerId != HEADER_ID) {
            throw MidiFormatException(
                "不是合法的 MIDI 文件：缺少 MThd 头（前 4 字节应为 4D 54 68 64）",
                offset = 0,
            )
        }
        val headerLen = r.readU32()
        if (headerLen < 6) {
            throw MidiFormatException("MThd 头长度异常：$headerLen（应 ≥ 6）", offset = r.pos - 4)
        }
        val format = r.readU16()
        val trackCount = r.readU16()
        val division = r.readU16()
        r.skip(headerLen - 6)

        if (format > 2) {
            throw MidiFormatException("不支持的 SMF 格式：$format（仅支持 0/1/2）")
        }
        val smpte = (division and 0x8000) != 0
        val ppq = if (smpte) 0 else division
        if (!smpte && ppq <= 0) {
            throw MidiFormatException("非法的 PPQ 值：$division")
        }

        val tracks = ArrayList<MidiTrack>(trackCount)
        for (t in 0 until trackCount) {
            val id = r.readU32()
            if (id != TRACK_ID) {
                throw MidiFormatException("第 $t 条轨道缺少 MTrk 标记", offset = r.pos - 4)
            }
            val len = r.readU32()
            val end = r.pos + len
            if (end > r.length || len < 0) {
                throw MidiFormatException(
                    "轨道 $t 数据越界（声明 $len 字节，仅剩 ${r.length - r.pos}）",
                    offset = r.pos,
                )
            }
            tracks.add(parseTrack(r, end, t))
            if (r.pos != end) {
                throw MidiFormatException("轨道 $t 事件长度与实际不符", offset = r.pos)
            }
        }
        return MidiFile(format = format, ppq = ppq, tracks = tracks, smpte = smpte)
    }

    private fun parseTrack(r: Reader, end: Int, trackIndex: Int): MidiTrack {
        val events = mutableListOf<MidiEvent>()
        var tick = 0
        var runningStatus: Int? = null
        while (r.pos < end) {
            tick += r.readVarLen()
            var status = r.peek()
            if (status < 0x80) {
                status = runningStatus ?: throw MidiFormatException(
                    "数据字节出现在状态字节之前（缺少 running status 目标）",
                    offset = r.pos,
                )
            } else {
                status = r.readU8()
            }

            if (status in 0x80..0xEF) {
                runningStatus = status
                val kindByte = status and 0xF0
                val channel = status and 0x0F
                when (kindByte) {
                    0x80, 0x90 -> {
                        val note = r.readU8()
                        val vel = r.readU8()
                        val isOff = kindByte == 0x80 || vel == 0
                        events.add(
                            MidiEvent(
                                tick = tick,
                                kind = if (isOff) MidiEventKind.NOTE_OFF else MidiEventKind.NOTE_ON,
                                channel = channel,
                                note = note,
                                velocity = vel,
                                track = trackIndex,
                            )
                        )
                    }
                    0xA0 -> {
                        // Polyphonic key pressure (2 data bytes)
                        r.readU8()
                        r.readU8()
                        events.add(MidiEvent(tick = tick, kind = MidiEventKind.UNKNOWN, channel = channel, track = trackIndex))
                    }
                    0xB0 -> {
                        events.add(
                            MidiEvent(
                                tick = tick,
                                kind = MidiEventKind.CONTROL_CHANGE,
                                channel = channel,
                                controlNumber = r.readU8(),
                                controlValue = r.readU8(),
                                track = trackIndex,
                            )
                        )
                    }
                    0xC0 -> {
                        events.add(
                            MidiEvent(
                                tick = tick,
                                kind = MidiEventKind.PROGRAM_CHANGE,
                                channel = channel,
                                program = r.readU8(),
                                track = trackIndex,
                            )
                        )
                    }
                    0xD0 -> {
                        events.add(
                            MidiEvent(
                                tick = tick,
                                kind = MidiEventKind.UNKNOWN,
                                channel = channel,
                                note = r.readU8(),
                                track = trackIndex,
                            )
                        )
                    }
                    0xE0 -> {
                        val lo = r.readU8()
                        val hi = r.readU8()
                        events.add(
                            MidiEvent(
                                tick = tick,
                                kind = MidiEventKind.PITCH_BEND,
                                channel = channel,
                                pitchBend = ((hi shl 7) or lo) - 8192,
                                track = trackIndex,
                            )
                        )
                    }
                }
            } else if (status == 0xFF) {
                val metaType = r.readU8()
                val len = r.readVarLen()
                val data = r.readBytes(len)
                events.add(
                    MidiEvent(
                        tick = tick,
                        kind = MidiEventKind.META,
                        metaType = metaType,
                        metaData = data,
                        track = trackIndex,
                    )
                )
            } else if (status == 0xF0 || status == 0xF7) {
                val len = r.readVarLen()
                val data = r.readBytes(len)
                events.add(
                    MidiEvent(
                        tick = tick,
                        kind = MidiEventKind.SYSEX,
                        metaData = data,
                        track = trackIndex,
                    )
                )
            } else {
                events.add(MidiEvent(tick = tick, kind = MidiEventKind.UNKNOWN, track = trackIndex))
                if (status == 0xF1 || status == 0xF3) {
                    r.readU8()
                } else if (status == 0xF2) {
                    r.readU16()
                }
            }
        }
        return MidiTrack(events)
    }

    private class Reader(private val data: ByteArray) {
        val length: Int = data.size
        var pos: Int = 0

        fun readU8(): Int {
            if (pos >= length) {
                throw MidiFormatException("文件在偏移 0x${pos.toString(16)} 处被截断")
            }
            return data[pos++].toInt() and 0xFF
        }

        fun peek(): Int {
            if (pos >= length) {
                throw MidiFormatException("文件在偏移 0x${pos.toString(16)} 处被截断")
            }
            return data[pos].toInt() and 0xFF
        }

        fun readU16(): Int = (readU8() shl 8) or readU8()

        fun readU32(): Int =
            (readU8() shl 24) or (readU8() shl 16) or (readU8() shl 8) or readU8()

        fun skip(n: Int) {
            if (n < 0 || pos + n > length) {
                throw MidiFormatException("文件在偏移 0x${pos.toString(16)} 处被截断")
            }
            pos += n
        }

        fun readBytes(n: Int): ByteArray {
            if (n < 0 || pos + n > length) {
                throw MidiFormatException("文件在偏移 0x${pos.toString(16)} 处被截断")
            }
            val out = data.copyOfRange(pos, pos + n)
            pos += n
            return out
        }

        fun readVarLen(): Int {
            var value = 0
            for (i in 0 until 4) {
                val b = readU8()
                value = (value shl 7) or (b and 0x7F)
                if ((b and 0x80) == 0) return value
            }
            throw MidiFormatException("变长数值超过 4 字节", offset = pos - 4)
        }
    }
}
