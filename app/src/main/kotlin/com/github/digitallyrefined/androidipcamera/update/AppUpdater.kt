package com.github.digitallyrefined.androidipcamera.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Fetches update.json, downloads and verifies the APK, and hands it to the system installer. */
object AppUpdater {
    private const val MAX_JSON_BYTES = 64 * 1024

    fun installedVersionCode(context: Context): Long =
        PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(context.packageName, 0))

    fun installedVersionName(context: Context): String =
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()

    /** The published build, whether or not it is newer. Throws when the site can't be read. */
    suspend fun fetchLatest(): UpdateInfo = withContext(Dispatchers.IO) {
        val connection = open(UpdateInfo.UPDATE_URL)
        try {
            val body = connection.inputStream.use { input ->
                val buffer = ByteArray(MAX_JSON_BYTES)
                var size = 0
                while (size < buffer.size) {
                    val read = input.read(buffer, size, buffer.size - size)
                    if (read < 0) break
                    size += read
                }
                String(buffer, 0, size, Charsets.UTF_8)
            }
            UpdateInfo.parse(body) ?: throw IOException("unreadable update.json")
        } finally {
            connection.disconnect()
        }
    }

    /** Download the APK to the cache and check its size and SHA-256. [onProgress] gets 0..100. */
    suspend fun download(context: Context, info: UpdateInfo, onProgress: (Int) -> Unit): File =
        withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "updates")
            dir.deleteRecursively()
            if (!dir.mkdirs()) throw IOException("no space for the download")
            val file = File(dir, "update.apk")
            val digest = MessageDigest.getInstance("SHA-256")
            val connection = open(info.apkUrl)
            var total = 0L
            try {
                connection.inputStream.use { input ->
                    file.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var shown = -1
                        while (true) {
                            ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            total += read
                            if (total > info.sizeBytes) throw IOException("size mismatch")
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            val percent = (total * 100 / info.sizeBytes).toInt()
                            if (percent != shown) {
                                shown = percent
                                onProgress(percent)
                            }
                        }
                    }
                }
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                if (total != info.sizeBytes || actual != info.sha256) throw IOException("checksum mismatch")
                file
            } catch (e: Exception) {
                file.delete()
                throw e
            } finally {
                connection.disconnect()
            }
        }

    /**
     * Ask the system to install [apk]. Android shows its own confirmation, and refuses an APK that
     * is not signed with the same key as the installed app.
     */
    suspend fun install(context: Context, apk: File) = withContext(Dispatchers.IO) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("update.apk", 0, apk.length()).use { output ->
                    apk.inputStream().use { it.copyTo(output) }
                    session.fsync(output)
                }
                // The installer fills in the status extras, so the intent has to be mutable.
                val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                val status = PendingIntent.getBroadcast(
                    context,
                    id,
                    Intent(context, UpdateInstallReceiver::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or mutable,
                )
                session.commit(status.intentSender)
            }
        } catch (e: Exception) {
            try { installer.abandonSession(id) } catch (_: Exception) {}
            throw e
        } finally {
            apk.delete()
        }
    }

    private fun open(url: String): HttpURLConnection {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            // The URLs are exact; following a redirect could leave the trusted host.
            instanceFollowRedirects = false
            useCaches = false
        }
        try {
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) throw IOException("HTTP $code")
        } catch (e: Exception) {
            connection.disconnect()
            throw e
        }
        return connection
    }
}
