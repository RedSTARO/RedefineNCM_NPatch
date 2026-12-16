// RedefineNCM_KMP@8c2cc52 (ui/theme/ContentAccent.kt) — NPatch Android port, 2026-12-15. SPDX-License-Identifier: AGPL-3.0-only
package com.leejlredstar.redefinencm.kmp.ui.theme

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Saves a page's extracted accent across the page leaving composition.
 *
 * Pages keep their scroll position when the user switches tabs, so the artwork a page extracts
 * its colour from (a hero, a first carousel card) can be off screen when it returns and never
 * reload. Without this the page would come back in the default colour.
 */
val AccentColorSaver: Saver<Color?, Long> = Saver(
    save = { it?.value?.toLong() },
    restore = { Color(it.toULong()) },
)

@Immutable
data class ContentAccentPalette(
    val accent: Color,
    val onAccent: Color,
    val container: Color,
    val onContainer: Color,
    val secondaryOnContainer: Color,
    val quietContainer: Color,
    val onQuietContainer: Color,
    val secondaryOnQuietContainer: Color,
    val pageStart: Color,
    val onPageStart: Color,
    val secondaryOnPageStart: Color,
    val pageMiddle: Color,
    val onPageMiddle: Color,
    val secondaryOnPageMiddle: Color,
    val pageEnd: Color,
    val onPageEnd: Color,
    val secondaryOnPageEnd: Color,
)

/**
 * One artwork-derived accent: the animated colour, the palette built from it, and the extractor
 * that produces it.
 *
 * Every surface that tints itself from cover art needs the same four things wired in the same
 * order: a colour that survives recomposition, an extractor bound to the artwork's request key,
 * an animation between the old colour and the new one, and a palette derived from the result.
 * [rememberArtworkAccent] is the one place that wiring lives. Copies written out per surface
 * drift apart, for example in whether they honour reduced motion.
 */
@Stable
class ArtworkAccent internal constructor(
    /** The animated accent. Use for tints that are not part of [palette]. */
    val color: Color,
    /** The full role set derived from [color]. */
    val palette: ContentAccentPalette,
    /** Hand to the artwork composable that loads [requestKey]; it feeds the extraction. */
    val extract: (Bitmap) -> Unit,
)

