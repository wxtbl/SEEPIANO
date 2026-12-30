package com.seepiano.app.audio

import com.seepiano.app.core.document.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class PresetInfo(
    val index: Int,
    val name: String,
    val bank: Int,
    val program: Int,
) {
    override fun toString(): String = "$name (bank $bank, program $program)"
}

/**
 * 与 app/src/main/cpp/mw_jni.c 绑定的 JNI 入口。
 */
internal object NativeAudioBridge {
    val loaded: Boolean = try {
        System.loadLibrary("midi_waterfall_native")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    external fun nativeInit(sampleRate: Int): Int
    external fun nativeShutdown()
    external fun nativeLoadSf2(path: String): Int
    external fun nativeUnloadSf2()
    external fun nativeHasFont(): Boolean
    external fun nativePresetCount(): Int
    external fun nativePresetInfo(index: Int, bankAndProgramOut: IntArray): String?
    external fun nativeSelectPreset(index: Int): Int
    external fun nativeSetSong(
        tOn: DoubleArray,
        tOff: DoubleArray,
        keys: IntArray,
        vels: IntArray,
        count: Int,
        duration: Double,
    ): Int

    external fun nativeUpdateSong(
        tOn: DoubleArray,
        tOff: DoubleArray,
        keys: IntArray,
        vels: IntArray,
        count: Int,
        duration: Double,
    ): Int

    external fun nativePreviewNote(key: Int, vel: Int)
    external fun nativePlay()
    external fun nativePause()
    external fun nativeSeek(seconds: Double)
    external fun nativeSetRate(rate: Double)
    external fun nativeGetPosition(): Double
    external fun nativeGetDuration(): Double
    external fun nativeIsPlaying(): Boolean
    external fun nativeGetSampleRate(): Int
}

/**
 * 统一音频引擎接口（支持 JNI 原生引擎与无音频设备时的模拟时钟回退）。
 */
interface AudioEngine {
    val isNative: Boolean
    val hasFont: Boolean
    val positionSeconds: Double
    val durationSeconds: Double
    val isPlaying: Boolean
    val sampleRate: Int

    suspend fun loadSf2(path: String): Int
    fun unloadSf2()
    fun presets(): List<PresetInfo>
    fun selectPreset(index: Int): Int
    fun setSong(song: Song)
    fun updateSong(song: Song)
    fun play()
    fun pause()
    fun seek(seconds: Double)
    fun setRate(rate: Double)
    fun previewNote(key: Int, velocity: Int = 100)
    fun shutdown()

    companion object {
        fun create(sampleRate: Int = 48000): AudioEngine {
            if (NativeAudioBridge.loaded) {
                val rc = NativeAudioBridge.nativeInit(sampleRate)
                if (rc == 0) return NativeAudioEngine()
            }
            return SimulatedAudioEngine()
        }
    }
}

class NativeAudioEngine : AudioEngine {
    override val isNative: Boolean = true
    override val hasFont: Boolean get() = NativeAudioBridge.nativeHasFont()
    override val positionSeconds: Double get() = NativeAudioBridge.nativeGetPosition()
    override val durationSeconds: Double get() = NativeAudioBridge.nativeGetDuration()
    override val isPlaying: Boolean get() = NativeAudioBridge.nativeIsPlaying()
    override val sampleRate: Int get() = NativeAudioBridge.nativeGetSampleRate()

    override suspend fun loadSf2(path: String): Int = withContext(Dispatchers.IO) {
        NativeAudioBridge.nativeLoadSf2(path)
    }

    override fun unloadSf2() = NativeAudioBridge.nativeUnloadSf2()

    override fun presets(): List<PresetInfo> {
        val count = NativeAudioBridge.nativePresetCount()
        if (count <= 0) return emptyList()
        val out = ArrayList<PresetInfo>(count)
        val meta = IntArray(2)
        for (i in 0 until count) {
            val name = NativeAudioBridge.nativePresetInfo(i, meta) ?: continue
            out.add(PresetInfo(index = i, name = name, bank = meta[0], program = meta[1]))
        }
        return out
    }

