package com.rkbuy.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

/**
 * Exact Section 14 Qwen UI color roles, including `surface2`, `surface3`, `text2`, and `text3`.
 */
@Immutable
data class RKBuyColors(
    val background: Color,
    val surface: Color,
    val surface2: Color,
    val surface3: Color,
    val outline: Color,
    val text: Color,
    val text2: Color,
    val text3: Color,
    val primary: Color,
    val textOnPrimary: Color,
    val accent: Color,
    val success: Color,
    val warning: Color,
    val error: Color,
    val telecelRed: Color,
    val mtnYellow: Color,
    val scrim: Color,
    val isDark: Boolean,
) {
    /** Resolves brand accent color for a catalog network id without hardcoding logic in engine. */
    fun networkAccent(networkId: String?): Color = when (networkId?.lowercase()) {
        "telecel" -> telecelRed
        "mtn" -> mtnYellow
        else -> accent
    }
}

/** Exact Section 14 Dark palette tokens. */
val DarkRKBuyColors = RKBuyColors(
    background = Color(0xFF110F0D),
    surface = Color(0xFF1B1815),
    surface2 = Color(0xFF242019),
    surface3 = Color(0xFF2E2922),
    outline = Color(0xFF362F26),
    text = Color(0xFFF2ECE0),
    text2 = Color(0xFFB8AE9C),
    text3 = Color(0xFF7A7163),
    primary = Color(0xFFF2ECE0),
    textOnPrimary = Color(0xFF110F0D),
    accent = Color(0xFFD4B896),
    success = Color(0xFF8FB87A),
    warning = Color(0xFFE0A856),
    error = Color(0xFFD47A6A),
    telecelRed = Color(0xFFE30613),
    mtnYellow = Color(0xFFFFCC00),
    scrim = Color(0xFF000000).copy(alpha = 0.55f),
    isDark = true,
)

/** Exact Section 14 Light palette tokens. */
val LightRKBuyColors = RKBuyColors(
    background = Color(0xFFFAF6EE),
    surface = Color(0xFFFFFFFF),
    surface2 = Color(0xFFF2ECE0),
    surface3 = Color(0xFFE8DFD0),
    outline = Color(0xFFD8CCBA),
    text = Color(0xFF1A1612),
    text2 = Color(0xFF5C5245),
    text3 = Color(0xFF8A7F6F),
    primary = Color(0xFF1A1612),
    textOnPrimary = Color(0xFFFAF6EE),
    accent = Color(0xFF8A6A3C),
    success = Color(0xFF4F8A3B),
    warning = Color(0xFFB07A1E),
    error = Color(0xFFB24A3A),
    telecelRed = Color(0xFFE30613),
    mtnYellow = Color(0xFFFFCC00),
    scrim = Color(0xFF1A1612).copy(alpha = 0.45f),
    isDark = false,
)

val LocalRKBuyColors = staticCompositionLocalOf { DarkRKBuyColors }

/**
 * Exact Section 14 Typography scale:
 * Display 28sp, Headline 22sp, Title 17sp, Body 15sp, Label 13sp, Caption 11sp + Monospace run log.
 */
@Immutable
data class RKBuyTypeScale(
    val display: TextStyle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.4).sp,
    ),
    val headline: TextStyle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.2).sp,
    ),
    val title: TextStyle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
        lineHeight = 23.sp,
    ),
    val body: TextStyle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
    ),
    val bodyMedium: TextStyle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 22.sp,
    ),
    val label: TextStyle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    val caption: TextStyle = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 11.sp,
        lineHeight = 15.sp,
    ),
    val monoLog: TextStyle = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp,
    ),
)

val DefaultRKBuyTypeScale = RKBuyTypeScale()
val LocalRKBuyTypography = staticCompositionLocalOf { DefaultRKBuyTypeScale }

/** Exact Section 14 Spacing tokens: 4, 8, 12, 16, 20, 24, 32, 40 dp. */
object RKBuySpacing {
    val s4: Dp = 4.dp
    val s8: Dp = 8.dp
    val s12: Dp = 12.dp
    val s16: Dp = 16.dp
    val s20: Dp = 20.dp
    val s24: Dp = 24.dp
    val s32: Dp = 32.dp
    val s40: Dp = 40.dp
}

