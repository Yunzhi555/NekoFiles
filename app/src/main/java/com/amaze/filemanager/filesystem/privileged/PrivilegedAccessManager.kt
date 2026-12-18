/*
 * Copyright (C) 2026 NekoFiles contributors
 *
 * This file is part of NekoFiles (based on Amaze File Manager).
 *
 * NekoFiles is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package com.amaze.filemanager.filesystem.privileged

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import androidx.preference.PreferenceManager
import com.amaze.filemanager.logging.LogTag
import com.amaze.filemanager.logging.NekoLog
import rikka.shizuku.Shizuku
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/**
 * Central entry point for privileged access to `/Android/data` and `/Android/obb`.
 *
 * Runtime strategies: AUTO (Shizuku/Sui -> Root -> SAF), SHIZUKU, ROOT, SAF. Upper layers only
 * check [shouldUsePrivileged] by path; when a privileged backend is active, file operations are
 * routed through [ShizukuBackend] or [RootBackend]; otherwise existing SAF (DocumentFile) handling
 * stays in charge.
 */
object PrivilegedAccessManager {

    private const val PREF_MODE = "privileged_access_mode"
    private const val PREF_ROOT_VERIFIED = "privileged_root_verified"
    private const val PREF_LAST_BACKEND = "privileged_last_backend"
    private const val PREF_LAST_REASON = "privileged_last_reason"

    const val REQUEST_CODE_SHIZUKU = 4801

    private const val SHIZUKU_PKG = "moe.shizuku.privileged.api"
    private const val SHIZUKU_OLD_PKG = "moe.shizuku.manager"
    private const val SUI_PKG = "com.sui"

    enum class Mode {
        AUTO,
        SHIZUKU,
        ROOT,
        SAF,
    }

    enum class BackendKind {
        NONE,
        SHIZUKU,
        ROOT,
        SAF,
    }

    data class Status(
        val mode: Mode,
        val activeBackend: BackendKind,
        val fallbackReason: String?,
        val shizukuInstalled: Boolean,
        val providerName: String,
        val shizukuVersion: String?,
        val shizukuServiceVersion: Int,
        val shizukuRunning: Boolean,
        val shizukuAuthorized: Boolean,
        val shizukuBound: Boolean,
        val rootAvailable: Boolean,
        val rootUid: Int,
        val rootIdentity: String?,
        val rootChecked: Boolean,
        val safGrantedCount: Int,
        val safAndroidDataGranted: Boolean,
    )

    private lateinit var appContext: Context
    private var initialized = false

    private val shizukuBackend = lazy { ShizukuBackend(appContext) }
    private val rootBackend = lazy { RootBackend(appContext) }

    @Volatile private var cachedStatus: Status? = null
    @Volatile private var refreshing = false

    interface Listener {
        fun onPrivilegedStatusChanged()
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = java.util.concurrent.CopyOnWriteArrayList<Listener>()

    @JvmStatic
    fun init(context: Context) {
        if (initialized) return
        appContext = context.applicationContext
        initialized = true
        try {
            Shizuku.addRequestPermissionResultListener { _, grantResult ->
                NekoLog.i(
                    LogTag.PRIVILEGED,
                    "Shizuku permission result: " +
                        if (grantResult == PackageManager.PERMISSION_GRANTED) "granted" else "denied",
                )
                refreshAsync(probeRoot = false)
            }
            Shizuku.addBinderDeadListener {
                NekoLog.w(LogTag.PRIVILEGED, "Shizuku binder died")
                refreshAsync(probeRoot = false)
            }
            Shizuku.addBinderReceivedListener {
                NekoLog.i(LogTag.PRIVILEGED, "Shizuku binder received")
                refreshAsync(probeRoot = false)
            }
        } catch (t: Throwable) {
            NekoLog.w(LogTag.PRIVILEGED, "failed to register Shizuku listeners", t)
        }
        // Prime cached status off the main thread.
        refreshAsync(probeRoot = rootPreviouslyVerified())
    }

    private fun prefs() = PreferenceManager.getDefaultSharedPreferences(appContext)

    private fun rootPreviouslyVerified(): Boolean =
        try {
            prefs().getBoolean(PREF_ROOT_VERIFIED, false)
        } catch (t: Throwable) {
            false
        }

    @JvmStatic
    fun mode(): Mode {
        val raw = try {
            prefs().getString(PREF_MODE, Mode.AUTO.name)
        } catch (t: Throwable) {
            Mode.AUTO.name
        }
        return try {
            Mode.valueOf(raw ?: Mode.AUTO.name)
        } catch (t: Throwable) {
            Mode.AUTO
        }
    }

