package com.seepiano.app.render

import kotlin.math.floor

data class KeySpan(
    val left: Float,
    val width: Float,
)

/**
 * 瀑布流可配置项（仅竖向布局：琴键横向置底，音符自上而下落入命中线）。
 * 音高轴采用钢琴布局：白键均分整宽平铺，黑键叠在白键交界处（宽 0.62 白键）。
 */
data class WaterfallConfig(
    val pixelsPerSecond: Float = 150f,
    val firstKey: Int = 21,
    val lastKey: Int = 108,
    val keyboardFraction: Float = 0.28f,
    val zoom: Float = 1.0f,
    val scrollKeys: Float = 0.0f,
) {
    val keyCount: Int get() = lastKey - firstKey + 1

    fun isBlackKey(key: Int): Boolean = isBlackPitch(key)

    fun whiteKeysBefore(key: Int): Float {
        var n = 0
        for (k in firstKey until key) {
            if (!isBlackPitch(k)) n++
        }
        return n.toFloat()
    }

    val whiteKeyCount: Int get() = whiteKeysBefore(lastKey + 1).toInt()

    fun whiteKeyWidth(viewportWidth: Float): Float =
        viewportWidth / whiteKeyCount * zoom

    fun keyWidth(viewportWidth: Float): Float =
        viewportWidth / keyCount * zoom

    val maxScrollKeys: Float get() = whiteKeyCount - whiteKeyCount / zoom

    fun keySpan(key: Int, viewportWidth: Float): KeySpan {
        val w = whiteKeyWidth(viewportWidth)
        val scrollX = scrollKeys * w
        val before = whiteKeysBefore(key)
        return if (!isBlackPitch(key)) {
            KeySpan(left = before * w - scrollX, width = w)
        } else {
            val bw = w * 0.62f
            KeySpan(left = before * w - scrollX - bw / 2f, width = bw)
        }
    }

    fun keyCenterX(key: Int, viewportWidth: Float): Float {
        val s = keySpan(key, viewportWidth)
        return s.left + s.width / 2f
    }

    fun keyCenterX(key: Double, viewportWidth: Float): Float {
        val lo = floor(key).toInt()
        val f = (key - lo).toFloat()
        val a = keyCenterX(lo, viewportWidth)
        val b = keyCenterX(lo + 1, viewportWidth)
        return a * (1f - f) + b * f
    }

    /**
     * 将屏幕 X 坐标映射回最近的 MIDI 音高（供编辑模式拖放音符使用）。
     */
    fun xToKey(x: Float, viewportWidth: Float): Int {
        var bestKey = firstKey
        var bestDist = Float.POSITIVE_INFINITY
        for (k in firstKey..lastKey) {
            val cx = keyCenterX(k, viewportWidth)
            val d = kotlin.math.abs(x - cx)
            if (d < bestDist) {
                bestDist = d
                bestKey = k
            }
        }
        return bestKey
    }

    companion object {
        fun isBlackPitch(key: Int): Boolean {
            val pc = ((key % 12) + 12) % 12
            return pc == 1 || pc == 3 || pc == 6 || pc == 8 || pc == 10
        }
    }
}
