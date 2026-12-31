package app.listentogether.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import app.listentogether.core.Log
import app.listentogether.core.plugin.BackdropMoodPalette
import app.listentogether.ui.LocalApp
import app.listentogether.ui.LocalImageLoader
import app.listentogether.ui.theme.AppColors
import app.listentogether.ui.theme.AppTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 由情绪插件提取并缓存好的封面氛围数据，供舞台页全屏背景和底部播放胶囊共享。 */
data class CoverMoodState(
    val bitmap: ImageBitmap? = null,
    val palette: BackdropMoodPalette? = null,
    val active: Boolean = false,
    val intensity: Float = 1f,
)

private object CoverMoodCache {
    private val cache = LinkedHashMap<String, BackdropMoodPalette>()
    private const val MAX = 24

    fun get(key: String): BackdropMoodPalette? = cache[key]

    fun put(key: String, value: BackdropMoodPalette) {
        cache[key] = value
        while (cache.size > MAX) {
            val oldest = cache.keys.firstOrNull() ?: break
            cache.remove(oldest)
        }
    }
}

/** 共享读取当前封面的音乐情绪氛围：同首歌切页时命中缓存，零重复采样。 */
@Composable
fun rememberCoverMood(coverUrl: String, enabled: Boolean): CoverMoodState {
    val app = LocalApp.current
    val loader = LocalImageLoader.current
    val isLight = AppColors.isLight
    val moodPlugin = app.plugins.backdropMood
    val active = enabled && moodPlugin != null && app.config.moodBackdropEnabled
    val intensity = app.config.moodBackdropIntensity.coerceIn(0.4f, 1.6f)

    val cachedBitmap = remember(coverUrl, loader) {
        if (coverUrl.isBlank()) null else loader.peek(coverUrl)
    }
    val bitmap by produceState<ImageBitmap?>(initialValue = cachedBitmap, coverUrl) {
        if (coverUrl.isBlank()) {
            value = null
            return@produceState
        }
        val hit = loader.peek(coverUrl)
        if (hit != null) {
            value = hit
            return@produceState
        }
        // 切歌时新封面尚未到达，立刻清掉上一首封面，避免氛围背景短暂残留旧图。
        value = null
        value = runCatching { loader.load(coverUrl) }.getOrNull()
    }

    val palette by produceState<BackdropMoodPalette?>(
        initialValue = null,
        coverUrl,
        bitmap,
        moodPlugin,
        active,
        isLight,
    ) {
        val image = bitmap
        val plugin = moodPlugin
        if (!active || image == null || plugin == null) {
            value = null
            return@produceState
        }
        val cacheKey = "$coverUrl|$isLight|${plugin::class.qualifiedName}"
        CoverMoodCache.get(cacheKey)?.let {
            value = it
            return@produceState
        }
        value = withContext(Dispatchers.Default) {
            runCatching {
                val (pixels, sw, sh) = sampleBitmapGrid(image, gridSize = 20)
                plugin.extractMood(pixels, sw, sh, isLight)?.also { extracted ->
                    CoverMoodCache.put(cacheKey, extracted)
                }
            }.onFailure { error ->
                Log.e("backdrop mood plugin 提取氛围色失败", error)
            }.getOrNull()
        }
    }

    return CoverMoodState(
        bitmap = bitmap,
        palette = palette,
        active = active,
        intensity = intensity,
    )
}

/**
 * 全窗口背景。
 *
 * - 当 `allowMood = true`（仅「正在播放」舞台页）且安装了音乐情绪插件时，整屏流转专辑封面氛围色温；
 * - 当 `allowMood = false`（曲库 / 搜索 / 歌单 / 一起听 / 设置等浏览页）时，整屏严格保持纯净可控的固定主题配色，
 *   音乐情绪改由底部播放胶囊 `PlayerBar` 内部承载，不干扰主内容区视觉设计。
 */
