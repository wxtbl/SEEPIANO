package com.seepiano.app.core.hand

import com.seepiano.app.core.document.Hand
import com.seepiano.app.core.document.Song
import java.io.File

/**
 * 手/指分配 sidecar 持久化（FNV-1a 32-bit 校验和）。
 */
object HandsSidecar {
    private const val VERSION = 1

    fun songHash(song: Song): Long {
        var h = 0x811c9dc5L
        fun mix(v: Int) {
            h = h xor (v.toLong() and 0xffffffffL)
            h = (h * 0x01000193L) and 0xffffffffL
        }
        for (n in song.notes) {
            mix(n.id)
            mix(n.key)
            mix(n.tickOn)
            mix(n.tickOff)
            mix(n.velocity)
        }
        return h
    }

    fun fileFor(song: Song, storageDir: File): File =
        File(storageDir, "hands_${songHash(song).toString(16)}.json")

    fun save(song: Song, storageDir: File) {
        try {
            storageDir.mkdirs()
            val sb = StringBuilder()
            sb.append("{\"version\":").append(VERSION)
            sb.append(",\"hash\":").append(songHash(song))
            sb.append(",\"notes\":[")
            var first = true
            for (n in song.notes) {
                val h = n.hand ?: continue
                val f = n.finger ?: continue
                if (!first) sb.append(',')
                first = false
                sb.append("{\"id\":").append(n.id)
                    .append(",\"hand\":\"").append(if (h == Hand.LEFT) "left" else "right")
                    .append("\",\"finger\":").append(f).append('}')
            }
            sb.append("]}")
            fileFor(song, storageDir).writeText(sb.toString())
        } catch (_: Throwable) {
            // 写失败不影响使用
        }
    }

    fun load(song: Song, storageDir: File): Map<Int, HandFinger>? {
        val file = fileFor(song, storageDir)
        if (!file.exists()) return null
        return try {
            val text = file.readText()
            val version = Regex("\"version\"\\s*:\\s*(\\d+)").find(text)?.groupValues?.get(1)?.toInt()
            val hash = Regex("\"hash\"\\s*:\\s*(\\d+)").find(text)?.groupValues?.get(1)?.toLong()
            if (version != VERSION || hash != songHash(song)) return null
            val out = mutableMapOf<Int, HandFinger>()
            val noteRegex = Regex("\\{\"id\"\\s*:\\s*(\\d+)\\s*,\\s*\"hand\"\\s*:\\s*\"(left|right)\"\\s*,\\s*\"finger\"\\s*:\\s*(\\d+)\\s*\\}")
            for (m in noteRegex.findAll(text)) {
                val id = m.groupValues[1].toInt()
                val hand = if (m.groupValues[2] == "left") Hand.LEFT else Hand.RIGHT
                val finger = m.groupValues[3].toInt()
                if (finger in 1..5) out[id] = HandFinger(hand, finger)
            }
            out
        } catch (_: Throwable) {
            null
        }
    }
}
