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
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.amaze.filemanager.R
import java.io.File

/** Single user-defined folder shortcut shown in the "My shortcuts" section of the home page. */
data class CustomQuickAccess(
    var id: String,
    var name: String,
    var path: String,
    var iconKey: String = "folder",
    var colorHex: String = "#3B82F6",
)

/** Visual style (white vector icon + colourful rounded background) for a shortcut. */
data class QuickIconStyle(
    val key: String,
    @DrawableRes val iconRes: Int,
    val colorHex: String,
)

/** Result of a background size/file-count scan. */
data class QuickStats(
    val bytes: Long,
    val count: Int,
    val error: Boolean = false,
) {
    companion object {
        val ERROR = QuickStats(0L, 0, true)
    }
}

object QuickIcons {
    val styles: List<QuickIconStyle> =
        listOf(
            QuickIconStyle("folder", R.drawable.ic_folder_white_24dp, "#3B82F6"),
            QuickIconStyle("star", R.drawable.ic_star_white_24dp, "#F59E0B"),
            QuickIconStyle("heart", R.drawable.ic_quick_heart_white_24dp, "#EF4444"),
            QuickIconStyle("image", R.drawable.ic_photo_library_white_24dp, "#8B5CF6"),
            QuickIconStyle("video", R.drawable.ic_video_library_white_24dp, "#6366F1"),
            QuickIconStyle("music", R.drawable.ic_library_music_white_24dp, "#EC4899"),
            QuickIconStyle("doc", R.drawable.ic_library_books_white_24dp, "#14B8A6"),
            QuickIconStyle("download", R.drawable.ic_file_download_white_24dp, "#22C55E"),
            QuickIconStyle("home", R.drawable.ic_home_white_24dp, "#F97316"),
            QuickIconStyle("archive", R.drawable.ic_zip_box_white, "#0EA5E9"),
            QuickIconStyle("apk", R.drawable.ic_android_white_24dp, "#16A34A"),
            QuickIconStyle("screenshot", R.drawable.ic_quick_screenshot_white_24dp, "#A855F7"),
        )

    fun byKey(key: String?): QuickIconStyle =
        styles.firstOrNull { it.key == key } ?: styles.first()
}

/** Built-in public directory shortcuts (always available, can be hidden by the user). */
enum class SystemShortcutId(
    val key: String,
    @StringRes val titleRes: Int,
    @DrawableRes val iconRes: Int,
    val colorHex: String,
    val kind: Kind,
) {
    DOWNLOAD(
        "download",
        R.string.quick_sys_download,
        R.drawable.ic_file_download_white_24dp,
        "#34C759",
        Kind.DIRECTORY,
    ),
    PICTURES(
        "pictures",
        R.string.quick_sys_pictures,
        R.drawable.ic_photo_library_white_24dp,
        "#7C5CFF",
        Kind.DIRECTORY,
    ),
    VIDEOS(
        "videos",
        R.string.quick_sys_videos,
        R.drawable.ic_video_library_white_24dp,
        "#5E5CE6",
        Kind.DIRECTORY,
    ),
    MUSIC(
        "music",
        R.string.quick_sys_music,
        R.drawable.ic_library_music_white_24dp,
        "#FF3B30",
        Kind.DIRECTORY,
    ),
    DOCUMENTS(
        "documents",
        R.string.quick_sys_documents,
        R.drawable.ic_library_books_white_24dp,
        "#FFB020",
        Kind.DIRECTORY,
    ),
    ARCHIVES(
        "archives",
        R.string.quick_sys_archives,
        R.drawable.ic_zip_box_white,
        "#2F7CF6",
        Kind.ARCHIVES,
    ),
    APKS(
        "apks",
        R.string.quick_sys_apks,
        R.drawable.ic_android_white_24dp,
        "#22C55E",
        Kind.APKS,
    ),
    SCREENSHOTS(
        "screenshots",
        R.string.quick_sys_screenshots,
        R.drawable.ic_quick_screenshot_white_24dp,
        "#AF52DE",
        Kind.SCREENSHOTS,
    ),
    RECENT(
        "recent",
        R.string.quick_sys_recent,
        R.drawable.ic_history_white_24dp,
        "#0EA5E9",
        Kind.RECENT,
    );

    enum class Kind {
        DIRECTORY,
        ARCHIVES,
        APKS,
        SCREENSHOTS,
        RECENT,
    }
}

