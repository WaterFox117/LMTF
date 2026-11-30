package app.listentogether.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object AppColors {
    val bg = Color(0xFF08070D)
    val bgSoft = Color(0xFF0F0D18)
    val surface = Color(0xFF17141F)
    val surfaceHigh = Color(0xFF201B2C)
    val glass = Color(0x12FFFFFF)
    val glassStrong = Color(0x1FFFFFFF)
    val border = Color(0x1FFFFFFF)
    val borderSoft = Color(0x0FFFFFFF)
    val accent = Color(0xFFFF6B9D)
    val accentSoft = Color(0xFFFFA7C4)
    val violet = Color(0xFF9B7BFF)
    val cyan = Color(0xFF67E8F9)
    val text = Color(0xFFF6F2FF)
    val textDim = Color(0xFFA8A2BF)
    val textFaint = Color(0xFF6F6987)
    val success = Color(0xFF57D9A3)
    val danger = Color(0xFFFF6B6B)
    val warning = Color(0xFFFFC36B)
}

val AppTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 44.sp,
        letterSpacing = (-1).sp,
    ),
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 30.sp,
        letterSpacing = (-0.5).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 22.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 20.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        letterSpacing = 0.4.sp,
    ),
)

private val AppScheme = darkColorScheme(
    primary = AppColors.accent,
    onPrimary = Color(0xFF2A0713),
    primaryContainer = AppColors.accent.copy(alpha = 0.2f),
    secondary = AppColors.violet,
    tertiary = AppColors.cyan,
    background = AppColors.bg,
    onBackground = AppColors.text,
    surface = AppColors.surface,
    onSurface = AppColors.text,
    surfaceVariant = AppColors.surfaceHigh,
    onSurfaceVariant = AppColors.textDim,
    error = AppColors.danger,
    outline = AppColors.border,
)

@Composable
fun ListenTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AppScheme,
        typography = AppTypography,
        content = content,
    )
}
