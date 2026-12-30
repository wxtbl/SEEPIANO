package com.seepiano.app.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ZoomOutMap
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * Google Material 3 Expressive — SplitButtonWithDropdownMenuSample 风格组件：
 * - 左侧主按钮（外圆角 20dp、内圆角 4dp）：一键打开/关闭播放与显示调节；
 * - 中间 2dp 分割间隙；
 * - 右侧下拉按钮：展开时以弹簧动效形变为完整圆形（20dp），箭头 0° → 180° 平滑旋转；
 * - 搭配 MD3 Expressive 大圆角 DropdownMenu（播放列表 / 编辑模式 / 切换音色 / 重置缩放 / 导出 MIDI）。
 */
@Composable
fun ExpressivePlayerSplitMenuButton(
    editMode: Boolean,
    controlsExpanded: Boolean,
    onToggleControls: () -> Unit,
    onOpenPlaylist: () -> Unit,
    onToggleEditMode: () -> Unit,
    onOpenPresets: () -> Unit,
    onResetZoom: () -> Unit,
    onExportMidi: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuExpanded by remember { mutableStateOf(false) }

    val trailingInnerCorner by animateDpAsState(
        targetValue = if (menuExpanded) 20.dp else 4.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "splitTrailingCorner",
    )

    val chevronRotation by animateFloatAsState(
        targetValue = if (menuExpanded) 180f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "splitChevronRotate",
    )

    val containerColor = if (controlsExpanded || menuExpanded) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.secondaryContainer
    }
    val contentColor = if (controlsExpanded || menuExpanded) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSecondaryContainer
    }

    Box(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            // Leading action segment
            Button(
                onClick = onToggleControls,
                modifier = Modifier.height(40.dp),
                shape = RoundedCornerShape(
                    topStart = 20.dp,
                    bottomStart = 20.dp,
                    topEnd = 4.dp,
                    bottomEnd = 4.dp,
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = containerColor,
                    contentColor = contentColor,
                ),
            ) {
                Icon(
                    imageVector = Icons.Default.Tune,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "调节",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            // Trailing dropdown segment (morphs to full circle when expanded)
            Button(
                onClick = { menuExpanded = !menuExpanded },
                modifier = Modifier
                    .height(40.dp)
                    .width(40.dp),
                shape = RoundedCornerShape(
                    topStart = trailingInnerCorner,
                    bottomStart = trailingInnerCorner,
                    topEnd = 20.dp,
                    bottomEnd = 20.dp,
                ),
                contentPadding = PaddingValues(0.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = containerColor,
                    contentColor = contentColor,
                ),
            ) {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = "更多选项",
                    modifier = Modifier
                        .size(20.dp)
                        .graphicsLayer { rotationZ = chevronRotation },
                )
            }
        }

        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false },
            shape = RoundedCornerShape(20.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            DropdownMenuItem(
                text = { Text("播放列表") },
                leadingIcon = { Icon(Icons.Default.QueueMusic, contentDescription = null) },
                onClick = {
                    menuExpanded = false
                    onOpenPlaylist()
                },
            )
            DropdownMenuItem(
                text = { Text(if (editMode) "退出编辑模式" else "编辑模式") },
                leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                trailingIcon = if (editMode) {
                    { Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary) }
                } else null,
                onClick = {
                    menuExpanded = false
                    onToggleEditMode()
                },
            )
            DropdownMenuItem(
                text = { Text("切换 SF2 音色") },
                leadingIcon = { Icon(Icons.Default.MusicNote, contentDescription = null) },
                onClick = {
                    menuExpanded = false
                    onOpenPresets()
                },
            )
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text("重置横向缩放") },
                leadingIcon = { Icon(Icons.Default.ZoomOutMap, contentDescription = null) },
                onClick = {
                    menuExpanded = false
                    onResetZoom()
                },
            )
            DropdownMenuItem(
                text = { Text("导出标准 MIDI") },
                leadingIcon = { Icon(Icons.Default.Save, contentDescription = null) },
                onClick = {
                    menuExpanded = false
                    onExportMidi()
                },
            )
        }
    }
}