@Composable
fun Backdrop(
    coverUrl: String,
    transparent: Boolean = false,
    acrylic: Boolean = false,
    allowMood: Boolean = false,
) {
    val theme = AppColors.theme
    val isLight = theme == AppTheme.LIGHT
    val mood = rememberCoverMood(coverUrl, enabled = allowMood)
    val moodActive = mood.active && mood.palette != null
    val bitmap = mood.bitmap

    val targetPrimary = if (moodActive) Color(mood.palette!!.primaryArgb) else AppColors.accent
    val targetSecondary = if (moodActive) Color(mood.palette!!.secondaryArgb) else AppColors.violet
    val glowPrimary by animateColorAsState(
        targetValue = targetPrimary,
        animationSpec = tween(520),
        label = "moodPrimary",
    )
    val glowSecondary by animateColorAsState(
        targetValue = targetSecondary,
        animationSpec = tween(520),
        label = "moodSecondary",
    )
    val glowBoost by animateFloatAsState(
        targetValue = if (moodActive) (mood.palette!!.glowBoost * mood.intensity).coerceIn(0.45f, 1.85f) else 1f,
        animationSpec = tween(520),
        label = "moodBoost",
    )
    val lightCoverAlpha by animateFloatAsState(
        targetValue = if (isLight && moodActive && bitmap != null) {
            (mood.palette!!.lightCoverAlpha * mood.intensity).coerceIn(0f, 0.20f)
        } else {
            0f
        },
        animationSpec = tween(480),
        label = "lightMoodCoverAlpha",
    )

    when (theme) {
        AppTheme.DARK -> {
            Box(Modifier.fillMaxSize().background(AppColors.bg)) {
                if (bitmap != null && allowMood) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = null,
                        modifier = Modifier
                            .fillMaxSize()
                            .scale(1.35f)
                            .blur(120.dp)
                            .alpha((0.22f * if (moodActive) mood.intensity.coerceIn(0.75f, 1.35f) else 1f).coerceIn(0.12f, 0.34f)),
                        contentScale = ContentScale.Crop,
                    )
                }
                Glow(
                    primary = glowPrimary,
                    secondary = glowSecondary,
                    primaryAlpha = (0.16f * glowBoost).coerceIn(0.06f, 0.32f),
                    secondaryAlpha = (0.12f * glowBoost).coerceIn(0.05f, 0.26f),
                    blend = BlendMode.Screen,
                )
            }
        }

        AppTheme.GLASS -> {
            if (transparent && acrylic) {
                Box(Modifier.fillMaxSize().background(Color(0xA60B0912))) {
                    Glow(
                        primary = glowPrimary,
                        secondary = glowSecondary,
                        primaryAlpha = (0.14f * glowBoost).coerceIn(0.06f, 0.28f),
                        secondaryAlpha = (0.10f * glowBoost).coerceIn(0.05f, 0.22f),
                        blend = BlendMode.Screen,
                    )
                }
            } else if (transparent) {
                Box(Modifier.fillMaxSize().background(Color(0xE60B0912))) {
                    if (bitmap != null && allowMood) {
                        Image(
                            bitmap = bitmap,
                            contentDescription = null,
                            modifier = Modifier
                                .fillMaxSize()
                                .scale(1.35f)
                                .blur(96.dp)
                                .alpha(0.20f),
                            contentScale = ContentScale.Crop,
                        )
                    }
                    Glow(
                        primary = glowPrimary,
                        secondary = glowSecondary,
                        primaryAlpha = (0.14f * glowBoost).coerceIn(0.06f, 0.28f),
                        secondaryAlpha = (0.10f * glowBoost).coerceIn(0.05f, 0.22f),
                        blend = BlendMode.Screen,
                    )
                }
            } else {
                Box(Modifier.fillMaxSize().background(AppColors.bg)) {
                    if (bitmap != null && allowMood) {
                        Image(
                            bitmap = bitmap,
                            contentDescription = null,
                            modifier = Modifier
                                .fillMaxSize()
                                .scale(1.35f)
                                .blur(96.dp)
                                .alpha(0.42f),
                            contentScale = ContentScale.Crop,
                        )
                    }
                    Glow(
                        primary = glowPrimary,
                        secondary = glowSecondary,
                        primaryAlpha = (0.14f * glowBoost).coerceIn(0.06f, 0.28f),
                        secondaryAlpha = (0.10f * glowBoost).coerceIn(0.05f, 0.22f),
                        blend = BlendMode.Screen,
                    )
                }
            }
        }

        AppTheme.LIGHT -> {
            val fill = when {
                transparent && acrylic -> Color(0xC8F7F4FC)
                transparent -> Color(0xF2F2EFF7)
                else -> AppColors.bg
            }
            Box(Modifier.fillMaxSize().background(fill)) {
                if (bitmap != null && lightCoverAlpha > 0.005f) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = null,
                        modifier = Modifier
                            .fillMaxSize()
                            .scale(1.35f)
                            .blur(110.dp)
                            .alpha(lightCoverAlpha),
                        contentScale = ContentScale.Crop,
                    )
                }
                Glow(
                    primary = glowPrimary,
                    secondary = glowSecondary,
                    primaryAlpha = (if (moodActive) 0.13f * glowBoost else 0.07f).coerceIn(0.04f, 0.24f),
                    secondaryAlpha = (if (moodActive) 0.10f * glowBoost else 0.05f).coerceIn(0.03f, 0.20f),
                    blend = if (moodActive) BlendMode.SrcOver else BlendMode.Screen,
                )
            }
        }
    }
}

/** 均匀降采样封面像素到小网格，避免给插件传递整张 800×800 大数组。 */
private fun sampleBitmapGrid(bitmap: ImageBitmap, gridSize: Int): Triple<IntArray, Int, Int> {
    val w = bitmap.width
    val h = bitmap.height
    if (w <= 0 || h <= 0) return Triple(IntArray(0), 0, 0)
    val cols = minOf(gridSize, w)
    val rows = minOf(gridSize, h)
    val result = IntArray(cols * rows)
    val single = IntArray(1)
    var idx = 0
    for (gy in 0 until rows) {
        val py = ((gy + 0.5f) * h / rows).toInt().coerceIn(0, h - 1)
        for (gx in 0 until cols) {
            val px = ((gx + 0.5f) * w / cols).toInt().coerceIn(0, w - 1)
            bitmap.readPixels(single, startX = px, startY = py, width = 1, height = 1)
            result[idx++] = single[0]
        }
    }
    return Triple(result, cols, rows)
}

/** 两团柔和环境光，只用来打破纯色平面，不做生硬整屏渐变。 */
@Composable
private fun Glow(
    primary: Color,
    secondary: Color,
    primaryAlpha: Float,
    secondaryAlpha: Float,
    blend: BlendMode,
) {
    Canvas(Modifier.fillMaxSize()) {
        val r1 = size.width * 0.62f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(primary.copy(alpha = primaryAlpha), Color.Transparent),
                center = Offset(size.width * 0.12f, -size.height * 0.1f),
                radius = r1,
            ),
            radius = r1,
            center = Offset(size.width * 0.12f, -size.height * 0.1f),
            blendMode = blend,
        )
        val r2 = size.width * 0.58f
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(secondary.copy(alpha = secondaryAlpha), Color.Transparent),
                center = Offset(size.width * 0.95f, size.height * 1.02f),
                radius = r2,
            ),
            radius = r2,
            center = Offset(size.width * 0.95f, size.height * 1.02f),
            blendMode = blend,
        )
    }
}
