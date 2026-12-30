package com.seepiano.app.render

import kotlin.math.abs
import kotlin.math.floor

data class KeySpan(
    val left: Float,
    val width: Float,
)

/**
 * 瀑布流可配置项（仅竖向布局：琴键横向置底，音符自上而下落入命中线）。
 * 预计算 whiteKeysBefore 查找表（O(1)），保障 120Hz 渲染零多余循环。
 */
data class WaterfallConfig(
    val pixelsPerSecond: Float = 180f,
    val firstKey: Int = 21,
    val lastKey: Int = 108,
    val keyboardFraction: Float = 0.24f,
    val zoom: Float = 1.0f,
    val scrollKeys: Float = 0.0f,
) {
    val keyCount: Int get() = lastKey - firstKey + 1

    // 预计算 [0..128] 每个 MIDI 音高在 firstKey 之前包含的白键数（O(1) 查找）
    private val whiteBeforeTable: IntArray = IntArray(129).also { table ->
        var count = 0
        for (k in 0..128) {
            table[k] = count
            if (k >= firstKey && !isBlackPitch(k)) {
                count++
            }
        }
    }

    val whiteKeyCount: Int = whiteBeforeTable[(lastKey + 1).coerceIn(0, 128)]

    fun isBlackKey(key: Int): Boolean = isBlackPitch(key)

    fun whiteKeysBefore(key: Int): Float =
        whiteBeforeTable[key.coerceIn(0, 128)].toFloat()

    fun whiteKeyWidth(viewportWidth: Float): Float =
        viewportWidth / whiteKeyCount * zoom

    fun keyWidth(viewportWidth: Float): Float =
        viewportWidth / keyCount * zoom

    val maxScrollKeys: Float get() = whiteKeyCount - whiteKeyCount / zoom

    fun keyLeft(key: Int, viewportWidth: Float): Float {
        val w = whiteKeyWidth(viewportWidth)
        val scrollX = scrollKeys * w
        val before = whiteBeforeTable[key.coerceIn(0, 128)].toFloat()
        return if (!isBlackPitch(key)) {
            before * w - scrollX
        } else {
            val bw = w * 0.62f
            before * w - scrollX - bw * 0.5f
        }
    }

    fun keySpanWidth(key: Int, viewportWidth: Float): Float {
        val w = whiteKeyWidth(viewportWidth)
        return if (!isBlackPitch(key)) w else w * 0.62f
    }

    fun keySpan(key: Int, viewportWidth: Float): KeySpan =
        KeySpan(left = keyLeft(key, viewportWidth), width = keySpanWidth(key, viewportWidth))

    fun keyCenterX(key: Int, viewportWidth: Float): Float =
        keyLeft(key, viewportWidth) + keySpanWidth(key, viewportWidth) * 0.5f

    fun keyCenterX(key: Double, viewportWidth: Float): Float {
        val lo = floor(key).toInt()
        val f = (key - lo).toFloat()
        val a = keyCenterX(lo, viewportWidth)
        val b = keyCenterX(lo + 1, viewportWidth)
        return a * (1f - f) + b * f
    }

    fun xToKey(x: Float, viewportWidth: Float): Int {
        var bestKey = firstKey
        var bestDist = Float.POSITIVE_INFINITY
        for (k in firstKey..lastKey) {
            val cx = keyCenterX(k, viewportWidth)
            val d = abs(x - cx)
            if (d < bestDist) {
                bestDist = d
                bestKey = k
            }
        }
        return bestKey
    }

    companion object {
        private val blackPitchLut = booleanArrayOf(
            false, true, false, true, false, false, true, false, true, false, true, false
        )

        fun isBlackPitch(key: Int): Boolean {
            val pc = ((key % 12) + 12) % 12
            return blackPitchLut[pc]
        }
    }
}
