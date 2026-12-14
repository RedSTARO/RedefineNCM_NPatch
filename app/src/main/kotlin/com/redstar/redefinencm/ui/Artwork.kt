/*
 * Copyright (c) 2026 RedefineNCM KMP contributors.
 * Adapted from RedSTARO/RedefineNCM_KMP: NowPlayingArtwork and AmllArtworkBackdrop.
 * SPDX-License-Identifier: AGPL-3.0-only
 */
package com.redstar.redefinencm.ui

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.redstar.redefinencm.amll.AmllBackground
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.sin

@Immutable
internal data class PlayerColors(
    val paper: Color,
    val ink: Color,
    val secondary: Color,
    val accent: Color,
    val onAccent: Color,
    val quiet: Color,
    val island: Color,
)

/** Vote by occupied area and chroma. Don't let a white border or a bright single pixel win. */
private fun artworkSeed(bitmap: Bitmap): Color? {
    if (bitmap.isRecycled || bitmap.config == Bitmap.Config.HARDWARE) return null
    val scores = FloatArray(24)
    val hsv = FloatArray(3)
    val grid = 16
    for (row in 0 until grid) for (column in 0 until grid) {
        val pixel = bitmap.getPixel(
            (column * 2 + 1) * bitmap.width / (grid * 2),
            (row * 2 + 1) * bitmap.height / (grid * 2),
        )
        if (AndroidColor.alpha(pixel) < 160) continue
        AndroidColor.colorToHSV(pixel, hsv)
        if (hsv[1] < 0.10f || hsv[2] < 0.12f) continue
        scores[(hsv[0] / 15f).toInt().coerceIn(scores.indices)] += hsv[1] * hsv[2]
    }
    val winner = scores.indices.maxBy { scores[it] }
    return if (scores[winner] > 0f) Color.hsl(winner * 15f + 7.5f, 0.58f, 0.52f) else null
}

@Composable
internal fun rememberPlayerColors(artwork: Bitmap?, immersive: Boolean, motion: Boolean): PlayerColors {
    val theme = MaterialTheme.colorScheme
    val dark = immersive || theme.surface.luminance() < 0.5f
    var sampled by remember(artwork) { mutableStateOf<Color?>(null) }
    LaunchedEffect(artwork) {
        if (artwork != null) sampled = withContext(Dispatchers.Default) {
            // The host owns this bitmap. It may release it during a track change.
            try { artworkSeed(artwork) } catch (_: IllegalStateException) { null }
        }
    }
    val seed by animateColorAsState(
        sampled ?: theme.primary,
        animationSpec = if (motion) tween(460) else snap(),
        label = "playerArtworkTint",
    )
    return remember(seed, dark) {
        val hsv = FloatArray(3)
        AndroidColor.colorToHSV(seed.toArgb(), hsv)
        fun tone(chroma: Float, lightness: Float) = Color.hsl(hsv[0], chroma, lightness)
        if (dark) PlayerColors(
            paper = tone(.28f, .085f), ink = tone(.30f, .975f), secondary = tone(.16f, .825f),
            accent = tone(.72f, .81f), onAccent = tone(.54f, .145f),
            quiet = tone(.23f, .24f), island = tone(.26f, .155f),
        ) else PlayerColors(
            paper = tone(.45f, .97f), ink = tone(.27f, .105f), secondary = tone(.16f, .295f),
            accent = tone(.60f, .285f), onAccent = tone(.44f, .98f),
            quiet = tone(.46f, .875f), island = tone(.46f, .93f),
        )
    }
}

/** Keep the renderer's darkened artwork under white AMLL text, including on a light system. */
@Composable
internal fun PlayerBackdrop(player: PlayerPlayback, immersive: Boolean, modifier: Modifier = Modifier) {
    val colors = player.colors
    Box(modifier.background(colors.paper)) {
        if (immersive) {
            AmllBackground(
                artwork = player.artwork,
                reducedMotion = !player.motion,
                modifier = Modifier.fillMaxSize(),
            )
        }
        ArtworkLight(
            colors, immersive,
            clock = player.position.takeIf { player.motion && player.artwork != null },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun ArtworkLight(colors: PlayerColors, immersive: Boolean, clock: State<Long?>?, modifier: Modifier) {
    Box(modifier.drawWithCache {
        val radius = size.maxDimension.coerceAtLeast(1f) * .78f
        val tint = colors.accent.copy(alpha = if (immersive) .14f else .18f)
        val glow = Brush.radialGradient(
            colors = listOf(tint, tint.copy(alpha = 0f)), center = Offset.Zero, radius = radius,
        )
        val base = if (immersive) {
            Brush.verticalGradient(listOf(colors.paper.copy(alpha = .06f), colors.paper.copy(alpha = .25f)))
        } else {
            Brush.verticalGradient(listOf(lerp(colors.paper, colors.quiet, .68f), colors.paper))
        }
        onDrawBehind {
            drawRect(base)
            // The same presentation clock as the words. No extra frame loop on pause or invisibility.
            val phase = ((clock?.value ?: 0L) % 60_000L) * (2.0 * Math.PI / 60_000.0)
            val x = size.width * (.3f + .38f * sin(phase).toFloat())
            val y = size.height * (.25f + .18f * cos(phase).toFloat())
            translate(x, y) { drawCircle(glow, radius, Offset.Zero) }
        }
    })
}

@Composable
internal fun PlayerArtwork(
    player: PlayerPlayback,
    modifier: Modifier,
    small: Boolean = false,
    onOpenLyrics: (() -> Unit)? = null,
) {
    val bitmap = player.artwork
    val shape = RoundedCornerShape(if (small) 12.dp else 28.dp)
    val scale by animateFloatAsState(
        targetValue = if (small || !player.motion || player.playing) 1f else .88f,
        animationSpec = if (player.motion) spring(dampingRatio = .82f, stiffness = 180f) else snap(),
        label = "coverRestingScale",
    )
    val open = if (onOpenLyrics != null) {
        Modifier.clickable(role = Role.Button, onClickLabel = "打开歌词", onClick = onOpenLyrics)
    } else Modifier
    Box(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .shadow(if (small) 0.dp else 14.dp, shape)
            .clip(shape)
            .background(player.colors.quiet)
            .then(open)
            .semantics { contentDescription = "歌曲封面" },
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = remember(bitmap) { bitmap.asImageBitmap() },
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            // A neutral record, not a fabricated cover or a loading animation.
            val ink = player.colors.ink
            Canvas(Modifier.fillMaxSize()) {
                val radius = size.minDimension * .39f
                drawCircle(ink.copy(alpha = .07f), radius)
                repeat(6) { index ->
                    drawCircle(ink.copy(alpha = .13f), radius * (.52f + .08f * index), style = Stroke(1.dp.toPx()))
                }
            }
            Icon(PlayerIcons.Note, null, Modifier.fillMaxSize(.24f), tint = ink)
        }
    }
}
