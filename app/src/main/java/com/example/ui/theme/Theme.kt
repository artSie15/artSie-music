package com.example.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.model.ThemeMode

enum class CustomColorRole(val label: String) {
    TEXT("Text"),
    ACCENT("Accent"),
    TEAL("Teal")
}

@Immutable
data class ThemePaletteSpec(
    val mode: ThemeMode,
    val bg: Color,
    val card: Color,
    val text: Color,
    val accent: Color,
    val teal: Color,
    val mutedText: Color,
    val outline: Color,
    val isLight: Boolean
)

fun colorToOpaqueArgbLong(color: Color): Long {
    return (color.toArgb().toLong() and 0x00FFFFFFL) or 0xFF000000L
}

fun argbLongToOpaqueColor(argb: Long): Color {
    return Color((argb and 0x00FFFFFFL) or 0xFF000000L)
}

fun customThemePaletteSpec(
    text: Color = Color.White,
    accent: Color = LightAccent,
    teal: Color = LightTeal,
    hasWallpaper: Boolean = false
): ThemePaletteSpec {
    val opaqueText = argbLongToOpaqueColor(colorToOpaqueArgbLong(text))
    val opaqueAccent = argbLongToOpaqueColor(colorToOpaqueArgbLong(accent))
    val opaqueTeal = argbLongToOpaqueColor(colorToOpaqueArgbLong(teal))
    val useLightSurface = !hasWallpaper && opaqueText.luminance() <= 0.45f
    return if (useLightSurface) {
        ThemePaletteSpec(
            mode = ThemeMode.CUSTOM,
            bg = LightBg,
            card = LightCard,
            text = opaqueText,
            accent = opaqueAccent,
            teal = opaqueTeal,
            mutedText = lerp(opaqueText, LightBg, 0.34f),
            outline = LightOutline,
            isLight = true
        )
    } else {
        val baseBg = if (hasWallpaper) DeepSpaceBg else DeepSpaceBg
        val baseCard = if (hasWallpaper) DeepSpaceCard else DeepSpaceCard
        ThemePaletteSpec(
            mode = ThemeMode.CUSTOM,
            bg = baseBg,
            card = baseCard,
            text = opaqueText,
            accent = opaqueAccent,
            teal = opaqueTeal,
            mutedText = lerp(opaqueText, baseBg, 0.28f),
            outline = DeepSpaceOutline,
            isLight = false
        )
    }
}

val LocalThemePalette = staticCompositionLocalOf { themePaletteSpec(ThemeMode.DEEP_SPACE) }

@Composable
fun themeGradientBorderBrush(alpha: Float = 0.72f): Brush {
    val palette = LocalThemePalette.current
    return Brush.linearGradient(
        colors = listOf(
            palette.teal.copy(alpha = alpha),
            palette.accent.copy(alpha = alpha * 0.90f),
            palette.teal.copy(alpha = alpha * 0.65f)
        )
    )
}

@Composable
fun themeGradientBorderStroke(
    width: Dp = 1.dp,
    alpha: Float = 0.72f
): BorderStroke = BorderStroke(
    width = width,
    brush = themeGradientBorderBrush(alpha = alpha)
)

fun themePaletteSpec(mode: ThemeMode): ThemePaletteSpec = when (mode) {
    ThemeMode.LIGHT -> ThemePaletteSpec(
        mode = ThemeMode.LIGHT,
        bg = LightBg,
        card = LightCard,
        text = LightText,
        accent = LightAccent,
        teal = LightTeal,
        mutedText = LightMutedText,
        outline = LightOutline,
        isLight = true
    )
    ThemeMode.ROSE -> ThemePaletteSpec(
        mode = ThemeMode.ROSE,
        bg = RoseBg,
        card = RoseCard,
        text = RoseText,
        accent = RoseAccent,
        teal = RoseTeal,
        mutedText = RoseMutedText,
        outline = RoseOutline,
        isLight = true
    )
    ThemeMode.SUNSET_UI -> ThemePaletteSpec(
        mode = ThemeMode.SUNSET_UI,
        bg = SunsetBg,
        card = SunsetCard,
        text = SunsetText,
        accent = SunsetAccent,
        teal = SunsetTeal,
        mutedText = SunsetMutedText,
        outline = SunsetOutline,
        isLight = true
    )
    ThemeMode.MIDNIGHT -> ThemePaletteSpec(
        mode = ThemeMode.MIDNIGHT,
        bg = MidnightBg,
        card = MidnightCard,
        text = MidnightText,
        accent = MidnightAccent,
        teal = MidnightTeal,
        mutedText = MidnightMutedText,
        outline = MidnightOutline,
        isLight = false
    )
    ThemeMode.DEEP_SPACE -> ThemePaletteSpec(
        mode = ThemeMode.DEEP_SPACE,
        bg = DeepSpaceBg,
        card = DeepSpaceCard,
        text = DeepSpaceText,
        accent = DeepSpaceAccent,
        teal = DeepSpaceTeal,
        mutedText = DeepSpaceMutedText,
        outline = DeepSpaceOutline,
        isLight = false
    )
    ThemeMode.AURORA -> ThemePaletteSpec(
        mode = ThemeMode.AURORA,
        bg = AuroraBg,
        card = AuroraCard,
        text = AuroraText,
        accent = AuroraAccent,
        teal = AuroraTeal,
        mutedText = AuroraMutedText,
        outline = AuroraOutline,
        isLight = false
    )
    ThemeMode.CUSTOM -> customThemePaletteSpec()
}

