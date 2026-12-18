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
package com.amaze.filemanager.asynchronous.asynctasks.searchfilesystem

/** File type buckets offered by the search filter panel. */
enum class SearchFileType {
    ALL,
    FOLDER,
    IMAGE,
    VIDEO,
    AUDIO,
    DOCUMENT,
    ARCHIVE,
    APK,
    TEXT,
    OTHER;

    fun matches(isDir: Boolean, extLower: String): Boolean =
        when (this) {
            ALL -> true
            FOLDER -> isDir
            OTHER -> !isDir && extLower !in KNOWN_EXTS
            IMAGE -> !isDir && extLower in IMAGE_EXTS
            VIDEO -> !isDir && extLower in VIDEO_EXTS
            AUDIO -> !isDir && extLower in AUDIO_EXTS
            DOCUMENT -> !isDir && extLower in DOCUMENT_EXTS
            ARCHIVE -> !isDir && extLower in ARCHIVE_EXTS
            APK -> !isDir && extLower in APK_EXTS
            TEXT -> !isDir && extLower in TEXT_EXTS
        }

    companion object {
        val IMAGE_EXTS =
            setOf(
                "jpg", "jpeg", "png", "gif", "bmp", "webp", "heic", "heif", "svg", "raw",
                "dng", "avif", "tif", "tiff",
            )
        val VIDEO_EXTS =
            setOf(
                "mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "3gp", "m4v", "ts",
                "mpg", "mpeg", "rmvb", "vob",
            )
        val AUDIO_EXTS =
            setOf(
                "mp3", "flac", "wav", "aac", "ogg", "m4a", "opus", "wma", "amr", "mid",
                "midi", "ape", "aiff",
            )
        val DOCUMENT_EXTS =
            setOf(
                "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "odp",
                "rtf", "epub", "txt_none",
            )
        val ARCHIVE_EXTS =
            setOf(
                "zip", "rar", "7z", "tar", "gz", "bz2", "xz", "iso", "lz4", "zst", "tgz",
                "tbz2", "jar",
            )
        val APK_EXTS = setOf("apk", "xapk", "apks", "apkm")
        val TEXT_EXTS =
            setOf(
                "txt", "md", "json", "xml", "csv", "log", "java", "kt", "kts", "py", "js",
                "ts", "html", "htm", "css", "yml", "yaml", "ini", "conf", "cfg", "properties",
                "sh", "bat", "c", "h", "cpp", "hpp", "cs", "go", "rs", "php", "sql", "srt",
                "ass", "lrc", "gradle", "toml", "vue",
            )
        val KNOWN_EXTS =
            IMAGE_EXTS + VIDEO_EXTS + AUDIO_EXTS + DOCUMENT_EXTS + ARCHIVE_EXTS + APK_EXTS +
                TEXT_EXTS
    }
}

/** Conditions applied on top of the query text. All fields default to "no restriction". */
data class SearchFilterOptions(
    val regex: Boolean = false,
    val caseSensitive: Boolean = false,
    val wholeWord: Boolean = false,
    val searchContent: Boolean = false,
    val type: SearchFileType = SearchFileType.ALL,
    val minSize: Long? = null,
    val maxSize: Long? = null,
    val minTime: Long? = null,
    val maxTime: Long? = null,
) {
    fun hasActiveFilters(): Boolean =
        regex ||
            caseSensitive ||
            wholeWord ||
            searchContent ||
            type != SearchFileType.ALL ||
            minSize != null ||
            maxSize != null ||
            minTime != null ||
            maxTime != null

    /** True when the entry passes type/size/time filters. */
    fun accepts(isDir: Boolean, extLower: String, size: Long, mtime: Long): Boolean {
        if (!type.matches(isDir, extLower)) return false
        if (!isDir) {
            if (minSize != null && size < minSize) return false
            if (maxSize != null && size > maxSize) return false
        }
        if (minTime != null && mtime < minTime) return false
        if (maxTime != null && mtime > maxTime) return false
        return true
    }

    fun activeFilterCount(): Int {
        var c = 0
        if (regex) c++
        if (caseSensitive) c++
        if (wholeWord) c++
        if (searchContent) c++
        if (type != SearchFileType.ALL) c++
        if (minSize != null || maxSize != null) c++
        if (minTime != null || maxTime != null) c++
        return c
    }
}
