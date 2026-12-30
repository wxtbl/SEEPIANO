package com.seepiano.app.ui.settings

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.seepiano.app.data.AppSettings
import com.seepiano.app.ui.components.PredictiveBackContainer
import com.seepiano.app.ui.theme.kPaletteSeeds
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    onUpdateSettings: (AppSettings) -> Unit,
    onBack: () -> Unit,
) {
    // 拦截系统返回键与预测性返回手势，避免直接退出到桌面
    PredictiveBackContainer(onBack = onBack) {
        Scaffold(
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        FilledTonalIconButton(
                            onClick = onBack,
                            modifier = Modifier.padding(start = 8.dp),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                        }
                    },
                    title = { Text("外观与设置", fontWeight = FontWeight.Bold) },
                )
            },
        ) { padding ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item {
                    ExpressiveSettingsCard(title = "Material 3 Expressive 主题配色") {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            itemsIndexed(kPaletteSeeds) { idx, item ->
                                val selected = settings.seedIndex == idx
                                val scale by animateFloatAsState(
                                    targetValue = if (selected) 1.12f else 1.0f,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioMediumBouncy,
                                        stiffness = Spring.StiffnessMediumLow,
                                    ),
                                    label = "swatchScale",
                                )
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(46.dp)
                                            .graphicsLayer {
                                                scaleX = scale
                                                scaleY = scale
                                            }
                                            .clip(CircleShape)
                                            .background(item.seed)
                                            .border(
                                                width = if (selected) 3.dp else 0.dp,
                                                color = if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                                                shape = CircleShape,
                                            )
                                            .clickable { onUpdateSettings(settings.copy(seedIndex = idx)) },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (selected) {
                                            Icon(Icons.Default.Check, contentDescription = null, tint = Color.White)
                                        }
                                    }
                                    Text(item.name, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.padding(top = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf("跟随系统", "浅色", "深色").forEachIndexed { idx, label ->
                                FilterChip(
                                    selected = settings.themeModeIndex == idx,
                                    onClick = { onUpdateSettings(settings.copy(themeModeIndex = idx)) },
                                    label = { Text(label) },
                                )
                            }
                        }
                    }
                }

                item {
                    ExpressiveSettingsCard(title = "瀑布流与指法") {
                        Text(
                            text = "默认下落速度：${settings.pixelsPerSecond.roundToInt()} px/s",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Slider(
                            value = settings.pixelsPerSecond,
                            onValueChange = { onUpdateSettings(settings.copy(pixelsPerSecond = it)) },
                            valueRange = 80f..480f,
                        )
                        SettingSwitchRow(
                            title = "默认显示虚拟左手",
                            checked = settings.showLeftHand,
                            onCheckedChange = { onUpdateSettings(settings.copy(showLeftHand = it)) },
                        )
                        SettingSwitchRow(
                            title = "默认显示虚拟右手",
                            checked = settings.showRightHand,
                            onCheckedChange = { onUpdateSettings(settings.copy(showRightHand = it)) },
                        )
                        SettingSwitchRow(
                            title = "琴键显示指法序号（1–5）",
                            checked = settings.showFingering,
                            onCheckedChange = { onUpdateSettings(settings.copy(showFingering = it)) },
                        )
                    }
                }

                item {
                    ExpressiveSettingsCard(title = "画质与 120Hz 性能") {
                        SettingSwitchRow(
                            title = "圆角音符外发光特效",
                            checked = settings.appearance.glow,
                            onCheckedChange = {
                                onUpdateSettings(settings.copy(appearance = settings.appearance.copy(glow = it)))
                            },
                        )
                        SettingSwitchRow(
                            title = "低帧率自动降级关闭光晕",
                            checked = settings.appearance.autoDegrade,
                            onCheckedChange = {
                                onUpdateSettings(settings.copy(appearance = settings.appearance.copy(autoDegrade = it)))
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExpressiveSettingsCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
            )
            content()
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
