// From RedefineNCM_KMP@8c2cc52, adapted for NPatch on 2026-12-15. SPDX-License-Identifier: AGPL-3.0-only
package com.leejlredstar.redefinencm.kmp.ui.amll

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.leejlredstar.redefinencm.kmp.ui.theme.materialArtworkSeedsFromBitmap
import com.materialkolor.hct.Hct
import com.materialkolor.palettes.TonalPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.WeakHashMap

@Immutable
internal data class AmllArtworkPalette(
    val accent: Color?,
    val backdrop: AmllBackdropColors,
    val hasArtwork: Boolean = true,
)

private val FloorTones = listOf(22, 19, 16, 17, 21)
private const val FloorChroma = 15.0
private const val PatchChroma = 26.0

private val NeutralArtwork = buildAmllArtworkPalette(emptyList())
private val FallbackArtwork = NeutralArtwork.copy(
    hasArtwork = false,
    backdrop = NeutralArtwork.backdrop.copy(patches = List(AmllBackdropPatches.size) { Color.Transparent }),
)

internal fun amllArtworkPalette(seeds: List<Int>): AmllArtworkPalette =
    if (seeds.isEmpty()) NeutralArtwork else buildAmllArtworkPalette(seeds)

private fun buildAmllArtworkPalette(seeds: List<Int>): AmllArtworkPalette {
    val source = seeds.map { Hct.fromInt(it) }
    val dominant = source.firstOrNull()
    // These are backdrop shades, not UI roles. In particular, never use a generated tertiary
    // hue here: even a wholly blue cover can get a violet tertiary from SchemeContent.
    // A single-color cover gets separate patches of its own hue at different tones.
    fun shade(index: Int, tone: Int, chroma: Double): Color =
        (source.getOrNull(index) ?: dominant).backdropTone(tone, chroma)
    return AmllArtworkPalette(
        accent = seeds.firstOrNull()?.let { Color(it) },
        backdrop = AmllBackdropColors(
            floor = FloorTones.mapIndexed { i, tone -> shade(i, tone, FloorChroma) },
            patches = AmllBackdropPatches.mapIndexed { i, patch -> shade(i, patch.tone, PatchChroma) },
        ),
    )
}

private fun Hct?.backdropTone(tone: Int, chromaLimit: Double): Color = Color(
    TonalPalette.fromHueAndChroma(this?.hue ?: 0.0, this?.chroma?.coerceAtMost(chromaLimit) ?: 0.0).tone(tone),
)

// The session already owns decoded artwork. Share colors between routes, never retain the bitmaps.
private val paletteCache = WeakHashMap<Bitmap, AmllArtworkPalette>()

/** Null while the current cover loads. Missing or achromatic artwork has a neutral palette. */
@Composable
internal fun rememberAmllArtworkPalette(artwork: Bitmap?): AmllArtworkPalette? {
    if (artwork == null || artwork.isRecycled) return FallbackArtwork
    var palette by remember(artwork) { mutableStateOf(paletteCache[artwork]) }
    LaunchedEffect(artwork) {
        if (palette != null) return@LaunchedEffect
        val loaded = withContext(Dispatchers.Default) {
            materialArtworkSeedsFromBitmap(artwork)?.let(::amllArtworkPalette)
        } ?: FallbackArtwork
        paletteCache[artwork] = loaded
        palette = loaded
    }
    return palette
}

/** While the next cover loads, keep the old colors instead of flashing the neutral fallback. */
@Composable
internal fun rememberDisplayedAmllPalette(palette: AmllArtworkPalette?, keepWhileLoading: Boolean): AmllArtworkPalette {
    var last by remember { mutableStateOf(FallbackArtwork) }
    SideEffect { if (palette != null) last = palette }
    return palette ?: if (keepWhileLoading) last else FallbackArtwork
}
