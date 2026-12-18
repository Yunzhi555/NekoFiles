/*
 * Copyright (C) 2014-2026 NekoFiles contributors.
 * This file is part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
 */
package com.amaze.filemanager.filesystem.install

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.widget.Toast
import com.amaze.filemanager.R
import java.io.File
import java.util.zip.ZipFile

/** Installs split APK bundles (XAPK / APKS / APKM) through a system PackageInstaller session. */
object SplitApkInstaller {
    const val EXTRA_RESULT_MESSAGE = "neko_install_message"
    private const val REQUEST_INSTALL = 0

    @JvmStatic
    fun install(activity: Activity, info: ApkBundleInfo) {
        if (info.error != null) {
            toast(activity, info.error)
            return
        }
        if (!info.isBundle) {
            com.amaze.filemanager.filesystem.files.FileUtils.installApk(info.file, activity as com.amaze.filemanager.ui.activities.superclasses.PermissionsActivity)
            return
        }
        try {
            val installer = activity.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            params.setSize(info.sizeBytes)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                try {
                    params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                } catch (_: Throwable) {
                    // Older vendor builds may reject the flag; keep the default user confirmation.
                }
            }
            val sessionId = installer.createSession(params)
            installer.openSession(sessionId).use { session ->
                ZipFile(info.file).use { zip ->
                    for (entryName in info.apkEntries) {
                        val entry = zip.getEntry(entryName) ?: continue
                        zip.getInputStream(entry).use { input ->
                            session.openWrite(entryName, 0, entry.size).use { output ->
                                input.copyTo(output)
                                session.fsync(output)
                            }
                        }
                    }
                }
                val resultIntent = Intent(activity, ApkInstallReceiver::class.java)
                resultIntent.putExtra("package_name", info.packageName)
                val flags =
                    PendingIntent.FLAG_UPDATE_CURRENT or
                        (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
                val pending =
                    PendingIntent.getBroadcast(activity, REQUEST_INSTALL, resultIntent, flags)
                session.commit(pending.intentSender)
            }
            toast(activity, activity.getString(R.string.apk_split_installing, info.apkEntries.size))
        } catch (e: Exception) {
            toast(
                activity,
                activity.getString(R.string.apk_install_session_failed, e.message ?: e.javaClass.simpleName),
            )
        }
    }

    internal fun toast(context: Context, message: String) {
        Toast.makeText(context.applicationContext, message, Toast.LENGTH_LONG).show()
    }
}

class ApkInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    try {
                        context.startActivity(confirm)
                    } catch (e: Exception) {
                        SplitApkInstaller.toast(
                            context,
                            context.getString(R.string.apk_install_failed, e.message ?: ""),
                        )
                    }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                SplitApkInstaller.toast(context, context.getString(R.string.apk_install_success))
            }
            else -> {
                val message =
                    intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                        ?: context.getString(R.string.apk_install_failed, "unknown")
                SplitApkInstaller.toast(context, context.getString(R.string.apk_install_failed, message))
            }
        }
    }
}
