// From RedefineNCM_KMP@8c2cc52, adapted for NPatch on 2026-12-15. SPDX-License-Identifier: AGPL-3.0-only
package com.leejlredstar.redefinencm.kmp.ui.amll

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import kotlin.random.Random

@Immutable
internal data class AmllBackdropColors(val floor: List<Color>, val patches: List<Color>) {
    fun blendTo(to: AmllBackdropColors, fraction: Float): AmllBackdropColors = when {
        fraction <= 0f -> this
        fraction >= 1f -> to
        else -> AmllBackdropColors(
            floor = floor.zip(to.floor) { a, b -> blendAmllBackdropColor(a, b, fraction) },
            patches = patches.zip(to.patches) { a, b -> blendAmllBackdropColor(a, b, fraction) },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AmllArtworkBackdrop(
    colors: AmllBackdropColors,
    animate: Boolean,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
    bpm: Double? = null,
    motionSeed: Int = remember { Random.nextInt() },
) {
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val elapsed = rememberBackdropTime(
        animate && !reducedMotion && lifecycleState.isAtLeast(Lifecycle.State.STARTED),
        amllBackdropSpeed(bpm),
    )
    val motion = MaterialTheme.motionScheme
    val fade = remember(motion) { motion.slowEffectsSpec<Float>() }
    val palette = remember { BackdropPaletteTransition(colors) }
    LaunchedEffect(colors, reducedMotion, fade) {
        palette.retarget(colors, snap = reducedMotion, fade = fade)
    }
    Box(modifier.drawWithCache {
        val (floor, shades) = if (reducedMotion) colors else palette.from.blendTo(palette.to, palette.fraction)
        val background = Brush.linearGradient(floor, end = Offset(size.width, size.height))
        val patches = AmllBackdropPatches.mapIndexedNotNull { index, spec ->
            val shade = shades[index]
            if (shade.alpha == 0f) return@mapIndexedNotNull null
            val radius = (size.width * spec.radii.width).coerceAtLeast(1f)
            DrawnBackdropPatch(
                spec = spec,
                seed = motionSeed + index,
                radius = radius,
                stretch = (size.height * spec.radii.height).coerceAtLeast(1f) / radius,
                brush = Brush.radialGradient(
                    0f to shade,
                    0.42f to shade.copy(alpha = shade.alpha * 0.56f),
                    0.75f to shade.copy(alpha = shade.alpha * 0.17f),
                    1f to shade.copy(alpha = 0f),
                    center = Offset.Zero,
                    radius = radius,
                ),
            )
        }.asReversed() // Keep the dominant cover color above the quieter patches where they overlap.
        onDrawBehind {
            drawRect(background)
            if (patches.isNotEmpty()) {
                // The clock invalidates only drawing. Each patch keeps its cached brush while it drifts.
                val time = elapsed.longValue
                clipRect {
                    for (patch in patches) {
                        val center = patch.spec.centerAt(time, patch.seed)
                        withTransform({
                            translate(center.x * size.width, center.y * size.height)
                            scale(scaleX = 1f, scaleY = patch.stretch, pivot = Offset.Zero)
                        }) {
                            drawCircle(patch.brush, patch.radius, center = Offset.Zero)
                        }
                    }
                }
            }
        }
    })
}

private class BackdropPaletteTransition(initial: AmllBackdropColors) {
    var from by mutableStateOf(initial)
        private set
    var to by mutableStateOf(initial)
        private set
    var fraction by mutableFloatStateOf(1f)
        private set

    suspend fun retarget(colors: AmllBackdropColors, snap: Boolean, fade: AnimationSpec<Float>) {
        if (snap) {
            from = colors
            to = colors
            fraction = 1f
        } else if (colors != to || fraction < 1f) {
            // A skip during a fade starts from the colors actually on screen.
            from = from.blendTo(to, fraction)
            to = colors
            fraction = 0f
            animate(0f, 1f, animationSpec = fade) { value, _ -> fraction = value.coerceIn(0f, 1f) }
        }
    }
}

internal fun blendAmllBackdropColor(from: Color, to: Color, fraction: Float): Color = when {
    // An absent swatch should fade in/out without passing through black.
    from.alpha == 0f -> to.copy(alpha = to.alpha * fraction)
    to.alpha == 0f -> from.copy(alpha = from.alpha * (1f - fraction))
    else -> lerp(from, to, fraction)
}

private data class DrawnBackdropPatch(
    val spec: AmllBackdropPatch,
    val seed: Int,
    val radius: Float,
    val stretch: Float,
    val brush: Brush,
)

// The decorative drift uses app timing; palette changes still use the theme's effects spring.
@Composable
private fun rememberBackdropTime(animate: Boolean, targetSpeed: Double): LongState {
    val elapsed = remember { mutableLongStateOf(0L) }
    val clock = remember { AmllBackdropClock(targetSpeed) }
    val latestSpeed by rememberUpdatedState(targetSpeed)
    LaunchedEffect(animate) {
        if (!animate) return@LaunchedEffect
        var previous = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                elapsed.longValue = clock.advance(now - previous, latestSpeed)
                previous = now
            }
        }
    }
    return elapsed
}