    @JvmStatic
    fun setMode(mode: Mode) {
        prefs().edit().putString(PREF_MODE, mode.name).apply()
        NekoLog.i(LogTag.PRIVILEGED, "access mode changed to ${mode.name}")
        refreshAsync(probeRoot = mode == Mode.ROOT || (mode == Mode.AUTO && !isShizukuReady()))
    }

    @JvmStatic
    fun addListener(listener: Listener) {
        listeners.add(listener)
    }

    @JvmStatic
    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    private fun notifyListeners() {
        mainHandler.post {
            for (l in listeners) {
                try {
                    l.onPrivilegedStatusChanged()
                } catch (_: Throwable) {
                }
            }
        }
    }

    /** Absolute roots that require privileged/SAF access on Android 11+. */
    @JvmStatic
    fun privilegedRoots(): List<String> {
        val base = Environment.getExternalStorageDirectory()?.absolutePath ?: "/storage/emulated/0"
        return listOf(
            "$base/Android/data",
            "$base/Android/obb",
            "/sdcard/Android/data",
            "/sdcard/Android/obb",
            "/storage/self/primary/Android/data",
            "/storage/self/primary/Android/obb",
        )
    }

    @JvmStatic
    fun isPrivilegedPath(path: String?): Boolean {
        if (path.isNullOrEmpty()) return false
        val normalized = path.trimEnd('/')
        return privilegedRoots().any { normalized == it || normalized.startsWith("$it/") }
    }

    private fun isShizukuReady(): Boolean {
        val s = cachedStatus ?: return false
        return s.shizukuAuthorized && s.shizukuBound
    }

    @JvmStatic
    fun activeBackend(): BackendKind = cachedStatus?.activeBackend ?: BackendKind.SAF

    @JvmStatic
    fun lastFallbackReason(): String? = cachedStatus?.fallbackReason

    @JvmStatic
    fun status(): Status = cachedStatus ?: refresh(probeRoot = false)

    /**
     * True when [path] lies in `/Android/data` or `/Android/obb` and a privileged backend
     * (Shizuku or Root) is currently active for it.
     */
    @JvmStatic
    fun shouldUsePrivileged(path: String?): Boolean {
        if (!isPrivilegedPath(path)) return false
        return when (activeBackend()) {
            BackendKind.SHIZUKU, BackendKind.ROOT -> true
            else -> false
        }
    }

    @JvmStatic
    fun refreshAsync(probeRoot: Boolean) {
        refreshAsync(probeRoot, null)
    }

    @JvmStatic
    fun refreshAsync(probeRoot: Boolean, callback: ((Status) -> Unit)?) {
        if (refreshing) {
            callback?.let { cb ->
                mainHandler.post { cb(status()) }
            }
            return
        }
        refreshing = true
        Thread({
            try {
                val st = refresh(probeRoot)
                callback?.let { cb ->
                    mainHandler.post { cb(st) }
                }
            } finally {
                refreshing = false
            }
        }, "neko-priv-refresh").start()
    }

