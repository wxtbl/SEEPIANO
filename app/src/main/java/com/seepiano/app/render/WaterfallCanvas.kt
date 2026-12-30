package com.seepiano.app.render

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import com.seepiano.app.core.document.Hand
import com.seepiano.app.core.document.Note
import com.seepiano.app.core.document.Song
import kotlin.math.max
import kotlin.math.min

/**
 * 原生 Jetpack Compose Canvas 瀑布流渲染器：
 * 背景 → 小节/拍网格 → 88 键圆角钢琴键盘（按压高亮） → 虚拟双手 / 指法徽章 → 下落音符块（含光晕与选中描边） → 击键涟漪 → 命中线。
 */
@Composable
fun WaterfallCanvas(
    song: Song,
    config: WaterfallConfig,
    nowSeconds: Double,
    appearance: AppearanceConfig,
    showLeftHand: Boolean,
    showRightHand: Boolean,
    showFingering: Boolean,
    editMode: Boolean,
    selectedNoteId: Int?,
    degraded: Boolean,
    leftHandColor: Color,
    rightHandColor: Color,
    onTapNote: (Note?) -> Unit,
    onDragNote: (Note, deltaX: Float, deltaY: Float, viewportWidth: Float, viewportHeight: Float) -> Unit,
    onZoomPan: (zoomFactor: Float, panX: Float, viewportWidth: Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    Canvas(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(song, config, editMode, nowSeconds) {
                detectTapGestures { offset ->
                    val hit = NoteWindow.hitTestNote(
                        song = song,
                        config = config,
                        width = size.width.toFloat(),
                        height = size.height.toFloat(),
                        nowSeconds = nowSeconds,
                        x = offset.x,
                        y = offset.y,
                    )
                    onTapNote(hit)
                }
            }
            .pointerInput(song, config, editMode) {
                if (editMode) {
                    var draggedNote: Note? = null
                    detectDragGestures(
                        onDragStart = { start ->
                            draggedNote = NoteWindow.hitTestNote(
                                song = song,
                                config = config,
                                width = size.width.toFloat(),
                                height = size.height.toFloat(),
                                nowSeconds = nowSeconds,
                                x = start.x,
                                y = start.y,
                            )
                            if (draggedNote != null) onTapNote(draggedNote)
                        },
                        onDragEnd = { draggedNote = null },
                        onDragCancel = { draggedNote = null },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            val n = draggedNote
                            if (n != null) {
                                onDragNote(n, dragAmount.x, dragAmount.y, size.width.toFloat(), size.height.toFloat())
                            } else {
                                onZoomPan(1f, dragAmount.x, size.width.toFloat())
                            }
                        },
                    )
                } else {
                    detectTransformGestures { _, pan, zoom, _ ->
                        if (zoom != 1f || pan.x != 0f) {
                            onZoomPan(zoom, pan.x, size.width.toFloat())
                        }
                    }
                }
            },
    ) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        val tempo = song.tempoMap
        val nowTick = tempo.secondsToTick(nowSeconds)
        val hitY = VerticalLayout.hitLine(h, config)

        // 1. 背景
        drawRect(color = Color(0xFF10141C))

        // 2. 小节/拍线网格
        drawGrid(song, config, nowSeconds, w, hitY)

        // 3. 键盘 + 当前按压高亮
        val pressedColors = mutableMapOf<Int, Color>()
        for (n in song.notes) {
            if (n.tickOn <= nowTick && nowTick < song.soundingEndTick(n)) {
                pressedColors[n.key] = resolveNoteColor(n, appearance)
            }
        }
        drawKeyboard(config, w, h, pressedColors)

        // 4. 虚拟双手（扁平圆角风格化矢量手）
        if (showLeftHand) {
            HandPoseCalculator.handPoseAt(song, nowTick, Hand.LEFT)?.let { pose ->
                drawStylizedHand(pose, config, w, h, leftHandColor)
            }
        }
        if (showRightHand) {
            HandPoseCalculator.handPoseAt(song, nowTick, Hand.RIGHT)?.let { pose ->
                drawStylizedHand(pose, config, w, h, rightHandColor)
            }
        }

        // 5. 指法数字徽章（1–5）
        if (showFingering) {
            drawFingerNumbers(song, config, nowTick, w, hitY, h)
        }

        // 6. 可见音符块
        val windowSec = (hitY / config.pixelsPerSecond).toDouble()
        val futureTicks = tempo.secondsToTick(nowSeconds + windowSec) - nowTick
        val visible = NoteWindow.visibleNotes(song, nowTick, futureTicks)
        for (n in visible) {
            val rect = VerticalLayout.noteRect(
                note = n,
                onSeconds = tempo.tickToSeconds(n.tickOn),
                offSeconds = tempo.tickToSeconds(n.tickOff),
                nowSeconds = nowSeconds,
                width = w,
                height = h,
                config = config,
            ) ?: continue

            val color = resolveNoteColor(n, appearance)
            val corner = CornerRadius(6f, 6f)

            if (appearance.glow && !degraded) {
                val g = appearance.glowStrength.coerceIn(0.5f, 3.0f)
                val pad = 4f * g
                drawRoundRect(
                    color = color.copy(alpha = (0.28f * g).coerceIn(0f, 0.7f)),
                    topLeft = Offset(rect.left - pad, rect.top - pad),
                    size = Size(rect.width + pad * 2f, rect.height + pad * 2f),
                    cornerRadius = CornerRadius(9f, 9f),
                )
            }

            drawRoundRect(
                color = color,
                topLeft = Offset(rect.left, rect.top),
                size = Size(rect.width, rect.height),
                cornerRadius = corner,
            )

            if (selectedNoteId == n.id) {
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(rect.left, rect.top),
                    size = Size(rect.width, rect.height),
                    cornerRadius = corner,
                    style = Stroke(width = 3f),
                )
            }
        }

        // 7. 击键涟漪
        drawKeyHitRipples(song, config, appearance, nowTick, nowSeconds, w, hitY)

        // 8. 命中线
        drawLine(
            color = Color(0x99FFFFFF),
            start = Offset(0f, hitY),
            end = Offset(w, hitY),
            strokeWidth = 2f,
        )
    }
}

