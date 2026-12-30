package com.seepiano.app.ui.settings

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.seepiano.app.data.AppSettings
import com.seepiano.app.ui.theme.kPaletteSeeds
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    onUpdateSettings: (AppSettings) -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                title = { Text("设置", fontWeight = FontWeight.SemiBold) },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Text("主题配色（Material You 种子）", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                LazyRow(
                    modifier = Modifier.padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsIndexed(kPaletteSeeds) { idx, item ->
                        val selected = settings.seedIndex == idx
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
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
            }

            item {
                Text("深浅外观", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                Row(
                    modifier = Modifier.padding(top = 8.dp),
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

            item { HorizontalDivider() }

            item {
                Text("瀑布流默认下落速度：${settings.pixelsPerSecond.roundToInt()} px/s")
                Slider(
                    value = settings.pixelsPerSecond,
                    onValueChange = { onUpdateSettings(settings.copy(pixelsPerSecond = it)) },
                    valueRange = 60f..400f,
                )
            }

            item {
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

            item { HorizontalDivider() }

            item {
                SettingSwitchRow(
                    title = "音符光晕特效",
                    checked = settings.appearance.glow,
                    onCheckedChange = {
                        onUpdateSettings(settings.copy(appearance = settings.appearance.copy(glow = it)))
                    },
                )
                SettingSwitchRow(
                    title = "低帧率自动降级关闭光晕（>33ms）",
                    checked = settings.appearance.autoDegrade,
                    onCheckedChange = {
                        onUpdateSettings(settings.copy(appearance = settings.appearance.copy(autoDegrade = it)))
                    },
                )
            }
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
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
