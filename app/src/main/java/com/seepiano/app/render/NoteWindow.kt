package com.seepiano.app.render

import com.seepiano.app.core.document.Note
import com.seepiano.app.core.document.Song

object NoteWindow {
    fun activeNotesAt(song: Song, nowTick: Int): List<Note> =
        song.notes.filter { it.tickOn <= nowTick && song.soundingEndTick(it) > nowTick }

    fun activeKeysAt(song: Song, nowTick: Int): Set<Int> {
        val keys = mutableSetOf<Int>()
        for (n in song.notes) {
            if (n.tickOn <= nowTick && song.soundingEndTick(n) > nowTick) {
                keys.add(n.key)
            }
        }
        return keys
    }

    fun visibleNotes(song: Song, nowTick: Int, futureTicks: Int): List<Note> {
        val result = mutableListOf<Note>()
        val limit = nowTick + futureTicks
        for (n in song.notes) {
            if (n.tickOn > limit) break
            if (n.tickOff > nowTick) result.add(n)
        }
        return result
    }

    fun hitTestNote(
        song: Song,
        config: WaterfallConfig,
        width: Float,
        height: Float,
        nowSeconds: Double,
        x: Float,
        y: Float,
    ): Note? {
        val tempo = song.tempoMap
        val nowTick = tempo.secondsToTick(nowSeconds)
        val windowSeconds = (height * (1f - config.keyboardFraction) / config.pixelsPerSecond).toDouble()
        val futureTicks = tempo.secondsToTick(nowSeconds + windowSeconds) - nowTick
        val visible = visibleNotes(song, nowTick, futureTicks)
        for (i in visible.lastIndex downTo 0) {
            val n = visible[i]
            val rect = VerticalLayout.noteRect(
                note = n,
                onSeconds = tempo.tickToSeconds(n.tickOn),
                offSeconds = tempo.tickToSeconds(n.tickOff),
                nowSeconds = nowSeconds,
                width = width,
                height = height,
                config = config,
            )
            if (rect != null && rect.contains(x, y, margin = 6f)) return n
        }
        return null
    }
}