private fun resolveNoteColor(note: Note, appearance: AppearanceConfig): Color {
    val ruleColor = appearance.colorFor(note)
    val argb = ruleColor ?: kDefaultTrackColors[note.track.mod(kDefaultTrackColors.size)]
    return Color(argb)
}

private fun DrawScope.drawGrid(
    song: Song,
    config: WaterfallConfig,
    nowSeconds: Double,
    width: Float,
    hitY: Float,
) {
    val tempo = song.tempoMap
    val nowTick = tempo.secondsToTick(nowSeconds)
    val windowSec = (hitY / config.pixelsPerSecond).toDouble()
    val endTick = tempo.secondsToTick(nowSeconds + windowSec)

    val startBar = max(0, tempo.barAtTick(nowTick))
    val endBar = tempo.barAtTick(endTick) + 1
    for (bar in startBar..endBar) {
        val barTick = tempo.barStartTick(bar)
        val barSec = tempo.tickToSeconds(barTick)
        val y = (hitY - (barSec - nowSeconds) * config.pixelsPerSecond).toFloat()
        if (y in 0f..hitY) {
            drawLine(
                color = Color(0x33FFFFFF),
                start = Offset(0f, y),
                end = Offset(width, y),
                strokeWidth = 1.5f,
            )
        }
        val ts = tempo.timeSigAt(barTick)
        val beatTicks = (song.ppq * ts.beatLengthInQuarters).toInt().coerceAtLeast(1)
        for (b in 1 until ts.numerator) {
            val beatSec = tempo.tickToSeconds(barTick + b * beatTicks)
            val by = (hitY - (beatSec - nowSeconds) * config.pixelsPerSecond).toFloat()
            if (by in 0f..hitY) {
                drawLine(
                    color = Color(0x14FFFFFF),
                    start = Offset(0f, by),
                    end = Offset(width, by),
                    strokeWidth = 1f,
                )
            }
        }
    }
}

private fun DrawScope.drawKeyboard(
    config: WaterfallConfig,
    width: Float,
    height: Float,
    pressedColors: Map<Int, Color>,
) {
    val kb = VerticalLayout.keyboardRect(width, height, config)
    if (config.whiteKeyCount <= 0) return

    val whiteW = config.whiteKeyWidth(width)
    val radius = CornerRadius(min(whiteW * 0.14f, 5f), min(whiteW * 0.14f, 5f))

    clipRect(kb.left, kb.top, kb.right, kb.bottom) {
        // 白键
        for (key in config.firstKey..config.lastKey) {
            if (config.isBlackKey(key)) continue
            val s = config.keySpan(key, width)
            if (s.left + s.width <= 0f || s.left >= width) continue
            val fill = pressedColors[key] ?: Color(0xFFF5F3EF)
            drawRoundRect(
                color = fill,
                topLeft = Offset(s.left, kb.top),
                size = Size(s.width, kb.height),
                cornerRadius = radius,
            )
            drawRoundRect(
                color = Color(0xFF9E9E9E),
                topLeft = Offset(s.left, kb.top),
                size = Size(s.width, kb.height),
                cornerRadius = radius,
                style = Stroke(width = 1f),
            )
        }

        // 黑键
        val blackDepth = kb.height * 0.6f
        for (key in config.firstKey..config.lastKey) {
            if (!config.isBlackKey(key)) continue
            val s = config.keySpan(key, width)
            if (s.left + s.width <= 0f || s.left >= width) continue
            val fill = pressedColors[key] ?: Color(0xFF262626)
            drawRoundRect(
                color = fill,
                topLeft = Offset(s.left, kb.top),
                size = Size(s.width, blackDepth),
                cornerRadius = radius,
            )
        }
    }
}

