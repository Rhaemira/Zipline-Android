package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.ZipAccent
import com.example.data.ZipAppearance

val SpaceGroteskFontFamily = FontFamily(
    Font(R.font.space_grotesk, FontWeight.Normal),
    Font(R.font.space_grotesk, FontWeight.Medium),
    Font(R.font.space_grotesk, FontWeight.SemiBold),
    Font(R.font.space_grotesk, FontWeight.Bold)
)

val PlusJakartaSansFontFamily = FontFamily(
    Font(R.font.plus_jakarta_sans, FontWeight.Normal),
    Font(R.font.plus_jakarta_sans, FontWeight.Medium),
    Font(R.font.plus_jakarta_sans, FontWeight.SemiBold),
    Font(R.font.plus_jakarta_sans, FontWeight.Bold)
)

val JetBrainsMonoFontFamily = FontFamily(
    Font(R.font.jetbrains_mono, FontWeight.Normal),
    Font(R.font.jetbrains_mono, FontWeight.Medium),
    Font(R.font.jetbrains_mono, FontWeight.SemiBold),
    Font(R.font.jetbrains_mono, FontWeight.Bold)
)

data class ZipPalette(
    val accent: Color,
    val accentLight: Color,
    val boardBackground: Color,
    val cell: Color,
    val cellVisited: Color,
    val wall: Color,
    val markerIdle: Color,
    val markerIdleText: Color,
    val markerNext: Color,
    val hint: Color,
    val danger: Color,
    val eye: Color,
    val isDark: Boolean
) {
    companion object {
        fun forChoice(choice: ZipAccent, isDark: Boolean): ZipPalette {
            fun blend(r: Float, g: Float, b: Float, amount: Float): Color = Color(
                red = r + (choice.red - r) * amount,
                green = g + (choice.green - g) * amount,
                blue = b + (choice.blue - b) * amount
            )

            return if (isDark) {
                ZipPalette(
                    accent = choice.color,
                    accentLight = choice.lightColor,
                    boardBackground = blend(0.075f, 0.07f, 0.13f, 0.12f),
                    cell = Color.White.copy(alpha = 0.075f),
                    cellVisited = choice.color.copy(alpha = 0.20f),
                    wall = Color(0.90f, 0.89f, 1.0f),
                    markerIdle = Color.White.copy(alpha = 0.16f),
                    markerIdleText = Color.White.copy(alpha = 0.92f),
                    markerNext = Color.White,
                    hint = Color(1.0f, 0.80f, 0.25f),
                    danger = Color(1.0f, 0.38f, 0.36f),
                    eye = Color(0.12f, 0.10f, 0.25f),
                    isDark = true
                )
            } else {
                ZipPalette(
                    accent = choice.color,
                    accentLight = choice.lightColor,
                    boardBackground = blend(0.93f, 0.93f, 0.97f, 0.12f),
                    cell = Color.White.copy(alpha = 0.90f),
                    cellVisited = choice.color.copy(alpha = 0.18f),
                    wall = Color(0.16f, 0.15f, 0.27f),
                    markerIdle = Color.Black.copy(alpha = 0.08f),
                    markerIdleText = Color(0.14f, 0.13f, 0.22f),
                    markerNext = Color.White,
                    hint = Color(0.96f, 0.62f, 0.05f),
                    danger = Color(0.92f, 0.22f, 0.22f),
                    eye = Color(0.12f, 0.10f, 0.25f),
                    isDark = false
                )
            }
        }
    }
}

val LocalZipPalette = staticCompositionLocalOf {
    ZipPalette.forChoice(ZipAccent.VIOLET, isDark = false)
}

val ZiplineTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = SpaceGroteskFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 38.sp,
        lineHeight = 44.sp
    ),
    headlineMedium = TextStyle(
        fontFamily = SpaceGroteskFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 32.sp
    ),
    titleLarge = TextStyle(
        fontFamily = SpaceGroteskFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 26.sp
    ),
    titleMedium = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    labelLarge = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 18.sp
    ),
    labelMedium = TextStyle(
        fontFamily = PlusJakartaSansFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
        lineHeight = 14.sp
    ),
    labelSmall = TextStyle(
        fontFamily = SpaceGroteskFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 10.sp,
        lineHeight = 12.sp,
        letterSpacing = 0.8.sp
    )
)

val ZiplineShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun ZiplineTheme(
    accent: ZipAccent,
    appearance: ZipAppearance,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val isDark = when (appearance) {
        ZipAppearance.SYSTEM -> systemDark
        ZipAppearance.LIGHT -> false
        ZipAppearance.DARK -> true
    }

    val palette = remember(accent, isDark) { ZipPalette.forChoice(accent, isDark) }
    val colorScheme = remember(accent, isDark, palette) {
        if (isDark) {
            darkColorScheme(
                primary = accent.color,
                onPrimary = Color.White,
                primaryContainer = accent.color.copy(alpha = 0.22f),
                onPrimaryContainer = accent.lightColor,
                secondary = accent.lightColor,
                background = Color(0xFF0E0E16),
                onBackground = Color(0xFFF3F3FA),
                surface = Color(0xFF171724),
                onSurface = Color(0xFFF3F3FA),
                surfaceVariant = Color(0xFF212132),
                onSurfaceVariant = Color(0xFFA9A9C2),
                outlineVariant = Color.White.copy(alpha = 0.10f),
                error = palette.danger
            )
        } else {
            lightColorScheme(
                primary = accent.color,
                onPrimary = Color.White,
                primaryContainer = accent.color.copy(alpha = 0.14f),
                onPrimaryContainer = accent.color,
                secondary = accent.lightColor,
                background = Color(0xFFF3F3F8),
                onBackground = Color(0xFF151422),
                surface = Color(0xFFFFFFFF),
                onSurface = Color(0xFF151422),
                surfaceVariant = Color(0xFFE9E8F2),
                onSurfaceVariant = Color(0xFF62617A),
                outlineVariant = Color(0xFF151422).copy(alpha = 0.08f),
                error = palette.danger
            )
        }
    }

    CompositionLocalProvider(LocalZipPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = ZiplineTypography,
            shapes = ZiplineShapes
        ) {
            androidx.compose.material3.Surface(
                modifier = androidx.compose.ui.Modifier.fillMaxSize(),
                color = colorScheme.background,
                contentColor = colorScheme.onBackground
            ) {
                content()
            }
        }
    }
}
