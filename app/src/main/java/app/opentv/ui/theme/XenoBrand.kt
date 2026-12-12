/*
 * This file is part of OpenTV.
 * Copyright (C) 2026 The OpenTV Contributors
 * Licensed under the GNU General Public License v3.0 or later.
 */
package app.opentv.ui.theme

import android.content.res.Resources
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import app.opentv.R
import app.opentv.core.ThemePreset
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * XENO TV artwork, pre-rendered per accent family from the approved logo files.
 *
 * Only the accent artwork (orbit, satellite, the coloured stroke of the X, alien eyes and "TV")
 * changes colour; the metallic lettering keeps its silver finish, or turns black on the light
 * theme. Each variant is a separate image, so there is no runtime tinting or per-frame work.
 */
enum class XenoBrand { PURPLE, RED, BLUE, LIGHT }

internal fun xenoBrandFor(preset: ThemePreset): XenoBrand = when (preset) {
    ThemePreset.BLACK_PURPLE -> XenoBrand.PURPLE
    ThemePreset.BLACK_RED -> XenoBrand.RED
    ThemePreset.LIGHT_BLUE -> XenoBrand.LIGHT
    // Every dark blue theme shares one blue so the brand stays consistent.
    ThemePreset.RETRO_BLUE, ThemePreset.GLOSSY_BLUE, ThemePreset.MIDNIGHT_NAVY -> XenoBrand.BLUE
}

@Composable
internal fun currentXenoBrand(): XenoBrand = xenoBrandFor(ThemeRuntime.palette.preset)

private object XenoArt {
    // Decoded once per process; ~6 MB worst case after a theme switch, evicted under pressure.
    private val cache = object : LruCache<Int, ImageBitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: Int, value: ImageBitmap) = value.width * value.height * 4
    }

    fun get(resources: Resources, id: Int): ImageBitmap = synchronized(cache) {
        cache.get(id) ?: BitmapFactory.decodeResource(resources, id, BitmapFactory.Options().apply { inScaled = false })
            // Mipmaps keep the artwork clean when a 1024 px wordmark is drawn 40 dp tall.
            .apply { setHasMipMap(true) }
            .asImageBitmap().also { cache.put(id, it) }
    }

    fun clear() = synchronized(cache) { cache.evictAll() }

    fun wordmark(b: XenoBrand) = when (b) {
        XenoBrand.PURPLE -> R.drawable.xeno_wordmark_purple
        XenoBrand.RED -> R.drawable.xeno_wordmark_red
        XenoBrand.BLUE -> R.drawable.xeno_wordmark_blue
        XenoBrand.LIGHT -> R.drawable.xeno_wordmark_light
    }
    fun mark(b: XenoBrand) = when (b) {
        XenoBrand.PURPLE -> R.drawable.xeno_mark_purple
        XenoBrand.RED -> R.drawable.xeno_mark_red
        XenoBrand.BLUE -> R.drawable.xeno_mark_blue
        XenoBrand.LIGHT -> R.drawable.xeno_mark_light
    }
    fun letters(b: XenoBrand) = when (b) {
        XenoBrand.PURPLE -> R.drawable.xeno_spin_letters_purple
        XenoBrand.RED -> R.drawable.xeno_spin_letters_red
        XenoBrand.BLUE -> R.drawable.xeno_spin_letters_blue
        XenoBrand.LIGHT -> R.drawable.xeno_spin_letters_light
    }
    fun ring(b: XenoBrand) = when (b) {
        XenoBrand.PURPLE -> R.drawable.xeno_spin_ring_purple
        XenoBrand.RED -> R.drawable.xeno_spin_ring_red
        XenoBrand.BLUE -> R.drawable.xeno_spin_ring_blue
        XenoBrand.LIGHT -> R.drawable.xeno_spin_ring_light
    }
    fun satellite(b: XenoBrand) = when (b) {
        XenoBrand.PURPLE -> R.drawable.xeno_spin_satellite_purple
        XenoBrand.RED -> R.drawable.xeno_spin_satellite_red
        XenoBrand.BLUE -> R.drawable.xeno_spin_satellite_blue
        XenoBrand.LIGHT -> R.drawable.xeno_spin_satellite_light
    }
}

/** Release decoded artwork on memory pressure. */
fun trimXenoArtwork() = XenoArt.clear()

@Composable
private fun xenoImage(id: Int): ImageBitmap {
    val resources = LocalContext.current.resources
    return remember(id) { XenoArt.get(resources, id) }
}