private fun DrawScope.drawStylizedHand(
    pose: HandPose,
    config: WaterfallConfig,
    width: Float,
    height: Float,
    color: Color,
) {
    val kb = VerticalLayout.keyboardRect(width, height, config)
    val palmX = config.keyCenterX(pose.anchorKey, width)
    val palmY = kb.top + kb.height * 0.78f
    val palmRadius = (config.whiteKeyWidth(width) * 1.4f).coerceIn(14f, 44f)

    // 手掌
    drawCircle(
        color = color.copy(alpha = 0.55f),
        radius = palmRadius,
        center = Offset(palmX, palmY),
    )

    // 五指
    for (f in 1..5) {
        val fp = pose.fingers[f]
        val key = fp.key ?: continue
        val tipX = config.keyCenterX(key, width)
        val isBlack = config.isBlackKey(key.toInt())
        val baseTipY = if (isBlack) kb.top + kb.height * 0.38f else kb.top + kb.height * 0.64f
        val tipY = baseTipY - fp.press * 6f
        val strokeW = (config.whiteKeyWidth(width) * 0.42f).coerceIn(5f, 16f)
        drawLine(
            color = color.copy(alpha = if (fp.pressed) 0.92f else 0.62f),
            start = Offset(palmX, palmY),
            end = Offset(tipX, tipY),
            strokeWidth = strokeW,
        )
        drawCircle(
            color = if (fp.pressed) Color.White else color.copy(alpha = 0.85f),
            radius = strokeW * 0.55f,
            center = Offset(tipX, tipY),
        )
    }
}

private fun DrawScope.drawFingerNumbers(
    song: Song,
    config: WaterfallConfig,
    nowTick: Int,
    width: Float,
    hitY: Float,
    height: Float,
) {
    val kbHeight = height - hitY
    val badgeRadius = (config.keyWidth(width) * 0.75f).coerceIn(10f, 20f)
    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        textAlign = Paint.Align.CENTER
        textSize = badgeRadius * 1.25f
        typeface = Typeface.DEFAULT_BOLD
    }

    for (n in song.notes) {
        if (n.tickOn > nowTick || nowTick >= song.soundingEndTick(n)) continue
        val f = n.finger ?: continue
        val cx = config.keyCenterX(n.key, width)
        val cy = if (config.isBlackKey(n.key)) hitY + kbHeight * 0.32f else hitY + kbHeight * 0.76f
        val badgeColor = if (n.hand == Hand.LEFT) Color(0xFF1A73E8) else Color(0xFFE8710A)
        drawCircle(color = badgeColor, radius = badgeRadius, center = Offset(cx, cy))
        drawContext.canvas.nativeCanvas.drawText(
            f.toString(),
            cx,
            cy + badgeRadius * 0.44f,
            textPaint,
        )
    }
}

private fun DrawScope.drawKeyHitRipples(
    song: Song,
    config: WaterfallConfig,
    appearance: AppearanceConfig,
    nowTick: Int,
    nowSeconds: Double,
    width: Float,
    hitY: Float,
) {
    val tempo = song.tempoMap
    val avgKeyW = config.keyWidth(width)
    val duration = 0.32
    for (n in song.notes) {
        if (n.tickOn > nowTick) continue
        val elapsed = nowSeconds - tempo.tickToSeconds(n.tickOn)
        if (elapsed < 0.0 || elapsed > duration) continue
        val p = (elapsed / duration).coerceIn(0.0, 1.0).toFloat()
        val cx = config.keyCenterX(n.key, width)
        val radius = avgKeyW * (0.6f + p * 1.9f)
        val color = resolveNoteColor(n, appearance)
        drawCircle(
            color = color.copy(alpha = (1f - p) * 0.55f),
            radius = radius,
            center = Offset(cx, hitY),
        )
    }
}
