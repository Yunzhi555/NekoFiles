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
 */

package com.amaze.filemanager.ui.quickaccess

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24])
class QuickAccessStoreTest {
    private fun store(): QuickAccessStore {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = QuickAccessStore(context)
        store.saveCustom(emptyList())
        store.saveHiddenSystemKeys(emptySet())
        return store
    }

    @Test
    fun customShortcutsPersistInOrder() {
        val store = store()
        assertTrue(store.loadCustom().isEmpty())

        val items =
            listOf(
                CustomQuickAccess("id1", "Documents", "/storage/emulated/0/Documents", "doc", "#14B8A6"),
                CustomQuickAccess("id2", "工作", "/storage/emulated/0/Work", "star", "#F59E0B"),
            )
        store.saveCustom(items)

        val reloaded = QuickAccessStore(ApplicationProvider.getApplicationContext()).loadCustom()
        assertEquals(2, reloaded.size)
        assertEquals("id1", reloaded[0].id)
        assertEquals("Documents", reloaded[0].name)
        assertEquals("/storage/emulated/0/Work", reloaded[1].path)
        assertEquals("star", reloaded[1].iconKey)
        assertEquals("#F59E0B", reloaded[1].colorHex)
    }

    @Test
    fun hiddenSystemShortcutsPersist() {
        val store = store()
        assertTrue(store.isSystemVisible(SystemShortcutId.DOWNLOAD))

        store.setSystemVisible(SystemShortcutId.DOWNLOAD, false)
        assertFalse(store.isSystemVisible(SystemShortcutId.DOWNLOAD))
        assertTrue(store.isSystemVisible(SystemShortcutId.PICTURES))

        val reloaded = QuickAccessStore(ApplicationProvider.getApplicationContext())
        assertFalse(reloaded.isSystemVisible(SystemShortcutId.DOWNLOAD))
        reloaded.setSystemVisible(SystemShortcutId.DOWNLOAD, true)
        assertTrue(reloaded.isSystemVisible(SystemShortcutId.DOWNLOAD))
    }

    @Test
    fun scanDirectoryCountsAndFiltersByExtension() {
        val dir = Files.createTempDirectory("neko_quick_access").toFile()
        try {
            File(dir, "a.zip").writeBytes(ByteArray(10))
            File(dir, "b.txt").writeBytes(ByteArray(5))
            File(dir, ".hidden.zip").writeBytes(ByteArray(100))
            val sub = File(dir, "nested").apply { mkdirs() }
            File(sub, "c.zip").writeBytes(ByteArray(7))

            val all = QuickAccessStatsManager.scanDirectory(dir)
            assertEquals(3, all.count)
            assertEquals(22L, all.bytes)
            assertFalse(all.error)

            val zips = QuickAccessStatsManager.scanDirectory(dir, setOf("zip"))
            assertEquals(2, zips.count)
            assertEquals(17L, zips.bytes)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun missingDirectoryReturnsZeroStats() {
        val missing = File("/storage/emulated/0/neko-does-not-exist-${System.nanoTime()}")
        val stats = QuickAccessStatsManager.scanDirectory(missing)
        assertEquals(0, stats.count)
        assertEquals(0L, stats.bytes)
        assertFalse(stats.error)
    }
}
