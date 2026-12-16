package com.ngalite.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ngalite.app.data.FontScale
import com.ngalite.app.data.ThemeMode

/**
 * 纸面与墨色：浅色取自 NGA 分享图，深色保留同样的明度层次。
 */
@Immutable
data class NgaColorPalette(
    val isDark: Boolean,
    val page: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceMuted: Color,
    val divider: Color,
    val accent: Color,
    val accentSoft: Color,
    val link: Color,
    val linkSoft: Color,
    val ownerBg: Color,
    val ownerText: Color,
    val hot: Color,
    val hotSoft: Color,
    val quoteBg: Color,
    val quoteBar: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val meta: Color,
    val strong: Color,
    val floor: Color,
    val shimmerBase: Color,
    val shimmerHighlight: Color,
)

private val LightPalette = NgaColorPalette(
    isDark = false,
    page = Color(0xFFEDE5D4),
    surface = Color(0xFFFFFBEF),
    surfaceElevated = Color(0xFFFFFDF6),
    surfaceMuted = Color(0xFFF4EBD9),
    divider = Color(0xFFDEC9A2),
    accent = Color(0xFF553922),
    accentSoft = Color(0xFFF4E2BE),
    link = Color(0xFF885328),
    linkSoft = Color(0xFFF6EBD3),
    ownerBg = Color(0xFFF8E6BA),
    ownerText = Color(0xFF784913),
    hot = Color(0xFFA43724),
    hotSoft = Color(0xFFFCE2D5),
    quoteBg = Color(0xFFF6EEDB),
    quoteBar = Color(0xFFC59B60),
    textPrimary = Color(0xFF30231A),
    textSecondary = Color(0xFF403730),
    meta = Color(0xFF805D40),
    strong = Color(0xFF65442B),
    floor = Color(0xFF835F40),
    shimmerBase = Color(0xFFE6D8BD),
    shimmerHighlight = Color(0xFFF9F1DE),
)

private val DarkPalette = NgaColorPalette(
    isDark = true,
    page = Color(0xFF181410),
    surface = Color(0xFF241E19),
    surfaceElevated = Color(0xFF30271F),
    surfaceMuted = Color(0xFF382E24),
    divider = Color(0xFF534334),
    accent = Color(0xFFFFD899),
    accentSoft = Color(0xFF513B25),
    link = Color(0xFFEEBB83),
    linkSoft = Color(0xFF433324),
    ownerBg = Color(0xFF533C1F),
    ownerText = Color(0xFFFFDC94),
    hot = Color(0xFFFFAD92),
    hotSoft = Color(0xFF54291E),
    quoteBg = Color(0xFF322820),
    quoteBar = Color(0xFF987347),
    textPrimary = Color(0xFFFFF2D9),
    textSecondary = Color(0xFFEBDCC6),
    meta = Color(0xFFCBB499),
    strong = Color(0xFFEDD2A6),
    floor = Color(0xFFC4A887),
    shimmerBase = Color(0xFF382E24),
    shimmerHighlight = Color(0xFF4A3D31),
)

val LocalAppColors = staticCompositionLocalOf { LightPalette }

/**
 * 兼容且语义化的全局颜色访问入口，自动响应当前浅色/深色主题。
 */
object ForumColors {
    val current: NgaColorPalette
        @Composable
        @ReadOnlyComposable
        get() = LocalAppColors.current

    val Page: Color @Composable @ReadOnlyComposable get() = current.page
    val Surface: Color @Composable @ReadOnlyComposable get() = current.surface
    val SurfaceElevated: Color @Composable @ReadOnlyComposable get() = current.surfaceElevated
    val SurfaceMuted: Color @Composable @ReadOnlyComposable get() = current.surfaceMuted
    val Divider: Color @Composable @ReadOnlyComposable get() = current.divider
    val Accent: Color @Composable @ReadOnlyComposable get() = current.accent
    val AccentSoft: Color @Composable @ReadOnlyComposable get() = current.accentSoft
    val Link: Color @Composable @ReadOnlyComposable get() = current.link
    val LinkSoft: Color @Composable @ReadOnlyComposable get() = current.linkSoft
    val OwnerBg: Color @Composable @ReadOnlyComposable get() = current.ownerBg
    val OwnerText: Color @Composable @ReadOnlyComposable get() = current.ownerText
    val Hot: Color @Composable @ReadOnlyComposable get() = current.hot
    val HotSoft: Color @Composable @ReadOnlyComposable get() = current.hotSoft
    val QuoteBg: Color @Composable @ReadOnlyComposable get() = current.quoteBg
    val QuoteBar: Color @Composable @ReadOnlyComposable get() = current.quoteBar
    val TextPrimary: Color @Composable @ReadOnlyComposable get() = current.textPrimary
    val TextSecondary: Color @Composable @ReadOnlyComposable get() = current.textSecondary
    val Meta: Color @Composable @ReadOnlyComposable get() = current.meta
    val Strong: Color @Composable @ReadOnlyComposable get() = current.strong
    val Floor: Color @Composable @ReadOnlyComposable get() = current.floor
}

