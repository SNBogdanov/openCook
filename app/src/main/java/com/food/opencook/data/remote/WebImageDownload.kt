/*
 *  openCook
 *  Copyright (C) 2026 olie.xdev <olie.xdeveloper@googlemail.com>
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  This program is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.food.opencook.data.remote

import android.util.Log
import com.food.opencook.data.image.ImageSniff
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Downloads a photo the user picked in the in-app browser. It repeats what the page itself
 * would send — a browser `User-Agent`, the page as `Referer` and its cookies — because recipe
 * sites and their CDNs routinely answer 403 to a bare request (hotlink protection), which is
 * why a picture visible in the browser failed to import.
 */
object WebImageDownload {

    private const val TAG = "WebImageDownload"
    private const val MAX_BYTES = 10 * 1024 * 1024
    private const val BROWSER_AGENT =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

    /** Null on any failure (non-2xx, too large, not actually an image). */
    suspend fun download(url: String, referer: String? = null, cookies: String? = null): ByteArray? =
        withContext(Dispatchers.IO) {
            runCatching {
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10_000
                    readTimeout = 20_000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", BROWSER_AGENT)
                    setRequestProperty("Accept", "image/avif,image/webp,image/*,*/*;q=0.8")
                    setRequestProperty("Accept-Language", "ru,en;q=0.8")
                    referer?.takeIf { it.startsWith("http") }?.let { setRequestProperty("Referer", it) }
                    cookies?.takeIf { it.isNotBlank() }?.let { setRequestProperty("Cookie", it) }
                }
                try {
                    val code = conn.responseCode
                    if (code !in 200..299) {
                        Log.w(TAG, "download HTTP $code for $url (referer=$referer)")
                        return@runCatching null
                    }
                    conn.inputStream.use { it.readBytes() }
                        .takeIf { it.size in 1..MAX_BYTES }
                        ?.takeIf(ImageSniff::looksLikeImage)
                } finally {
                    conn.disconnect()
                }
            }.onFailure { Log.w(TAG, "download failed: $url", it) }.getOrNull()
        }
}
