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
import java.io.InputStream
import java.io.OutputStream

/** Unified privileged file operation backend (Shizuku/Sui, Root, or SAF fallback status). */
interface PrivilegedBackend {
    val kind: PrivilegedAccessManager.BackendKind

    fun isAvailable(): Boolean

    fun list(path: String): List<PrivilegedEntry>?

    fun stat(path: String): PrivilegedEntry?

    fun exists(path: String): Boolean

    fun isDirectory(path: String): Boolean

    fun length(path: String): Long

    fun lastModified(path: String): Long

    fun mkdirs(path: String): Boolean

    fun createFile(path: String): Boolean

    fun delete(path: String): Boolean

    fun rename(src: String, dst: String): Boolean

    fun setLastModified(path: String, time: Long): Boolean

    fun openRead(path: String): InputStream?

    fun openWrite(path: String, append: Boolean): OutputStream?

    fun copy(src: String, dst: String): Boolean
}
