/*
 * Copyright (C) 2014-2026 NekoFiles Contributors
 *
 * This file is part of NekoFiles (based on Amaze File Manager).
 *
 * NekoFiles is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package com.amaze.filemanager.ui.windows

import android.content.Context

/**
 * Assigns compact window numbers (1, 2, 3...) based on the windows that are currently alive.
 * When the app is cleared from recents / all windows are closed, numbering restarts from 1.
 */
object NekoWindowManager {
    private const val PREFS_LEGACY = "neko_window_ids"
    private const val PREFS_STATE = "neko_window_state"
    private const val KEY_TASK_PREFIX = "task_window_"
    private const val KEY_PATH_PREFIX = "window_path_"
    private const val KEY_PENDING_PREFIX = "pending_window_"
    private const val PENDING_TIMEOUT_MS = 60_000L

    // Distinct task colours used by the recents card and the toolbar badge dot.
    private val WINDOW_COLORS =
        intArrayOf(
            0xFF1E88E5.toInt(),
            0xFF43A047.toInt(),
            0xFFFB8C00.toInt(),
            0xFF8E24AA.toInt(),
            0xFFD81B60.toInt(),
            0xFF00897B.toInt(),
        )

    /**
     * Called once per app process start. Any window/task state left over from a previous
     * process (for example after swiping the app away from recents) is discarded so the
     * next window starts again at number 1.
     */
    @JvmStatic
    fun onProcessStarted(context: Context) {
        val app = context.applicationContext
        app.getSharedPreferences(PREFS_STATE, Context.MODE_PRIVATE).edit().clear().apply()
        app.getSharedPreferences(PREFS_LEGACY, Context.MODE_PRIVATE).edit().clear().apply()
    }

    /**
     * Returns the smallest window number not currently used by an open task or by a window
     * that has just been launched and is waiting for its activity to register.
     */
    @JvmStatic
    fun allocate(context: Context): Int {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_STATE, Context.MODE_PRIVATE)
        val editor = prefs.edit()
        val used = HashSet<Int>()
        val now = System.currentTimeMillis()
        for ((key, value) in prefs.all) {
            when {
                key.startsWith(KEY_TASK_PREFIX) -> {
                    (value as? Int)?.let { if (it > 0) used.add(it) }
                }
                key.startsWith(KEY_PENDING_PREFIX) -> {
                    val timestamp = (value as? Long) ?: 0L
                    val id = key.removePrefix(KEY_PENDING_PREFIX).toIntOrNull()
                    if (id == null || now - timestamp > PENDING_TIMEOUT_MS) {
                        editor.remove(key)
                    } else if (id > 0) {
                        used.add(id)
                    }
                }
            }
        }
        // No live windows means a fresh session: start again from window 1.
        // Otherwise continue the numbering so open windows keep their identities.
        val maxUsed = used.maxOrNull() ?: 0
        val id = maxUsed + 1
        editor.putLong(KEY_PENDING_PREFIX + id, now).apply()
        return id
    }

    /** Associates an Android task id with the logical window number shown to the user. */
    @JvmStatic
    fun registerTask(context: Context, windowId: Int, taskId: Int) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_STATE, Context.MODE_PRIVATE)
        prefs.edit()
            .putInt(KEY_TASK_PREFIX + taskId, windowId)
            .remove(KEY_PENDING_PREFIX + windowId)
            .apply()
    }

    @JvmStatic
    fun unregisterTask(context: Context, taskId: Int) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_STATE, Context.MODE_PRIVATE)
        val editor = prefs.edit().remove(KEY_TASK_PREFIX + taskId)
        var hasOtherWindows = false
        for (key in prefs.all.keys) {
            if (key.startsWith(KEY_TASK_PREFIX) && key != KEY_TASK_PREFIX + taskId) {
                hasOtherWindows = true
                break
            }
        }
        if (!hasOtherWindows) {
            // Last window closed: clear pending reservations and saved paths so the next
            // session restarts cleanly from window 1.
            editor.clear()
        }
        editor.apply()
    }

    @JvmStatic
    fun windowIdForTask(context: Context, taskId: Int): Int {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_STATE, Context.MODE_PRIVATE)
        return prefs.getInt(KEY_TASK_PREFIX + taskId, 0)
    }

    /** Remembers the last browsed path of a window so the switcher can show useful context. */
    @JvmStatic
    fun updatePath(context: Context, windowId: Int, path: String?) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_STATE, Context.MODE_PRIVATE)
        if (path.isNullOrEmpty()) {
            prefs.edit().remove(KEY_PATH_PREFIX + windowId).apply()
        } else {
            prefs.edit().putString(KEY_PATH_PREFIX + windowId, path).apply()
        }
    }

    @JvmStatic
    fun pathFor(context: Context, windowId: Int): String? {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_STATE, Context.MODE_PRIVATE)
        return prefs.getString(KEY_PATH_PREFIX + windowId, null)
    }

    @JvmStatic
    fun colorFor(windowId: Int): Int {
        val index = Math.floorMod(windowId - 1, WINDOW_COLORS.size)
        return WINDOW_COLORS[index]
    }
}