    /** Blocking probe of all channels; call from a background thread. */
    @JvmStatic
    @JvmOverloads
    fun refresh(probeRoot: Boolean = false): Status {
        val ctx = appContext
        val pm = ctx.packageManager

        var installed = false
        var provider = "未安装"
        var versionName: String? = null
        try {
            installed = packageInstalled(pm, SHIZUKU_PKG) || packageInstalled(pm, SHIZUKU_OLD_PKG)
            if (installed) {
                provider = "Shizuku"
                versionName = packageVersion(pm, SHIZUKU_PKG) ?: packageVersion(pm, SHIZUKU_OLD_PKG)
            }
            if (packageInstalled(pm, SUI_PKG)) {
                provider = if (installed) "Shizuku / Sui" else "Sui"
                if (versionName == null) versionName = packageVersion(pm, SUI_PKG)
            }
        } catch (_: Throwable) {
        }

        var running = false
        var authorized = false
        var serviceVersion = 0
        try {
            running = Shizuku.pingBinder()
            if (running) {
                serviceVersion = Shizuku.getVersion()
                authorized = Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
            }
        } catch (t: Throwable) {
            NekoLog.w(LogTag.PRIVILEGED, "Shizuku probe failed", t)
        }

        var bound = false
        if (running && authorized) {
            try {
                bound = shizukuBackend.value.ensureService(4000) != null
            } catch (t: Throwable) {
                NekoLog.w(LogTag.PRIVILEGED, "Shizuku bind failed", t)
            }
        }

        val rb = rootBackend.value
        var rootChecked = rb.isAvailable() || rb.uid() >= 0
        if (probeRoot || (rootPreviouslyVerified() && !rb.isAvailable())) {
            rb.probe()
            rootChecked = true
            if (rb.isAvailable()) {
                prefs().edit().putBoolean(PREF_ROOT_VERIFIED, true).apply()
            }
        }

        val desired = mode()
        val fallback: String?
        val active: BackendKind
        when (desired) {
            Mode.SAF -> {
                active = BackendKind.SAF
                fallback = null
            }
            Mode.SHIZUKU -> {
                if (running && authorized && bound) {
                    active = BackendKind.SHIZUKU
                    fallback = null
                } else if (rb.isAvailable()) {
                    active = BackendKind.ROOT
                    fallback =
                        "已选择 Shizuku，但" +
                            (if (!running) "服务未运行" else if (!authorized) "尚未授权" else "服务绑定失败") +
                            "，已降级为 Root"
                } else {
                    active = BackendKind.SAF
                    fallback =
                        "已选择 Shizuku，但" +
                            (if (!running) "服务未运行" else if (!authorized) "尚未授权" else "服务绑定失败") +
                            "，Root 不可用，已降级为 SAF"
                }
            }
            Mode.ROOT -> {
                if (rb.isAvailable()) {
                    active = BackendKind.ROOT
                    fallback = null
                } else {
                    active = BackendKind.SAF
                    fallback = "已选择 Root，但 su 不可用或被拒绝，已降级为 SAF"
                }
            }
            Mode.AUTO -> {
                if (running && authorized && bound) {
                    active = BackendKind.SHIZUKU
                    fallback = null
                } else if (rb.isAvailable()) {
                    active = BackendKind.ROOT
                    fallback =
                        when {
                            !running -> "Shizuku 未运行，已使用 Root"
                            !authorized -> "Shizuku 未授权，已使用 Root"
                            else -> "Shizuku 绑定失败，已使用 Root"
                        }
                } else {
                    active = BackendKind.SAF
                    fallback =
                        when {
                            !installed && !rootChecked -> "未检测到 Shizuku/Sui 与 Root，使用 SAF"
                            !running && !rootChecked -> "Shizuku/Sui 未运行、Root 未检测，使用 SAF"
                            !authorized && !rootChecked -> "Shizuku 未授权、Root 未检测，使用 SAF"
                            else -> "无可用特权通道，使用 SAF"
                        }
                }
            }
        }

        val perms = try {
            ctx.contentResolver.persistedUriPermissions ?: emptyList()
        } catch (t: Throwable) {
            emptyList()
        }
        val safCount = perms.count { it.isReadPermission || it.isWritePermission }
        val safAndroidData = perms.any { p ->
            val decoded = Uri.decode(p.uri.toString())
            decoded.contains("externalstorage.documents") &&
                (decoded.contains("Android/data", ignoreCase = true) ||
                    decoded.contains("Android/obb", ignoreCase = true))
        }

        val previous = cachedStatus
        val st =
            Status(
                mode = desired,
                activeBackend = active,
                fallbackReason = fallback,
                shizukuInstalled = installed,
                providerName = provider,
                shizukuVersion = versionName,
                shizukuServiceVersion = serviceVersion,
                shizukuRunning = running,
                shizukuAuthorized = authorized,
                shizukuBound = bound,
                rootAvailable = rb.isAvailable(),
                rootUid = rb.uid(),
                rootIdentity = rb.identity(),
                rootChecked = rootChecked,
                safGrantedCount = safCount,
                safAndroidDataGranted = safAndroidData,
            )
        cachedStatus = st

        try {
            prefs()
                .edit()
                .putString(PREF_LAST_BACKEND, active.name)
                .putString(PREF_LAST_REASON, fallback)
                .apply()
        } catch (_: Throwable) {
        }

        if (previous == null ||
            previous.activeBackend != st.activeBackend ||
            previous.fallbackReason != st.fallbackReason ||
            previous.shizukuAuthorized != st.shizukuAuthorized ||
            previous.shizukuRunning != st.shizukuRunning ||
            previous.rootAvailable != st.rootAvailable
        ) {
            NekoLog.i(
                LogTag.PRIVILEGED,
                "status active=${st.activeBackend} mode=${st.mode} shizuku(run=${st.shizukuRunning},auth=${st.shizukuAuthorized},bound=${st.shizukuBound}) root=${st.rootAvailable} reason=${st.fallbackReason ?: "-"}",
            )
        }
        notifyListeners()
        return st
    }

    private fun packageInstalled(pm: PackageManager, pkg: String): Boolean =
        try {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(pkg, 0)
            true
        } catch (t: Throwable) {
            false
        }

    private fun packageVersion(pm: PackageManager, pkg: String): String? =
        try {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(pkg, 0).versionName
        } catch (t: Throwable) {
            null
        }

    @JvmStatic
    fun requestShizukuPermission() {
        try {
            shizukuBackend.value.requestPermission(REQUEST_CODE_SHIZUKU)
        } catch (t: Throwable) {
            NekoLog.w(LogTag.PRIVILEGED, "requestShizukuPermission failed", t)
        }
    }

