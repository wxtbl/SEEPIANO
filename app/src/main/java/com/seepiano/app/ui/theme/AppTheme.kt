package com.seepiano.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class PaletteSeed(
    val name: String,
    val seed: Color,
)

val kPaletteSeeds: List<PaletteSeed> = listOf(
    PaletteSeed("动态取色", Color(0xFF1A73E8)),
    PaletteSeed("谷歌蓝", Color(0xFF1A73E8)),
    PaletteSeed("松石绿", Color(0xFF00897B)),
    PaletteSeed("丁香紫", Color(0xFF6750A4)),
    PaletteSeed("珊瑚橙", Color(0xFFE8710A)),
    PaletteSeed("玫瑰粉", Color(0xFFD81B60)),
    PaletteSeed("青碧", Color(0xFF0097A7)),
    PaletteSeed("琥珀金", Color(0xFFF9AB00)),
    PaletteSeed("石墨", Color(0xFF5F6368)),
)

/**
 * Material 3 Expressive 形状系统：大圆角、高辨识度容器层次。
 */
val ExpressiveShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(22.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(34.dp),
)

/**
 * Material 3 Expressive 字体排版：强化标题对比与可读性。
 */
val ExpressiveTypography = Typography(
    headlineLarge = TextStyle(
        fontSize = 32.sp,
        lineHeight = 38.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp,
    ),
    headlineSmall = TextStyle(
        fontSize = 24.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.Bold,
    ),
    titleLarge = TextStyle(
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    labelLarge = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold,
    ),
)

private fun buildExpressiveTonalScheme(seed: Color, dark: Boolean): ColorScheme {
    return if (dark) {
        val primary = lerp(seed, Color.White, 0.36f)
        val primaryContainer = lerp(seed, Color.Black, 0.42f)
        val secondary = lerp(seed, Color(0xFF9EC5FF), 0.35f)
        val secondaryContainer = lerp(seed, Color(0xFF1A2230), 0.72f)
        val surface = Color(0xFF0E1117)
        darkColorScheme(
            primary = primary,
            onPrimary = Color(0xFF0B1220),
            primaryContainer = primaryContainer,
            onPrimaryContainer = lerp(seed, Color.White, 0.88f),
            secondary = secondary,
            onSecondary = Color(0xFF0F1824),
            secondaryContainer = secondaryContainer,
            onSecondaryContainer = Color(0xFFE3ECFA),
            tertiary = lerp(seed, Color(0xFFFFB77C), 0.48f),
            surface = surface,
            background = surface,
            surfaceContainerLowest = Color(0xFF090B10),
            surfaceContainerLow = Color(0xFF141821),
            surfaceContainer = Color(0xFF1A1F2B),
            surfaceContainerHigh = Color(0xFF222836),
            surfaceContainerHighest = Color(0xFF2B3242),
            surfaceVariant = Color(0xFF222836),
        )
    } else {
        val primaryContainer = lerp(seed, Color.White, 0.82f)
        val secondary = lerp(seed, Color(0xFF4A5A70), 0.38f)
        val secondaryContainer = lerp(seed, Color(0xFFE8EEF7), 0.84f)
        val surface = Color(0xFFF8F9FD)
        lightColorScheme(
            primary = seed,
            onPrimary = Color.White,
            primaryContainer = primaryContainer,
            onPrimaryContainer = lerp(seed, Color.Black, 0.68f),
            secondary = secondary,
            onSecondary = Color.White,
            secondaryContainer = secondaryContainer,
            onSecondaryContainer = Color(0xFF1A2433),
            tertiary = lerp(seed, Color(0xFFD96B27), 0.45f),
            surface = surface,
            background = surface,
            surfaceContainerLowest = Color.White,
            surfaceContainerLow = Color(0xFFF2F4FA),
            surfaceContainer = Color(0xFFECEFF7),
            surfaceContainerHigh = Color(0xFFE4E8F2),
            surfaceContainerHighest = Color(0xFFDCE1EC),
            surfaceVariant = Color(0xFFE4E8F2),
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
    val context = LocalContext.current
    val useDynamic = seedIndex == 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val scheme = if (useDynamic) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        val safeIdx = seedIndex.coerceIn(0, kPaletteSeeds.lastIndex)
        buildExpressiveTonalScheme(kPaletteSeeds[safeIdx].seed, dark)
    }

    MaterialTheme(
        colorScheme = scheme,
        shapes = ExpressiveShapes,
        typography = ExpressiveTypography,
        content = content,
    )
}
