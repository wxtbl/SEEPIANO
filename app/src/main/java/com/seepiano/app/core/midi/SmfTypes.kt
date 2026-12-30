package com.seepiano.app.core.midi

/**
 * MIDI 文件非法或损坏时抛出的异常，携带可读错误信息与字节偏移。
 */
class MidiFormatException(
    message: String,
    val offset: Int? = null,
) : Exception(
    if (offset == null) {
        "MidiFormatException: $message"
    } else {
        "MidiFormatException: $message（偏移 0x${offset.toString(16)}）"
    }
)

enum class MidiEventKind {
    NOTE_ON,
    NOTE_OFF,
    CONTROL_CHANGE,
    PROGRAM_CHANGE,
    PITCH_BEND,
    META,
    SYSEX,
    UNKNOWN,
}

data class MidiEvent(
    val tick: Int,
    val kind: MidiEventKind,
    val channel: Int = 0,
    val note: Int = 0,
    val velocity: Int = 0,
    val controlNumber: Int = 0,
    val controlValue: Int = 0,
    val program: Int = 0,
    val pitchBend: Int = 0,
    val metaType: Int = -1,
    val metaData: ByteArray = ByteArray(0),
    val track: Int = 0,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MidiEvent) return false
        return tick == other.tick &&
            kind == other.kind &&
            channel == other.channel &&
            note == other.note &&
            velocity == other.velocity &&
            controlNumber == other.controlNumber &&
            controlValue == other.controlValue &&
            program == other.program &&
            pitchBend == other.pitchBend &&
            metaType == other.metaType &&
            metaData.contentEquals(other.metaData) &&
            track == other.track
    }

    override fun hashCode(): Int {
        var result = tick
        result = 31 * result + kind.hashCode()
        result = 31 * result + channel
        result = 31 * result + note
        result = 31 * result + velocity
        result = 31 * result + controlNumber
        result = 31 * result + controlValue
        result = 31 * result + program
        result = 31 * result + pitchBend
        result = 31 * result + metaType
        result = 31 * result + metaData.contentHashCode()
        result = 31 * result + track
        return result
    }
}

class MidiTrack(
    val events: MutableList<MidiEvent> = mutableListOf(),
)

class MidiFile(
    val format: Int,
    val ppq: Int,
    val tracks: List<MidiTrack>,
    val smpte: Boolean = false,
) {
    val trackCount: Int get() = tracks.size

    fun allEvents(): Sequence<MidiEvent> = sequence {
        for (track in tracks) {
            yieldAll(track.events)
        }
    }
}
