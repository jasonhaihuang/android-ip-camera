package com.github.digitallyrefined.androidipcamera.update

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

/** The newest published build, as described by update.json next to the download page. */
data class UpdateInfo(
    val versionCode: Long,
    val versionName: String,
    val apkUrl: String,
    val sha256: String,
    val sizeBytes: Long,
    val notesZh: List<String>,
    val notesEn: List<String>,
) {
    fun isNewerThan(installedVersionCode: Long): Boolean = versionCode > installedVersionCode

    /** What changed, in the app's language, falling back to the other one when it is missing. */
    fun notes(chinese: Boolean): List<String> =
        if (chinese) notesZh.ifEmpty { notesEn } else notesEn.ifEmpty { notesZh }

    companion object {
        const val HOST = "app.lumenwork.dev"
        const val UPDATE_URL = "https://$HOST/ip-camera/update.json"
        const val CHECK_INTERVAL_MS = 24 * 60 * 60 * 1000L

        private const val MAX_APK_BYTES = 200L * 1024 * 1024
        private val SHA256 = Regex("[0-9a-f]{64}")

        /** Null when anything needed to download and verify the APK is missing or malformed. */
        fun parse(json: String): UpdateInfo? = try {
            val root = JSONObject(json)
            val notes = root.optJSONObject("notes")
            UpdateInfo(
                versionCode = root.getLong("versionCode"),
                versionName = root.getString("version"),
                apkUrl = root.getString("apk"),
                sha256 = root.getString("sha256").lowercase(),
                sizeBytes = root.getLong("size"),
                notesZh = strings(notes?.optJSONArray("zh")),
                notesEn = strings(notes?.optJSONArray("en")),
            ).takeIf {
                it.versionCode > 0 && it.versionName.isNotBlank() && isTrustedUrl(it.apkUrl) &&
                    SHA256.matches(it.sha256) && it.sizeBytes in 1..MAX_APK_BYTES
            }
        } catch (_: Exception) {
            null
        }

        /** Only ever download from the site that served update.json, over HTTPS. */
        fun isTrustedUrl(url: String): Boolean = try {
            val uri = URI(url)
            uri.scheme == "https" && uri.host == HOST && uri.port == -1 && uri.userInfo == null
        } catch (_: Exception) {
            false
        }

        /** The automatic check runs at most once a day; a clock set back does not block it. */
        fun isCheckDue(lastCheckMs: Long, nowMs: Long): Boolean =
            nowMs < lastCheckMs || nowMs - lastCheckMs >= CHECK_INTERVAL_MS

        private fun strings(array: JSONArray?): List<String> =
            (0 until (array?.length() ?: 0)).map { array!!.optString(it) }.filter { it.isNotBlank() }
    }
}
