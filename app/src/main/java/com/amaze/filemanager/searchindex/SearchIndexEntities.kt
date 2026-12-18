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
package com.amaze.filemanager.searchindex

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "search_roots")
data class SearchRootEntity(
    @PrimaryKey @ColumnInfo(name = "root_path") val rootPath: String,
    @ColumnInfo(name = "enabled") val enabled: Boolean = true,
    @ColumnInfo(name = "last_scan_time") val lastScanTime: Long = 0,
    @ColumnInfo(name = "entry_count") val entryCount: Int = 0,
    @ColumnInfo(name = "status") val status: String = "idle",
    @ColumnInfo(name = "last_error") val lastError: String? = null,
)

@Entity(
    tableName = "indexed_entries",
    indices =
        [
            Index(value = ["path"], unique = true),
            Index("parent_path"),
            Index("name_lower"),
        ],
)
data class IndexedEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "path") val path: String,
    @ColumnInfo(name = "parent_path") val parentPath: String,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "name_lower") val nameLower: String,
    @ColumnInfo(name = "ext_lower") val extLower: String,
    @ColumnInfo(name = "is_dir") val isDir: Boolean,
    @ColumnInfo(name = "size") val size: Long,
    @ColumnInfo(name = "mtime") val mtime: Long,
    @ColumnInfo(name = "content_text") val contentText: String? = null,
)

data class IndexEntryKey(
    @ColumnInfo(name = "id") val id: Long,
    @ColumnInfo(name = "path") val path: String,
    @ColumnInfo(name = "size") val size: Long,
    @ColumnInfo(name = "mtime") val mtime: Long,
)

data class IndexStats(
    val enabled: Boolean,
    val entryCount: Int,
    val databaseBytes: Long,
    val roots: List<SearchRootEntity>,
    val lastScanTime: Long,
)
