package com.seepiano.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

data class PaletteSeed(
    val name: String,
    val seed: Color,
)

val kPaletteSeeds: List<PaletteSeed> = listOf(
    PaletteSeed("谷歌蓝", Color(0xFF1A73E8)),
    PaletteSeed("松石绿", Color(0xFF00897B)),
    PaletteSeed("丁香紫", Color(0xFF6750A4)),
    PaletteSeed("珊瑚橙", Color(0xFFE8710A)),
    PaletteSeed("玫瑰粉", Color(0xFFD81B60)),
    PaletteSeed("青碧", Color(0xFF0097A7)),
    PaletteSeed("琥珀金", Color(0xFFF9AB00)),
    PaletteSeed("石墨", Color(0xFF5F6368)),
)

private fun buildTonalScheme(seed: Color, dark: Boolean): ColorScheme {
    return if (dark) {
        val primary = lerp(seed, Color.White, 0.35f)
        val primaryContainer = lerp(seed, Color.Black, 0.45f)
        val secondary = lerp(seed, Color(0xFF8AB4F8), 0.35f)
        darkColorScheme(
            primary = primary,
            onPrimary = Color(0xFF0E141E),
            primaryContainer = primaryContainer,
            onPrimaryContainer = lerp(seed, Color.White, 0.85f),
            secondary = secondary,
            surface = Color(0xFF10141C),
            background = Color(0xFF10141C),
            surfaceVariant = Color(0xFF1E2430),
        )
    } else {
        val primaryContainer = lerp(seed, Color.White, 0.82f)
        val secondary = lerp(seed, Color(0xFF5F6368), 0.35f)
        lightColorScheme(
            primary = seed,
            onPrimary = Color.White,
            primaryContainer = primaryContainer,
            onPrimaryContainer = lerp(seed, Color.Black, 0.65f),
            secondary = secondary,
            surface = Color(0xFFFAFAFC),
            background = Color(0xFFFAFAFC),
            surfaceVariant = Color(0xFFEBEFF5),
        )
    }
}

@Composable
fun SeepianoTheme(
    seedIndex: Int = 0,
    themeModeIndex: Int = 0,
    content: @Composable () -> Unit,
) {
    val dark = when (themeModeIndex) {
        1 -> false
        2 -> true
        else -> isSystemInDarkTheme()
    }
    val seed = kPaletteSeeds[seedIndex.coerceIn(0, kPaletteSeeds.lastIndex)].seed
    val scheme = buildTonalScheme(seed, dark)
    MaterialTheme(
        colorScheme = scheme,
        content = content,
    )
}
