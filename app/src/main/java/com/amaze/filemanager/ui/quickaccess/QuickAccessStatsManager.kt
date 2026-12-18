/*
 * Copyright (C) 2014-2026 Arpit Khurana <arpitkh96@gmail.com>, Vishal Nehra <vishalmeham2@gmail.com>,
 * Emmanuel Messulam<emmanuelbendavid@gmail.com>, Raymond Lai <airwave209gt at gmail.com> and Contributors.
 *
 * This file is part of NekoFiles (based on Amaze File Manager).
 *
 * NekoFiles is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * NekoFiles is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package com.amaze.filemanager.ui.quickaccess

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

data class RecentFile(
    val path: String,
    val name: String,
    val size: Long,
    val lastModified: Long,
)

/**
 * Background, in-memory cached statistics (size + file count) for shortcut folders.
 * Scans are serialised on a single worker so opening the home page never blocks the UI thread.
 */
class QuickAccessStatsManager(private val context: Context) {
    private data class CacheEntry(val stats: QuickStats, val timestamp: Long)

    private val executor = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private val cache = HashMap<String, CacheEntry>()
    private val pending = HashSet<String>()
    private val listeners = HashMap<String, MutableList<(QuickStats) -> Unit>>()

    @Volatile private var stopped = false

    fun request(
        key: String,
        maxAgeMs: Long,
        force: Boolean,
        compute: () -> QuickStats,
        callback: (QuickStats) -> Unit,
    ) {
        if (stopped) return
        val cached = synchronized(this) { cache[key] }
        if (cached != null) {
            callback(cached.stats)
            if (!force && System.currentTimeMillis() - cached.timestamp < maxAgeMs) return
        }
        val start: Boolean
        synchronized(this) {
            listeners.getOrPut(key) { ArrayList() }.add(callback)
            start = pending.add(key)
        }
        if (!start) return
        executor.execute {
            val result =
                try {
                    compute()
                } catch (_: Throwable) {
                    QuickStats.ERROR
                }
            val callbacks: List<(QuickStats) -> Unit>
            synchronized(this) {
                pending.remove(key)
                cache[key] = CacheEntry(result, System.currentTimeMillis())
                callbacks = listeners.remove(key) ?: emptyList()
            }
            if (!stopped) {
                handler.post { callbacks.forEach { it(result) } }
            }
        }
    }

    fun invalidate(key: String? = null) {
        synchronized(this) {
            if (key == null) cache.clear() else cache.remove(key)
        }
    }

    fun shutdown() {
        stopped = true
        handler.removeCallbacksAndMessages(null)
        executor.shutdownNow()
        synchronized(this) {
            listeners.clear()
            pending.clear()
        }
    }

    companion object {
        fun scanDirectory(dir: File, extensions: Set<String>? = null): QuickStats {
            if (!dir.exists() || !dir.isDirectory) return QuickStats(0L, 0)
            if (!dir.canRead()) return QuickStats.ERROR
            var count = 0L
            var bytes = 0L
            val stack = ArrayDeque<File>()
            stack.add(dir)
            try {
                while (stack.isNotEmpty()) {
                    val current = stack.removeLast()
                    val children = current.listFiles() ?: continue
                    for (child in children) {
                        if (child.name.startsWith(".")) continue
                        if (child.isDirectory) {
                            stack.add(child)
                        } else if (
                            extensions == null ||
                                extensions.contains(child.extension.lowercase(Locale.ROOT))
                        ) {
                            count++
                            bytes += child.length()
                        }
                    }
                }
            } catch (_: Throwable) {
                return QuickStats(bytes, count.toInt(), true)
            }
            return QuickStats(bytes, count.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        }
    }

    fun scanRecent(days: Int = 7): QuickStats {
            var count = 0
            var bytes = 0L
            try {
                val uri = MediaStore.Files.getContentUri("external")
                val projection = arrayOf(MediaStore.Files.FileColumns.SIZE)
                val minSeconds = System.currentTimeMillis() / 1000L - days * 86400L
                val selection = "${MediaStore.Files.FileColumns.DATE_MODIFIED} >= ?"
                val args = arrayOf(minSeconds.toString())
                val sort = "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
                context.contentResolver
                    .query(uri, projection, selection, args, sort)
                    ?.use { cursor ->
                        val sizeIndex = cursor.getColumnIndex(MediaStore.Files.FileColumns.SIZE)
                        while (cursor.moveToNext() && count < 50000) {
                            count++
                            if (sizeIndex >= 0) bytes += cursor.getLong(sizeIndex)
                        }
                    }
            } catch (_: Throwable) {
                return QuickStats.ERROR
            }
            return QuickStats(bytes, count)
        }

    fun queryRecent(limit: Int, days: Int? = null): List<RecentFile> {
            val result = ArrayList<RecentFile>()
            try {
                val uri = MediaStore.Files.getContentUri("external")
                val projection =
                    arrayOf(
                        MediaStore.Files.FileColumns.DATA,
                        MediaStore.Files.FileColumns.DISPLAY_NAME,
                        MediaStore.Files.FileColumns.SIZE,
                        MediaStore.Files.FileColumns.DATE_MODIFIED,
                    )
                val minSeconds =
                    if (days != null) System.currentTimeMillis() / 1000L - days * 86400L else null
                val selection =
                    if (minSeconds != null) "${MediaStore.Files.FileColumns.DATE_MODIFIED} >= ?"
                    else null
                val args = if (minSeconds != null) arrayOf(minSeconds.toString()) else null
                val sort = "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
                context.contentResolver
                    .query(uri, projection, selection, args, sort)
                    ?.use { cursor ->
                        val dataIndex = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATA)
                        val nameIndex =
                            cursor.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME)
                        val sizeIndex = cursor.getColumnIndex(MediaStore.Files.FileColumns.SIZE)
                        val dateIndex =
                            cursor.getColumnIndex(MediaStore.Files.FileColumns.DATE_MODIFIED)
                        while (cursor.moveToNext() && result.size < limit) {
                            val path =
                                if (dataIndex >= 0) cursor.getString(dataIndex) else null
                            if (path.isNullOrBlank()) continue
                            val file = File(path)
                            if (!file.isFile) continue
                            val storedName =
                                if (nameIndex >= 0) cursor.getString(nameIndex) else null
                            val size =
                                if (sizeIndex >= 0) cursor.getLong(sizeIndex).takeIf { it > 0 }
                                    ?: file.length()
                                else file.length()
                            val modified =
                                if (dateIndex >= 0) cursor.getLong(dateIndex) * 1000L
                                else file.lastModified()
                            result.add(
                                RecentFile(
                                    path = path,
                                    name = storedName?.takeIf { it.isNotBlank() } ?: file.name,
                                    size = size,
                                    lastModified = modified,
                                ),
                            )
                        }
                    }
            } catch (_: Throwable) {
                // return what we have (likely empty when permission is missing)
            }
            return result
        }
}
