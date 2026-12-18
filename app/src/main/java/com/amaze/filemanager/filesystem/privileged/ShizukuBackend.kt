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

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.Looper
import com.amaze.filemanager.BuildConfig
import com.amaze.filemanager.logging.LogTag
import com.amaze.filemanager.logging.NekoLog
import com.neko.files.privileged.INekoPrivilegedService
import com.neko.files.privileged.ShizukuUserService
import rikka.shizuku.Shizuku
import java.io.File
import java.io.FilterInputStream
import java.io.FilterOutputStream
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Privileged backend backed by a Shizuku/Sui AIDL UserService. The user service runs with shell
 * (adb) or root uid depending on how Shizuku/Sui was started, and performs file operations on
 * behalf of this app.
 */
class ShizukuBackend(private val appContext: Context) : PrivilegedBackend {

    override val kind: PrivilegedAccessManager.BackendKind =
        PrivilegedAccessManager.BackendKind.SHIZUKU

    @Volatile private var service: INekoPrivilegedService? = null
    @Volatile private var binding = false
    @Volatile private var lastBindError: String? = null
    @Volatile private var bindLatch: CountDownLatch? = null
    private val lock = Any()

    private val connection =
        object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                val svc = try {
                    INekoPrivilegedService.Stub.asInterface(binder)
                } catch (t: Throwable) {
                    null
                }
                service = svc
                binding = false
                lastBindError = if (svc == null) "binder 无效" else null
                if (svc != null) {
                    NekoLog.i(LogTag.PRIVILEGED, "Shizuku UserService connected")
                }
                bindLatch?.countDown()
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                service = null
                binding = false
                lastBindError = "服务已断开"
                NekoLog.w(LogTag.PRIVILEGED, "Shizuku UserService disconnected")
            }
        }

    private fun buildArgs(): Shizuku.UserServiceArgs {
        return Shizuku.UserServiceArgs(
                ComponentName(appContext.packageName, ShizukuUserService::class.java.name)
            )
            .daemon(false)
            .processNameSuffix("priv")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }

    /** True if Shizuku binder is alive and this app has been granted permission. */
    override fun isAvailable(): Boolean {
        return try {
            Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (t: Throwable) {
            false
        }
    }

    fun lastError(): String? = lastBindError

    /** Requests Shizuku permission; result is delivered through Shizuku's permission listener. */
    fun requestPermission(requestCode: Int) {
        try {
            Shizuku.requestPermission(requestCode)
        } catch (t: Throwable) {
            NekoLog.w(LogTag.PRIVILEGED, "requestPermission failed", t)
        }
    }

    /** Forces the remote user service to be killed and re-bound. */
    fun restart() {
        synchronized(lock) {
            val reject = true
            try {
                Shizuku.unbindUserService(buildArgs(), connection, reject)
            } catch (t: Throwable) {
                NekoLog.w(LogTag.PRIVILEGED, "unbindUserService failed", t)
            }
            service = null
            binding = false
            bindLatch = null
        }
        NekoLog.i(LogTag.PRIVILEGED, "Shizuku UserService restart requested")
    }

    /**
     * Returns the bound service, binding if needed. Never blocks the main thread (returns null and
     * starts an async bind instead) to avoid deadlocking on the ServiceConnection callback.
     */
    fun ensureService(timeoutMs: Long = 5000): INekoPrivilegedService? {
        service?.let {
            try {
                if (it.asBinder().isBinderAlive) return it
            } catch (_: Throwable) {
            }
            service = null
        }
        if (!isAvailable()) {
            lastBindError = if (!Shizuku.pingBinder()) "Shizuku 服务未运行" else "尚未授权 Shizuku"
            return null
        }
        val latch: CountDownLatch
        synchronized(lock) {
            service?.let {
                try {
                    if (it.asBinder().isBinderAlive) return it
                } catch (_: Throwable) {
                }
            }
            if (binding && bindLatch != null) {
                latch = bindLatch!!
            } else {
                latch = CountDownLatch(1)
                bindLatch = latch
                binding = true
                try {
                    Shizuku.bindUserService(buildArgs(), connection)
                } catch (t: Throwable) {
                    binding = false
                    bindLatch = null
                    lastBindError = "绑定失败: ${t.message}"
                    NekoLog.w(LogTag.PRIVILEGED, "bindUserService failed", t)
                    latch.countDown()
                    return null
                }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            // Callback is delivered on the main looper; never block it.
            return null
        }
        return try {
            latch.await(timeoutMs, TimeUnit.MILLISECONDS)
            service
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        }
    }

    private fun decode(raw: String): PrivilegedEntry? {
        val parts = raw.split('\u0000')
        if (parts.size < 5) return null
        val name = parts[0]
        val size = parts[1].toLongOrNull() ?: 0L
        val mtime = parts[2].toLongOrNull() ?: 0L
        val isDir = parts[3] == "1"
        val perm = parts[4]
        return PrivilegedEntry("", name, size, mtime, isDir, perm)
    }

    private inline fun <T> call(default: T, block: (INekoPrivilegedService) -> T): T {
        val svc = ensureService() ?: return default
        return try {
            block(svc)
        } catch (t: Throwable) {
            NekoLog.w(LogTag.PRIVILEGED, "Shizuku call failed: ${t.message}")
            // Dead binder: drop the cached service so the next call re-binds.
            if (t is android.os.RemoteException || t is android.os.DeadObjectException) {
                service = null
            }
            default
        }
    }

    override fun list(path: String): List<PrivilegedEntry>? {
        return call(null as List<PrivilegedEntry>?) { svc ->
            val raw = svc.list(path) ?: return@call null
            val parent = File(path)
            raw.mapNotNull { line ->
                decode(line)?.let { e ->
                    e.copy(path = File(parent, e.name).absolutePath)
                }
            }
        }
    }

    override fun stat(path: String): PrivilegedEntry? {
        return call(null as PrivilegedEntry?) { svc ->
            val raw = svc.stat(path) ?: return@call null
            raw.firstOrNull()?.let { line ->
                decode(line)?.copy(path = path)
            }
        }
    }

    override fun exists(path: String): Boolean = call(false) { it.exists(path) }

    override fun isDirectory(path: String): Boolean = call(false) { it.isDirectory(path) }

    override fun length(path: String): Long = call(0L) { it.length(path) }

    override fun lastModified(path: String): Long = call(0L) { it.lastModified(path) }

    override fun mkdirs(path: String): Boolean = call(false) { it.mkdirs(path) }

    override fun createFile(path: String): Boolean = call(false) { it.createFile(path) }

    override fun delete(path: String): Boolean = call(false) { it.delete(path) }

    override fun rename(src: String, dst: String): Boolean = call(false) { it.rename(src, dst) }

    override fun setLastModified(path: String, time: Long): Boolean =
        call(false) { it.setLastModified(path, time) }

    override fun openRead(path: String): InputStream? {
        return call(null as InputStream?) { svc ->
            val pfd = svc.openRead(path) ?: return@call null
            // The remote process owns the fd table entry; dup it for the local process.
            val local = try {
                pfd.dup()
            } finally {
                try {
                    pfd.close()
                } catch (_: Throwable) {
                }
            }
            FileInputStream(local.fileDescriptor)
        }
    }

    override fun openWrite(path: String, append: Boolean): OutputStream? {
        return call(null as OutputStream?) { svc ->
            val pfd = svc.openWrite(path, append) ?: return@call null
            val local = try {
                pfd.dup()
            } finally {
                try {
                    pfd.close()
                } catch (_: Throwable) {
                }
            }
            FileOutputStream(local.fileDescriptor)
        }
    }

    override fun copy(src: String, dst: String): Boolean = call(false) { it.copy(src, dst) }

    fun copyToCache(src: String, dest: File): Boolean {
        return try {
            openRead(src)?.use { input ->
                dest.parentFile?.mkdirs()
                FileOutputStream(dest).use { output -> input.copyTo(output, 64 * 1024) }
            } != null
        } catch (t: Throwable) {
            NekoLog.w(LogTag.PRIVILEGED, "copyToCache failed: ${t.message}")
            false
        }
    }
}
