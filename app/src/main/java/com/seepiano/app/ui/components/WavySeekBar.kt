package com.seepiano.app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

/**
 * Material 3 Expressive 波浪进度条（Wavy SeekBar）：
 * 播放时已播轨呈正弦流动波浪，暂停时以弹簧缓动抚平为直线；搭配胶囊竖条滑块与终点圆点。
 */
@Composable
fun WavySeekBar(
    progress: Float,
    isPlaying: Boolean,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeColor = MaterialTheme.colorScheme.primary
    val inactiveColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val clamped = progress.coerceIn(0f, 1f)

    val amplitudeFactor by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "waveAmp",
    )

    val infinite = rememberInfiniteTransition(label = "wavePhase")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "phase",
    )

    val wavePath = remember { Path() }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(28.dp)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    onSeek((offset.x / w).coerceIn(0f, 1f))
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    onSeek((change.position.x / w).coerceIn(0f, 1f))
                }
            },
    ) {
        val w = size.width
        val cy = size.height / 2f
        val pad = 8.dp.toPx()
        val trackStart = pad
        val trackEnd = (w - pad).coerceAtLeast(trackStart + 1f)
        val trackW = trackEnd - trackStart
        val thumbX = trackStart + trackW * clamped
        val gap = 6.dp.toPx()
        val strokeW = 4.dp.toPx()

        // 未播轨道（平直圆头）
        val inactiveStart = (thumbX + gap).coerceAtMost(trackEnd)
        if (trackEnd > inactiveStart) {
            drawLine(
                color = inactiveColor,
                start = Offset(inactiveStart, cy),
                end = Offset(trackEnd, cy),
                strokeWidth = strokeW,
                cap = StrokeCap.Round,
            )
            // MD3 Expressive 终点提示圆点
            drawCircle(
                color = activeColor.copy(alpha = 0.7f),
                radius = 2.dp.toPx(),
                center = Offset(trackEnd, cy),
            )
        }

        // 已播波浪轨道
        val activeEnd = (thumbX - gap).coerceAtLeast(trackStart)
        if (activeEnd > trackStart) {
            val amp = 3.2.dp.toPx() * amplitudeFactor
            val wavelength = 24.dp.toPx()
            val k = (2.0 * PI / wavelength).toFloat()
            wavePath.reset()
            val step = 3f
            var x = trackStart
            var first = true
            while (x <= activeEnd) {
                val y = cy + sin(x * k - phase) * amp
                if (first) {
                    wavePath.moveTo(x, y)
                    first = false
                } else {
                    wavePath.lineTo(x, y)
                }
                x += step
            }
            val endY = cy + sin(activeEnd * k - phase) * amp
            wavePath.lineTo(activeEnd, endY)
            drawPath(
                path = wavePath,
                color = activeColor,
                style = Stroke(width = strokeW, cap = StrokeCap.Round),
            )
        }

        // MD3 Expressive 竖向胶囊滑块
        val handleW = 4.dp.toPx()
        val handleH = 18.dp.toPx()
        drawRoundRect(
            color = activeColor,
            topLeft = Offset(thumbX - handleW / 2f, cy - handleH / 2f),
            size = Size(handleW, handleH),
            cornerRadius = CornerRadius(handleW / 2f, handleW / 2f),
        )
    }
}
