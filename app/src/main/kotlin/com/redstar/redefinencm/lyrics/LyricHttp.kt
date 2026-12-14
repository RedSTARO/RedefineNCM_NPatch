/*
 * Public lyric routes and bounded reads informed by RedSTARO/RedefineNCM_KMP,
 * NcmEndpointMapper.kt and AmlldbApi.kt. Anonymous GET transport for NPatch, 2026-12-14.
 * SPDX-License-Identifier: AGPL-3.0-only
 */
package com.redstar.redefinencm.lyrics

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Authenticator
import okhttp3.Call
import okhttp3.Callback
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

internal const val MAX_LYRIC_BYTES = 1024 * 1024

internal enum class LyricEndpoint {
    TTML, NETEASE, NETEASE_LRC;

    fun url(songId: Long): String {
        require(songId > 0)
        return when (this) {
            TTML -> "https://raw.githubusercontent.com/amll-dev/amll-ttml-db/main/ncm-lyrics/$songId.ttml"
            NETEASE -> "https://music.163.com/api/song/lyric/v1?id=$songId&yv=-1&tv=-1&rv=-1&lv=-1&kv=-1"
            NETEASE_LRC -> "https://music.163.com/api/song/lyric?id=$songId&lv=-1&tv=-1&rv=-1"
        }
    }
}

/** No shared host client, credentials, disk cache, redirected requests or process-wide changes. */
internal object LyricHttp {
    private val client by lazy {
        OkHttpClient.Builder()
            .cookieJar(CookieJar.NO_COOKIES)
            .authenticator(Authenticator.NONE)
            .proxyAuthenticator(Authenticator.NONE)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .callTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    suspend fun get(endpoint: LyricEndpoint, songId: Long): String? = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(Request.Builder().url(endpoint.url(songId)).build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                val body = try {
                    response.use { read(it, endpoint) }
                } catch (e: Exception) {
                    continuation.resumeWithException(e)
                    return
                }
                continuation.resume(body)
            }
        })
    }

    internal fun read(response: Response, endpoint: LyricEndpoint): String? {
        if (response.code == 404 || (response.code == 405 && endpoint == LyricEndpoint.NETEASE)) return null
        if (response.code != 200) throw IOException("Lyrics unavailable")
        val body = response.body ?: throw IOException("Empty response")
        val source = body.source()
        // Check the decoded stream as well as the declared size (gzip and chunked bodies).
        if (body.contentLength() > MAX_LYRIC_BYTES || source.request(MAX_LYRIC_BYTES + 1L)) {
            throw IOException("Lyrics too large")
        }
        return source.readByteArray().decodeToString(throwOnInvalidSequence = true).removePrefix("\uFEFF")
    }
}
