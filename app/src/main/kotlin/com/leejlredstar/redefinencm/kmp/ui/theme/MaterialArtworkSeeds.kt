// RedefineNCM_KMP@8c2cc52 (util/MaterialArtworkSeeds.kt) — NPatch Android port, 2026-12-15. SPDX-License-Identifier: AGPL-3.0-only
package com.leejlredstar.redefinencm.kmp.ui.theme

import com.materialkolor.quantize.QuantizerCelebi
import com.materialkolor.score.Score

private const val SampleSide = 64
private const val MaxQuantizedColors = 64
private const val MaxSeeds = 5

/**
 * Material 3 image-to-seed pipeline. Null means no usable pixels; an empty list means the artwork
 * had pixels but no suitable chromatic seed. In that case AMLL stays neutral, not Google Blue.
 */
internal fun materialArtworkSeeds(
    width: Int,
    height: Int,
    argbAt: (x: Int, y: Int) -> Int,
): List<Int>? {
    if (width <= 0 || height <= 0) return null
    val columns = minOf(width, SampleSide)
    val rows = minOf(height, SampleSide)
    val pixels = IntArray(columns * rows)
    var count = 0
    for (row in 0 until rows) {
        val y = ((row.toLong() * height + height / 2) / rows).toInt()
        for (column in 0 until columns) {
            val x = ((column.toLong() * width + width / 2) / columns).toInt()
            val argb = argbAt(x, y)
            // Use the visible color, not the alpha channel, as the quantizer input.
            if (argb ushr 24 >= 128) pixels[count++] = argb or (0xff shl 24)
        }
    }
    if (count == 0) return null
    val populations = QuantizerCelebi.quantize(pixels.copyOf(count), MaxQuantizedColors)
    return Score.score(populations, desired = MaxSeeds, fallbackColorArgb = null)
}
