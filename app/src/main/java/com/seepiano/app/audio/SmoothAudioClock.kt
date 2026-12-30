package com.seepiano.app.audio

import kotlin.math.abs

/**
 * VSync 插值锁相音频时钟（PLL）：
 * - 每帧仅做纯算术插值（0 JNI 调用、0 音频互斥锁竞争），确保 120Hz 下音符绝对丝滑、无音频缓冲阶梯抖动；
 * - 每 ~120ms 与底层音频引擎校准一次相位（微误差平滑收敛，大跳变即时对齐）。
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

    fun reset(seconds: Double = 0.0, playing: Boolean = false, rate: Double = this.rate) {
        displaySeconds = seconds.coerceAtLeast(0.0)
        isPlaying = playing
        this.rate = rate.coerceIn(0.1, 4.0)
        lastFrameNanos = 0L
        lastSyncNanos = 0L
    }

    fun onPlay() {
        isPlaying = true
        lastFrameNanos = System.nanoTime()
        lastSyncNanos = lastFrameNanos
    }

    fun onPause() {
        isPlaying = false
        displaySeconds = engine.positionSeconds
        lastFrameNanos = 0L
    }

    fun onSeek(seconds: Double) {
        displaySeconds = seconds.coerceAtLeast(0.0)
        lastFrameNanos = System.nanoTime()
        lastSyncNanos = lastFrameNanos
    }

    fun onRateChanged(newRate: Double) {
        rate = newRate.coerceIn(0.1, 4.0)
        lastFrameNanos = System.nanoTime()
    }

    /**
     * 在 Choreographer VSync 回调中调用，返回当前帧的精确平滑播放位置（秒）。
     * 若本帧检测到自然播完，返回 Pair(positionSeconds, finishedNaturally)。
     */
    fun advanceFrame(frameNanos: Long, songDuration: Double): Pair<Double, Boolean> {
        var finished = false
        if (lastFrameNanos == 0L) {
            lastFrameNanos = frameNanos
            lastSyncNanos = frameNanos
            return displaySeconds to false
        }

        val dtSec = ((frameNanos - lastFrameNanos) * 1e-9).coerceIn(0.0, 0.1)
        lastFrameNanos = frameNanos

        if (isPlaying) {
            displaySeconds = (displaySeconds + dtSec * rate).coerceAtMost(songDuration.coerceAtLeast(0.0))
        }

        // 每 120ms 低频向底层音频线程锁相一次，避免每帧争抢 g.mutex
        if (frameNanos - lastSyncNanos >= 120_000_000L) {
            lastSyncNanos = frameNanos
            val nativePlaying = engine.isPlaying
            val nativePos = engine.positionSeconds
            if (isPlaying && !nativePlaying && songDuration > 0.1 && nativePos >= songDuration - 0.06) {
                isPlaying = false
                displaySeconds = songDuration
                finished = true
            } else {
                isPlaying = nativePlaying
                val drift = nativePos - displaySeconds
                if (abs(drift) > 0.08 || !nativePlaying) {
                    displaySeconds = nativePos
                } else {
                    // 平滑收敛微相位差
                    displaySeconds += drift * 0.2
                }
            }
        }
        return displaySeconds to finished
    }
}
