/*
 * Copyright (C) 2014-2026 NekoFiles contributors.
 * This file is part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
 */
package com.amaze.filemanager.ui.dialogs

import android.os.Build
import android.widget.Toast
import com.afollestad.materialdialogs.MaterialDialog
import com.amaze.filemanager.R
import com.amaze.filemanager.filesystem.install.ApkBundleInfo
import com.amaze.filemanager.filesystem.install.ApkBundleInspector
import com.amaze.filemanager.filesystem.install.ApkPermissionCatalog
import com.amaze.filemanager.filesystem.install.SplitApkInstaller
import com.amaze.filemanager.ui.activities.MainActivity
import android.text.format.Formatter
import java.io.File
import java.util.concurrent.Executors

/** Shows package info & permissions for APK/XAPK/APKS/APKM and starts installation. */
object ApkInstallDialog {
    private val executor = Executors.newSingleThreadExecutor()

    @JvmStatic
    fun show(activity: MainActivity, file: File) {
        val accent = activity.accent
        val theme = activity.appTheme.materialDialogTheme
        val progress =
            MaterialDialog.Builder(activity)
                .theme(theme)
                .content(R.string.apk_inspecting)
                .cancelable(false)
                .build()
        progress.show()
        executor.execute {
            val info = ApkBundleInspector.inspect(activity, file)
            activity.runOnUiThread {
                try {
                    progress.dismiss()
                } catch (_: Throwable) {}
                if (!activity.isFinishing) showDetails(activity, info, accent, theme)
            }
        }
    }

    private fun showDetails(
        activity: MainActivity,
        info: ApkBundleInfo,
        accent: Int,
        theme: com.afollestad.materialdialogs.Theme,
    ) {
        if (info.error != null) {
            MaterialDialog.Builder(activity)
                .theme(theme)
                .title(R.string.apk_info_title)
                .content(info.error)
                .positiveText(R.string.ok)
                .positiveColor(accent)
                .build()
                .show()
            return
        }
        val summary =
            activity.getString(
                R.string.apk_info_summary,
                info.label,
                info.packageName,
                info.versionName,
                info.versionCode,
                Formatter.formatFileSize(activity, info.sizeBytes),
                info.apkEntries.size,
                info.permissions.size,
            )
        MaterialDialog.Builder(activity)
            .theme(theme)
            .title(R.string.apk_info_title)
            .content(summary)
            .positiveText(R.string.apk_install)
            .neutralText(R.string.apk_view_permissions)
            .negativeText(R.string.cancel)
            .positiveColor(accent)
            .neutralColor(accent)
            .negativeColor(accent)
            .onPositive { _, _ -> install(activity, info) }
            .onNeutral { _, _ -> showPermissions(activity, info, accent, theme) }
            .build()
            .show()
    }

    private fun install(activity: MainActivity, info: ApkBundleInfo) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !activity.packageManager.canRequestPackageInstalls()
        ) {
            activity.requestInstallApkPermission(
                {
                    performInstall(activity, info)
                    null
                },
                true,
            )
            return
        }
        performInstall(activity, info)
    }

    private fun performInstall(activity: MainActivity, info: ApkBundleInfo) {
        try {
            if (info.isBundle) {
                SplitApkInstaller.install(activity, info)
            } else {
                com.amaze.filemanager.filesystem.files.FileUtils.installApk(info.file, activity)
            }
        } catch (e: Exception) {
            Toast.makeText(
                    activity,
                    activity.getString(R.string.apk_install_failed, e.message ?: ""),
                    Toast.LENGTH_LONG,
                )
                .show()
        }
    }

    @JvmStatic
    fun showPermissions(activity: MainActivity, info: ApkBundleInfo, accent: Int, theme: com.afollestad.materialdialogs.Theme) {
        if (info.permissions.isEmpty()) {
            MaterialDialog.Builder(activity)
                .theme(theme)
                .title(R.string.apk_permissions_title)
                .content(R.string.apk_permissions_empty)
                .positiveText(R.string.ok)
                .positiveColor(accent)
                .build()
                .show()
            return
        }
        val sb = StringBuilder()
        val grouped = ApkPermissionCatalog.groupPermissions(info.permissions)
        for ((group, perms) in grouped) {
            val title = group?.let { activity.getString(it.titleRes) } ?: activity.getString(R.string.perm_group_other)
            sb.append("● ").append(title).append('\n')
            for (p in perms) sb.append("    ").append(p).append('\n')
            sb.append('\n')
        }
        MaterialDialog.Builder(activity)
            .theme(theme)
            .title(R.string.apk_permissions_title)
            .content(activity.getString(R.string.apk_permissions_content, info.permissions.size, sb.toString().trimEnd()))
            .positiveText(R.string.ok)
            .positiveColor(accent)
            .build()
            .show()
    }
}
