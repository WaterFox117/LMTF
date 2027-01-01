package app.listentogether.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.listentogether.core.platform.Platform

/** 三套主题：浅色（默认）、深色、液态玻璃。 */
enum class AppTheme(val label: String, val key: String) {
    LIGHT("浅色", "LIGHT"),
    DARK("深色", "DARK"),
    GLASS("液态玻璃", "GLASS");

    companion object {
        fun fromKey(key: String): AppTheme =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: LIGHT
    }
}

/**
 * 颜色是 Compose 可观察的：切主题时所有界面会自动重组。
 * 保留原有字段名，避免满项目改引用。
 */
object AppColors {
    var theme by mutableStateOf(AppTheme.LIGHT)
        private set

    var bg by mutableStateOf(Color(0xFF0B0912))
        private set
    var bgSoft by mutableStateOf(Color(0xFF121018))
        private set
    var surface by mutableStateOf(Color(0xFF17141F))
        private set
    var surfaceHigh by mutableStateOf(Color(0xFF211C2D))
        private set
    var glass by mutableStateOf(Color(0x14FFFFFF))
        private set
    var glassStrong by mutableStateOf(Color(0x24FFFFFF))
        private set
    var border by mutableStateOf(Color(0x26FFFFFF))
        private set
    var borderSoft by mutableStateOf(Color(0x12FFFFFF))
        private set
    var accent by mutableStateOf(Color(0xFFFF6B9D))
        private set
    var accentSoft by mutableStateOf(Color(0xFFFFA7C4))
        private set
    /** 实心强调色按钮上的文字 / 图标颜色：浅色主题用纯白，深色 / 玻璃用深黑紫。 */
    var onAccent by mutableStateOf(Color(0xFF1A0710))
        private set
    var violet by mutableStateOf(Color(0xFF9B7BFF))
        private set
    var cyan by mutableStateOf(Color(0xFF67E8F9))
        private set
    var text by mutableStateOf(Color(0xFFF6F2FF))
        private set
    var textDim by mutableStateOf(Color(0xFFA8A2BF))
        private set
    var textFaint by mutableStateOf(Color(0xFF6F6987))
        private set
    var success by mutableStateOf(Color(0xFF57D9A3))
        private set
    var danger by mutableStateOf(Color(0xFFFF6B6B))
        private set
    var warning by mutableStateOf(Color(0xFFFFC36B))
        private set

    /** 面板填充：玻璃主题最透，深色次之，浅色用白色磨砂。 */
    var panelFill by mutableStateOf(Color(0x1CFFFFFF))
        private set
    var panelBorder by mutableStateOf(Color(0x2EFFFFFF))
        private set
    var panelShadow by mutableStateOf(Color(0x66000000))
        private set
    /** 悬停 / 选中时叠加的一层（浅色主题用黑色）。 */
    var hover by mutableStateOf(Color(0x14FFFFFF))
        private set
    var selected by mutableStateOf(Color(0x1FFFFFFF))
        private set

    /** 全局界面字体；用户从系统字体里选择，空 / 找不到时退回 Sans Serif。 */
    var fontFamily by mutableStateOf<FontFamily>(FontFamily.SansSerif)
        private set

    val isLight: Boolean get() = theme == AppTheme.LIGHT

    init {
        applyLight()
    }

    fun applyFont(name: String) {
        fontFamily = if (name.isBlank()) {
            FontFamily.SansSerif
        } else {
            Platform.fontFamily(name) ?: FontFamily.SansSerif
        }
    }

    fun apply(theme: AppTheme) {
        this.theme = theme
        when (theme) {
            AppTheme.GLASS -> applyGlass()
            AppTheme.DARK -> applyDark()
            AppTheme.LIGHT -> applyLight()
        }
    }

    private fun applyGlass() {
        bg = Color(0xFF0B0912)
        bgSoft = Color(0xFF121018)
        surface = Color(0xFF17141F)
        surfaceHigh = Color(0xFF211C2D)
        glass = Color(0x14FFFFFF)
        glassStrong = Color(0x26FFFFFF)
        border = Color(0x30FFFFFF)
        borderSoft = Color(0x14FFFFFF)
        text = Color(0xFFF6F2FF)
        textDim = Color(0xFFB0AAC6)
        textFaint = Color(0xFF7A7492)
        accent = Color(0xFFFF6B9D)
        accentSoft = Color(0xFFFFA7C4)
        onAccent = Color(0xFF1A0710)
        violet = Color(0xFF9B7BFF)
        cyan = Color(0xFF67E8F9)
        panelFill = Color(0x1CFFFFFF)
        panelBorder = Color(0x33FFFFFF)
        panelShadow = Color(0x55000000)
        hover = Color(0x14FFFFFF)
        selected = Color(0x22FFFFFF)
    }

    private fun applyDark() {
        bg = Color(0xFF0A0910)
        bgSoft = Color(0xFF121019)
        surface = Color(0xFF1A1722)
        surfaceHigh = Color(0xFF221D2E)
        glass = Color(0x10FFFFFF)
        glassStrong = Color(0x1FFFFFFF)
        border = Color(0x22FFFFFF)
        borderSoft = Color(0x0FFFFFFF)
        text = Color(0xFFF2EEFA)
        textDim = Color(0xFFA29CB6)
        textFaint = Color(0xFF6A6480)
        accent = Color(0xFFFF6B9D)
        accentSoft = Color(0xFFFFA7C4)
        onAccent = Color(0xFF1A0710)
        violet = Color(0xFF9B7BFF)
        cyan = Color(0xFF67E8F9)
        panelFill = Color(0xFF17141F)
        panelBorder = Color(0x1AFFFFFF)
        panelShadow = Color(0x66000000)
        hover = Color(0x14FFFFFF)
        selected = Color(0x20FFFFFF)
    }

    private fun applyLight() {
        bg = Color(0xFFF2EFF7)
        bgSoft = Color(0xFFEDE9F4)
        surface = Color(0xFFFFFFFF)
        surfaceHigh = Color(0xFFF7F4FC)
        glass = Color(0x99FFFFFF)
        glassStrong = Color(0xCCFFFFFF)
        border = Color(0x1F1B1725)
        borderSoft = Color(0x0F1B1725)
        text = Color(0xFF1B1725)
        textDim = Color(0xFF57506B)
        textFaint = Color(0xFF8A84A0)
        accent = Color(0xFFE24E86)
        accentSoft = Color(0xFFC23A6E)
        onAccent = Color.White
        violet = Color(0xFF7C5CE0)
        cyan = Color(0xFF0E9DB5)
        panelFill = Color(0xB3FFFFFF)
        panelBorder = Color(0xFFE4DFEE)
        panelShadow = Color(0x1F1B1725)
        hover = Color(0x0F1B1725)
        selected = Color(0x171B1725)
    }
}

fun appTypography(fontFamily: FontFamily): Typography = Typography(
    displayLarge = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 44.sp,
        letterSpacing = (-1).sp,
    ),
    headlineLarge = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 30.sp,
        letterSpacing = (-0.5).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 22.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 20.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = fontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        letterSpacing = 0.4.sp,
    ),
)

@Composable
fun ListenTheme(content: @Composable () -> Unit) {
    val scheme = if (AppColors.isLight) {
        lightColorScheme(
            primary = AppColors.accent,
            onPrimary = Color.White,
            primaryContainer = AppColors.accent.copy(alpha = 0.16f),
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
    } else {
        darkColorScheme(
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
    }
    MaterialTheme(colorScheme = scheme, typography = appTypography(AppColors.fontFamily), content = content)
}
