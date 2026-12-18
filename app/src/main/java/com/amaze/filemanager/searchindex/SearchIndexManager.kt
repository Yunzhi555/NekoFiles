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

import android.content.Context
import android.content.Intent
import android.os.Environment
import androidx.core.content.ContextCompat
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.preference.PreferenceManager
import com.amaze.filemanager.asynchronous.asynctasks.searchfilesystem.ContentMatch
import com.amaze.filemanager.asynchronous.asynctasks.searchfilesystem.SearchFileType
import com.amaze.filemanager.asynchronous.asynctasks.searchfilesystem.SearchFilterOptions
import com.amaze.filemanager.asynchronous.asynctasks.searchfilesystem.SearchMatcher
import com.amaze.filemanager.asynchronous.asynctasks.searchfilesystem.SearchResult
import com.amaze.filemanager.filesystem.RootHelper
import org.slf4j.LoggerFactory
import java.io.File
import java.util.Locale

/**
 * Controls the optional search index: preference toggles, background build service, statistics and
 * query execution against the index database.
 */
object SearchIndexManager {
    const val PREF_ENABLED = "search_index_enabled"
    const val PREF_INTRO_SHOWN = "search_index_intro_shown"
    const val PREF_EXCLUDED = "search_index_excluded"
    const val DEFAULT_EXCLUDED = ".git,node_modules,.thumbnails,.trash"

    const val MAX_RESULTS = 500
    private const val CANDIDATE_LIMIT = 5000

    private val LOG = LoggerFactory.getLogger(SearchIndexManager::class.java)

    data class IndexProgress(
        val running: Boolean,
        val paused: Boolean,
        val processed: Int,
        val total: Int,
        val currentPath: String,
    )

    private val _progress = MutableLiveData(IndexProgress(false, false, 0, 0, ""))
    val progress: LiveData<IndexProgress> = _progress

    @Volatile var cachedEntryCount: Int = 0
    @Volatile var building: Boolean = false
    @Volatile var paused: Boolean = false
    @Volatile var cancelRequested: Boolean = false

    fun init(context: Context) {
        val app = context.applicationContext
        Thread {
                try {
                    cachedEntryCount =
                        SearchIndexDatabase.get(app).searchIndexDao().countEntries()
                } catch (t: Throwable) {
                    LOG.warn("Unable to open search index", t)
                }
            }
            .start()
    }

    fun isEnabled(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context)
            .getBoolean(PREF_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        PreferenceManager.getDefaultSharedPreferences(context).edit().putBoolean(PREF_ENABLED, enabled).apply()
    }

    fun isIntroShown(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context)
            .getBoolean(PREF_INTRO_SHOWN, false)

    fun markIntroShown(context: Context) {
        PreferenceManager.getDefaultSharedPreferences(context).edit().putBoolean(PREF_INTRO_SHOWN, true).apply()
    }

    fun excludedNames(context: Context): Set<String> {
        val raw =
            PreferenceManager.getDefaultSharedPreferences(context)
                .getString(PREF_EXCLUDED, DEFAULT_EXCLUDED) ?: DEFAULT_EXCLUDED
        return raw.split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
    }

    fun setExcludedNames(context: Context, raw: String) {
        PreferenceManager.getDefaultSharedPreferences(context).edit().putString(PREF_EXCLUDED, raw.trim()).apply()
    }

    fun storageRoots(context: Context): List<String> {
        val result = LinkedHashSet<String>()
        try {
            Environment.getExternalStorageDirectory()?.absolutePath?.let {
                val root = it.trimEnd('/')
                if (root.isNotEmpty() && File(root).isDirectory) result.add(root)
            }
        } catch (t: Throwable) {
            LOG.warn("Unable to resolve primary storage root", t)
        }
        try {
            context.getExternalFilesDirs(null).forEach { f ->
                val p = f?.absolutePath ?: return@forEach
                val idx = p.indexOf("/Android/data/")
                if (idx > 0) {
                    val root = p.substring(0, idx)
                    if (File(root).isDirectory) result.add(root)
                }
            }
        } catch (t: Throwable) {
            LOG.warn("Unable to resolve secondary storage roots", t)
        }
        return result.toList()
    }

    fun refreshStats(context: Context) {
        try {
            cachedEntryCount = SearchIndexDatabase.get(context).searchIndexDao().countEntries()
        } catch (t: Throwable) {
            LOG.warn("Unable to refresh search index stats", t)
        }
    }

    fun stats(context: Context): IndexStats {
        val dao = SearchIndexDatabase.get(context).searchIndexDao()
        val roots = dao.getRoots()
        val dbFile = context.getDatabasePath(SearchIndexDatabase.DATABASE_NAME)
        var bytes = 0L
        for (f in listOf(dbFile, File(dbFile.path + "-wal"), File(dbFile.path + "-shm"))) {
            if (f.exists()) bytes += f.length()
        }
        return IndexStats(
            enabled = isEnabled(context),
            entryCount = dao.countEntries(),
            databaseBytes = bytes,
            roots = roots,
            lastScanTime = roots.maxOfOrNull { it.lastScanTime } ?: 0L,
        )
    }

