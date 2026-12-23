package com.github.digitallyrefined.androidipcamera.update

import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import androidx.preference.PreferenceManager
import com.github.digitallyrefined.androidipcamera.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Tells the user about a new version and what it adds. Nothing is downloaded or installed until
 * they tap the button; the automatic check only reads update.json, at most once a day.
 */
class UpdatePrompt(private val activity: AppCompatActivity) {
    private var job: Job? = null
    private var dialog: AlertDialog? = null

    fun checkIfDue() {
        val prefs = PreferenceManager.getDefaultSharedPreferences(activity)
        val now = System.currentTimeMillis()
        if (!UpdateInfo.isCheckDue(prefs.getLong(PREF_LAST_CHECK, 0L), now)) return
        check(manual = false)
    }

    fun check(manual: Boolean) {
        if (job?.isActive == true || dialog?.isShowing == true) return
        if (manual) toast(activity.getString(R.string.update_checking))
        job = activity.lifecycleScope.launch {
            try {
                val latest = AppUpdater.fetchLatest()
                PreferenceManager.getDefaultSharedPreferences(activity)
                    .edit { putLong(PREF_LAST_CHECK, System.currentTimeMillis()) }
                if (latest.isNewerThan(AppUpdater.installedVersionCode(activity))) {
                    offer(latest)
                } else if (manual) {
                    toast(activity.getString(R.string.update_none))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Update check failed: ${e.message}")
                if (manual) toast(activity.getString(R.string.update_check_failed))
            }
        }
    }

    private fun offer(info: UpdateInfo) {
        if (activity.isFinishing) return
        val chinese = activity.resources.configuration.locales[0]?.language == "zh"
        val notes = info.notes(chinese).joinToString("\n") { "• $it" }
        val versions = activity.getString(
            R.string.update_versions,
            AppUpdater.installedVersionName(activity),
            info.versionName,
            (info.sizeBytes + 500_000) / 1_000_000,
        )
        dialog = AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.update_available, info.versionName))
            .setMessage(if (notes.isEmpty()) versions else "$versions\n\n$notes")
            .setPositiveButton(R.string.update_install) { _, _ -> start(info) }
            .setNegativeButton(R.string.update_later, null)
            .show()
    }

    private fun start(info: UpdateInfo) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !activity.packageManager.canRequestPackageInstalls()) {
            dialog = AlertDialog.Builder(activity)
                .setTitle(R.string.update_permission_title)
                .setMessage(R.string.update_permission_message)
                .setPositiveButton(R.string.update_permission_open) { _, _ ->
                    try {
                        activity.startActivity(
                            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${activity.packageName}".toUri())
                        )
                    } catch (e: Exception) {
                        toast(activity.getString(R.string.update_failed, e.message.orEmpty()))
                    }
                }
                .setNegativeButton(R.string.settings_cancel, null)
                .show()
            return
        }
        val progress = AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.update_available, info.versionName))
            .setMessage(activity.getString(R.string.update_downloading, 0))
            .setNegativeButton(R.string.settings_cancel) { _, _ -> job?.cancel() }
            .setCancelable(false)
            .show()
        dialog = progress
        job = activity.lifecycleScope.launch {
            try {
                val apk = AppUpdater.download(activity, info) { percent ->
                    activity.runOnUiThread {
                        progress.setMessage(activity.getString(R.string.update_downloading, percent))
                    }
                }
                AppUpdater.install(activity, apk)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Update failed", e)
                toast(activity.getString(R.string.update_failed, e.message.orEmpty()))
            } finally {
                if (!activity.isDestroyed) progress.dismiss()
            }
        }
    }

    private fun toast(text: String) {
        Toast.makeText(activity.applicationContext, text, Toast.LENGTH_LONG).show()
    }

    private companion object {
        const val TAG = "UpdatePrompt"
        const val PREF_LAST_CHECK = "update_last_check_ms"
    }
}