private fun buildColorScheme(palette: NgaColorPalette) = with(palette) {
    val base = if (isDark) darkColorScheme() else lightColorScheme()
    val ink = if (isDark) Color(0xFF30231A) else Color(0xFFFFFBEF)
    base.copy(
        primary = accent, onPrimary = if (isDark) ink else Color(0xFFFFE29E),
        primaryContainer = accentSoft, onPrimaryContainer = accent,
        secondary = link, onSecondary = ink,
        secondaryContainer = linkSoft, onSecondaryContainer = link,
        tertiary = ownerText, onTertiary = ink,
        tertiaryContainer = ownerBg, onTertiaryContainer = ownerText,
        error = hot, onError = ink, errorContainer = hotSoft, onErrorContainer = hot,
        background = page, onBackground = textPrimary,
        surface = surface, onSurface = textPrimary,
        surfaceDim = page, surfaceBright = surfaceElevated,
        surfaceContainerLowest = surface, surfaceContainerLow = surface,
        surfaceContainer = surfaceElevated, surfaceContainerHigh = surfaceElevated,
        surfaceContainerHighest = surfaceMuted,
        surfaceVariant = quoteBg, onSurfaceVariant = strong,
        outline = floor, outlineVariant = divider, surfaceTint = Color.Transparent,
        inverseSurface = textPrimary, inverseOnSurface = surface,
        inversePrimary = if (isDark) LightPalette.accent else DarkPalette.accent,
    )
}

private val PaperShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(20.dp),
)

private fun buildTypography(scale: Float): Typography {
    fun spScaled(base: Float) = (base * scale).sp
    return Typography(
        headlineLarge = TextStyle(fontSize = 28.sp, fontWeight = FontWeight.Bold, lineHeight = 36.sp, letterSpacing = (-0.5).sp),
        headlineMedium = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold, lineHeight = 32.sp, letterSpacing = (-0.3).sp),
        headlineSmall = TextStyle(fontSize = 21.sp, fontWeight = FontWeight.Bold, lineHeight = 28.sp, letterSpacing = (-0.2).sp),
        titleLarge = TextStyle(fontSize = spScaled(21f), fontWeight = FontWeight.Bold, lineHeight = spScaled(29f)),
        titleMedium = TextStyle(fontSize = spScaled(16f), fontWeight = FontWeight.SemiBold, lineHeight = spScaled(23f)),
        titleSmall = TextStyle(fontSize = spScaled(15f), fontWeight = FontWeight.SemiBold, lineHeight = spScaled(21f)),
        bodyLarge = TextStyle(fontSize = spScaled(16f), lineHeight = spScaled(26f)),
        bodyMedium = TextStyle(fontSize = spScaled(15f), lineHeight = spScaled(24f)),
        bodySmall = TextStyle(fontSize = spScaled(13f), lineHeight = spScaled(19f)),
        labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, lineHeight = 19.sp),
        labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, lineHeight = 16.sp),
        labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, lineHeight = 15.sp),
    )
}

@Composable
fun shouldUseDarkTheme(themeMode: ThemeMode): Boolean = when (themeMode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

@Composable
fun NgaTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    fontScale: FontScale = FontScale.NORMAL,
    content: @Composable () -> Unit
) {
    val isDark = shouldUseDarkTheme(themeMode)
    val palette = if (isDark) DarkPalette else LightPalette
    val colorScheme = buildColorScheme(palette)
    val typography = buildTypography(fontScale.scale)

    CompositionLocalProvider(LocalAppColors provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            shapes = PaperShapes,
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background,
                content = content
            )
        }
    }
}
