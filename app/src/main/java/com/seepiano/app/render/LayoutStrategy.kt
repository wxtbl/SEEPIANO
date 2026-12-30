package com.seepiano.app.render

import com.seepiano.app.core.document.Note
import kotlin.math.max
import kotlin.math.min

data class RectBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f

    fun contains(x: Float, y: Float, margin: Float = 0f): Boolean =
        x >= left - margin && x <= right + margin && y >= top - margin && y <= bottom + margin
}

/**
 * 竖向 Synthesia 布局策略：琴键置底，音符自上而下落入命中线。
 */
object VerticalLayout {
    fun hitLine(height: Float, config: WaterfallConfig): Float =
        height * (1f - config.keyboardFraction)

    fun keyboardRect(width: Float, height: Float, config: WaterfallConfig): RectBox {
        val hitY = hitLine(height, config)
        return RectBox(0f, hitY, width, height)
    }

    fun noteRect(
        note: Note,
        onSeconds: Double,
        offSeconds: Double,
        nowSeconds: Double,
        width: Float,
        height: Float,
        config: WaterfallConfig,
    ): RectBox? {
        val span = config.keySpan(note.key, width)
        val hitY = hitLine(height, config)
        val pps = config.pixelsPerSecond
        val yOn = (hitY - (onSeconds - nowSeconds) * pps).toFloat()
        val yOff = (hitY - (offSeconds - nowSeconds) * pps).toFloat()
        val top = min(hitY, max(0f, yOff))
        val bottom = min(hitY, max(0f, yOn))
        if (bottom <= top) return null
        val left = max(0f, span.left)
        val right = min(width, span.left + span.width)
        if (right <= left) return null
        return RectBox(left, top, right, bottom)
    }
}
