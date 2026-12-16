// RedefineNCM_KMP@8c2cc52 (ui/icon/LandscapePlayerIcons.kt) — NPatch Android port, 2026-12-15. SPDX-License-Identifier: AGPL-3.0-only
package com.leejlredstar.redefinencm.kmp.ui.icon

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.group
import androidx.compose.ui.unit.dp

/** The landscape deck uses paired triangles and rounded, unboxed transport glyphs. */
internal object LandscapePlayerIcons {
    private const val DoubleTriangle = "M1.7 6.2c0-.9.9-1.4 1.7-.9l9.4 5.7V6.2c0-.9.9-1.4 1.7-.9l8.5 5.7c.7.5.7 1.5 0 2l-8.5 5.7c-.8.5-1.7 0-1.7-.9V13l-9.4 5.7c-.8.5-1.7 0-1.7-.9z"
    val Next by lazy { glyph("Next", DoubleTriangle, directional = true) }
    val Previous by lazy { glyph("Previous", DoubleTriangle, mirror = true, directional = true) }
    val Play by lazy { glyph("Play", "M6 3.8c0-1.3 1.4-2.1 2.5-1.4l13 8.2a1.65 1.65 0 0 1 0 2.8l-13 8.2A1.64 1.64 0 0 1 6 20.2z") }
    val Pause by lazy { glyph("Pause", "M5.5 2h3a1 1 0 0 1 1 1v18a1 1 0 0 1-1 1h-3a1 1 0 0 1-1-1V3a1 1 0 0 1 1-1zm10 0h3a1 1 0 0 1 1 1v18a1 1 0 0 1-1 1h-3a1 1 0 0 1-1-1V3a1 1 0 0 1 1-1z") }
    val More by lazy { glyph("More", "M4 10.3a1.7 1.7 0 1 1 0 3.4 1.7 1.7 0 0 1 0-3.4zm8 0a1.7 1.7 0 1 1 0 3.4 1.7 1.7 0 0 1 0-3.4zm8 0a1.7 1.7 0 1 1 0 3.4 1.7 1.7 0 0 1 0-3.4z") }
    val Lyrics by lazy {
        glyph(
            "Lyrics",
            "M6 1h12a5 5 0 0 1 5 5v12a5 5 0 0 1-5 5H6a5 5 0 0 1-5-5V6a5 5 0 0 1 5-5z " +
                "M7 6h10a2 2 0 0 1 2 2v6a2 2 0 0 1-2 2h-5l-3.7 2.4v-2.4H7a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2z " +
                "M8 9h2.6v2.2L9 13.6H8l.9-2.1H8z M13 9h2.6v2.2L14 13.6h-1l.9-2.1H13z",
            cutouts = true,
        )
    }
    val Queue by lazy { glyph("Queue", "M5 5h16a1 1 0 1 1 0 2H5a1 1 0 1 1 0-2zm0 6h16a1 1 0 1 1 0 2H5a1 1 0 1 1 0-2zm0 6h16a1 1 0 1 1 0 2H5a1 1 0 1 1 0-2z M2 5a1 1 0 1 1 0 2 1 1 0 0 1 0-2zm0 6a1 1 0 1 1 0 2 1 1 0 0 1 0-2zm0 6a1 1 0 1 1 0 2 1 1 0 0 1 0-2z") }

    private fun glyph(
        name: String,
        path: String,
        mirror: Boolean = false,
        directional: Boolean = false,
        cutouts: Boolean = false,
    ): ImageVector = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f, autoMirror = directional).apply {
        group(scaleX = if (mirror) -1f else 1f, pivotX = 12f) {
            addPath(
                pathData = addPathNodes(path),
                fill = SolidColor(Color.Black),
                pathFillType = if (cutouts) PathFillType.EvenOdd else PathFillType.NonZero,
            )
        }
    }.build()
}