/**
 * Remembers the accent for the artwork at [requestKey], falling back to [fallback] until the
 * image resolves, or pinning [override] when the caller already knows the colour.
 *
 * Reduced motion snaps instead of animating. That is checked here rather than at each call site,
 * so a new surface cannot forget it.
 *
 * @param requestKey identifies the artwork; changing it resets the accent to [fallback].
 * @param override when non-null, used instead of the extracted colour, which is still extracted
 *   and still reported through [onAccentColor].
 * @param onAccentColor notified with each newly extracted colour, for callers that lift the
 *   accent to a parent.
 * @param scheme the scheme the palette is derived against. Pass a fixed one for a surface that
 *   does not follow the app theme.
 * @param preferStyle which cover swatch the extractor prefers, as in [rememberThemeColorExtractor].
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun rememberArtworkAccent(
    requestKey: Any?,
    fallback: Color = MaterialTheme.colorScheme.primaryContainer,
    override: Color? = null,
    animationSpec: AnimationSpec<Color> = MaterialTheme.motionScheme.defaultEffectsSpec(),
    label: String = "artworkAccent",
    scheme: ColorScheme = MaterialTheme.colorScheme,
    onAccentColor: ((Color) -> Unit)? = null,
    preferStyle: Int = 1,
): ArtworkAccent {
    // A theme animation changes fallback every frame. Only a different image invalidates an
    // extraction; until that image loads, follow the current fallback without storing it.
    var raw by remember(requestKey) { mutableStateOf<Color?>(null) }
    val latestOnAccentColor = rememberUpdatedState(onAccentColor)
    val extract = rememberThemeColorExtractor(requestKey, preferStyle) { extracted ->
        raw = extracted
        latestOnAccentColor.value?.invoke(extracted)
    }
    val reducedMotion = LocalReducedMotion.current
    val color by animateColorAsState(
        targetValue = override ?: raw ?: fallback,
        animationSpec = if (reducedMotion) snap() else animationSpec,
        label = label,
    )
    val palette = remember(color, scheme) { buildContentAccentPalette(color, scheme) }
    return remember(color, palette, extract) { ArtworkAccent(color, palette, extract) }
}

@Composable
fun contentAccentPalette(source: Color): ContentAccentPalette {
    val scheme = MaterialTheme.colorScheme
    return remember(source, scheme) { buildContentAccentPalette(source, scheme) }
}

internal fun buildContentAccentPalette(
    source: Color,
    scheme: ColorScheme,
): ContentAccentPalette {
    val isDark = scheme.surface.luminance() < 0.5f
    // Everything below is derived the way Material derives a scheme: hold the source's hue,
    // choose a chroma, place a tone. Lerping the raw source toward the surface in sRGB gives
    // muddy washes: blending a saturated yellow toward a dark surface travels through olive,
    // because the straight numeric path between two sRGB colours is not the path the eye
    // expects.
    //
    // The chroma ceilings matter more than the tones. A Material surface tint is *barely*
    // tinted; a fully saturated album colour let through at full chroma makes whole pages look
    // dyed.
    val hue = source.copy(alpha = 1f)
    val surfaceTone = scheme.surface.toOklch().lightness

    fun tint(toneDelta: Float, maxChroma: Float): Color =
        hue.withTone(
            lightness = (surfaceTone + if (isDark) toneDelta else -toneDelta).coerceIn(0f, 1f),
            chroma = hue.toOklch().chroma.coerceAtMost(maxChroma),
        )

    val pageStart = tint(toneDelta = 0.075f, maxChroma = SurfaceTintChroma)
    val pageMiddle = tint(toneDelta = 0.030f, maxChroma = SurfaceTintChroma * 0.6f)
    val pageEnd = scheme.surface
    val container = tint(toneDelta = 0.170f, maxChroma = ContainerChroma)
    val quietContainer = tint(toneDelta = 0.105f, maxChroma = ContainerChroma * 0.7f)

    // The accent is the one role allowed real colour, but still bounded: an album cover can be
    // far more saturated than anything Material would put on a control, and it has to stay
    // legible against its own container.
    //
    // A source with no colour of its own (the neutral scheme, before any cover has been read)
    // stays grey. Its hue is rounding noise, and raising its chroma to the floor would paint
    // every control in whatever colour that noise happens to point at.
    val sourceChroma = hue.toOklch().chroma
    val accent = hue.withTone(
        lightness = if (isDark) AccentToneDark else AccentToneLight,
        chroma = if (sourceChroma < AchromaticChroma) {
            sourceChroma
        } else {
            sourceChroma.coerceIn(AccentChromaMin, AccentChromaMax)
        },
    )

    return ContentAccentPalette(
        accent = accent,
        onAccent = contentColorFor(accent, scheme.surface),
        container = container,
        onContainer = contentColorFor(container, scheme.surface),
        secondaryOnContainer = secondaryContentColorFor(container, scheme.surface),
        quietContainer = quietContainer,
        onQuietContainer = contentColorFor(quietContainer, scheme.surface),
        secondaryOnQuietContainer = secondaryContentColorFor(quietContainer, scheme.surface),
        pageStart = pageStart,
        onPageStart = contentColorFor(pageStart, scheme.surface),
        secondaryOnPageStart = secondaryContentColorFor(pageStart, scheme.surface),
        pageMiddle = pageMiddle,
        onPageMiddle = contentColorFor(pageMiddle, scheme.surface),
        secondaryOnPageMiddle = secondaryContentColorFor(pageMiddle, scheme.surface),
        pageEnd = pageEnd,
        onPageEnd = contentColorFor(pageEnd, scheme.surface),
        secondaryOnPageEnd = secondaryContentColorFor(pageEnd, scheme.surface),
    )
}

/** Ceiling for page-background tinting. Material surface tints are subtle by design. */
private const val SurfaceTintChroma = 0.030f