/** Extras used to open the file browser with an optional extension filter (archives / APKs). */
object QuickAccessIntents {
    const val EXTRA_FILTER_EXTS = "neko_filter_exts"
    const val EXTRA_FILTER_LABEL = "neko_filter_label"
}

object SystemShortcutResolver {
    val ARCHIVE_EXTENSIONS =
        setOf(
            "zip",
            "rar",
            "7z",
            "tar",
            "gz",
            "bz2",
            "xz",
            "tgz",
            "tbz2",
            "txz",
            "zst",
            "iso",
        )

    val APK_EXTENSIONS = setOf("apk", "xapk", "apks", "apkm")

    fun extensionsFor(id: SystemShortcutId): Set<String>? =
        when (id.kind) {
            SystemShortcutId.Kind.ARCHIVES -> ARCHIVE_EXTENSIONS
            SystemShortcutId.Kind.APKS -> APK_EXTENSIONS
            else -> null
        }

    @Suppress("DEPRECATION")
    private fun publicDirectory(type: String, fallbackName: String): File {
        val primary = Environment.getExternalStorageDirectory()
        val standard = Environment.getExternalStoragePublicDirectory(type)
        val fallback = File(primary, fallbackName)
        return when {
            standard != null && standard.exists() -> standard
            fallback.exists() -> fallback
            standard != null -> standard
            else -> fallback
        }
    }

    private fun screenshotsDirectory(): File {
        val primary = Environment.getExternalStorageDirectory()
        val candidates =
            listOf(
                File(primary, "Pictures/Screenshots"),
                File(primary, "DCIM/Screenshots"),
                File(primary, "Screenshots"),
                File(primary, "Pictures"),
            )
        return candidates.firstOrNull { it.exists() } ?: candidates.first()
    }

    /** Returns the directory a system shortcut points at, or null for the virtual "Recent" entry. */
    fun directoryFor(context: Context, id: SystemShortcutId): File? =
        when (id) {
            SystemShortcutId.DOWNLOAD ->
                publicDirectory(Environment.DIRECTORY_DOWNLOADS, "Download")
            SystemShortcutId.PICTURES ->
                publicDirectory(Environment.DIRECTORY_PICTURES, "Pictures")
            SystemShortcutId.VIDEOS ->
                publicDirectory(Environment.DIRECTORY_MOVIES, "Movies")
            SystemShortcutId.MUSIC ->
                publicDirectory(Environment.DIRECTORY_MUSIC, "Music")
            SystemShortcutId.DOCUMENTS ->
                publicDirectory(Environment.DIRECTORY_DOCUMENTS, "Documents")
            SystemShortcutId.ARCHIVES,
            SystemShortcutId.APKS -> publicDirectory(Environment.DIRECTORY_DOWNLOADS, "Download")
            SystemShortcutId.SCREENSHOTS -> screenshotsDirectory()
            SystemShortcutId.RECENT -> null
        }

    /** Discovers mounted storage roots (internal storage, SD card, OTG) for the folder picker. */
    fun storageRoots(context: Context): List<File> {
        val found = LinkedHashSet<File>()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
                sm?.storageVolumes?.forEach { volume ->
                    val dir = volume.directory
                    if (dir != null && dir.exists() && dir.canRead()) found.add(dir)
                }
            }
        } catch (_: Exception) {
            // ignore and fall back to the APIs below
        }
        try {
            context.getExternalFilesDirs(null).filterNotNull().forEach { dir ->
                var p: File? = dir
                while (p != null && p.name != "Android") p = p.parentFile
                val root = p?.parentFile
                if (root != null && root.exists() && root.canRead()) found.add(root)
            }
        } catch (_: Exception) {
            // ignore
        }
        val primary = Environment.getExternalStorageDirectory()
        if (primary != null && primary.exists()) found.add(primary)
        val sorted = found.sortedBy { it.absolutePath.length }.toMutableList()
        if (primary != null && sorted.remove(primary)) sorted.add(0, primary)
        return sorted
    }

    fun volumeLabel(context: Context, root: File): String {
        try {
            val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
            sm?.storageVolumes?.forEach { volume ->
                val dir = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) volume.directory else null
                if (dir != null && dir.absolutePath == root.absolutePath) {
                    val desc = volume.getDescription(context)
                    if (!desc.isNullOrBlank()) return desc
                }
            }
        } catch (_: Exception) {
            // fall through
        }
        return root.absolutePath
    }
}