    @JvmStatic
    fun restartShizukuService() {
        try {
            shizukuBackend.value.restart()
        } catch (t: Throwable) {
            NekoLog.w(LogTag.PRIVILEGED, "restartShizukuService failed", t)
        }
        refreshAsync(probeRoot = false)
    }

    @JvmStatic
    fun testRoot(): Boolean {
        val ok = rootBackend.value.probe()
        if (ok) {
            try {
                prefs().edit().putBoolean(PREF_ROOT_VERIFIED, true).apply()
            } catch (_: Throwable) {
            }
        }
        refresh(probeRoot = false)
        return ok
    }

    private fun backend(): PrivilegedBackend? {
        return when (activeBackend()) {
            BackendKind.SHIZUKU -> shizukuBackend.value
            BackendKind.ROOT -> rootBackend.value
            else -> null
        }
    }

    @JvmStatic
    fun list(path: String): List<PrivilegedEntry>? {
        val b = backend() ?: return null
        val result = b.list(path)
        if (result == null) {
            NekoLog.w(LogTag.PRIVILEGED, "list failed via ${b.kind}: $path")
        }
        return result
    }

    @JvmStatic
    fun stat(path: String): PrivilegedEntry? = backend()?.stat(path)

    @JvmStatic
    fun exists(path: String): Boolean = backend()?.exists(path) ?: false

    @JvmStatic
    fun isDirectory(path: String): Boolean = backend()?.isDirectory(path) ?: false

    @JvmStatic
    fun length(path: String): Long = backend()?.length(path) ?: 0L

    @JvmStatic
    fun lastModified(path: String): Long = backend()?.lastModified(path) ?: 0L

    @JvmStatic
    fun mkdirs(path: String): Boolean = backend()?.mkdirs(path) ?: false

    @JvmStatic
    fun createFile(path: String): Boolean = backend()?.createFile(path) ?: false

    @JvmStatic
    fun delete(path: String): Boolean {
        val b = backend() ?: return false
        val ok = b.delete(path)
        NekoLog.i(LogTag.PRIVILEGED, "delete via ${b.kind} ok=$ok path=$path")
        return ok
    }

    @JvmStatic
    fun rename(src: String, dst: String): Boolean {
        val b = backend() ?: return false
        val ok = b.rename(src, dst)
        NekoLog.i(LogTag.PRIVILEGED, "rename via ${b.kind} ok=$ok")
        return ok
    }

    @JvmStatic
    fun setLastModified(path: String, time: Long): Boolean =
        backend()?.setLastModified(path, time) ?: false

    @JvmStatic
    fun openRead(path: String): InputStream? = backend()?.openRead(path)

    @JvmStatic
    fun openWrite(path: String, append: Boolean): OutputStream? =
        backend()?.openWrite(path, append)

    @JvmStatic
    fun copy(src: String, dst: String): Boolean = backend()?.copy(src, dst) ?: false

    /** Copies a privileged file into the app cache so built-in viewers can open it. */
    @JvmStatic
    fun copyToCache(context: Context, path: String): File? {
        val b = backend() ?: return null
        val outDir = File(context.cacheDir, "privileged_preview")
        outDir.mkdirs()
        val dest = File(outDir, File(path).name)
        return try {
            if (b is ShizukuBackend) {
                if (b.copyToCache(path, dest)) dest else null
            } else {
                b.openRead(path)?.use { input ->
                    dest.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
                }
                if (dest.exists() && dest.length() >= 0) dest else null
            }
        } catch (t: Throwable) {
            NekoLog.w(LogTag.PRIVILEGED, "copyToCache failed: ${t.message}")
            null
        }
    }

    /** Builds a short status line for logs. */
    @JvmStatic
    fun describeForLog(chinese: Boolean): String {
        val st = status()
        return if (chinese) {
            "模式=${st.mode} 当前后端=${st.activeBackend}" +
                (st.fallbackReason?.let { " 原因=$it" } ?: "") +
                " Shizuku=${st.providerName}(${st.shizukuVersion ?: "-"},运行=${st.shizukuRunning},授权=${st.shizukuAuthorized})" +
                " Root=${if (st.rootAvailable) "可用(uid=${st.rootUid})" else "不可用"}" +
                " SAF=已授权${st.safGrantedCount}项"
        } else {
            "mode=${st.mode} backend=${st.activeBackend}" +
                (st.fallbackReason?.let { " reason=$it" } ?: "") +
                " shizuku=${st.providerName}(${st.shizukuVersion ?: "-"},running=${st.shizukuRunning},authorized=${st.shizukuAuthorized})" +
                " root=${if (st.rootAvailable) "available(uid=${st.rootUid})" else "unavailable"}" +
                " saf=granted:${st.safGrantedCount}"
        }
    }
}
