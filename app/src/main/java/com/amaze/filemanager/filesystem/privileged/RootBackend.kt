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
import android.os.Looper
import com.amaze.filemanager.logging.LogTag
import com.amaze.filemanager.logging.NekoLog
import com.topjohnwu.superuser.Shell
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.FilterOutputStream
import java.io.InputStream
import java.io.OutputStream

/**
 * Privileged backend backed by `su` (libsu). File operations are executed through the root shell;
 * streams are bridged through temporary files in the app cache directory so that random access
 * readers (media players, PDF renderer, zip encoder) can work unchanged.
 */
class RootBackend(private val appContext: Context) : PrivilegedBackend {

    override val kind: PrivilegedAccessManager.BackendKind =
        PrivilegedAccessManager.BackendKind.ROOT

    @Volatile private var available: Boolean = false
    @Volatile private var uid: Int = -1
    @Volatile private var identity: String? = null
    @Volatile private var lastShellError: String? = null

    fun lastError(): String? = lastShellError

    override fun isAvailable(): Boolean = available

    fun uid(): Int = uid
    fun identity(): String? = identity

    /** Blocking probe; call from a background thread. */
    fun probe(): Boolean {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            // Probe must run off the main thread; use the last known value.
            return available
        }
        return try {
            val result = Shell.su("id -u").exec()
            if (result.isSuccess) {
                val first = result.out.firstOrNull()?.trim()
                uid = first?.toIntOrNull() ?: -1
                available = uid >= 0
                identity = Shell.su("id").exec().out.firstOrNull()?.trim()
                lastShellError = null
                NekoLog.i(LogTag.PRIVILEGED, "root probe ok uid=$uid")
            } else {
                available = false
                uid = -1
                lastShellError = "Root 不可用（su 被拒绝或未授权）"
                NekoLog.w(LogTag.PRIVILEGED, "root probe failed")
            }
            available
        } catch (t: Throwable) {
            available = false
            uid = -1
            lastShellError = "Root 探测异常: ${t.message}"
            NekoLog.w(LogTag.PRIVILEGED, "root probe threw", t)
            false
        }
    }

    private fun shellReady(): Boolean = available && uid >= 0

    private fun quote(s: String): String = "'" + s.replace("'", "'\\''") + "'"

    private fun run(cmd: String): Shell.Result? {
        if (!shellReady()) return null
        return try {
            val r = Shell.su(cmd).exec()
            r
        } catch (t: Throwable) {
            NekoLog.w(LogTag.PRIVILEGED, "root command failed: $cmd", t)
            lastShellError = t.message
            null
        }
    }

    private fun runOk(cmd: String): Boolean = run(cmd)?.isSuccess == true

    override fun list(path: String): List<PrivilegedEntry>? {
        if (!shellReady()) return null
        val q = quote(path)
        val result = run("stat -c '%A\t%s\t%Y\t%n' -- $q/* $q/.[!.]* $q/..?* 2>/dev/null") ?: return null
        val entries = ArrayList<PrivilegedEntry>()
        for (line in result.out) {
            val parts = line.split('\t')
            if (parts.size < 4) continue
            val perm = parts[0]
            val size = parts[1].toLongOrNull() ?: 0L
            val mtime = (parts[2].toLongOrNull() ?: 0L) * 1000
            val fullPath = parts.subList(3, parts.size).joinToString("\t")
            val isDir = perm.startsWith("d")
            val name = File(fullPath).name
            if (name.isEmpty() || name == "." || name == "..") continue
            entries.add(
                PrivilegedEntry(
                    path = fullPath,
                    name = name,
                    size = if (isDir) 0L else size,
                    lastModified = mtime,
                    isDirectory = isDir,
                    permission = perm,
                )
            )
        }
        return entries
    }

    override fun stat(path: String): PrivilegedEntry? {
        if (!shellReady()) return null
        val result = run("stat -c '%A\t%s\t%Y' -- ${quote(path)}") ?: return null
        val line = result.out.firstOrNull() ?: return null
        val parts = line.split('\t')
        if (parts.size < 3) return null
        val perm = parts[0]
        val isDir = perm.startsWith("d")
        return PrivilegedEntry(
            path = path,
            name = File(path).name,
            size = if (isDir) 0L else (parts[1].toLongOrNull() ?: 0L),
            lastModified = (parts[2].toLongOrNull() ?: 0L) * 1000,
            isDirectory = isDir,
            permission = perm,
        )
    }

    override fun exists(path: String): Boolean {
        val r = run("test -e ${quote(path)} && echo 1") ?: return false
        return r.out.firstOrNull() == "1"
    }

    override fun isDirectory(path: String): Boolean =
        run("test -d ${quote(path)} && echo 1").let { it?.out?.firstOrNull() == "1" }

    override fun length(path: String): Long {
        val r = run("stat -c '%s' -- ${quote(path)}") ?: return 0L
        return r.out.firstOrNull()?.trim()?.toLongOrNull() ?: 0L
    }

    override fun lastModified(path: String): Long {
        val r = run("stat -c '%Y' -- ${quote(path)}") ?: return 0L
        return (r.out.firstOrNull()?.trim()?.toLongOrNull() ?: 0L) * 1000
    }

    override fun mkdirs(path: String): Boolean = runOk("mkdir -p -- ${quote(path)}")

    override fun createFile(path: String): Boolean =
        runOk("mkdir -p -- ${quote(File(path).parent ?: "/")} && touch -- ${quote(path)}")

    override fun delete(path: String): Boolean = runOk("rm -rf -- ${quote(path)}")

    override fun rename(src: String, dst: String): Boolean {
        val parent = File(dst).parent
        val prefix = if (parent != null) "mkdir -p -- ${quote(parent)} && " else ""
        return runOk("${prefix}mv -f -- ${quote(src)} ${quote(dst)}")
    }

    override fun setLastModified(path: String, time: Long): Boolean =
        runOk("touch -m -d @${time / 1000} -- ${quote(path)}")

    private fun appUid(): Int = android.os.Process.myUid()

    override fun openRead(path: String): InputStream? {
        if (!shellReady()) return null
        val tmp = File(appContext.cacheDir, ".priv_read_${System.nanoTime()}")
        val cmd =
            "cat -- ${quote(path)} > ${quote(tmp.absolutePath)} && chown ${appUid()}.${appUid()} ${quote(tmp.absolutePath)} && chmod 0600 ${quote(tmp.absolutePath)}"
        if (!runOk(cmd)) {
            tmp.delete()
            return null
        }
        return object : FileInputStream(tmp) {
            override fun close() {
                try {
                    super.close()
                } finally {
                    tmp.delete()
                }
            }
        }
    }

    override fun openWrite(path: String, append: Boolean): OutputStream? {
        if (!shellReady()) return null
        val tmp = File(appContext.cacheDir, ".priv_write_${System.nanoTime()}")
        tmp.delete()
        val out = try {
            FileOutputStream(tmp)
        } catch (t: Throwable) {
            return null
        }
        return object : FilterOutputStream(out) {
            private var closed = false

            override fun close() {
                if (closed) return
                closed = true
                try {
                    super.close()
                } catch (_: Throwable) {
                }
                val op = if (append) ">>" else ">"
                val dst = quote(path)
                val src = quote(tmp.absolutePath)
                val parent = File(path).parent
                val prefix = if (parent != null) "mkdir -p -- ${quote(parent)} && " else ""
                val ok =
                    runOk(
                        "${prefix}cat $src $op $dst && chown ${appUid()}.${appUid()} $dst && chmod 0644 $dst"
                    )
                tmp.delete()
                if (!ok) {
                    NekoLog.w(LogTag.PRIVILEGED, "root write bridge failed for $path")
                }
            }
        }
    }

    override fun copy(src: String, dst: String): Boolean {
        val parent = File(dst).parent
        val prefix = if (parent != null) "mkdir -p -- ${quote(parent)} && " else ""
        return runOk("${prefix}cp -rf -- ${quote(src)} ${quote(dst)}")
    }
}
