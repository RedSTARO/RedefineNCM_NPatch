// RedefineNCM_KMP@8c2cc52 (ui/component/ExpressiveArtwork.kt) — NPatch Android port, 2026-12-15. SPDX-License-Identifier: AGPL-3.0-only
package com.leejlredstar.redefinencm.kmp.ui.component

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.leejlredstar.redefinencm.kmp.ui.icon.AppIcons

/**
 * Shared image surface with a tonal loading/error fallback.
 *
 * Palette extraction stays tied to this visible request through [onImageLoaded]; callers do not
 * need a second hidden image request.
 *
 * Passing [pressInteractionSource] (the same source given to the enclosing clickable) opts the
 * artwork into the expressive shape morph: the frame blooms from a soft squircle into a
 * scalloped cookie while held, then springs back on release. It is off by default so callers
 * that are not interactive keep a plain rectangle and pay nothing for the morph path.
 *
 * [imageModifier] applies to the image inside the frame, so it can move or soften the picture
 * while the frame and its clip stay put. The host resolves the cover before passing it here.
 */
@Composable
fun ExpressiveArtwork(
    model: Bitmap?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.medium,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    contentScale: ContentScale = ContentScale.Crop,
    placeholderIcon: ImageVector = AppIcons.MusicNote,
    /** Scale the fallback glyph with the surface: a small row tile and a hero panel differ. */
    placeholderIconSize: Dp = 28.dp,
    pressInteractionSource: InteractionSource? = null,
    morphPair: ExpressiveMorphPair = ExpressiveMorphPair.ArtworkBloom,
    onImageLoaded: (Bitmap) -> Unit = {},
    imageModifier: Modifier = Modifier,
    onImageError: (() -> Unit)? = null,
) {
    val morphProgress = pressInteractionSource?.let { rememberPressMorphProgress(it) }
    val resolvedShape = if (morphProgress != null) {
        rememberMorphShape(morphPair, morphProgress.value)
    } else {
        shape
    }
    Surface(
        modifier = modifier,
        shape = resolvedShape,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = placeholderIcon,
                contentDescription = null,
                modifier = Modifier.size(placeholderIconSize),
            )
            if (model != null && !model.isRecycled) {
                Image(
                    bitmap = remember(model) { model.asImageBitmap() },
                    contentDescription = contentDescription,
                    contentScale = contentScale,
                    modifier = Modifier.fillMaxSize().then(imageModifier),
                )
                LaunchedEffect(model) { onImageLoaded(model) }
            } else if (model != null) {
                LaunchedEffect(model) { onImageError?.invoke() }
            }
        }
    }
}
