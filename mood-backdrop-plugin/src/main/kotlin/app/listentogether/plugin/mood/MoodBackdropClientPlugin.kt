package app.listentogether.plugin.mood

import app.listentogether.core.plugin.BackdropMoodPalette
import app.listentogether.core.plugin.BackdropMoodPlugin
import app.listentogether.core.plugin.LmtfPlugin
import app.listentogether.core.plugin.PluginContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 音乐情绪沉浸插件。
 *
 * 从当前专辑封面的降采样像素里通过 HSV 色相分桶提取最具代表性的双色氛围：
 * - 自动过滤纯黑、纯白和偏脏的灰褐低饱和像素；
 * - 在浅色主题下自动柔化提亮，让窗口空气色温像柔光纱一样悄悄跟着封面流转；
 * - 在深色 / 液态玻璃主题下保留饱满柔和的环境光层次。
 */
class MoodBackdropClientPlugin : LmtfPlugin {
    override val id: String = "lmtf.mood-backdrop"
    override val name: String = "音乐情绪沉浸"
    override val version: String = "1.0.0"
    override val description: String =
        "从当前播放封面提取柔和氛围色调，让浅色、深色与液态玻璃背景随切歌自然流转。"

    override fun onLoad(context: PluginContext) {
        context.log("启用音乐情绪沉浸背景")
        context.registerBackdropMood(AlbumMoodExtractor())
    }
}

private class AlbumMoodExtractor : BackdropMoodPlugin {

    private class HueBucket {
        var weight: Float = 0f
        var rSum: Float = 0f
        var gSum: Float = 0f
        var bSum: Float = 0f
    }

    override fun extractMood(argbPixels: IntArray, width: Int, height: Int, isLight: Boolean): BackdropMoodPalette? {
        if (argbPixels.isEmpty()) return null
        val buckets = Array(24) { HueBucket() }
        var totalWeight = 0f
        var fallbackR = 0f
        var fallbackG = 0f
        var fallbackB = 0f
        var fallbackCount = 0

        for (pixel in argbPixels) {
            val a = (pixel ushr 24) and 0xFF
            if (a < 180) continue
            val r = ((pixel ushr 16) and 0xFF) / 255f
            val g = ((pixel ushr 8) and 0xFF) / 255f
            val b = (pixel and 0xFF) / 255f
            fallbackR += r
            fallbackG += g
            fallbackB += b
            fallbackCount++

            val maxC = max(r, max(g, b))
            val minC = min(r, min(g, b))
            val delta = maxC - minC
            val v = maxC
            val s = if (maxC <= 0.001f) 0f else delta / maxC

            // 过滤纯黑、过曝死白与几乎无色相的灰块
            if (v < 0.14f || (v > 0.94f && s < 0.12f) || s < 0.14f) continue

            val hue = computeHue(r, g, b, maxC, delta)
            val idx = ((hue / 15f).toInt() % 24 + 24) % 24
            // 中高饱和且明度适中的颜色权重更高，情绪最具辨识度
            val valueScore = 1f - abs(v - 0.62f) * 0.8f
            val weight = (0.35f + s * 1.45f) * valueScore.coerceAtLeast(0.2f)
            val bucket = buckets[idx]
            bucket.weight += weight
            bucket.rSum += r * weight
            bucket.gSum += g * weight
            bucket.bSum += b * weight
            totalWeight += weight
        }

        if (totalWeight <= 0.01f) {
            if (fallbackCount == 0) return null
            val avg = tuneForTheme(fallbackR / fallbackCount, fallbackG / fallbackCount, fallbackB / fallbackCount, isLight)
            val shifted = shiftHue(avg, 34f, isLight)
            return BackdropMoodPalette(
                primaryArgb = avg,
                secondaryArgb = shifted,
                lightCoverAlpha = 0.075f,
                glowBoost = 1.0f,
            )
        }

        var primaryIdx = 0
        for (i in 1 until buckets.size) {
            if (buckets[i].weight > buckets[primaryIdx].weight) primaryIdx = i
        }
        val primaryBucket = buckets[primaryIdx]
        val primaryArgb = tuneForTheme(
            primaryBucket.rSum / primaryBucket.weight,
            primaryBucket.gSum / primaryBucket.weight,
            primaryBucket.bSum / primaryBucket.weight,
            isLight,
        )

        // 次色挑与主色色相拉开至少 30° 且权重最高的一桶，形成灵动双色空气层
        var secondaryIdx = -1
        var bestSecondaryWeight = 0f
        for (i in buckets.indices) {
            val dist = min(abs(i - primaryIdx), 24 - abs(i - primaryIdx))
            if (dist < 2) continue
            if (buckets[i].weight > bestSecondaryWeight) {
                bestSecondaryWeight = buckets[i].weight
                secondaryIdx = i
            }
        }
        val secondaryArgb = if (secondaryIdx >= 0 && bestSecondaryWeight > totalWeight * 0.04f) {
            val sec = buckets[secondaryIdx]
            tuneForTheme(sec.rSum / sec.weight, sec.gSum / sec.weight, sec.bSum / sec.weight, isLight)
        } else {
            shiftHue(primaryArgb, 42f, isLight)
        }

        return BackdropMoodPalette(
            primaryArgb = primaryArgb,
            secondaryArgb = secondaryArgb,
            lightCoverAlpha = 0.09f,
            glowBoost = 1.05f,
        )
    }

    private fun computeHue(r: Float, g: Float, b: Float, maxC: Float, delta: Float): Float {
        if (delta <= 0.0001f) return 0f
        val raw = when (maxC) {
            r -> ((g - b) / delta) % 6f
            g -> (b - r) / delta + 2f
            else -> (r - g) / delta + 4f
        }
        val deg = raw * 60f
        return if (deg < 0f) deg + 360f else deg
    }

    private fun tuneForTheme(r: Float, g: Float, b: Float, isLight: Boolean): Int {
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val delta = maxC - minC
        val hue = computeHue(r, g, b, maxC, delta)
        val rawS = if (maxC <= 0.001f) 0f else delta / maxC
        val s = if (isLight) rawS.coerceIn(0.32f, 0.68f) else rawS.coerceIn(0.42f, 0.80f)
        val v = if (isLight) maxC.coerceIn(0.68f, 0.90f) else maxC.coerceIn(0.62f, 0.94f)
        return hsvToArgb(hue, s, v)
    }

    private fun shiftHue(argb: Int, deltaDeg: Float, isLight: Boolean): Int {
        val r = ((argb ushr 16) and 0xFF) / 255f
        val g = ((argb ushr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val delta = maxC - minC
        val hue = (computeHue(r, g, b, maxC, delta) + deltaDeg + 360f) % 360f
        val s = (if (maxC <= 0.001f) 0.4f else delta / maxC).coerceIn(0.35f, if (isLight) 0.64f else 0.78f)
        val v = if (isLight) 0.84f else 0.88f
        return hsvToArgb(hue, s, v)
    }

    private fun hsvToArgb(h: Float, s: Float, v: Float): Int {
        val c = v * s
        val x = c * (1f - abs((h / 60f) % 2f - 1f))
        val m = v - c
        val (r1, g1, b1) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val r = ((r1 + m) * 255f).roundToInt().coerceIn(0, 255)
        val g = ((g1 + m) * 255f).roundToInt().coerceIn(0, 255)
        val b = ((b1 + m) * 255f).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}
