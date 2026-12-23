package com.essa.scanpro.update

import android.content.ActivityNotFoundException
import android.view.LayoutInflater
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.essa.scanpro.BuildConfig
import com.essa.scanpro.R
import com.essa.scanpro.databinding.DialogUpdateProgressBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Drives the check → offer → download → install flow; one instance per activity, built in onCreate. */
class UpdateUi(private val activity: AppCompatActivity) {

    private var checking = false
    private var pendingInstall: UpdateInfo? = null
    private var updateDialog: AlertDialog? = null
    private var permissionDialog: AlertDialog? = null
    private var progressDialog: AlertDialog? = null

    private val prefs by lazy { activity.getSharedPreferences("update", android.content.Context.MODE_PRIVATE) }

    // PendingOffer survives process death while the user is on the system's unknown-sources screen.
    private val permissionLauncher = activity.registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        val info = pendingInstall ?: loadPending()
        pendingInstall = null
        clearPending()
        if (info == null) return@registerForActivityResult
        if (UpdateManager.canInstall(activity)) {
            downloadAndInstall(info)
        } else if (!activity.isFinishing) {
            Toast.makeText(activity, R.string.update_permission_denied, Toast.LENGTH_LONG).show()
        }
    }

    fun checkAndOffer(manual: Boolean) {
        if (checking) return
        checking = true
        activity.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { UpdateManager.fetchLatest(BuildConfig.VERSION_NAME) }
            }
            checking = false
            if (activity.isFinishing || activity.isDestroyed) return@launch
            result.fold(
                onSuccess = { info ->
                    if (info == null) {
                        if (manual) toast(R.string.update_none)
                    } else {
                        showUpdateDialog(info)
                    }
                },
                onFailure = { if (manual) toast(R.string.update_check_failed) }
            )
        }
    }

    fun dismiss() {
        updateDialog?.dismiss()
        permissionDialog?.dismiss()
        progressDialog?.dismiss()
    }

    private fun showUpdateDialog(info: UpdateInfo) {
        val message = buildString {
            append(activity.getString(R.string.update_new_message, info.versionName, BuildConfig.VERSION_NAME))
            if (info.notes.isNotEmpty()) {
                append("\n\n")
                append(info.notes)
            }
        }
        updateDialog = AlertDialog.Builder(activity)
            .setTitle(R.string.update_new_title)
            .setMessage(message)
            .setNegativeButton(R.string.update_later, null)
            .setPositiveButton(R.string.update_now) { _, _ -> startUpdate(info) }
            .show()
    }

    private fun startUpdate(info: UpdateInfo) {
        if (UpdateManager.canInstall(activity)) {
            downloadAndInstall(info)
            return
        }
        pendingInstall = info
        savePending(info)
        permissionDialog = AlertDialog.Builder(activity)
            .setTitle(R.string.update_permission_title)
            .setMessage(R.string.update_permission_message)
            .setNegativeButton(R.string.cancel) { _, _ ->
                pendingInstall = null
                clearPending()
            }
            .setPositiveButton(R.string.update_permission_go) { _, _ ->
                try {
                    permissionLauncher.launch(
                        android.content.Intent(
                            android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            android.net.Uri.parse("package:${activity.packageName}")
                        )
                    )
                } catch (e: ActivityNotFoundException) {
                    pendingInstall = null
                    clearPending()
                    toast(R.string.update_install_failed)
                }
            }
            .show()
    }

    private fun savePending(info: UpdateInfo) {
        prefs.edit()
            .putString("version", info.versionName)
            .putString("url", info.downloadUrl)
            .putString("notes", info.notes)
            .apply()
    }

    private fun loadPending(): UpdateInfo? {
        val version = prefs.getString("version", null) ?: return null
        val url = prefs.getString("url", null) ?: return null
        return UpdateInfo(version, url, prefs.getString("notes", "").orEmpty())
    }

    private fun clearPending() {
        prefs.edit().clear().apply()
    }

    private fun downloadAndInstall(info: UpdateInfo) {
        clearPending()
        val progressBinding = DialogUpdateProgressBinding.inflate(LayoutInflater.from(activity))
        progressDialog = AlertDialog.Builder(activity, com.google.android.material.R.style.ThemeOverlay_Material3_MaterialAlertDialog_Centered)
            .setView(progressBinding.root)
            .setCancelable(false)
            .show()
        activity.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    UpdateManager.download(activity.applicationContext, info) { percent ->
                        activity.runOnUiThread {
                            if (!activity.isFinishing) progressBinding.progressDownload.progress = percent
                        }
                    }
                }
            }
            progressDialog?.dismiss()
            progressDialog = null
            if (activity.isFinishing || activity.isDestroyed) return@launch
            result.fold(
                onSuccess = { apk ->
                    try {
                        UpdateManager.install(activity, apk)
                    } catch (e: ActivityNotFoundException) {
                        toast(R.string.update_install_failed)
                    }
                },
                onFailure = { toast(R.string.update_download_failed) }
            )
        }
    }

    private fun toast(resId: Int) {
        Toast.makeText(activity, resId, Toast.LENGTH_LONG).show()
    }
}
