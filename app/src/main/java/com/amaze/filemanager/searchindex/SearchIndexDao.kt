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

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface SearchIndexDao {

    @Query("SELECT * FROM search_roots")
    fun getRoots(): List<SearchRootEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertRoot(root: SearchRootEntity)

    @Query("DELETE FROM search_roots WHERE root_path = :rootPath")
    fun deleteRoot(rootPath: String)

    @Query("SELECT id, path, size, mtime FROM indexed_entries")
    fun loadKeys(): List<IndexEntryKey>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertEntries(entries: List<IndexedEntryEntity>)

    @Query("DELETE FROM indexed_entries WHERE id IN (:ids)")
    fun deleteByIds(ids: List<Long>)

    @Query("DELETE FROM indexed_entries WHERE path = :path")
    fun deleteByPath(path: String)

    @Query("SELECT COUNT(*) FROM indexed_entries")
    fun countEntries(): Int

    @Query("SELECT COUNT(*) FROM indexed_entries WHERE path = :prefix OR path LIKE :prefixLike ESCAPE '\\'")
    fun countUnder(prefix: String, prefixLike: String): Int

    @Query("DELETE FROM indexed_entries")
    fun clearEntries()

    @Query("DELETE FROM search_roots")
    fun clearRoots()

    @Query("SELECT COALESCE(SUM(size), 0) FROM indexed_entries WHERE is_dir = 0")
    fun totalFileSize(): Long

    @Query("SELECT COALESCE(SUM(LENGTH(path) + LENGTH(COALESCE(content_text, ''))), 0) FROM indexed_entries")
    fun roughBytes(): Long

    /**
     * Filters entries by size/time/scope and optionally by a case-insensitive name pattern.
     * [filterPathMode]: 0 = all roots, 1 = prefix and its children, 2 = direct children of folder.
     */
    @Query(
        "SELECT * FROM indexed_entries " +
            "WHERE size >= :minSize AND size <= :maxSize AND mtime >= :minTime AND mtime <= :maxTime " +
            "AND (:filterPathMode = 0 " +
            "OR (:filterPathMode = 1 AND (path = :prefix OR path LIKE :prefixLike ESCAPE '\\')) " +
            "OR (:filterPathMode = 2 AND parent_path = :folder)) " +
            "AND (:usePattern = 0 OR name_lower LIKE :pattern ESCAPE '\\') " +
            "ORDER BY mtime DESC LIMIT :limit"
    )
    fun queryEntries(
        minSize: Long,
        maxSize: Long,
        minTime: Long,
        maxTime: Long,
        filterPathMode: Int,
        prefix: String,
        prefixLike: String,
        folder: String,
        usePattern: Int,
        pattern: String,
        limit: Int,
    ): List<IndexedEntryEntity>
}
