package com.gow3.android.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection
import kotlin.coroutines.coroutineContext

class UpdateProvider : FileProvider()

/** Activity-scoped, manual updates only. No background service or polling. */
internal object UpdateClient {
    private const val APK_MIME = "application/vnd.android.package-archive"

    private fun connect(url: URL, metadata: Boolean): HttpsURLConnection {
        val conn = url.openConnection() as HttpsURLConnection
        conn.connectTimeout = 15000
        conn.readTimeout = 30000
        conn.instanceFollowRedirects = false
        conn.useCaches = false
        conn.setRequestProperty("User-Agent", "gow3-android-port")
        conn.setRequestProperty("Accept", if (metadata) "application/vnd.github+json" else "application/octet-stream")
        conn.setRequestProperty("Accept-Encoding", "identity")
        return conn
    }

    suspend fun latest(installed: String): PortRelease? = withContext(Dispatchers.IO) {
        val conn = connect(URL(PortRelease.API), true)
        try {
            if (conn.responseCode != 200) throw IOException("GitHub HTTP " + conn.responseCode)
            val data = ByteArrayOutputStream()
            conn.inputStream.use { input ->
                val buf = ByteArray(8192)
                while (true) {
                    coroutineContext.ensureActive()
                    val n = input.read(buf)
                    if (n < 0) break
                    if (data.size() + n > 1024 * 1024) throw IOException("Release too large")
                    data.write(buf, 0, n)
                }
            }
            val json = JSONObject(data.toString("UTF-8"))
            require(!json.getBoolean("draft") && !json.getBoolean("prerelease"))
            val tag = json.getString("tag_name")
            if (!PortRelease.newer(tag, installed)) return@withContext null
            val assets = json.getJSONArray("assets")
            val item = (0 until assets.length()).map { assets.getJSONObject(it) }.single {
                it.getString("name") == PortRelease.fileName(tag) && it.getString("state") == "uploaded"
            }
            PortRelease(tag, item.getString("browser_download_url"), item.getLong("size"), item.getString("digest"))
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun fetch(release: PortRelease, target: File, progress: (Int) -> Unit) {
        var url = URL(release.url)
        repeat(4) {
            coroutineContext.ensureActive()
            val conn = connect(url, false)
            try {
                when (conn.responseCode) {
                    301, 302, 303, 307, 308 -> {
                        url = URL(url, conn.getHeaderField("Location") ?: throw IOException("No location"))
                        require(PortRelease.trustedAssetLocation(url))
                    }
                    200 -> {
                        if (conn.contentLengthLong >= 0) require(conn.contentLengthLong == release.size)
                        var written = 0L
                        var last = -1
                        conn.inputStream.use { input ->
                            target.outputStream().buffered().use { output ->
                                val buf = ByteArray(128 * 1024)
                                while (true) {
                                    coroutineContext.ensureActive()
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    written += n
                                    require(written <= release.size)
                                    output.write(buf, 0, n)
                                    val percent = (written * 100 / release.size).toInt()
                                    if (percent != last) {
                                        last = percent
                                        withContext(Dispatchers.Main) { progress(percent) }
                                    }
                                }
                            }
                        }
                        require(written == release.size)
                        return
                    }
                    else -> throw IOException("Download HTTP " + conn.responseCode)
                }
            } finally {
                conn.disconnect()
            }
        }
        throw IOException("Too many redirects")
    }

    @Suppress("DEPRECATION")
    private suspend fun verify(context: Context, apk: File, release: PortRelease) {
        require(apk.length() == release.size)
        val digest = MessageDigest.getInstance("SHA-256")
        apk.inputStream().use { input ->
            val buf = ByteArray(128 * 1024)
            while (true) {
                coroutineContext.ensureActive()
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        require(digest.digest().joinToString("") { "%02x".format(it) } == release.sha256)
        val pm = context.packageManager
        val flags = PackageManager.GET_SIGNING_CERTIFICATES
        val current = pm.getPackageInfo(context.packageName, flags)
        val candidate = requireNotNull(pm.getPackageArchiveInfo(apk.absolutePath, flags))
        val signer = requireNotNull(current.signingInfo?.apkContentsSigners?.singleOrNull())
        require(current.packageName == PortRelease.PACKAGE)
        require(release.accepts(candidate.packageName, candidate.versionName, candidate.longVersionCode,
            current.versionName, current.longVersionCode,
            candidate.signingInfo?.apkContentsSigners?.singleOrNull() == signer))
    }

    suspend fun prepare(context: Context, release: PortRelease, progress: (Int) -> Unit): Uri =
        withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "port-updates")
            if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Cannot open update cache")
            val apk = File(dir, release.name)
            // The installed app may have been changed between a download and a retry.
            if (apk.isFile) {
                try { verify(context, apk, release) }
                catch (bad: IllegalArgumentException) { apk.delete(); throw bad }
            } else {
                if (dir.usableSpace < release.size + 16L * 1024 * 1024) throw IOException("Low storage")
                val partial = File.createTempFile("download-", ".apk", dir)
                try {
                    fetch(release, partial, progress)
                    verify(context, partial, release)
                    coroutineContext.ensureActive()
                    if (!partial.renameTo(apk)) throw IOException("Cannot save verified APK")
                } finally {
                    partial.delete()
                }
            }
            dir.listFiles()?.filter { it != apk && it.name.startsWith("gow3-android-port-") &&
                it.name.endsWith(".apk") }?.forEach { it.delete() }
            FileProvider.getUriForFile(context, context.packageName + ".updates", apk)
        }

    fun install(context: Context, uri: Uri): Boolean {
        if (!context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:" + context.packageName)))
            return false
        }
        context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, APK_MIME)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        return true
    }
}
