/*
 * Copyright (C) 2026 NekoFiles contributors.
 * This file is part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
 */

package com.amaze.filemanager.filesystem.compressed

/** Archive formats that NekoFiles can create. */
enum class ArchiveFormat(
    val extension: String,
    val canEncrypt: Boolean,
    val canSplit: Boolean,
    val supportsLevel: Boolean,
) {
    ZIP(".zip", true, true, true),
    TAR(".tar", false, false, false),
    TAR_GZ(".tar.gz", false, false, false),
    TAR_BZ2(".tar.bz2", false, false, false),
    TAR_XZ(".tar.xz", false, false, false),
    ;

    companion object {
        @JvmStatic
        fun fromName(name: String?): ArchiveFormat = entries.firstOrNull { it.name == name } ?: ZIP

        /** Returns the format whose extension matches [name], or null when unknown. */
        @JvmStatic
        fun fromFileName(name: String?): ArchiveFormat? {
            if (name.isNullOrEmpty()) return null
            val lower = name.lowercase()
            return entries
                .sortedByDescending { it.extension.length }
                .firstOrNull { lower.endsWith(it.extension) }
        }
    }
}

/** Compression effort for ZIP entries. Ignored by TAR containers. */
enum class ArchiveCompressionLevel(val prefValue: String) {
    FAST("fast"),
    NORMAL("normal"),
    MAXIMUM("maximum"),
    ;

    companion object {
        @JvmStatic
        fun fromPref(value: String?): ArchiveCompressionLevel =
            entries.firstOrNull { it.prefValue == value } ?: NORMAL
    }
}

/**
 * Options describing how an archive should be created.
 *
 * [password] is only honored for [ArchiveFormat.ZIP] (AES-256). [splitSizeBytes] is only honored
 * for ZIP archives; `0` means no split. Blank passwords are treated as no password.
 */
data class ArchiveCompressionOptions(
    val format: ArchiveFormat = ArchiveFormat.ZIP,
    val password: String? = null,
    val splitSizeBytes: Long = 0L,
    val level: ArchiveCompressionLevel = ArchiveCompressionLevel.NORMAL,
) {
    val effectivePassword: String?
        get() = password?.takeIf { it.isNotEmpty() }

    val isEncrypted: Boolean
        get() = format.canEncrypt && effectivePassword != null

    val isSplit: Boolean
        get() = format.canSplit && splitSizeBytes > 0L

    companion object {
        const val MIN_SPLIT_BYTES = 64L * 1024L

        @JvmField val DEFAULT = ArchiveCompressionOptions()
    }
}
