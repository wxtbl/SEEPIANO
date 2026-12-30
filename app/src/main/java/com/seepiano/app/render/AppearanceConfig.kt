package com.seepiano.app.render

import com.seepiano.app.core.document.Hand
import com.seepiano.app.core.document.Note

data class NoteColorRule(
    val hand: String? = null, // "left" / "right" / null
    val track: Int? = null,
    val minKey: Int? = null,
    val maxKey: Int? = null,
    val color: Long = 0xFF42A5F5,
) {
    val isEmpty: Boolean
        get() = hand == null && track == null && minKey == null && maxKey == null

    fun matches(n: Note): Boolean {
        if (hand != null) {
            val expected = when (hand) {
                "left" -> Hand.LEFT
                "right" -> Hand.RIGHT
                else -> null
            }
            if (n.hand != expected) return false
        }
        if (track != null && n.track != track) return false
        if (minKey != null && n.key < minKey) return false
        if (maxKey != null && n.key > maxKey) return false
        return true
    }

    fun describe(): String {
        val parts = mutableListOf<String>()
        if (hand == "left") parts.add("左手")
        if (hand == "right") parts.add("右手")
        if (track != null) parts.add("轨道 $track")
        if (minKey != null || maxKey != null) {
            parts.add("音高 ${minKey ?: 0}–${maxKey ?: 127}")
        }
        return if (parts.isEmpty()) "（空规则）" else parts.joinToString(" · ")
    }
}

data class AppearanceConfig(
    val rules: List<NoteColorRule> = emptyList(),
    val glow: Boolean = true,
    val glowStrength: Float = 1.0f,
    val autoDegrade: Boolean = true,
) {
    fun colorFor(n: Note): Long? {
        for (r in rules) {
            if (r.matches(n)) return r.color
        }
        return null
    }
}

val kRuleColorChoices: List<Long> = listOf(
    0xFF1A73E8, 0xFF00897B, 0xFF6750A4, 0xFFE8710A, 0xFFD81B60, 0xFF0097A7,
    0xFFF9AB00, 0xFF5F6368, 0xFF43A047, 0xFF8E24AA, 0xFF3949AB, 0xFFD32F2F,
)

val kDefaultTrackColors: List<Long> = listOf(
    0xFF42A5F5,
    0xFF66BB6A,
    0xFFFFA726,
    0xFFAB47BC,
    0xFFEF5350,
    0xFF26C6DA,
)
