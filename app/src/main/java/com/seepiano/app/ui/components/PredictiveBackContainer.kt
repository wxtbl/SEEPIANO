package com.seepiano.app.ui.components

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow

/**
 * Android 13/14/15+ 预测性返回手势容器（Material 3 Predictive Back）：
 * - 跟手响应左右边缘滑动进度：实时微缩页面（1.0 → 0.90）、沿手势方向平移、过渡圆角（0dp → 28dp）；
 * - 取消手势时使用 MD3 Expressive 弹簧回弹恢复；完成手势时执行 [onBack]。
 */
@Composable
fun PredictiveBackContainer(
    enabled: Boolean = true,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val progress = remember { Animatable(0f) }
    var swipeEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }

    PredictiveBackHandler(enabled = enabled) { backEvents: Flow<BackEventCompat> ->
        try {
            backEvents.collect { event ->
                swipeEdge = event.swipeEdge
                progress.snapTo(event.progress.coerceIn(0f, 1f))
            }
            onBack()
            progress.snapTo(0f)
        } catch (_: CancellationException) {
            progress.animateTo(
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            )
        }
    }

    val p = progress.value
    val direction = if (swipeEdge == BackEventCompat.EDGE_LEFT) 1f else -1f

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                val scale = 1f - p * 0.09f
                scaleX = scale
                scaleY = scale
                translationX = direction * p * 36.dp.toPx()
                alpha = 1f - p * 0.12f
            }
            .clip(RoundedCornerShape((p * 28f).dp)),
    ) {
        content()
    }
}
