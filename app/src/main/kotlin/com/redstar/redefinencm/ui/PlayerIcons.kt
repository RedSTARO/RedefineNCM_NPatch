/*
 * Material icons (Copyright Google LLC, Apache-2.0), as used in RedSTARO/RedefineNCM_KMP AppIcons.
 * SPDX-License-Identifier: AGPL-3.0-only
 */
package com.redstar.redefinencm.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Only the media glyphs absent from material-icons-core. */
internal object PlayerIcons {
    val Previous = glyph("Previous", "M6 6h2v12H6zm3.5 6l8.5 6V6z", mirror = true)
    val Next = glyph("Next", "M6 18l8.5-6L6 6v12zM16 6v12h2V6h-2z", mirror = true)
    val Pause = glyph("Pause", "M6 19h4V5H6v14zm8-14v14h4V5h-4z")
    val Quote = glyph("Quote", "M6 17h3l2-4V7H5v6h3zm8 0h3l2-4V7h-6v6h3z")
    val Note = glyph("Note", "M12 3v10.55c-.59-.34-1.27-.55-2-.55-2.21 0-4 1.79-4 4s1.79 4 4 4 4-1.79 4-4V7h4V3h-6z")

    private fun glyph(name: String, data: String, mirror: Boolean = false): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f, autoMirror = mirror)
            .addPath(pathData = addPathNodes(data), fill = SolidColor(Color.Black))
            .build()
}
