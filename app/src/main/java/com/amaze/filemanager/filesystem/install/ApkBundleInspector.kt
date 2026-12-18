/*
 * Copyright (C) 2014-2026 NekoFiles contributors.
 * This file is part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
 */
package com.amaze.filemanager.filesystem.install

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.amaze.filemanager.ui.quickaccess.SystemShortcutResolver
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import org.json.JSONObject

data class ApkBundleInfo(
    val file: File,
    val isBundle: Boolean,
    val label: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val minSdk: Int,
    val targetSdk: Int,
    val sizeBytes: Long,
    val apkEntries: List<String>,
    val baseEntry: String?,
    val extractedBaseApk: File?,
    val permissions: List<String>,
    val error: String? = null,
) {
    val splitCount: Int
        get() = (apkEntries.size - 1).coerceAtLeast(0)
}

object ApkBundleInspector {
    private const val PREFS_CACHE_DIR = "apk_inspect"

    @JvmStatic
    fun isSupportedPackage(file: File): Boolean {
        val ext = file.extension.lowercase()
        return ext == "apk" || ext in SystemShortcutResolver.APK_EXTENSIONS
    }

    @JvmStatic
    fun inspect(context: Context, file: File): ApkBundleInfo {
        val ext = file.extension.lowercase()
        if (ext == "apk") return inspectSingle(context, file)
        if (ext !in SystemShortcutResolver.APK_EXTENSIONS) {
            return errorInfo(file, context.getString(com.amaze.filemanager.R.string.apk_bundle_no_apk))
        }
        return inspectBundle(context, file)
    }

    private fun inspectSingle(context: Context, file: File): ApkBundleInfo {
        val archive = archiveInfo(context, file.absolutePath, file.absolutePath)
        if (archive == null) {
            return errorInfo(
                file,
                context.getString(com.amaze.filemanager.R.string.apk_parse_failed, file.name),
            )
        }
        return buildInfo(
            context = context,
            file = file,
            isBundle = false,
            entries = listOf(file.name),
            baseEntry = file.name,
            extracted = file,
            fallbackLabel = file.nameWithoutExtension,
            fallbackPackage = null,
            fallbackVersion = null,
            fallbackVersionCode = 0,
        )
    }

    private fun inspectBundle(context: Context, file: File): ApkBundleInfo {
        val entries = ArrayList<String>()
        var manifestName: String? = null
        var manifestPackage: String? = null
        var manifestVersion: String? = null
        var manifestVersionCode = 0L
        var manifestLabel: String? = null
        try {
            ZipFile(file).use { zip ->
                val all = zip.entries().toList()
                for (e in all) {
                    if (e.isDirectory) continue
                    val lower = e.name.lowercase()
                    if (lower.endsWith(".apk")) entries.add(e.name)
                    if (lower == "manifest.json" || lower == "info.json" ||
                        lower.endsWith("/manifest.json") || lower.endsWith("/info.json")
                    ) manifestName = e.name
                }
                if (manifestName != null) {
                    val text = zip.getInputStream(zip.getEntry(manifestName)).bufferedReader().use {
                        it.readText()
                    }
                    val json = JSONObject(text)
                    manifestPackage =
                        json.optString("package_name").ifEmpty { json.optString("pname") }.ifEmpty { null }
                    manifestVersion =
                        json.optString("version_name").ifEmpty { json.optString("versionname") }.ifEmpty { null }
                    manifestVersionCode =
                        json.optLong("version_code", json.optLong("versioncode", 0L))
                    manifestLabel =
                        json.optString("app_name").ifEmpty { json.optString("appName") }.ifEmpty { null }
                }
                if (entries.isEmpty()) {
                    return errorInfo(
                        file,
                        context.getString(com.amaze.filemanager.R.string.apk_bundle_no_apk),
                    )
                }
                val baseName =
                    entries.firstOrNull { it.equals("base.apk", true) || it.endsWith("/base.apk", true) }
                        ?: entries.first()
                val dir = File(context.cacheDir, PREFS_CACHE_DIR + "/" + file.name.hashCode())
                dir.deleteRecursively()
                dir.mkdirs()
                val extracted = File(dir, "base.apk")
                zip.getInputStream(zip.getEntry(baseName)).use { input ->
                    extracted.outputStream().use { output -> input.copyTo(output) }
                }
                val info =
                    buildInfo(
                        context = context,
                        file = file,
                        isBundle = true,
                        entries = entries,
                        baseEntry = baseName,
                        extracted = extracted,
                        fallbackLabel = manifestLabel ?: file.nameWithoutExtension,
                        fallbackPackage = manifestPackage,
                        fallbackVersion = manifestVersion,
                        fallbackVersionCode = manifestVersionCode,
                    )
                return info
            }
        } catch (e: Exception) {
            return errorInfo(
                file,
                context.getString(com.amaze.filemanager.R.string.apk_parse_failed, e.message ?: file.name),
            )
        }
    }

    private fun buildInfo(
        context: Context,
        file: File,
        isBundle: Boolean,
        entries: List<String>,
        baseEntry: String,
        extracted: File,
        fallbackLabel: String,
        fallbackPackage: String?,
        fallbackVersion: String?,
        fallbackVersionCode: Long,
    ): ApkBundleInfo {
        val archive = archiveInfo(context, extracted.absolutePath, extracted.absolutePath)
        val appInfo = archive?.applicationInfo
        var label = fallbackLabel
        if (appInfo != null) {
            appInfo.sourceDir = extracted.absolutePath
            appInfo.publicSourceDir = extracted.absolutePath
            try {
                val loaded = appInfo.loadLabel(context.packageManager)?.toString()
                if (!loaded.isNullOrBlank()) label = loaded
            } catch (_: Throwable) {}
        }
        val versionCode =
            if (archive != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) archive.longVersionCode
                else archive.versionCode.toLong()
            } else fallbackVersionCode
        return ApkBundleInfo(
            file = file,
            isBundle = isBundle,
            label = label,
            packageName = archive?.packageName ?: fallbackPackage ?: "-",
            versionName = archive?.versionName ?: fallbackVersion ?: "-",
            versionCode = versionCode,
            minSdk = appInfo?.minSdkVersion ?: 0,
            targetSdk = appInfo?.targetSdkVersion ?: 0,
            sizeBytes = file.length(),
            apkEntries = entries,
            baseEntry = baseEntry,
            extractedBaseApk = extracted,
            permissions = archive?.requestedPermissions?.toList() ?: emptyList(),
        )
    }

    private fun archiveInfo(context: Context, path: String, sourcePath: String) = try {
        val pm = context.packageManager
        pm.getPackageArchiveInfo(
            path,
            PackageManager.GET_PERMISSIONS or PackageManager.GET_ACTIVITIES,
        )
    } catch (_: Throwable) {
        null
    }

    private fun errorInfo(file: File, message: String) =
        ApkBundleInfo(
            file = file,
            isBundle = file.extension.lowercase() != "apk",
            label = file.nameWithoutExtension,
            packageName = "-",
            versionName = "-",
            versionCode = 0,
            minSdk = 0,
            targetSdk = 0,
            sizeBytes = file.length(),
            apkEntries = emptyList(),
            baseEntry = null,
            extractedBaseApk = null,
            permissions = emptyList(),
            error = message,
        )
}
