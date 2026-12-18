/*
 * Copyright (C) 2014-2026 NekoFiles contributors.
 * This file is part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
 */
package com.amaze.filemanager.ui.dualpanel

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/** Pure file operations used by the dual-pane browser (kept free of Android types for testing). */
object DualPaneOps {
    /** Returns a non-existing target file in [destDir], appending " (n)" when the name is taken. */
    fun uniqueTarget(destDir: File, name: String): File {
        val direct = File(destDir, name)
        if (!direct.exists()) return direct
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var index = 1
        while (true) {
            val candidate = File(destDir, "$base ($index)$ext")
            if (!candidate.exists()) return candidate
            index++
        }
    }

    /** True when [child] is [parent] itself or lives somewhere below it. */
    fun isInside(child: File, parent: File): Boolean {
        val childPath =
            try {
                child.canonicalPath
            } catch (_: Exception) {
                child.absolutePath
            }
        val parentPath =
            try {
                parent.canonicalPath
            } catch (_: Exception) {
                parent.absolutePath
            }
        return childPath == parentPath || childPath.startsWith(parentPath + File.separator)
    }

    fun copyRecursive(src: File, dest: File): Boolean {
        return try {
            if (src.isDirectory) {
                if (!dest.exists() && !dest.mkdirs()) return false
                val children = src.listFiles() ?: return true
                for (child in children) {
                    if (!copyRecursive(child, File(dest, child.name))) return false
                }
                true
            } else {
                dest.parentFile?.mkdirs()
                FileInputStream(src).use { input ->
                    FileOutputStream(dest).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                        }
                    }
                }
                try {
                    dest.setLastModified(src.lastModified())
                } catch (_: Exception) {
                    // ignore timestamp failures
                }
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    /** Copies [src] into [destDir] without overwriting; returns the created target or null. */
    fun copyInto(src: File, destDir: File): File? {
        if (src.isDirectory && isInside(destDir, src)) return null
        val target = uniqueTarget(destDir, src.name)
        return if (copyRecursive(src, target)) target else null
    }

    /** Moves [src] into [destDir] (rename when possible, copy + delete across volumes). */
    fun moveInto(src: File, destDir: File): File? {
        if (src.isDirectory && isInside(destDir, src)) return null
        val target = uniqueTarget(destDir, src.name)
        if (src.renameTo(target)) return target
        if (!copyRecursive(src, target)) return null
        return if (deleteRecursive(src)) target else null
    }

    fun deleteRecursive(file: File): Boolean {
        return try {
            if (file.isDirectory) {
                file.listFiles()?.forEach { child ->
                    if (!deleteRecursive(child)) return false
                }
            }
            !file.exists() || file.delete()
        } catch (_: Exception) {
            false
        }
    }
}
