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
package com.neko.files.privileged

import android.content.Context
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Runs in the Shizuku/Sui UserService process (adb shell uid or root uid). Must be public and have
 * a public constructor taking [Context]; Shizuku instantiates it reflectively inside the remote
 * process.
 */
class ShizukuUserService(context: Context) : INekoPrivilegedService.Stub() {

    @Suppress("unused")
    private val appContext: Context = context.applicationContext

    override fun getIdentity(): String {
        val uid = android.os.Process.myUid()
        val name = try {
            val out = ProcessBuilder("id").redirectErrorStream(true).start().inputStream.bufferedReader().readText().trim()
            out
        } catch (t: Throwable) {
            "uid=$uid"
        }
        return name
    }

    private fun encode(file: File): String {
        val perm = buildString {
            append(if (file.isDirectory) 'd' else '-')
            append(if (file.canRead()) 'r' else '-')
            append(if (file.canWrite()) 'w' else '-')
            append(if (file.canExecute()) 'x' else '-')
        }
        val mtime = if (file.exists()) file.lastModified() else 0L
        val size = if (file.isDirectory) 0L else file.length()
        return listOf(file.name, size.toString(), mtime.toString(), if (file.isDirectory) "1" else "0", perm)
            .joinToString("\u0000")
    }

    override fun list(path: String): Array<String>? {
        return try {
            val dir = File(path)
            if (!dir.exists() || !dir.isDirectory) return null
            val children = dir.listFiles() ?: return emptyArray()
            children.map { encode(it) }.toTypedArray()
        } catch (t: Throwable) {
            null
        }
    }

    override fun stat(path: String): Array<String>? {
        return try {
            val file = File(path)
            if (!file.exists()) return null
            arrayOf(encode(file))
        } catch (t: Throwable) {
            null
        }
    }

    override fun exists(path: String): Boolean = try {
        File(path).exists()
    } catch (t: Throwable) {
        false
    }

    override fun isDirectory(path: String): Boolean = try {
        File(path).isDirectory
    } catch (t: Throwable) {
        false
    }

    override fun length(path: String): Long = try {
        val f = File(path)
        if (f.isDirectory) 0L else f.length()
    } catch (t: Throwable) {
        0L
    }

    override fun lastModified(path: String): Long = try {
        File(path).lastModified()
    } catch (t: Throwable) {
        0L
    }

    override fun mkdirs(path: String): Boolean = try {
        val f = File(path)
        f.exists() || f.mkdirs()
    } catch (t: Throwable) {
        false
    }

    override fun createFile(path: String): Boolean = try {
        val f = File(path)
        f.exists() || f.createNewFile()
    } catch (t: Throwable) {
        false
    }

    override fun delete(path: String): Boolean = try {
        val f = File(path)
        if (!f.exists()) true else f.deleteRecursively()
    } catch (t: Throwable) {
        false
    }

    override fun rename(src: String, dst: String): Boolean = try {
        val from = File(src)
        val to = File(dst)
        if (to.exists()) to.deleteRecursively()
        from.renameTo(to)
    } catch (t: Throwable) {
        false
    }

    override fun setLastModified(path: String, time: Long): Boolean = try {
        File(path).setLastModified(time)
    } catch (t: Throwable) {
        false
    }

    override fun openRead(path: String): ParcelFileDescriptor? {
        return try {
            ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_ONLY)
        } catch (t: Throwable) {
            null
        }
    }

    override fun openWrite(path: String, append: Boolean): ParcelFileDescriptor? {
        return try {
            val file = File(path)
            file.parentFile?.let { if (!it.exists()) it.mkdirs() }
            var mode =
                ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_WRITE_ONLY
            mode = mode or
                if (append) ParcelFileDescriptor.MODE_APPEND
                else ParcelFileDescriptor.MODE_TRUNCATE
            ParcelFileDescriptor.open(file, mode)
        } catch (t: Throwable) {
            null
        }
    }

    override fun copy(src: String, dst: String): Boolean {
        return try {
            val from = File(src)
            val to = File(dst)
            if (from.isDirectory) {
                to.mkdirs()
                from.listFiles()?.forEach { child ->
                    if (!copy(child.absolutePath, File(to, child.name).absolutePath)) return false
                }
                true
            } else {
                to.parentFile?.let { if (!it.exists()) it.mkdirs() }
                FileInputStream(from).use { input ->
                    FileOutputStream(to).use { output ->
                        input.copyTo(output, 64 * 1024)
                    }
                }
                true
            }
        } catch (t: Throwable) {
            false
        }
    }

    override fun chmod(path: String, mode: Int): Boolean {
        return try {
            val p = ProcessBuilder("chmod", Integer.toString(mode, 8), path)
                .redirectErrorStream(true)
                .start()
            p.waitFor() == 0
        } catch (t: Throwable) {
            false
        }
    }
}