/** Ceiling for tonal containers: visibly coloured, but still a surface rather than a swatch. */
private const val ContainerChroma = 0.055f

/** Below this a colour is grey to the eye and the hue measured from it means nothing. */
private const val AchromaticChroma = 0.02f

private const val AccentChromaMin = 0.055f
private const val AccentChromaMax = 0.135f
private const val AccentToneDark = 0.78f
private const val AccentToneLight = 0.52f

private val DarkContentColor = Color(0xFF101010)
private val LightContentColor = Color.White

/** Chooses the candidate with the higher WCAG contrast against the rendered background. */
fun contentColorFor(
    background: Color,
    backdrop: Color = Color.White,
): Color {
    val darkContrast = contrastRatio(DarkContentColor, background, backdrop)
    val lightContrast = contrastRatio(LightContentColor, background, backdrop)
    return if (darkContrast >= lightContrast) DarkContentColor else LightContentColor
}

/** Returns an opaque, visually quieter foreground that still meets WCAG AA for body text. */
internal fun secondaryContentColorFor(
    background: Color,
    backdrop: Color = Color.White,
    minimumContrast: Float = 4.5f,
): Color {
    val renderedBackdrop = compositeOver(backdrop, Color.White)
    val renderedBackground = compositeOver(background, renderedBackdrop)
    val primary = contentColorFor(renderedBackground, renderedBackdrop)
    var passingMix = 0f
    var failingMix = 1f
    repeat(16) {
        val mix = (passingMix + failingMix) / 2f
        val candidate = lerp(primary, renderedBackground, mix).copy(alpha = 1f)
        if (contrastRatio(candidate, renderedBackground, renderedBackdrop) >= minimumContrast) {
            passingMix = mix
        } else {
            failingMix = mix
        }
    }
    return lerp(primary, renderedBackground, passingMix).copy(alpha = 1f)
}

/**
 * The colour for a text button or a link on the page this palette tints.
 *
 * A text button defaults to the scheme's own primary, which follows the cover that is playing
 * (or the wallpaper), not the artwork this page is tinted from.
 */
@Composable
fun ContentAccentPalette.pageLinkColor(): Color =
    legibleAccentFor(accent, pageStart, MaterialTheme.colorScheme.surface)

/**
 * [accent] moved toward the foreground [background] would take, but only as far as it has to be
 * to carry text at WCAG AA.
 *
 * The accent's tone is fixed per scheme while a page's tint follows the artwork, so a pale hue
 * on the page it tinted (a yellow cover in the light theme) leaves the two about 4:1 apart.
 * Blending the rest of the way keeps the album's hue on the label; falling back to the page's
 * plain foreground would not.
 */
internal fun legibleAccentFor(
    accent: Color,
    background: Color,
    backdrop: Color = Color.White,
    minimumContrast: Float = 4.5f,
): Color {
    if (contrastRatio(accent, background, backdrop) >= minimumContrast) return accent
    val target = contentColorFor(background, backdrop)
    var failingMix = 0f
    var passingMix = 1f
    repeat(16) {
        val mix = (passingMix + failingMix) / 2f
        if (contrastRatio(lerp(accent, target, mix), background, backdrop) >= minimumContrast) {
            passingMix = mix
        } else {
            failingMix = mix
        }
    }
    return lerp(accent, target, passingMix).copy(alpha = 1f)
}

/**
 * WCAG contrast ratio after alpha-compositing both colors onto an opaque [backdrop].
 *
 * Kept internal so common tests can protect the palette's accessibility decisions without
 * exposing a low-level color utility as public application API.
 */
