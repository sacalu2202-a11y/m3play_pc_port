package com.j.m3play.desktop.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Image
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

val DefaultSeed = Color(0xFF8AA4FF)

/** Culoare in spatiul HSL (h 0..360, s si l 0..1). */
data class Hsl(val h: Float, val s: Float, val l: Float) {
    fun toColor(alpha: Float = 1f): Color {
        val c = (1f - abs(2f * l - 1f)) * s
        val hp = (h % 360f) / 60f
        val x = c * (1f - abs(hp % 2f - 1f))
        val (r1, g1, b1) = when {
            hp < 1 -> Triple(c, x, 0f)
            hp < 2 -> Triple(x, c, 0f)
            hp < 3 -> Triple(0f, c, x)
            hp < 4 -> Triple(0f, x, c)
            hp < 5 -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val m = l - c / 2f
        return Color((r1 + m).coerceIn(0f, 1f), (g1 + m).coerceIn(0f, 1f), (b1 + m).coerceIn(0f, 1f), alpha)
    }
}

fun Color.toHsl(): Hsl {
    val r = red; val g = green; val b = blue
    val mx = max(r, max(g, b)); val mn = min(r, min(g, b))
    val l = (mx + mn) / 2f
    if (mx == mn) return Hsl(0f, 0f, l)
    val d = mx - mn
    val s = if (l > 0.5f) d / (2f - mx - mn) else d / (mx + mn)
    val h = when (mx) {
        r -> ((g - b) / d + (if (g < b) 6f else 0f))
        g -> ((b - r) / d + 2f)
        else -> ((r - g) / d + 4f)
    } * 60f
    return Hsl(h, s, l)
}

private fun tone(seed: Hsl, l: Float, s: Float = seed.s, hueShift: Float = 0f) =
    Hsl((seed.h + hueShift + 360f) % 360f, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f)).toColor()

/** Construieste o schema de culori Material 3 (tema intunecata) pornind de la o culoare. */
fun schemeFromSeed(seedColor: Color, pureBlack: Boolean): ColorScheme {
    val seed = seedColor.toHsl().let { it.copy(s = it.s.coerceIn(0.35f, 0.85f)) }
    val neutralS = (seed.s * 0.18f).coerceAtMost(0.12f)
    val bg = if (pureBlack) Color.Black else tone(seed, 0.065f, neutralS)
    return darkColorScheme(
        primary = tone(seed, 0.78f),
        onPrimary = tone(seed, 0.16f),
        primaryContainer = tone(seed, 0.30f),
        onPrimaryContainer = tone(seed, 0.90f),
        inversePrimary = tone(seed, 0.40f),
        secondary = tone(seed, 0.76f, seed.s * 0.45f),
        onSecondary = tone(seed, 0.17f, seed.s * 0.4f),
        secondaryContainer = tone(seed, 0.26f, seed.s * 0.4f),
        onSecondaryContainer = tone(seed, 0.90f, seed.s * 0.4f),
        tertiary = tone(seed, 0.78f, seed.s * 0.6f, 60f),
        onTertiary = tone(seed, 0.17f, seed.s * 0.5f, 60f),
        tertiaryContainer = tone(seed, 0.28f, seed.s * 0.5f, 60f),
        onTertiaryContainer = tone(seed, 0.90f, seed.s * 0.5f, 60f),
        background = bg,
        onBackground = tone(seed, 0.92f, neutralS),
        surface = bg,
        onSurface = tone(seed, 0.92f, neutralS),
        surfaceVariant = tone(seed, 0.22f, neutralS * 1.5f),
        onSurfaceVariant = tone(seed, 0.78f, neutralS * 1.5f),
        surfaceTint = tone(seed, 0.78f),
        inverseSurface = tone(seed, 0.90f, neutralS),
        inverseOnSurface = tone(seed, 0.15f, neutralS),
        outline = tone(seed, 0.55f, neutralS * 1.4f),
        outlineVariant = tone(seed, 0.28f, neutralS * 1.4f),
        surfaceBright = tone(seed, 0.20f, neutralS),
        surfaceDim = bg,
        surfaceContainerLowest = if (pureBlack) Color.Black else tone(seed, 0.04f, neutralS),
        surfaceContainerLow = tone(seed, if (pureBlack) 0.05f else 0.085f, neutralS),
        surfaceContainer = tone(seed, if (pureBlack) 0.075f else 0.105f, neutralS),
        surfaceContainerHigh = tone(seed, if (pureBlack) 0.10f else 0.135f, neutralS),
        surfaceContainerHighest = tone(seed, if (pureBlack) 0.13f else 0.165f, neutralS),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005),
        errorContainer = Color(0xFF93000A),
        onErrorContainer = Color(0xFFFFDAD6),
        scrim = Color.Black,
    )
}

/**
 * Alege culoarea dominanta „vie” dintr-o imagine (similar cu Palette pe Android):
 * grupeaza pixelii dupa nuanta si o alege pe cea mai saturata si mai prezenta.
 */
fun extractSeedColor(bytes: ByteArray): Color? = runCatching {
    val image = Image.makeFromEncoded(bytes)
    val bmp = Bitmap.makeFromImage(image)
    val w = bmp.width; val h = bmp.height
    if (w <= 0 || h <= 0) return null
    val buckets = 36
    val score = FloatArray(buckets)
    val sumR = FloatArray(buckets); val sumG = FloatArray(buckets); val sumB = FloatArray(buckets)
    val weight = FloatArray(buckets)
    val steps = 40
    for (yi in 0 until steps) for (xi in 0 until steps) {
        val argb = bmp.getColor(xi * (w - 1) / (steps - 1), yi * (h - 1) / (steps - 1))
        val c = Color(argb)
        val hsl = c.toHsl()
        if (hsl.l < 0.12f || hsl.l > 0.92f || hsl.s < 0.18f) continue
        val b = ((hsl.h / 360f) * buckets).toInt().coerceIn(0, buckets - 1)
        val wgt = hsl.s * (1f - abs(hsl.l - 0.5f) * 1.4f).coerceAtLeast(0.05f)
        score[b] += wgt
        weight[b] += wgt
        sumR[b] += c.red * wgt; sumG[b] += c.green * wgt; sumB[b] += c.blue * wgt
    }
    // netezim histograma ca nuantele vecine sa se adune
    val smooth = FloatArray(buckets) { i -> score[i] + 0.5f * (score[(i + 1) % buckets] + score[(i + buckets - 1) % buckets]) }
    val best = smooth.indices.maxByOrNull { smooth[it] } ?: return null
    if (weight[best] <= 0.01f) return null
    Color(sumR[best] / weight[best], sumG[best] / weight[best], sumB[best] / weight[best])
}.getOrNull()

fun Color.argbHex(): String = "#%08X".format(toArgb())
