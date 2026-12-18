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
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Local persistence for the home shortcut area:
 * - user-defined folder shortcuts (ordered JSON array)
 * - which built-in public directory shortcuts are hidden
 */
class QuickAccessStore(context: Context) {
    private val prefs =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadCustom(): MutableList<CustomQuickAccess> {
        val result = ArrayList<CustomQuickAccess>()
        val raw = prefs.getString(KEY_CUSTOM, null) ?: return result
        try {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val path = obj.optString("path", "")
                if (path.isBlank()) continue
                val defaultStyle = QuickIcons.styles.first()
                result.add(
                    CustomQuickAccess(
                        id = obj.optString("id", "").ifBlank { UUID.randomUUID().toString() },
                        name =
                            obj.optString("name", "").ifBlank {
                                path.substringAfterLast('/').ifBlank { path }
                            },
                        path = path,
                        iconKey = obj.optString("iconKey", defaultStyle.key),
                        colorHex = obj.optString("colorHex", defaultStyle.colorHex),
                    ),
                )
            }
        } catch (_: Exception) {
            // corrupted data, start clean
        }
        return result
    }

    fun saveCustom(list: List<CustomQuickAccess>) {
        val array = JSONArray()
        list.forEach { item ->
            array.put(
                JSONObject()
                    .put("id", item.id)
                    .put("name", item.name)
                    .put("path", item.path)
                    .put("iconKey", item.iconKey)
                    .put("colorHex", item.colorHex),
            )
        }
        prefs.edit().putString(KEY_CUSTOM, array.toString()).apply()
    }

    fun hiddenSystemKeys(): MutableSet<String> =
        HashSet(prefs.getStringSet(KEY_HIDDEN_SYSTEM, emptySet()) ?: emptySet())

    fun saveHiddenSystemKeys(keys: Set<String>) {
        prefs.edit().putStringSet(KEY_HIDDEN_SYSTEM, HashSet(keys)).apply()
    }

    fun isSystemVisible(id: SystemShortcutId): Boolean = id.key !in hiddenSystemKeys()

    fun setSystemVisible(id: SystemShortcutId, visible: Boolean) {
        val hidden = hiddenSystemKeys()
        if (visible) hidden.remove(id.key) else hidden.add(id.key)
        saveHiddenSystemKeys(hidden)
    }

    fun newId(): String = UUID.randomUUID().toString()

    companion object {
        const val PREFS_NAME = "neko_quick_access"
        private const val KEY_CUSTOM = "custom_shortcuts"
        private const val KEY_HIDDEN_SYSTEM = "hidden_system_shortcuts"
    }
}
