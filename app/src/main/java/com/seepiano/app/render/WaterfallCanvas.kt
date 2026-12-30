package com.seepiano.app.render

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import com.seepiano.app.core.document.Hand
import com.seepiano.app.core.document.Note
import com.seepiano.app.core.document.Song
import kotlin.math.max
import kotlin.math.min

/**
 * 120 FPS 零重组瀑布流渲染器：
 * - [nowSecondsProvider] 仅在 Canvas DrawScope 内读取，播放期间 0 次 Composable 重组；
 * - 音符窗口查询使用 Song 二分查找 + 前缀最大值缓存（O(log N + K)），零每帧集合分配；
 * - 钢琴音符块采用精致圆角矩形（留白间隙 + 柔和立体高光描边 + 黑键高对比区分）。
 */
@Composable
fun WaterfallCanvas(
    song: Song,
    config: WaterfallConfig,
    nowSecondsProvider: () -> Double,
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
    // 预分配每帧复用的缓冲区，避免 120Hz 下 GC 抖动
    val pressedColors = remember { arrayOfNulls<Color>(128) }
    val fingerTextPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.DEFAULT_BOLD
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(song, config, editMode) {
                detectTapGestures { offset ->
                    val hit = NoteWindow.hitTestNote(
                        song = song,
                        config = config,
                        width = size.width.toFloat(),
                        height = size.height.toFloat(),
                        nowSeconds = nowSecondsProvider(),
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
                                nowSeconds = nowSecondsProvider(),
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

        // 仅在 Draw 阶段读取播放时钟，触发 GPU 重绘而不重组 UI 树
        val nowSeconds = nowSecondsProvider()
        val tempo = song.tempoMap
        val nowTick = tempo.secondsToTick(nowSeconds)
        val hitY = VerticalLayout.hitLine(h, config)
        val pps = config.pixelsPerSecond

        // 1. 深色背景 + 细微纵深渐变
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color(0xFF0B0E15), Color(0xFF121722)),
                startY = 0f,
                endY = hitY,
            ),
            size = Size(w, hitY),
        )

        // 2. 小节/拍线网格
        drawGrid(song, config, nowSeconds, w, hitY)

        // 3. O(log N + K) 扫描可见窗口与发声音符，同时填充 pressedColors
        pressedColors.fill(null)
        val windowSec = (hitY / pps).toDouble()
        val endTick = tempo.secondsToTick(nowSeconds + windowSec)
        val startIdx = song.firstIndexEndingAfter(nowTick)
        val endIdx = song.firstIndexStartingAfter(endTick)
        val notes = song.notes

        // 先收集当前按压琴键色（含延音踏板）
        for (i in startIdx until endIdx) {
            val n = notes[i]
            if (n.tickOn > nowTick) break
            if (song.soundingEndTick(n) > nowTick) {
                val k = n.key
                if (k in 0..127) pressedColors[k] = resolveNoteColor(n, appearance)
            }
        }

        // 4. 绘制可见圆角矩形钢琴块
        val doGlow = appearance.glow && !degraded
        val glowStrength = appearance.glowStrength.coerceIn(0.5f, 3.0f)
        for (i in startIdx until endIdx) {
            val n = notes[i]
            if (n.tickOff <= nowTick) continue

            val spanLeft = config.keyLeft(n.key, w)
            val spanW = config.keySpanWidth(n.key, w)
            if (spanLeft + spanW <= 0f || spanLeft >= w) continue

            val onSec = song.noteOnSecondsAt(i)
            val offSec = song.noteOffSecondsAt(i)
            val yOn = (hitY - (onSec - nowSeconds) * pps).toFloat()
            val yOff = (hitY - (offSec - nowSeconds) * pps).toFloat()
            val top = min(hitY, max(0f, yOff))
            val bottom = min(hitY, max(0f, yOn))
            val rawHeight = bottom - top
            if (rawHeight <= 0.5f) continue

            // 左右留白形成独立圆角矩形音符块，避免相邻块粘连
            val insetX = min(spanW * 0.08f, 2.5f)
            val left = max(0f, spanLeft + insetX)
            val right = min(w, spanLeft + spanW - insetX)
            val noteW = right - left
            if (noteW <= 1f) continue

            val baseColor = resolveNoteColor(n, appearance)
            val isBlack = config.isBlackKey(n.key)
            val bodyColor = if (isBlack) lerp(baseColor, Color.Black, 0.14f) else baseColor
            val topHighlight = lerp(bodyColor, Color.White, 0.24f)

            val cornerPx = min(min(noteW * 0.34f, rawHeight * 0.42f), 11f).coerceAtLeast(3f)
            val corner = CornerRadius(cornerPx, cornerPx)

            // 轻量外发光（无耗时 BlurMaskFilter，保持 120 FPS）
            if (doGlow) {
                val pad = 3f * glowStrength
                drawRoundRect(
                    color = baseColor.copy(alpha = (0.22f * glowStrength).coerceIn(0f, 0.48f)),
                    topLeft = Offset(left - pad, top - pad),
                    size = Size(noteW + pad * 2f, rawHeight + pad * 2f),
                    cornerRadius = CornerRadius(cornerPx + 3f, cornerPx + 3f),
                )
            }

            // 圆角矩形主体
            drawRoundRect(
                color = bodyColor,
                topLeft = Offset(left, top),
                size = Size(noteW, rawHeight),
                cornerRadius = corner,
            )

            // 顶部细腻高光带（立体质感）
            if (rawHeight >= 8f) {
                val sheenH = min(rawHeight * 0.35f, 10f)
                drawRoundRect(
                    color = topHighlight.copy(alpha = 0.42f),
                    topLeft = Offset(left + 1.5f, top + 1.2f),
                    size = Size((noteW - 3f).coerceAtLeast(1f), sheenH),
                    cornerRadius = CornerRadius((cornerPx - 1f).coerceAtLeast(2f), (cornerPx - 1f).coerceAtLeast(2f)),
                )
            }

            // 柔和内描边，突出圆角矩形轮廓
            drawRoundRect(
                color = if (selectedNoteId == n.id) Color.White else Color.White.copy(alpha = 0.28f),
                topLeft = Offset(left, top),
                size = Size(noteW, rawHeight),
                cornerRadius = corner,
                style = Stroke(width = if (selectedNoteId == n.id) 3f else 1.2f),
            )
        }

        // 5. 击键涟漪（仅扫描最近 0.32s 内起音的音符，O(log N + K)）
        drawKeyHitRipples(song, config, appearance, nowTick, nowSeconds, w, hitY)

        // 6. 钢琴键盘（底部圆角键 + 按压高亮）
        drawKeyboard(config, w, h, pressedColors)

        // 7. 命中线与键盘上缘微阴影
        drawLine(
            color = Color(0xBBFFFFFF),
            start = Offset(0f, hitY),
            end = Offset(w, hitY),
            strokeWidth = 2f,
        )

        // 8. 虚拟双手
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

        // 9. 指法数字徽章（1–5）
        if (showFingering) {
            drawFingerNumbers(song, config, startIdx, endIdx, nowTick, w, hitY, h, fingerTextPaint)
        }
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
                color = Color(0x2EFFFFFF),
                start = Offset(0f, y),
                end = Offset(width, y),
                strokeWidth = 1.4f,
            )
        }
        val ts = tempo.timeSigAt(barTick)
        val beatTicks = (song.ppq * ts.beatLengthInQuarters).toInt().coerceAtLeast(1)
        for (b in 1 until ts.numerator) {
            val beatSec = tempo.tickToSeconds(barTick + b * beatTicks)
            val by = (hitY - (beatSec - nowSeconds) * config.pixelsPerSecond).toFloat()
            if (by in 0f..hitY) {
                drawLine(
                    color = Color(0x12FFFFFF),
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
    pressedColors: Array<Color?>,
) {
    val kb = VerticalLayout.keyboardRect(width, height, config)
    if (config.whiteKeyCount <= 0) return

    val whiteW = config.whiteKeyWidth(width)
    val radius = CornerRadius(min(whiteW * 0.18f, 6f), min(whiteW * 0.18f, 6f))

    clipRect(kb.left, kb.top, kb.right, kb.bottom) {
        drawRect(color = Color(0xFF141820), topLeft = Offset(kb.left, kb.top), size = Size(kb.width, kb.height))

        // 白键
        for (key in config.firstKey..config.lastKey) {
            if (config.isBlackKey(key)) continue
            val left = config.keyLeft(key, width)
            val w = config.keySpanWidth(key, width)
            if (left + w <= 0f || left >= width) continue
            val fill = pressedColors[key] ?: Color(0xFFF6F4F0)
            drawRoundRect(
                color = fill,
                topLeft = Offset(left + 0.5f, kb.top),
                size = Size((w - 1f).coerceAtLeast(1f), kb.height - 2f),
                cornerRadius = radius,
            )
            drawRoundRect(
                color = Color(0xFF9AA0A6),
                topLeft = Offset(left + 0.5f, kb.top),
                size = Size((w - 1f).coerceAtLeast(1f), kb.height - 2f),
                cornerRadius = radius,
                style = Stroke(width = 0.8f),
            )
        }

        // 黑键
        val blackDepth = kb.height * 0.62f
        val blackRadius = CornerRadius(min(whiteW * 0.16f, 5f), min(whiteW * 0.16f, 5f))
        for (key in config.firstKey..config.lastKey) {
            if (!config.isBlackKey(key)) continue
            val left = config.keyLeft(key, width)
            val w = config.keySpanWidth(key, width)
            if (left + w <= 0f || left >= width) continue
            val fill = pressedColors[key] ?: Color(0xFF20242C)
            drawRoundRect(
                color = fill,
                topLeft = Offset(left, kb.top),
                size = Size(w, blackDepth),
                cornerRadius = blackRadius,
            )
            drawRoundRect(
                color = Color.White.copy(alpha = if (pressedColors[key] != null) 0.4f else 0.12f),
                topLeft = Offset(left, kb.top),
                size = Size(w, blackDepth),
                cornerRadius = blackRadius,
                style = Stroke(width = 1f),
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

    drawCircle(
        color = color.copy(alpha = 0.55f),
        radius = palmRadius,
        center = Offset(palmX, palmY),
    )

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
    startIdx: Int,
    endIdx: Int,
    nowTick: Int,
    width: Float,
    hitY: Float,
    height: Float,
    textPaint: Paint,
) {
    val kbHeight = height - hitY
    val badgeRadius = (config.keyWidth(width) * 0.75f).coerceIn(10f, 20f)
    textPaint.textSize = badgeRadius * 1.25f

    val notes = song.notes
    for (i in startIdx until endIdx) {
        val n = notes[i]
        if (n.tickOn > nowTick) break
        if (song.soundingEndTick(n) <= nowTick) continue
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
    val avgKeyW = config.keyWidth(width)
    val duration = 0.32
    val minTick = song.tempoMap.secondsToTick((nowSeconds - duration).coerceAtLeast(0.0))
    val fromIdx = song.firstIndexStartingAfter(minTick - 1)
    val toIdx = song.firstIndexStartingAfter(nowTick)
    val notes = song.notes
    for (i in fromIdx until toIdx) {
        val n = notes[i]
        val elapsed = nowSeconds - song.noteOnSecondsAt(i)
        if (elapsed < 0.0 || elapsed > duration) continue
        val p = (elapsed / duration).coerceIn(0.0, 1.0).toFloat()
        val cx = config.keyCenterX(n.key, width)
        val radius = avgKeyW * (0.6f + p * 1.9f)
        val color = resolveNoteColor(n, appearance)
        drawCircle(
            color = color.copy(alpha = (1f - p) * 0.5f),
            radius = radius,
            center = Offset(cx, hitY),
        )
    }
}
