/*
 * Copyright (C) 2026 NekoFiles contributors.
 * This file is part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
 */

package com.amaze.filemanager.ui.selection

import android.content.Context
import androidx.appcompat.app.AlertDialog
import com.amaze.filemanager.R
import java.util.Calendar
import java.util.Locale

/** File-type categories offered by the global "select by type" action. */
enum class FileTypeFilter(val titleRes: Int) {
    FILES(R.string.selection_type_files),
    FOLDERS(R.string.selection_type_folders),
    IMAGES(R.string.selection_type_images),
    VIDEOS(R.string.selection_type_videos),
    AUDIO(R.string.selection_type_audio),
    DOCUMENTS(R.string.selection_type_documents),
    ARCHIVES(R.string.selection_type_archives),
    APKS(R.string.selection_type_apks),
    OTHER(R.string.selection_type_other),
    ;

    fun matches(name: String, isDirectory: Boolean): Boolean {
        if (this == FOLDERS) return isDirectory
        if (isDirectory) return false
        if (this == FILES) return true
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return when (this) {
            IMAGES -> ext in IMAGE_EXTS
            VIDEOS -> ext in VIDEO_EXTS
            AUDIO -> ext in AUDIO_EXTS
            DOCUMENTS -> ext in DOC_EXTS
            ARCHIVES -> ext in ARCHIVE_EXTS
            APKS -> ext in APK_EXTS
            OTHER ->
                ext.isNotEmpty() &&
                    ext !in IMAGE_EXTS &&
                    ext !in VIDEO_EXTS &&
                    ext !in AUDIO_EXTS &&
                    ext !in DOC_EXTS &&
                    ext !in ARCHIVE_EXTS &&
                    ext !in APK_EXTS
            else -> false
        }
    }

    companion object {
        val IMAGE_EXTS =
            setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "avif", "svg")
        val VIDEO_EXTS = setOf("mp4", "mkv", "webm", "avi", "mov", "3gp", "m4v", "flv", "ts")
        val AUDIO_EXTS = setOf("mp3", "flac", "wav", "m4a", "aac", "ogg", "opus", "wma")
        val DOC_EXTS =
            setOf(
                "pdf",
                "doc",
                "docx",
                "xls",
                "xlsx",
                "ppt",
                "pptx",
                "txt",
                "md",
                "rtf",
                "csv",
                "json",
                "xml",
                "epub",
            )
        val ARCHIVE_EXTS =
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
        val APK_EXTS = setOf("apk", "xapk", "apks", "apkm")
    }
}

/** Relative-time buckets offered by the global "select by time" action. */
enum class TimeFilter(val titleRes: Int) {
    TODAY(R.string.selection_time_today),
    WEEK(R.string.selection_time_week),
    MONTH(R.string.selection_time_month),
    YEAR(R.string.selection_time_year),
    ;

    fun matches(modified: Long, now: Long = System.currentTimeMillis()): Boolean {
        if (modified <= 0L) return false
        val time = if (modified < 100_000_000_000L) modified * 1000L else modified
        if (time > now + 86_400_000L) return false
        return when (this) {
            TODAY -> {
                val cal = Calendar.getInstance()
                cal.timeInMillis = now
                val start = Calendar.getInstance()
                start.set(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH), 0, 0, 0)
                start.set(Calendar.MILLISECOND, 0)
                time >= start.timeInMillis
            }
            WEEK -> time >= now - 7L * 86_400_000L
            MONTH -> time >= now - 30L * 86_400_000L
            YEAR -> {
                val cal = Calendar.getInstance()
                cal.timeInMillis = now
                val start = Calendar.getInstance()
                start.set(cal.get(Calendar.YEAR), Calendar.JANUARY, 1, 0, 0, 0)
                start.set(Calendar.MILLISECOND, 0)
                time >= start.timeInMillis
            }
        }
    }
}

fun showTypeFilterDialog(context: Context, onPicked: (FileTypeFilter) -> Unit) {
    val values = FileTypeFilter.entries
    val labels = values.map { context.getString(it.titleRes) }.toTypedArray()
    AlertDialog.Builder(context)
        .setTitle(R.string.selection_by_type_title)
        .setItems(labels) { _, which -> onPicked(values[which]) }
        .setNegativeButton(R.string.cancel, null)
        .show()
}

fun showTimeFilterDialog(context: Context, onPicked: (TimeFilter) -> Unit) {
    val values = TimeFilter.entries
    val labels = values.map { context.getString(it.titleRes) }.toTypedArray()
    AlertDialog.Builder(context)
        .setTitle(R.string.selection_by_time_title)
        .setItems(labels) { _, which -> onPicked(values[which]) }
        .setNegativeButton(R.string.cancel, null)
        .show()
}
