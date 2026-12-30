package com.seepiano.app.render

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.view.Choreographer
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import com.seepiano.app.audio.SmoothAudioClock
import com.seepiano.app.core.document.Hand
import com.seepiano.app.core.document.Note
import com.seepiano.app.core.document.Song
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 原生硬件加速 120 FPS 瀑布流 SurfaceView：
 * - 完全绕过 Jetpack Compose 重组与 View 树遍历，直接通过 SurfaceHolder.lockHardwareCanvas() 在 GPU 绘制；
 * - Android 11+ 调用 Surface.setFrameRate(120f) 锁定 LTPO 高刷屏 120Hz；
 * - 全程零每帧对象分配（Paint / RectF / 琴键坐标表 / 按键色表全预分配）；
 * - 音符块采用精致圆角矩形（留白间隙 + 顶部立体高光 + 清晰描边 + 黑键深浅对比）。
 */
@SuppressLint("ViewConstructor")
class WaterfallSurfaceView(
    context: Context,
) : SurfaceView(context), SurfaceHolder.Callback, Choreographer.FrameCallback {

    var song: Song? = null
        set(value) {
            field = value
            cachedWidth = -1f
        }

    var clock: SmoothAudioClock? = null

    var config: WaterfallConfig = WaterfallConfig()
        set(value) {
            if (field != value) {
                field = value
                cachedWidth = -1f
            }
        }

    var appearance: AppearanceConfig = AppearanceConfig()
    var showLeftHand: Boolean = false
    var showRightHand: Boolean = false
    var showFingering: Boolean = false
    var editMode: Boolean = false
    var selectedNoteId: Int? = null
    var leftHandColorInt: Int = 0xFF1A73E8.toInt()
    var rightHandColorInt: Int = 0xFFE8710A.toInt()

    var onStatusUpdate: ((seconds: Double, fps: Int, playing: Boolean, finishedNaturally: Boolean) -> Unit)? = null
    var onTapNote: ((Note?) -> Unit)? = null
    var onDragNote: ((Note, deltaX: Float, deltaY: Float, viewportWidth: Float, viewportHeight: Float) -> Unit)? = null
    var onConfigChanged: ((WaterfallConfig) -> Unit)? = null

    private var surfaceReady = false
    private var running = false

    // 预分配每帧复用对象（0 GC）
    private val keyLeftCache = FloatArray(128)
    private val keyWidthCache = FloatArray(128)
    private val pressedColors = IntArray(128)
    private val tmpRect = RectF()
    private var cachedWidth = -1f
    private var cachedHeight = -1f
    private var bgShader: LinearGradient? = null

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val barLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x30FFFFFF
        strokeWidth = 1.6f
    }
    private val beatLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x14FFFFFF
        strokeWidth = 1.0f
    }
    private val noteFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val noteSheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val noteBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.4f
    }
    private val noteSelectedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
        color = Color.WHITE
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val kbBgPaint = Paint().apply { color = 0xFF141820.toInt() }
    private val whiteKeyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val whiteKeyBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.0f
        color = 0xFF9AA0A6.toInt()
    }
    private val blackKeyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val blackKeyBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.0f
    }
    private val hitLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xCCFFFFFF.toInt()
        strokeWidth = 2.2f
    }
    private val handPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL_AND_STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val fingerBadgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val fingerTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }

    // FPS 统计与 UI 低频同步
    private var fpsFrameCount = 0
    private var fpsWindowStartNanos = 0L
    private var lastUiNotifyNanos = 0L
    private var currentFps = 120
    private var emaFrameMs = 8.3
    private var lastFrameNanos = 0L
    private var autoDegraded = false

    // 手势状态
    private var draggedNote: Note? = null
    private var lastTouchX = 0f
    private var lastTouchY = 0f

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val w = width.toFloat()
                if (w <= 0f) return false
                val newZoom = (config.zoom * detector.scaleFactor).coerceIn(1f, 8f)
                val nextCfg = config.copy(zoom = newZoom)
                val clampedScroll = config.scrollKeys.coerceIn(0f, nextCfg.maxScrollKeys.coerceAtLeast(0f))
                config = nextCfg.copy(scrollKeys = clampedScroll)
                onConfigChanged?.invoke(config)
                return true
            }
        }
    )

    private val tapDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                val s = song ?: return false
                val c = clock ?: return false
                val hit = NoteWindow.hitTestNote(
                    song = s,
                    config = config,
                    width = width.toFloat(),
                    height = height.toFloat(),
                    nowSeconds = c.displaySeconds,
                    x = e.x,
                    y = e.y,
                )
                onTapNote?.invoke(hit)
                return true
            }
        }
    )

    init {
        holder.addCallback(this)
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        surfaceReady = true
        requestSurfaceHighRefreshRate(holder.surface)
        startLoop()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        cachedWidth = -1f
        cachedHeight = -1f
        requestSurfaceHighRefreshRate(holder.surface)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        surfaceReady = false
        stopLoop()
    }

    private fun requestSurfaceHighRefreshRate(surface: Surface) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                surface.setFrameRate(
                    120f,
                    Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE,
                    Surface.CHANGE_FRAME_RATE_ALWAYS,
                )
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                surface.setFrameRate(120f, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE)
            }
        } catch (_: Throwable) {
            // 部分旧机型不支持 Surface.setFrameRate
        }
    }

    fun startLoop() {
        if (running || !surfaceReady) return
        running = true
        lastFrameNanos = 0L
        fpsWindowStartNanos = 0L
        fpsFrameCount = 0
        Choreographer.getInstance().postFrameCallback(this)
    }

    fun stopLoop() {
        if (!running) return
        running = false
        Choreographer.getInstance().removeFrameCallback(this)
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running || !surfaceReady) return

        // 更新帧耗时 EMA 与实时 FPS
        fpsFrameCount++
        if (lastFrameNanos != 0L) {
            val dtMs = (frameTimeNanos - lastFrameNanos) * 1e-6
            emaFrameMs = emaFrameMs * 0.92 + dtMs * 0.08
            if (appearance.autoDegrade) {
                if (!autoDegraded && emaFrameMs > 28.0) autoDegraded = true
                else if (autoDegraded && emaFrameMs < 18.0) autoDegraded = false
            } else {
                autoDegraded = false
            }
        }
        lastFrameNanos = frameTimeNanos

        if (fpsWindowStartNanos == 0L) {
            fpsWindowStartNanos = frameTimeNanos
        } else if (frameTimeNanos - fpsWindowStartNanos >= 500_000_000L) {
            val sec = (frameTimeNanos - fpsWindowStartNanos) * 1e-9
            currentFps = (fpsFrameCount / sec).roundToInt().coerceIn(1, 240)
            fpsFrameCount = 0
            fpsWindowStartNanos = frameTimeNanos
        }

        val s = song
        val c = clock
        var finishedNaturally = false
        val nowSeconds = if (s != null && c != null) {
            val (pos, finished) = c.advanceFrame(frameTimeNanos, s.durationSeconds)
            finishedNaturally = finished
            pos
        } else {
            0.0
        }

        // 在硬件加速 Canvas 上直接绘制一帧
        val canvas: Canvas? = try {
            holder.lockHardwareCanvas()
        } catch (_: Throwable) {
            try {
                holder.lockCanvas()
            } catch (_: Throwable) {
                null
            }
        }

        if (canvas != null) {
            try {
                renderFrame(canvas, s, nowSeconds)
            } finally {
                try {
                    holder.unlockCanvasAndPost(canvas)
                } catch (_: Throwable) {
                }
            }
        }

        // 低频（~8Hz）通知 Compose 更新顶部进度条与时间/BPM/FPS 文本
        if (finishedNaturally || frameTimeNanos - lastUiNotifyNanos >= 125_000_000L) {
            lastUiNotifyNanos = frameTimeNanos
            onStatusUpdate?.invoke(nowSeconds, currentFps, c?.isPlaying ?: false, finishedNaturally)
        }

        if (running) {
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    private fun ensureGeometryCache(w: Float, h: Float) {
        if (cachedWidth == w && cachedHeight == h) return
        cachedWidth = w
        cachedHeight = h
        val hitY = VerticalLayout.hitLine(h, config)
        bgShader = LinearGradient(
            0f, 0f, 0f, hitY,
            0xFF0A0D14.toInt(), 0xFF131926.toInt(),
            Shader.TileMode.CLAMP,
        )
        bgPaint.shader = bgShader
        for (k in 0..127) {
            keyLeftCache[k] = config.keyLeft(k, w)
            keyWidthCache[k] = config.keySpanWidth(k, w)
        }
    }

    private fun renderFrame(canvas: Canvas, s: Song?, nowSeconds: Double) {
        val w = canvas.width.toFloat()
        val h = canvas.height.toFloat()
        if (w <= 0f || h <= 0f) return

        ensureGeometryCache(w, h)
        val hitY = VerticalLayout.hitLine(h, config)

        // 1. 深色渐变背景
        canvas.drawRect(0f, 0f, w, hitY, bgPaint)

        if (s == null) {
            pressedColors.fill(0)
            drawKeyboard(canvas, w, h, hitY)
            return
        }

        val tempo = s.tempoMap
        val nowTick = tempo.secondsToTick(nowSeconds)
        val pps = config.pixelsPerSecond

        // 2. 小节/拍线网格
        drawGrid(canvas, s, nowSeconds, nowTick, w, hitY, pps)

        // 3. O(log N + K) 窗口查找
        pressedColors.fill(0)
        val windowSec = (hitY / pps).toDouble()
        val endTick = tempo.secondsToTick(nowSeconds + windowSec)
        val startIdx = s.firstIndexEndingAfter(nowTick)
        val endIdx = s.firstIndexStartingAfter(endTick)
        val notes = s.notes

        // 收集当前发声按压琴键色（含延音踏板）
        for (i in startIdx until endIdx) {
            val n = notes[i]
            if (n.tickOn > nowTick) break
            if (s.soundingEndTick(n) > nowTick) {
                val k = n.key
                if (k in 0..127) pressedColors[k] = resolveColorInt(n)
            }
        }

        // 4. 精致圆角矩形钢琴块
        val doGlow = appearance.glow && !autoDegraded
        val glowStr = appearance.glowStrength.coerceIn(0.5f, 3.0f)
        val selId = selectedNoteId

        for (i in startIdx until endIdx) {
            val n = notes[i]
            if (n.tickOff <= nowTick) continue
            val k = n.key
            if (k !in 0..127) continue

            val spanLeft = keyLeftCache[k]
            val spanW = keyWidthCache[k]
            if (spanLeft + spanW <= 0f || spanLeft >= w) continue

            val onSec = s.noteOnSecondsAt(i)
            val offSec = s.noteOffSecondsAt(i)
            val yOn = (hitY - (onSec - nowSeconds) * pps).toFloat()
            val yOff = (hitY - (offSec - nowSeconds) * pps).toFloat()
            val top = min(hitY, max(0f, yOff))
            val bottom = min(hitY, max(0f, yOn))
            val noteH = bottom - top
            if (noteH <= 0.8f) continue

            val insetX = min(spanW * 0.09f, 3.0f)
            val left = max(0f, spanLeft + insetX)
            val right = min(w, spanLeft + spanW - insetX)
            val noteW = right - left
            if (noteW <= 1.5f) continue

            val baseColor = resolveColorInt(n)
            val bodyColor = if (config.isBlackKey(k)) darkenColor(baseColor, 0.16f) else baseColor
            val corner = min(min(noteW * 0.32f, noteH * 0.42f), 12f).coerceAtLeast(3.5f)

            // 轻量外发光（无耗时 BlurMaskFilter）
            if (doGlow) {
                val pad = 3.2f * glowStr
                glowPaint.color = withAlpha(baseColor, ((0.20f * glowStr).coerceIn(0f, 0.42f) * 255).toInt())
                tmpRect.set(left - pad, top - pad, right + pad, bottom + pad)
                canvas.drawRoundRect(tmpRect, corner + 3f, corner + 3f, glowPaint)
            }

            // 圆角矩形主体
            noteFillPaint.color = bodyColor
            tmpRect.set(left, top, right, bottom)
            canvas.drawRoundRect(tmpRect, corner, corner, noteFillPaint)

            // 顶部细腻高光带（MD3 立体圆角矩形质感）
            if (noteH >= 9f) {
                val sheenH = min(noteH * 0.34f, 11f)
                noteSheenPaint.color = withAlpha(lightenColor(bodyColor, 0.35f), 115)
                tmpRect.set(left + 1.5f, top + 1.2f, right - 1.5f, top + 1.2f + sheenH)
                val sheenR = (corner - 1.2f).coerceAtLeast(2f)
                canvas.drawRoundRect(tmpRect, sheenR, sheenR, noteSheenPaint)
            }

            // 清晰圆角边框
            tmpRect.set(left, top, right, bottom)
            if (selId == n.id) {
                canvas.drawRoundRect(tmpRect, corner, corner, noteSelectedPaint)
            } else {
                noteBorderPaint.color = 0x55FFFFFF
                canvas.drawRoundRect(tmpRect, corner, corner, noteBorderPaint)
            }
        }

        // 5. 击键涟漪（仅扫描最近 0.32s）
        drawRipples(canvas, s, nowTick, nowSeconds, w, hitY)

        // 6. 底部钢琴键盘
        drawKeyboard(canvas, w, h, hitY)

        // 7. 命中线
        canvas.drawLine(0f, hitY, w, hitY, hitLinePaint)

        // 8. 虚拟双手
        if (showLeftHand) {
            HandPoseCalculator.handPoseAt(s, nowTick, Hand.LEFT)?.let {
                drawStylizedHand(canvas, it, w, h, hitY, leftHandColorInt)
            }
        }
        if (showRightHand) {
            HandPoseCalculator.handPoseAt(s, nowTick, Hand.RIGHT)?.let {
                drawStylizedHand(canvas, it, w, h, hitY, rightHandColorInt)
            }
        }

        // 9. 指法徽章（1–5）
        if (showFingering) {
            drawFingerNumbers(canvas, s, startIdx, endIdx, nowTick, w, hitY, h)
        }
    }

    private fun drawGrid(
        canvas: Canvas,
        s: Song,
        nowSeconds: Double,
        nowTick: Int,
        w: Float,
        hitY: Float,
        pps: Float,
    ) {
        val tempo = s.tempoMap
        val windowSec = (hitY / pps).toDouble()
        val endTick = tempo.secondsToTick(nowSeconds + windowSec)
        val startBar = max(0, tempo.barAtTick(nowTick))
        val endBar = tempo.barAtTick(endTick) + 1
        for (bar in startBar..endBar) {
            val barTick = tempo.barStartTick(bar)
            val barSec = tempo.tickToSeconds(barTick)
            val y = (hitY - (barSec - nowSeconds) * pps).toFloat()
            if (y in 0f..hitY) {
                canvas.drawLine(0f, y, w, y, barLinePaint)
            }
            val ts = tempo.timeSigAt(barTick)
            val beatTicks = (s.ppq * ts.beatLengthInQuarters).toInt().coerceAtLeast(1)
            for (b in 1 until ts.numerator) {
                val beatSec = tempo.tickToSeconds(barTick + b * beatTicks)
                val by = (hitY - (beatSec - nowSeconds) * pps).toFloat()
                if (by in 0f..hitY) {
                    canvas.drawLine(0f, by, w, by, beatLinePaint)
                }
            }
        }
    }

    private fun drawKeyboard(canvas: Canvas, w: Float, h: Float, hitY: Float) {
        val kbH = h - hitY
        if (kbH <= 0f || config.whiteKeyCount <= 0) return

        val whiteW = config.whiteKeyWidth(w)
        val whiteR = min(whiteW * 0.2f, 7f)
        val blackR = min(whiteW * 0.18f, 6f)

        canvas.save()
        canvas.clipRect(0f, hitY, w, h)
        canvas.drawRect(0f, hitY, w, h, kbBgPaint)

        // 白键
        for (k in config.firstKey..config.lastKey) {
            if (config.isBlackKey(k)) continue
            val left = keyLeftCache[k]
            val kw = keyWidthCache[k]
            if (left + kw <= 0f || left >= w) continue
            val pressed = pressedColors[k]
            whiteKeyPaint.color = if (pressed != 0) pressed else 0xFFF7F5F2.toInt()
            tmpRect.set(left + 0.6f, hitY, left + kw - 0.6f, h - 2f)
            canvas.drawRoundRect(tmpRect, whiteR, whiteR, whiteKeyPaint)
            canvas.drawRoundRect(tmpRect, whiteR, whiteR, whiteKeyBorderPaint)
        }

        // 黑键
        val blackDepth = kbH * 0.62f
        for (k in config.firstKey..config.lastKey) {
            if (!config.isBlackKey(k)) continue
            val left = keyLeftCache[k]
            val kw = keyWidthCache[k]
            if (left + kw <= 0f || left >= w) continue
            val pressed = pressedColors[k]
            blackKeyPaint.color = if (pressed != 0) pressed else 0xFF1E222B.toInt()
            tmpRect.set(left, hitY, left + kw, hitY + blackDepth)
            canvas.drawRoundRect(tmpRect, blackR, blackR, blackKeyPaint)
            blackKeyBorderPaint.color = if (pressed != 0) 0x77FFFFFF else 0x22FFFFFF
            canvas.drawRoundRect(tmpRect, blackR, blackR, blackKeyBorderPaint)
        }
        canvas.restore()
    }

    private fun drawRipples(
        canvas: Canvas,
        s: Song,
        nowTick: Int,
        nowSeconds: Double,
        w: Float,
        hitY: Float,
    ) {
        val duration = 0.28
        val minTick = s.tempoMap.secondsToTick((nowSeconds - duration).coerceAtLeast(0.0))
        val fromIdx = s.firstIndexStartingAfter(minTick - 1)
        val toIdx = s.firstIndexStartingAfter(nowTick)
        val avgKeyW = config.keyWidth(w)
        val notes = s.notes
        for (i in fromIdx until toIdx) {
            val n = notes[i]
            val k = n.key
            if (k !in 0..127) continue
            val elapsed = nowSeconds - s.noteOnSecondsAt(i)
            if (elapsed < 0.0 || elapsed > duration) continue
            val p = (elapsed / duration).toFloat().coerceIn(0f, 1f)
            val inv = 1f - p
            val eased = 1f - inv * inv * inv
            val cx = keyLeftCache[k] + keyWidthCache[k] * 0.5f
            val r = avgKeyW * (0.65f + eased * 1.9f)
            ripplePaint.color = withAlpha(resolveColorInt(n), ((1f - eased) * 140).toInt())
            canvas.drawCircle(cx, hitY, r, ripplePaint)
        }
    }

    private fun drawStylizedHand(
        canvas: Canvas,
        pose: HandPose,
        w: Float,
        h: Float,
        hitY: Float,
        colorInt: Int,
    ) {
        val kbH = h - hitY
        val palmX = config.keyCenterX(pose.anchorKey, w)
        val palmY = hitY + kbH * 0.78f
        val palmR = (config.whiteKeyWidth(w) * 1.35f).coerceIn(14f, 40f)

        handPaint.style = Paint.Style.FILL
        handPaint.color = withAlpha(colorInt, 140)
        canvas.drawCircle(palmX, palmY, palmR, handPaint)

        val strokeW = (config.whiteKeyWidth(w) * 0.4f).coerceIn(5f, 15f)
        for (f in 1..5) {
            val fp = pose.fingers[f]
            val key = fp.key ?: continue
            val tipX = config.keyCenterX(key, w)
            val isBlack = config.isBlackKey(key.toInt())
            val tipY = (if (isBlack) hitY + kbH * 0.38f else hitY + kbH * 0.64f) - fp.press * 6f
            handPaint.style = Paint.Style.STROKE
            handPaint.strokeWidth = strokeW
            handPaint.color = withAlpha(colorInt, if (fp.pressed) 235 else 160)
            canvas.drawLine(palmX, palmY, tipX, tipY, handPaint)

            handPaint.style = Paint.Style.FILL
            handPaint.color = if (fp.pressed) Color.WHITE else withAlpha(colorInt, 220)
            canvas.drawCircle(tipX, tipY, strokeW * 0.55f, handPaint)
        }
    }

    private fun drawFingerNumbers(
        canvas: Canvas,
        s: Song,
        startIdx: Int,
        endIdx: Int,
        nowTick: Int,
        w: Float,
        hitY: Float,
        h: Float,
    ) {
        val kbH = h - hitY
        val badgeR = (config.keyWidth(w) * 0.75f).coerceIn(10f, 19f)
        fingerTextPaint.textSize = badgeR * 1.25f
        val notes = s.notes
        for (i in startIdx until endIdx) {
            val n = notes[i]
            if (n.tickOn > nowTick) break
            if (s.soundingEndTick(n) <= nowTick) continue
            val f = n.finger ?: continue
            val k = n.key
            if (k !in 0..127) continue
            val cx = keyLeftCache[k] + keyWidthCache[k] * 0.5f
            val cy = if (config.isBlackKey(k)) hitY + kbH * 0.32f else hitY + kbH * 0.76f
            fingerBadgePaint.color = if (n.hand == Hand.LEFT) 0xFF1A73E8.toInt() else 0xFFE8710A.toInt()
            canvas.drawCircle(cx, cy, badgeR, fingerBadgePaint)
            canvas.drawText(f.toString(), cx, cy + badgeR * 0.44f, fingerTextPaint)
        }
    }

    private fun resolveColorInt(note: Note): Int {
        val ruleColor = appearance.colorFor(note)
        val argb = ruleColor ?: kDefaultTrackColors[note.track.mod(kDefaultTrackColors.size)]
        return argb.toInt()
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)

    private fun darkenColor(color: Int, factor: Float): Int {
        val r = ((Color.red(color) * (1f - factor)).toInt()).coerceIn(0, 255)
        val g = ((Color.green(color) * (1f - factor)).toInt()).coerceIn(0, 255)
        val b = ((Color.blue(color) * (1f - factor)).toInt()).coerceIn(0, 255)
        return Color.argb(Color.alpha(color), r, g, b)
    }

    private fun lightenColor(color: Int, factor: Float): Int {
        val r = (Color.red(color) + (255 - Color.red(color)) * factor).toInt().coerceIn(0, 255)
        val g = (Color.green(color) + (255 - Color.green(color)) * factor).toInt().coerceIn(0, 255)
        val b = (Color.blue(color) + (255 - Color.blue(color)) * factor).toInt().coerceIn(0, 255)
        return Color.argb(Color.alpha(color), r, g, b)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        tapDetector.onTouchEvent(event)
        if (scaleDetector.isInProgress) {
            draggedNote = null
            return true
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastTouchX = event.x
                lastTouchY = event.y
                if (editMode) {
                    val s = song
                    val c = clock
                    if (s != null && c != null) {
                        draggedNote = NoteWindow.hitTestNote(
                            song = s,
                            config = config,
                            width = width.toFloat(),
                            height = height.toFloat(),
                            nowSeconds = c.displaySeconds,
                            x = event.x,
                            y = event.y,
                        )
                        if (draggedNote != null) onTapNote?.invoke(draggedNote)
                    }
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - lastTouchX
                val dy = event.y - lastTouchY
                lastTouchX = event.x
                lastTouchY = event.y
                val dn = draggedNote
                if (editMode && dn != null) {
                    onDragNote?.invoke(dn, dx, dy, width.toFloat(), height.toFloat())
                } else if (config.zoom > 1.01f && width > 0) {
                    val whiteW = config.whiteKeyWidth(width.toFloat()).coerceAtLeast(1f)
                    val maxScroll = config.maxScrollKeys.coerceAtLeast(0f)
                    val nextScroll = (config.scrollKeys - dx / whiteW).coerceIn(0f, maxScroll)
                    config = config.copy(scrollKeys = nextScroll)
                    onConfigChanged?.invoke(config)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                draggedNote = null
            }
        }
        return true
    }
}
