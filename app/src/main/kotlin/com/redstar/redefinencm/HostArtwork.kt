package com.redstar.redefinencm

import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val MAX_EDGE = 1024

/** Borrowed from the host's image pipeline. Never retain a mutable host bitmap in Compose. */
internal suspend fun copyCover(bitmap: Bitmap): Bitmap? = withContext(Dispatchers.IO) {
    try {
        if (bitmap.isRecycled) return@withContext null
        val scale = maxOf(1.0, maxOf(bitmap.width, bitmap.height).toDouble() / MAX_EDGE)
        val scaled = if (scale == 1.0) bitmap else Bitmap.createScaledBitmap(bitmap,
            (bitmap.width / scale).toInt().coerceAtLeast(1), (bitmap.height / scale).toInt().coerceAtLeast(1), true)
        if (scaled === bitmap || scaled.config == Bitmap.Config.HARDWARE) {
            scaled.copy(Bitmap.Config.ARGB_8888, false)
        } else scaled
    } catch (_: Exception) { null }
}