/** Exact Section 14 Corner radius tokens: 8, 12, 16, 24, full. */
object RKBuyRadius {
    val r8: Shape = RoundedCornerShape(8.dp)
    val r12: Shape = RoundedCornerShape(12.dp)
    val r16: Shape = RoundedCornerShape(16.dp)
    val r24: Shape = RoundedCornerShape(24.dp)
    val full: Shape = CircleShape
}

internal fun RKBuyColors.toMaterial3ColorScheme(): ColorScheme =
    if (isDark) {
        darkColorScheme(
            primary = primary,
            onPrimary = textOnPrimary,
            primaryContainer = surface3,
            onPrimaryContainer = text,
            secondary = accent,
            onSecondary = textOnPrimary,
            secondaryContainer = surface2,
            onSecondaryContainer = text,
            tertiary = accent,
            onTertiary = textOnPrimary,
            background = background,
            onBackground = text,
            surface = surface,
            onSurface = text,
            surfaceVariant = surface2,
            onSurfaceVariant = text2,
            surfaceContainerLowest = background,
            surfaceContainerLow = surface,
            surfaceContainer = surface2,
            surfaceContainerHigh = surface3,
            surfaceContainerHighest = surface3,
            outline = outline,
            outlineVariant = outline,
            error = error,
            onError = textOnPrimary,
            scrim = scrim,
        )
    } else {
        lightColorScheme(
            primary = primary,
            onPrimary = textOnPrimary,
            primaryContainer = surface3,
            onPrimaryContainer = text,
            secondary = accent,
            onSecondary = textOnPrimary,
            secondaryContainer = surface2,
            onSecondaryContainer = text,
            tertiary = accent,
            onTertiary = textOnPrimary,
            background = background,
            onBackground = text,
            surface = surface,
            onSurface = text,
            surfaceVariant = surface2,
            onSurfaceVariant = text2,
            surfaceContainerLowest = background,
            surfaceContainerLow = surface,
            surfaceContainer = surface2,
            surfaceContainerHigh = surface3,
            surfaceContainerHighest = surface3,
            outline = outline,
            outlineVariant = outline,
            error = error,
            onError = textOnPrimary,
            scrim = scrim,
        )
    }

private val RKBuyMaterialTypography = Typography(
    displaySmall = DefaultRKBuyTypeScale.display,
    headlineMedium = DefaultRKBuyTypeScale.headline,
    headlineSmall = DefaultRKBuyTypeScale.headline,
    titleLarge = DefaultRKBuyTypeScale.headline,
    titleMedium = DefaultRKBuyTypeScale.title,
    titleSmall = DefaultRKBuyTypeScale.bodyMedium,
    bodyLarge = DefaultRKBuyTypeScale.body,
    bodyMedium = DefaultRKBuyTypeScale.body,
    bodySmall = DefaultRKBuyTypeScale.label,
    labelLarge = DefaultRKBuyTypeScale.label.copy(fontWeight = FontWeight.SemiBold),
    labelMedium = DefaultRKBuyTypeScale.label,
    labelSmall = DefaultRKBuyTypeScale.caption,
)

private val RKBuyMaterialShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

object RKBuyTheme {
    val colors: RKBuyColors
        @Composable
        @ReadOnlyComposable
        get() = LocalRKBuyColors.current

    val typography: RKBuyTypeScale
        @Composable
        @ReadOnlyComposable
        get() = LocalRKBuyTypography.current
}

@Composable
fun RKBuyTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colors = if (darkTheme) DarkRKBuyColors else LightRKBuyColors
    val m3Scheme = colors.toMaterial3ColorScheme()

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            @Suppress("DEPRECATION")
            window.statusBarColor = colors.background.toArgb()
            @Suppress("DEPRECATION")
            window.navigationBarColor = colors.surface.toArgb()
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    CompositionLocalProvider(
        LocalRKBuyColors provides colors,
        LocalRKBuyTypography provides DefaultRKBuyTypeScale,
    ) {
        MaterialTheme(
            colorScheme = m3Scheme,
            typography = RKBuyMaterialTypography,
            shapes = RKBuyMaterialShapes,
            content = content,
        )
    }
}
