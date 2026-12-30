package com.seepiano.app.audio

import kotlin.math.abs

/**
 * 零抽搐速度微调锁相时钟（Rate-Steering PLL）：
 * - 播放时严格单调递增，永不回跳、永不阶跃跳变，彻底消除音频回调缓冲抖动引起的谱面抽搐；
 * - 每 150ms 采样底层音频位置并对误差做低通 EMA 滤波，仅通过 ±1.5% 的连续微调速率平滑收敛相位；
 * - 仅在明显 Seek 或超大卡顿（滤波误差 > 0.25s）时才硬对齐。
 */
class SmoothAudioClock(
    private val engine: AudioEngine,
) {
    @Volatile
    var displaySeconds: Double = 0.0
        private set

    @Volatile
    var isPlaying: Boolean = false
        private set

    @Volatile
    var rate: Double = 1.0
        private set

    private var lastFrameNanos: Long = 0L
    private var lastSyncNanos: Long = 0L
    private var filteredDrift: Double = 0.0

    fun reset(seconds: Double = 0.0, playing: Boolean = false, rate: Double = this.rate) {
        displaySeconds = seconds.coerceAtLeast(0.0)
        isPlaying = playing
        this.rate = rate.coerceIn(0.1, 4.0)
        lastFrameNanos = 0L
        lastSyncNanos = 0L
        filteredDrift = 0.0
    }

    fun onPlay() {
        isPlaying = true
        lastFrameNanos = System.nanoTime()
        lastSyncNanos = lastFrameNanos
        filteredDrift = 0.0
    }

    fun onPause() {
        isPlaying = false
        displaySeconds = engine.positionSeconds
        lastFrameNanos = 0L
        filteredDrift = 0.0
    }

    fun onSeek(seconds: Double) {
        displaySeconds = seconds.coerceAtLeast(0.0)
        lastFrameNanos = System.nanoTime()
        lastSyncNanos = lastFrameNanos
        filteredDrift = 0.0
    }

    fun onRateChanged(newRate: Double) {
        rate = newRate.coerceIn(0.1, 4.0)
        lastFrameNanos = System.nanoTime()
        filteredDrift = 0.0
    }

    /**
     * 在 Choreographer VSync 回调中调用，返回当前帧绝对平滑且单调的播放位置（秒）。
     */
    fun advanceFrame(frameNanos: Long, songDuration: Double): Pair<Double, Boolean> {
        var finished = false
        if (lastFrameNanos == 0L) {
            lastFrameNanos = frameNanos
            lastSyncNanos = frameNanos
            return displaySeconds to false
        }

        // 限制单帧 dt 上限（33ms），防止偶发系统掉帧导致谱面突然瞬移
        val dtSec = ((frameNanos - lastFrameNanos) * 1e-9).coerceIn(0.0, 0.033)
        lastFrameNanos = frameNanos

        if (isPlaying) {
            // 仅通过 ±1.5% 的平滑速率微调吸收相位误差，绝不直接加减位置，保证 C¹ 连续无抽搐
            val rateAdjust = (filteredDrift * 0.45).coerceIn(-0.015, 0.015)
            val effectiveRate = rate * (1.0 + rateAdjust)
            val nextPos = displaySeconds + dtSec * effectiveRate
            displaySeconds = nextPos.coerceIn(displaySeconds, songDuration.coerceAtLeast(displaySeconds))
        }

        // 每 150ms 采样底层音频位置并更新低通滤波误差
        if (frameNanos - lastSyncNanos >= 150_000_000L) {
            lastSyncNanos = frameNanos
            val nativePlaying = engine.isPlaying
            val nativePos = engine.positionSeconds
            if (isPlaying && !nativePlaying && songDuration > 0.1 && nativePos >= songDuration - 0.08) {
                isPlaying = false
                displaySeconds = songDuration
                filteredDrift = 0.0
                finished = true
            } else {
                isPlaying = nativePlaying
                if (!nativePlaying) {
                    displaySeconds = nativePos
                    filteredDrift = 0.0
                } else {
                    val rawDrift = nativePos - displaySeconds
                    // 忽略 ±25ms 以内的正常音频缓冲区量化噪声（deadband）
                    val effectiveDrift = if (abs(rawDrift) < 0.025) 0.0 else rawDrift
                    filteredDrift = filteredDrift * 0.8 + effectiveDrift * 0.2
                    if (abs(filteredDrift) > 0.25) {
                        displaySeconds = nativePos
                        filteredDrift = 0.0
                    }
                }
            }
        }
        return displaySeconds to finished
    }
}