    override fun selectPreset(index: Int): Int = NativeAudioBridge.nativeSelectPreset(index)

    override fun setSong(song: Song) = sendSong(song, isUpdate = false)

    override fun updateSong(song: Song) = sendSong(song, isUpdate = true)

    private fun sendSong(song: Song, isUpdate: Boolean) {
        val notes = song.notes
        val n = notes.size
        val tempo = song.tempoMap
        val tOn = DoubleArray(n)
        val tOff = DoubleArray(n)
        val keys = IntArray(n)
        val vels = IntArray(n)
        for (i in 0 until n) {
            val note = notes[i]
            tOn[i] = tempo.tickToSeconds(note.tickOn)
            tOff[i] = tempo.tickToSeconds(song.soundingEndTick(note))
            keys[i] = note.key
            vels[i] = note.velocity
        }
        val rc = if (isUpdate) {
            NativeAudioBridge.nativeUpdateSong(tOn, tOff, keys, vels, n, song.durationSeconds)
        } else {
            NativeAudioBridge.nativeSetSong(tOn, tOff, keys, vels, n, song.durationSeconds)
        }
        check(rc == 0) { "mw_set_song/mw_update_song 失败: $rc" }
    }

    override fun play() = NativeAudioBridge.nativePlay()
    override fun pause() = NativeAudioBridge.nativePause()
    override fun seek(seconds: Double) = NativeAudioBridge.nativeSeek(seconds)
    override fun setRate(rate: Double) = NativeAudioBridge.nativeSetRate(rate)
    override fun previewNote(key: Int, velocity: Int) = NativeAudioBridge.nativePreviewNote(key, velocity)
    override fun shutdown() = NativeAudioBridge.nativeShutdown()
}

/**
 * 模拟时钟回退实现（当无原生音频库或设备初始化失败时使用）。
 */
class SimulatedAudioEngine : AudioEngine {
    override val isNative: Boolean = false
    override val hasFont: Boolean = false
    override val sampleRate: Int = 48000

    private var _duration: Double = 0.0
    private var _playing: Boolean = false
    private var _rate: Double = 1.0
    private var _basePosition: Double = 0.0
    private var _anchorNano: Long = System.nanoTime()

    override val durationSeconds: Double get() = _duration
    override val isPlaying: Boolean get() = _playing

    override val positionSeconds: Double
        get() {
            if (!_playing) return _basePosition
            val elapsed = (System.nanoTime() - _anchorNano) / 1_000_000_000.0
            val p = _basePosition + elapsed * _rate
            if (_duration > 0.0 && p >= _duration) {
                _basePosition = _duration
                _playing = false
                return _duration
            }
            return p.coerceAtLeast(0.0)
        }

    override suspend fun loadSf2(path: String): Int = -1
    override fun unloadSf2() = Unit
    override fun presets(): List<PresetInfo> = emptyList()
    override fun selectPreset(index: Int): Int = -1

    override fun setSong(song: Song) {
        _duration = song.durationSeconds
        _basePosition = 0.0
        _anchorNano = System.nanoTime()
    }

    override fun updateSong(song: Song) {
        val current = positionSeconds
        _duration = song.durationSeconds
        _basePosition = current.coerceIn(0.0, _duration.coerceAtLeast(0.0))
        _anchorNano = System.nanoTime()
    }

    override fun play() {
        if (_duration > 0.0 && _basePosition >= _duration - 1e-6) {
            _basePosition = 0.0
        }
        _anchorNano = System.nanoTime()
        _playing = true
    }

    override fun pause() {
        _basePosition = positionSeconds
        _playing = false
    }

    override fun seek(seconds: Double) {
        _basePosition = seconds.coerceIn(0.0, _duration.coerceAtLeast(0.0))
        _anchorNano = System.nanoTime()
    }

    override fun setRate(rate: Double) {
        _basePosition = positionSeconds
        _anchorNano = System.nanoTime()
        _rate = rate.coerceIn(0.1, 4.0)
    }

    override fun previewNote(key: Int, velocity: Int) = Unit
    override fun shutdown() {
        _playing = false
    }
}
