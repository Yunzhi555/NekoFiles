/*
 * Copyright (C) 2014-2026 NekoFiles contributors.
 * This file is part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
 */
package com.amaze.filemanager.ui.cleanup

import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.Locale

enum class CleanupKind { JUNK_FILES, JUNK_FOLDERS, DUPLICATE_COPIES, EMPTY_FOLDERS, INSTALLERS }

data class CleanupGroup(val kind: CleanupKind, val files: List<File>, val totalBytes: Long)

/**
 * Scans a storage root and produces user-reviewable cleanup suggestions: temporary/junk files,
 * cache-like folders, extra duplicate copies (keeping one), empty folders and leftover installers.
 */
object CleanupAdvisor {
    private val JUNK_DIR_NAMES =
        setOf("cache", ".cache", "thumbnails", ".thumbnails", "temp", "tmp", ".tmp", "logs", ".trash")
    private val JUNK_EXTENSIONS = setOf("tmp", "temp", "log", "bak", "cache", "part", "crdownload")
    private val INSTALLER_EXTENSIONS = setOf("apk", "apks", "xapk", "apkm", "obb")

    fun scan(root: File): List<CleanupGroup> {
        if (!root.isDirectory) return emptyList()
        val junkFiles = ArrayList<File>()
        val junkDirs = ArrayList<File>()
        val emptyDirs = ArrayList<File>()
        val installers = ArrayList<File>()
        val bySize = HashMap<Long, MutableList<File>>()
        val visited = HashSet<String>()
        val stack = ArrayDeque<File>()
        stack.add(root)
        var scanned = 0
        while (stack.isNotEmpty() && scanned < MAX_FILES) {
            val dir = stack.removeLast()
            val path = try {
                dir.canonicalPath
            } catch (e: Exception) {
                dir.absolutePath
            }
            if (!dir.isDirectory || !visited.add(path)) continue
            val children =
                try {
                    dir.listFiles()
                } catch (e: Exception) {
                    null
                } ?: continue
            if (children.isEmpty()) {
                if (dir != root) emptyDirs.add(dir)
                continue
            }
            for (child in children) {
                scanned++
                if (scanned >= MAX_FILES) break
                val lower = child.name.lowercase(Locale.US)
                if (child.isDirectory) {
                    if (lower in JUNK_DIR_NAMES) {
                        junkDirs.add(child)
                    } else if (!lower.startsWith(".")) {
                        stack.add(child)
                    } else if (lower != "android") {
                        stack.add(child)
                    }
                } else if (child.isFile) {
                    val len = child.length()
                    val ext = lower.substringAfterLast('.', "")
                    when {
                        len == 0L -> junkFiles.add(child)
                        ext in JUNK_EXTENSIONS -> junkFiles.add(child)
                        ext in INSTALLER_EXTENSIONS -> installers.add(child)
                        len >= MIN_DUPLICATE_SIZE ->
                            bySize.getOrPut(len) { ArrayList() }.add(child)
                    }
                }
            }
        }

        val duplicateExtras = ArrayList<File>()
        for (candidates in bySize.values) {
            if (candidates.size < 2) continue
            val byHash = HashMap<String, MutableList<File>>()
            for (file in candidates) {
                val hash = quickHash(file) ?: continue
                byHash.getOrPut(hash) { ArrayList() }.add(file)
            }
            for (group in byHash.values) {
                if (group.size < 2) continue
                // Prefer keeping the copy closest to the root (the "original"), then the shorter
                // path, and only then fall back to alphabetical order for a stable result.
                val sorted =
                    group.sortedWith(
                        compareBy<File> { depthOf(it) }
                            .thenBy { it.absolutePath.length }
                            .thenBy { it.absolutePath },
                    )
                // Keep the first copy and suggest removing the rest.
                duplicateExtras.addAll(sorted.drop(1))
            }
        }

        val groups = ArrayList<CleanupGroup>()
        if (junkFiles.isNotEmpty()) {
            groups.add(CleanupGroup(CleanupKind.JUNK_FILES, junkFiles, junkFiles.sumOf { it.length() }))
        }
        if (junkDirs.isNotEmpty()) {
            groups.add(
                CleanupGroup(
                    CleanupKind.JUNK_FOLDERS,
                    junkDirs,
                    junkDirs.sumOf { dirSize(it) },
                ),
            )
        }
        if (duplicateExtras.isNotEmpty()) {
            groups.add(
                CleanupGroup(
                    CleanupKind.DUPLICATE_COPIES,
                    duplicateExtras,
                    duplicateExtras.sumOf { it.length() },
                ),
            )
        }
        if (installers.isNotEmpty()) {
            groups.add(
                CleanupGroup(
                    CleanupKind.INSTALLERS,
                    installers,
                    installers.sumOf { it.length() },
                ),
            )
        }
        if (emptyDirs.isNotEmpty()) {
            groups.add(CleanupGroup(CleanupKind.EMPTY_FOLDERS, emptyDirs, 0L))
        }
        return groups.sortedByDescending { it.totalBytes }
    }

    fun dirSize(dir: File): Long {
        var total = 0L
        try {
            dir.listFiles()?.forEach { child ->
                total +=
                    if (child.isDirectory) dirSize(child)
                    else try {
                        child.length()
                    } catch (e: Exception) {
                        0L
                    }
            }
        } catch (e: Exception) {
            // ignore unreadable folder
        }
        return total
    }

    private fun quickHash(file: File): String? {
        return try {
            if (!file.isFile) return null
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            FileInputStream(file).use { input ->
                val first = input.read(buffer)
                if (first > 0) digest.update(buffer, 0, first)
                val length = file.length()
                if (length > 128L * 1024) {
                    try {
                        input.channel.position(length - 64L * 1024)
                        val last = input.read(buffer)
                        if (last > 0) digest.update(buffer, 0, last)
                    } catch (_: Exception) {
                        // prefix-only fingerprint
                    }
                }
            }
            digest.digest().joinToString("") { byte -> "%02x".format(byte) }
        } catch (e: Exception) {
            null
        }
    }

    private fun depthOf(file: File): Int {
        var depth = 0
        var current: File? = file
        while (current != null) {
            depth++
            current = current.parentFile
        }
        return depth
    }

    private const val MIN_DUPLICATE_SIZE = 1024L
    private const val MAX_FILES = 120_000
}