    fun clearIndex(context: Context) {
        val dao = SearchIndexDatabase.get(context).searchIndexDao()
        dao.clearEntries()
        dao.clearRoots()
        cachedEntryCount = 0
    }

    fun start(context: Context) {
        if (building) return
        cancelRequested = false
        paused = false
        val intent =
            Intent(context, SearchIndexService::class.java)
                .setAction(SearchIndexService.ACTION_START)
        ContextCompat.startForegroundService(context, intent)
    }

    fun pause(context: Context) {
        paused = true
        context.startService(
            Intent(context, SearchIndexService::class.java).setAction(SearchIndexService.ACTION_PAUSE)
        )
    }

    fun resume(context: Context) {
        paused = false
        context.startService(
            Intent(context, SearchIndexService::class.java).setAction(SearchIndexService.ACTION_RESUME)
        )
    }

    fun cancel(context: Context) {
        cancelRequested = true
        paused = false
        context.startService(
            Intent(context, SearchIndexService::class.java).setAction(SearchIndexService.ACTION_CANCEL)
        )
    }

    internal fun publishProgress(processed: Int, total: Int, currentPath: String) {
        _progress.postValue(
            IndexProgress(
                running = building,
                paused = paused,
                processed = processed,
                total = total,
                currentPath = currentPath,
            )
        )
    }

    internal fun publishFinished() {
        building = false
        paused = false
        _progress.postValue(IndexProgress(false, false, 0, 0, ""))
    }

    /** Removes deleted paths from the index immediately (used by incremental updates). */
    fun notifyDeleted(context: Context, paths: Collection<String>) {
        if (!isEnabled(context) || paths.isEmpty()) return
        Thread {
                try {
                    val dao = SearchIndexDatabase.get(context).searchIndexDao()
                    for (p in paths) dao.deleteByPath(p)
                    refreshStats(context)
                } catch (t: Throwable) {
                    LOG.warn("Unable to update search index for deleted paths", t)
                }
            }
            .start()
    }

    /**
     * Queries the index. [scopePath] restricts results to that folder (with or without subfolders
     * depending on [exactFolder]); null or [allRoots] searches all indexed roots.
     */
    fun query(
        context: Context,
        queryText: String,
        options: SearchFilterOptions,
        scopePath: String?,
        exactFolder: Boolean,
        allRoots: Boolean,
    ): List<SearchResult> {
        if (queryText.isEmpty()) return emptyList()
        val dao = SearchIndexDatabase.get(context).searchIndexDao()
        val minSize = options.minSize ?: 0L
        val maxSize = options.maxSize ?: Long.MAX_VALUE
        val minTime = options.minTime ?: 0L
        val maxTime = options.maxTime ?: Long.MAX_VALUE

        val rawPrefix = scopePath?.trimEnd('/')
        val hasScope = !allRoots && !rawPrefix.isNullOrEmpty()
        val prefix = if (hasScope) rawPrefix!! else "/"
        val prefixLike = escapeLike(prefix) + "/%"
        val filterPathMode = if (!hasScope) 0 else if (exactFolder) 2 else 1

        val useSimpleSql =
            !options.regex &&
                !options.caseSensitive &&
                !options.wholeWord &&
                !options.searchContent &&
                options.type == SearchFileType.ALL
        val usePattern = if (useSimpleSql) 1 else 0
        val pattern = "%" + escapeLike(queryText.lowercase(Locale.ROOT)) + "%"

        val raw =
            dao.queryEntries(
                minSize = minSize,
                maxSize = maxSize,
                minTime = minTime,
                maxTime = maxTime,
                filterPathMode = filterPathMode,
                prefix = prefix,
                prefixLike = prefixLike,
                folder = prefix,
                usePattern = usePattern,
                pattern = pattern,
                limit = if (useSimpleSql) MAX_RESULTS else CANDIDATE_LIMIT,
            )

        val results = ArrayList<SearchResult>(minOf(raw.size, MAX_RESULTS))
        for (entry in raw) {
            if (results.size >= MAX_RESULTS) break
            if (!options.type.matches(entry.isDir, entry.extLower)) continue
            val nameRange = SearchMatcher.nameMatch(entry.name, queryText, options)
            if (nameRange != null) {
                buildResult(entry, nameRange, null, null)?.let { results.add(it) }
                continue
            }
            if (options.searchContent && !entry.isDir && !entry.contentText.isNullOrEmpty()) {
                val content = SearchMatcher.contentMatch(entry.contentText!!, queryText, options)
                if (content != null) {
                    buildResult(entry, 0..0, content.snippet, content.range)?.let { results.add(it) }
                }
            }
        }
        return results
    }

    private fun buildResult(
        entry: IndexedEntryEntity,
        matchRange: IntRange,
        snippet: String?,
        contentRange: IntRange?,
    ): SearchResult? {
        val file = RootHelper.generateBaseFile(File(entry.path), true) ?: return null
        return SearchResult(file, matchRange, snippet, contentRange)
    }

    private fun escapeLike(value: String): String =
        value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
}
