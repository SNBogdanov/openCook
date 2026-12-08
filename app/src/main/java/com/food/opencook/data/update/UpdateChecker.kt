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

package com.food.opencook.data.update

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.food.opencook.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Self-update from this fork's own GitHub releases (`SNBogdanov/openCook`), the same scheme as
 * iptvs and tremotesf: the release carries an `update.json` manifest naming one exact build
 * (URL + versionCode + SHA-256) and the app reads it from
 * `releases/latest/download/update.json` — no GitHub API, no rate limit, no signature; the
 * trust anchor is HTTPS to GitHub plus the per-file hash.
 */
object UpdateChecker {

    private const val MANIFEST_URL =
        "https://github.com/SNBogdanov/openCook/releases/latest/download/update.json"
    private const val DOWNLOAD_URL_PREFIX =
        "https://github.com/SNBogdanov/openCook/releases/download/"

    private val json = Json { ignoreUnknownKeys = true }

    data class UpdateInfo(
        val version: String,
        val versionCode: Int,
        val url: String,
        val sha256: String,
    )

    sealed interface CheckResult {
        data object UpToDate : CheckResult

        data class UpdateAvailable(val info: UpdateInfo) : CheckResult

        /** The published release is older than this development build. */
        data class ReleaseOlder(val version: String) : CheckResult
    }

    /**
     * A development build is signed with the release key and carries the release application id,
     * so a published release installs over it at the same version. Such a build must therefore be
     * able to see the release even when the versions are equal, which is what "Return to release"
     * needs.
     */
    val isDevBuild: Boolean
        get() = BuildConfig.DEBUG

    @Serializable
    private data class Manifest(
        val version: String,
        val android: AndroidAsset? = null,
    )

    @Serializable
    private data class AndroidAsset(
        val versionCode: Int,
        val url: String,
        val sha256: String,
    )

    suspend fun checkForUpdate(devBuild: Boolean = isDevBuild): CheckResult =
        withContext(Dispatchers.IO) {
            val text = openStream(MANIFEST_URL).bufferedReader().use { it.readText() }
            val manifest = json.decodeFromString<Manifest>(text)
            val asset = manifest.android ?: return@withContext CheckResult.UpToDate
            if (!asset.url.startsWith(DOWNLOAD_URL_PREFIX) || asset.sha256.isBlank()) {
                throw IOException("Invalid update manifest")
            }
            val info = UpdateInfo(manifest.version, asset.versionCode, asset.url, asset.sha256)
            when {
                asset.versionCode > BuildConfig.VERSION_CODE -> CheckResult.UpdateAvailable(info)
                asset.versionCode == BuildConfig.VERSION_CODE && devBuild -> CheckResult.UpdateAvailable(info)
                asset.versionCode < BuildConfig.VERSION_CODE && devBuild -> CheckResult.ReleaseOlder(manifest.version)
                else -> CheckResult.UpToDate
            }
        }

    /** Downloads the published APK into the cache and verifies its SHA-256 before returning it. */
    suspend fun downloadApk(context: Context, info: UpdateInfo): File = withContext(Dispatchers.IO) {
        val directory = File(context.cacheDir, "updates").apply { mkdirs() }
        val file = File(directory, "openCook-${info.version}.apk")
        val digest = MessageDigest.getInstance("SHA-256")
        openStream(info.url).use { input ->
            file.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                    output.write(buffer, 0, read)
                }
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
        if (!actual.equals(info.sha256, ignoreCase = true)) {
            file.delete()
            throw IOException("Update file checksum mismatch")
        }
        file
    }

    fun install(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            throw IOException("No application installer found", e)
        }
    }

    private fun openStream(url: String): InputStream {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        connection.requestMethod = "GET"
        connection.setRequestProperty("User-Agent", "openCook")
        val code = connection.responseCode
        if (code != HttpURLConnection.HTTP_OK) {
            connection.disconnect()
            throw IOException("HTTP $code")
        }
        return object : InputStream() {
            private val input = connection.inputStream

            override fun read(): Int = input.read()

            override fun read(b: ByteArray, off: Int, len: Int): Int = input.read(b, off, len)

            override fun close() {
                try {
                    input.close()
                } finally {
                    connection.disconnect()
                }
            }
        }
    }
}