/** Width / height of the wordmark artwork (crop of the approved banner). */
const val XENO_WORDMARK_ASPECT = 1024f / 366f

/** ALT4 / everyday wordmark. Size it by height (or width); the aspect ratio is fixed. */
@Composable
fun XenoWordmark(modifier: Modifier = Modifier, brand: XenoBrand = currentXenoBrand()) {
    val image = xenoImage(XenoArt.wordmark(brand))
    Image(image, contentDescription = "XENO TV", modifier = modifier.aspectRatio(image.width.toFloat() / image.height),
        contentScale = ContentScale.Fit, filterQuality = FilterQuality.High)
}

/** Standalone orbital X. */
@Composable
fun XenoMark(modifier: Modifier = Modifier, brand: XenoBrand = currentXenoBrand()) {
    Image(xenoImage(XenoArt.mark(brand)), contentDescription = null, modifier = modifier.aspectRatio(1f),
        contentScale = ContentScale.Fit, filterQuality = FilterQuality.High)
}

// Orbit fitted to the logo's ring, normalised to the square mark (see the brand pipeline).
private const val ORBIT_CX = .50773f
private const val ORBIT_CY = .50987f
private const val ORBIT_A = .10720f
private const val ORBIT_B = .42010f
private const val ORBIT_ROT = 50.5442f
private const val ORBIT_THETA0 = -.97645f
private const val ORBIT_DIRECTION = -1f
private const val SPRITE_W = .32653f
private const val SPRITE_H = .31378f
private const val SPRITE_PIVOT_X = .66146f
private const val SPRITE_PIVOT_Y = .34959f

/**
 * Buffering: the X and its ring stay still while the satellite travels the ring's orbit, passing
 * behind the X on the far side. Only the draw phase runs per frame (no recomposition, no layout).
 */
@Composable
fun XenoOrbitIndicator(modifier: Modifier = Modifier, brand: XenoBrand = currentXenoBrand(), periodMillis: Int = 1600) {
    val letters = xenoImage(XenoArt.letters(brand))
    val ring = xenoImage(XenoArt.ring(brand))
    val satellite = xenoImage(XenoArt.satellite(brand))
    val transition = rememberInfiniteTransition(label = "xeno-orbit")
    val phase by transition.animateFloat(0f, (2 * Math.PI).toFloat(),
        infiniteRepeatable(tween(periodMillis, easing = LinearEasing), RepeatMode.Restart), label = "satellite")
    Canvas(modifier.aspectRatio(1f)) {
        val side = size.minDimension
        val t = ORBIT_THETA0 + ORBIT_DIRECTION * phase
        val back = cos(t) > 0f
        if (back) drawSatellite(satellite, side, t)
        drawArt(letters, side)
        drawArt(ring, side)
        if (!back) drawSatellite(satellite, side, t)
    }
}

private fun DrawScope.drawArt(image: ImageBitmap, side: Float) {
    drawImage(image, dstSize = IntSize(side.roundToInt(), side.roundToInt()), filterQuality = FilterQuality.High)
}

private fun DrawScope.drawSatellite(image: ImageBitmap, side: Float, t: Float) {
    val r = Math.toRadians(ORBIT_ROT.toDouble()).toFloat()
    val a = ORBIT_A * side
    val b = ORBIT_B * side
    fun heading(theta: Float): Float {
        val vx = ORBIT_DIRECTION * (-a * sin(theta) * cos(r) - b * cos(theta) * sin(r))
        val vy = ORBIT_DIRECTION * (-a * sin(theta) * sin(r) + b * cos(theta) * cos(r))
        return Math.toDegrees(atan2(vy, vx).toDouble()).toFloat()
    }
    val x = ORBIT_CX * side + a * cos(t) * cos(r) - b * sin(t) * sin(r)
    val y = ORBIT_CY * side + a * cos(t) * sin(r) + b * sin(t) * cos(r)
    // Keep the satellite's streak trailing its motion, as drawn in the original logo.
    val turn = heading(t) - heading(ORBIT_THETA0)
    val depth = .9f - .1f * cos(t)
    val w = SPRITE_W * side
    val h = SPRITE_H * side
    val pivot = Offset(x, y)
    rotate(turn, pivot) {
        scale(depth, depth, pivot) {
            translate(x - SPRITE_PIVOT_X * w, y - SPRITE_PIVOT_Y * h) {
                drawImage(image, dstOffset = IntOffset.Zero, dstSize = IntSize(w.roundToInt(), h.roundToInt()),
                    filterQuality = FilterQuality.High)
            }
        }
    }
}
