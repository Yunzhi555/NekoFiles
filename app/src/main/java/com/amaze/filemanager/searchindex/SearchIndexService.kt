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

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.amaze.filemanager.R
import com.amaze.filemanager.asynchronous.asynctasks.searchfilesystem.SearchFileType
import com.amaze.filemanager.asynchronous.asynctasks.searchfilesystem.TextContentExtractor
import org.slf4j.LoggerFactory
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/** Foreground service that builds/updates the search index with pause/cancel support. */
class SearchIndexService : Service() {

    companion object {
        const val ACTION_START = "com.amaze.filemanager.searchindex.START"
        const val ACTION_PAUSE = "com.amaze.filemanager.searchindex.PAUSE"
        const val ACTION_RESUME = "com.amaze.filemanager.searchindex.RESUME"
        const val ACTION_CANCEL = "com.amaze.filemanager.searchindex.CANCEL"

        private const val CHANNEL_ID = "nekofiles_search_index"
        private const val NOTIFICATION_ID = 4201

        private val LOG = LoggerFactory.getLogger(SearchIndexService::class.java)
    }

    private val workerStarted = AtomicBoolean(false)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> {
                SearchIndexManager.paused = true
                notifyText(getString(R.string.search_index_notification_paused))
                return START_STICKY
            }
            ACTION_RESUME -> {
                SearchIndexManager.paused = false
                notifyText(getString(R.string.search_index_notification_running_generic))
                return START_STICKY
            }
            ACTION_CANCEL -> {
                SearchIndexManager.cancelRequested = true
                SearchIndexManager.paused = false
                if (!SearchIndexManager.building) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                notifyText(getString(R.string.search_index_notification_cancelling))
                return START_STICKY
            }
        }

        // ACTION_START
        startForegroundCompat(getString(R.string.search_index_notification_starting))
        if (!workerStarted.compareAndSet(false, true)) return START_STICKY

        SearchIndexManager.building = true
        SearchIndexManager.paused = false
        SearchIndexManager.cancelRequested = false
        Thread({ runIndex() }, "search-index-worker").start()
        return START_STICKY
    }

    private fun runIndex() {
        try {
            val dao = SearchIndexDatabase.get(this).searchIndexDao()
            val excluded = SearchIndexManager.excludedNames(this)
            val roots = SearchIndexManager.storageRoots(this)

            val existing = HashMap<String, IndexEntryKey>()
            for (key in dao.loadKeys()) existing[key.path] = key

            val total = existing.size
            var processed = 0
            var cancelled = false
            val skippedPrefixes = ArrayList<String>()
            val batch = ArrayList<IndexedEntryEntity>(256)

            for (root in roots) {
                if (SearchIndexManager.cancelRequested) {
                    cancelled = true
                    break
                }
                val rootFile = File(root)
                if (!rootFile.isDirectory) continue
                val stack = ArrayDeque<File>()
                stack.addLast(rootFile)
                while (stack.isNotEmpty()) {
                    if (SearchIndexManager.cancelRequested) {
                        cancelled = true
                        break
                    }
                    waitIfPaused()
                    val dir = stack.removeLast()
                    val children = dir.listFiles()
                    if (children == null) {
                        skippedPrefixes.add(dir.absolutePath)
                        continue
                    }
                    for (child in children) {
                        if (SearchIndexManager.cancelRequested) {
                            cancelled = true
                            break
                        }
                        waitIfPaused()
                        val name = child.name
                        if (name in excluded) continue
                        val path = child.absolutePath
                        val isDir = child.isDirectory
                        val size = if (isDir) 0L else child.length()
                        val mtime = child.lastModified()
                        val old = existing.remove(path)
                        processed++
                        if (old == null || old.size != size || old.mtime != mtime) {
                            val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                            val content =
                                if (!isDir &&
                                    ext in SearchFileType.TEXT_EXTS &&
                                    size in 1..TextContentExtractor.MAX_FILE_BYTES
                                ) {
                                    TextContentExtractor.extract(child)
                                } else {
                                    null
                                }
                            batch.add(
                                IndexedEntryEntity(
                                    path = path,
                                    parentPath = dir.absolutePath,
                                    name = name,
                                    nameLower = name.lowercase(Locale.ROOT),
                                    extLower = ext,
                                    isDir = isDir,
                                    size = size,
                                    mtime = mtime,
                                    contentText = content,
                                )
                            )
                            if (batch.size >= 200) {
                                dao.upsertEntries(batch)
                                batch.clear()
                            }
                        }
                        if (isDir) stack.addLast(child)
                        if (processed % 100 == 0) {
                            SearchIndexManager.publishProgress(processed, maxOf(total, processed), path)
                            notifyText(
                                getString(R.string.search_index_notification_running, processed)
                            )
                        }
                    }
                }
            }

            if (batch.isNotEmpty()) dao.upsertEntries(batch)

            if (!cancelled) {
                val toDelete = ArrayList<Long>()
                for (key in existing.values) {
                    if (skippedPrefixes.any { key.path == it || key.path.startsWith("$it/") }) {
                        continue
                    }
                    toDelete.add(key.id)
                }
                var i = 0
                while (i < toDelete.size) {
                    val end = minOf(i + 500, toDelete.size)
                    dao.deleteByIds(toDelete.subList(i, end))
                    i = end
                }

                val now = System.currentTimeMillis()
                val rootSet = roots.toSet()
                for (r in rootSet) {
                    val count = dao.countUnder(r, r + "/%")
                    dao.upsertRoot(SearchRootEntity(r, true, now, count, "ready", null))
                }
                for (oldRoot in dao.getRoots()) {
                    if (oldRoot.rootPath !in rootSet) dao.deleteRoot(oldRoot.rootPath)
                }
            }

            if (cancelled) LOG.info("Search index build cancelled")
            SearchIndexManager.refreshStats(this)
        } catch (t: Throwable) {
            LOG.error("Search index build failed", t)
        } finally {
            SearchIndexManager.publishFinished()
            workerStarted.set(false)
            stopForegroundCompat()
            stopSelf()
        }
    }

    private fun waitIfPaused() {
        while (SearchIndexManager.paused && !SearchIndexManager.cancelRequested) {
            try {
                Thread.sleep(250)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                SearchIndexManager.cancelRequested = true
                return
            }
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel =
                    NotificationChannel(
                        CHANNEL_ID,
                        getString(R.string.search_index_notification_channel),
                        NotificationManager.IMPORTANCE_LOW,
                    )
                channel.setShowBadge(false)
                manager.createNotificationChannel(channel)
            }
        }
    }

    private fun startForegroundCompat(text: String) {
        val notification = buildNotification(text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION") stopForeground(true)
        }
    }

    private fun notifyText(text: String) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(text))
    }

    private fun buildNotification(text: String): Notification {
        val contentIntent =
            packageManager.getLaunchIntentForPackage(packageName)?.let {
                PendingIntent.getActivity(
                    this,
                    0,
                    it,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            }
        val pauseIntent =
            PendingIntent.getService(
                this,
                1,
                Intent(this, SearchIndexService::class.java).setAction(ACTION_PAUSE),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val cancelIntent =
            PendingIntent.getService(
                this,
                2,
                Intent(this, SearchIndexService::class.java).setAction(ACTION_CANCEL),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_search_white_24dp)
            .setContentTitle(getString(R.string.search_index_notification_title))
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setContentIntent(contentIntent)
            .addAction(0, getString(R.string.search_index_pause), pauseIntent)
            .addAction(0, getString(R.string.search_index_cancel), cancelIntent)
            .build()
    }
}
