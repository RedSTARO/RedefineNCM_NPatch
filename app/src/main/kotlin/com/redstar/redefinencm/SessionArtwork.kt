package com.redstar.redefinencm

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import com.redstar.redefinencm.playback.Media
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val MAX_EDGE = 1024

/** Only local media art is resolved. A metadata URI must not become an arbitrary network/file read. */
internal suspend fun loadCover(context: Context, media: Media): Bitmap? = withContext(Dispatchers.IO) {
    try {
        val bitmap = media.artwork?.takeUnless { it.isRecycled }
        if (bitmap != null) {
            val scale = maxOf(1.0, maxOf(bitmap.width, bitmap.height).toDouble() / MAX_EDGE)
            val scaled = if (scale == 1.0) bitmap else Bitmap.createScaledBitmap(bitmap,
                (bitmap.width / scale).toInt().coerceAtLeast(1), (bitmap.height / scale).toInt().coerceAtLeast(1), true)
            return@withContext if (scaled === bitmap || scaled.config == Bitmap.Config.HARDWARE) {
                scaled.copy(Bitmap.Config.ARGB_8888, false)
            } else scaled
        }
        val uri = Uri.parse(media.artworkUri ?: return@withContext null)
        if (uri.scheme != "content" || uri.authority != "media" ||
            !uri.path.orEmpty().matches(Regex("/(internal|external|external_primary)/audio/(albumart|albums)/[0-9]+"))) {
            return@withContext null
        }
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val size = info.size
            val scale = maxOf(1.0, maxOf(size.width, size.height).toDouble() / MAX_EDGE)
            decoder.setTargetSize((size.width / scale).toInt().coerceAtLeast(1), (size.height / scale).toInt().coerceAtLeast(1))
        }
    } catch (_: Exception) { null }
}
