/*
 * Copyright (C) 2014-2026 NekoFiles contributors.
 * This file is part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
 */
package com.amaze.filemanager.filesystem

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NekoClipboardTest {
    @After
    fun tearDown() {
        NekoClipboard.clear()
    }

    @Test
    fun publishIsVisibleToOtherWindows() {
        NekoClipboard.clear()
        assertTrue(NekoClipboard.isEmpty())

        val files = arrayOf(HybridFileParcelable("/storage/emulated/0/a.txt"))
        NekoClipboard.publish(PasteHelper.OPERATION_CUT, files)

        assertFalse(NekoClipboard.isEmpty())
        assertEquals(PasteHelper.OPERATION_CUT, NekoClipboard.getOperation())
        assertEquals(1, NekoClipboard.getPaths().size)
        assertEquals("/storage/emulated/0/a.txt", NekoClipboard.getPaths()[0].path)
    }

    @Test
    fun versionAdvancesOnPublishAndClear() {
        NekoClipboard.clear()
        val v0 = NekoClipboard.getVersion()
        NekoClipboard.publish(
            PasteHelper.OPERATION_COPY,
            arrayOf(HybridFileParcelable("/storage/emulated/0/b.txt")),
        )
        val v1 = NekoClipboard.getVersion()
        assertTrue(v1 > v0)
        NekoClipboard.clear()
        assertTrue(NekoClipboard.getVersion() > v1)
        assertTrue(NekoClipboard.isEmpty())
    }

    @Test
    fun pathsArrayIsDefensivelyCopied() {
        val files = arrayOf(HybridFileParcelable("/storage/emulated/0/c.txt"))
        NekoClipboard.publish(PasteHelper.OPERATION_COPY, files)
        files[0] = HybridFileParcelable("/storage/emulated/0/changed.txt")
        assertEquals("/storage/emulated/0/c.txt", NekoClipboard.getPaths()[0].path)
    }
}