fun resolveEffectiveThemePalette(
    themeMode: ThemeMode,
    hasWallpaper: Boolean,
    customTextColor: Color = Color.White,
    customAccentColor: Color = LightAccent,
    customTealColor: Color = LightTeal
): ThemePaletteSpec {
    if (themeMode == ThemeMode.CUSTOM) {
        return customThemePaletteSpec(
            text = customTextColor,
            accent = customAccentColor,
            teal = customTealColor,
            hasWallpaper = hasWallpaper
        )
    }
    val selectedPalette = themePaletteSpec(themeMode)
    return when {
        hasWallpaper && selectedPalette.isLight -> selectedPalette.copy(
            bg = DeepSpaceBg,
            card = DeepSpaceCard,
            text = DeepSpaceText,
            mutedText = DeepSpaceMutedText,
            outline = DeepSpaceOutline,
            isLight = false
        )
        hasWallpaper -> selectedPalette.copy(
            text = selectedPalette.text,
            mutedText = lerp(selectedPalette.text, selectedPalette.mutedText, 0.65f)
        )
        else -> selectedPalette
    }
}

fun contrastingForeground(background: Color): Color {
    return if (background.luminance() > 0.48f) Color(0xFF0B111E) else Color.White
}

fun buildColorSchemeForPalette(spec: ThemePaletteSpec): ColorScheme {
    val onAccent = contrastingForeground(spec.accent)
    val onTeal = contrastingForeground(spec.teal)
    return if (spec.isLight) {
        val primaryContainer = lerp(spec.card, spec.accent, 0.14f)
        val onPrimaryContainer = contrastingForeground(primaryContainer)
        val secondaryContainer = lerp(spec.card, spec.teal, 0.18f)
        val onSecondaryContainer = contrastingForeground(secondaryContainer)
        val secondaryReadable = lerp(spec.teal, Color(0xFF005C70), 0.48f)
        val surfaceLow = lerp(spec.bg, spec.card, 0.50f)
        val surfaceHigh = lerp(spec.bg, spec.text, 0.055f)

        lightColorScheme(
            primary = spec.accent,
            onPrimary = onAccent,
            primaryContainer = primaryContainer,
            onPrimaryContainer = onPrimaryContainer,
            secondary = secondaryReadable,
            onSecondary = contrastingForeground(secondaryReadable),
            secondaryContainer = secondaryContainer,
            onSecondaryContainer = onSecondaryContainer,
            tertiary = CoralPulse,
            onTertiary = Color.White,
            background = spec.bg,
            onBackground = spec.text,
            surface = spec.card,
            onSurface = spec.text,
            surfaceVariant = surfaceHigh,
            onSurfaceVariant = spec.mutedText,
            surfaceContainerLowest = spec.card,
            surfaceContainerLow = surfaceLow,
            surfaceContainer = spec.card,
            surfaceContainerHigh = surfaceHigh,
            outline = spec.outline,
            outlineVariant = spec.outline.copy(alpha = 0.55f)
        )
    } else {
        val primaryContainer = lerp(spec.card, spec.accent, 0.22f)
        val onPrimaryContainer = lerp(spec.text, spec.accent, 0.35f)
        val secondaryContainer = lerp(spec.card, spec.teal, 0.20f)
        val onSecondaryContainer = lerp(spec.text, spec.teal, 0.35f)
        val surfaceLow = lerp(spec.bg, spec.card, 0.55f)
        val surfaceHigh = lerp(spec.card, spec.text, 0.07f)

        darkColorScheme(
            primary = spec.accent,
            onPrimary = onAccent,
            primaryContainer = primaryContainer,
            onPrimaryContainer = onPrimaryContainer,
            secondary = spec.teal,
            onSecondary = onTeal,
            secondaryContainer = secondaryContainer,
            onSecondaryContainer = onSecondaryContainer,
            tertiary = CoralPulse,
            onTertiary = Color.White,
            background = spec.bg,
            onBackground = spec.text,
            surface = spec.card,
            onSurface = spec.text,
            surfaceVariant = surfaceHigh,
            onSurfaceVariant = spec.mutedText,
            surfaceContainerLowest = spec.bg,
            surfaceContainerLow = surfaceLow,
            surfaceContainer = spec.card,
            surfaceContainerHigh = surfaceHigh,
            outline = spec.outline,
            outlineVariant = spec.outline.copy(alpha = 0.60f)
        )
    }
}

@Composable
fun ArtSongTheme(
    themeMode: ThemeMode = ThemeMode.DEEP_SPACE,
    hasWallpaper: Boolean = false,
    customTextColor: Color = DeepSpaceText,
    customAccentColor: Color = DeepSpaceAccent,
    customTealColor: Color = DeepSpaceTeal,
    content: @Composable () -> Unit
) {
    val effectiveSchemeSpec = resolveEffectiveThemePalette(
        themeMode = themeMode,
        hasWallpaper = hasWallpaper,
        customTextColor = customTextColor,
        customAccentColor = customAccentColor,
        customTealColor = customTealColor
    )
    val colorScheme = buildColorSchemeForPalette(effectiveSchemeSpec)

    CompositionLocalProvider(LocalThemePalette provides effectiveSchemeSpec) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = ArtSongTypography
        ) {
            CompositionLocalProvider(
                LocalContentColor provides colorScheme.onBackground,
                content = content
            )
        }
    }
}