internal fun contrastRatio(
    foreground: Color,
    background: Color,
    backdrop: Color = Color.White,
): Float {
    val opaqueBackdrop = compositeOver(backdrop, Color.White)
    val renderedBackground = compositeOver(background, opaqueBackdrop)
    val renderedForeground = compositeOver(foreground, renderedBackground)
    val foregroundLuminance = renderedForeground.luminance()
    val backgroundLuminance = renderedBackground.luminance()
    val lighter = maxOf(foregroundLuminance, backgroundLuminance)
    val darker = minOf(foregroundLuminance, backgroundLuminance)
    return (lighter + 0.05f) / (darker + 0.05f)
}

private fun compositeOver(foreground: Color, background: Color): Color {
    val foregroundAlpha = foreground.alpha.coerceIn(0f, 1f)
    val backgroundAlpha = background.alpha.coerceIn(0f, 1f)
    val resultAlpha = foregroundAlpha + backgroundAlpha * (1f - foregroundAlpha)
    if (resultAlpha <= 0f) return Color.Transparent

    fun compositeChannel(foregroundChannel: Float, backgroundChannel: Float): Float =
        (
            foregroundChannel * foregroundAlpha +
                backgroundChannel * backgroundAlpha * (1f - foregroundAlpha)
            ) / resultAlpha

    return Color(
        red = compositeChannel(foreground.red, background.red),
        green = compositeChannel(foreground.green, background.green),
        blue = compositeChannel(foreground.blue, background.blue),
        alpha = resultAlpha,
    )
}

/**
 * Creates an image-success callback that performs platform palette extraction away from the
 * UI thread, then publishes the resulting Compose color back on the composition scope.
 */
@Composable
fun rememberThemeColorExtractor(
    requestKey: Any?,
    // Vibrant, not muted. The palette bounds chroma itself, so the extractor's job is to find
    // the colour that represents the cover rather than to pre-soften it; picking a muted swatch
    // first and then tinting with it gives washed-out, near-interchangeable pages.
    preferStyle: Int = 1,
    onAccentColor: (Color) -> Unit,
): (Bitmap) -> Unit {
    val scope = rememberCoroutineScope()
    val latestCallback = rememberUpdatedState(onAccentColor)
    val cacheKey = remember(requestKey, preferStyle) {
        requestKey?.let { ImageAccentCacheKey(it.toString(), preferStyle) }
    }
    val extraction = remember(requestKey, preferStyle) { ThemeColorExtractionState() }
    LaunchedEffect(cacheKey) {
        cacheKey?.let(ImageAccentCache::get)?.let { cached ->
            latestCallback.value(cached)
        }
    }
    DisposableEffect(extraction) {
        onDispose {
            extraction.generation += 1
            extraction.job?.cancel()
            extraction.job = null
        }
    }
    return remember(scope, extraction, preferStyle, cacheKey) {
        extract@{ image ->
            cacheKey?.let(ImageAccentCache::get)?.let { cached ->
                latestCallback.value(cached)
                return@extract
            }
            val generation = ++extraction.generation
            extraction.job?.cancel()
            extraction.job = scope.launch {
                val color = withContext(Dispatchers.Default) {
                    themeColorFromBitmap(image, preferStyle)?.let { Color(it) }
                }
                if (generation == extraction.generation) {
                    color?.let { extracted ->
                        cacheKey?.let { ImageAccentCache.put(it, extracted) }
                        latestCallback.value(extracted)
                    }
                }
            }
        }
    }
}

private class ThemeColorExtractionState(
    var generation: Long = 0L,
    var job: Job? = null,
)

private data class ImageAccentCacheKey(
    val requestKey: String,
    val preferStyle: Int,
)

/** URI/model keyed UI-thread LRU so one artwork is not quantized independently by every surface. */
private object ImageAccentCache {
    private const val MaxEntries = 96
    private val entries = LinkedHashMap<ImageAccentCacheKey, Color>()

    fun get(key: ImageAccentCacheKey): Color? = entries.remove(key)?.also { cached ->
        entries[key] = cached
    }

    fun put(key: ImageAccentCacheKey, color: Color) {
        entries.remove(key)
        entries[key] = color
        while (entries.size > MaxEntries) {
            entries.keys.firstOrNull()?.let(entries::remove) ?: break
        }
    }
}
