/*
 * Copyright (C) 2026 NekoFiles contributors
 *
 * This file is part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
 */
package com.amaze.filemanager.ui.windows

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24])
class NekoWindowManagerTest {

    @Test
    fun allocatesIncreasingWindowIdsAndResetsAfterAllClosed() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        NekoWindowManager.onProcessStarted(context)
        assertEquals(1, NekoWindowManager.allocate(context))
        NekoWindowManager.registerTask(context, 1, 100)
        assertEquals(2, NekoWindowManager.allocate(context))
        NekoWindowManager.registerTask(context, 2, 101)
        assertEquals(3, NekoWindowManager.allocate(context))

        NekoWindowManager.registerTask(context, 3, 102)
        NekoWindowManager.unregisterTask(context, 100)
        // One window closed while others remain: numbering continues instead of resetting.
        assertEquals(4, NekoWindowManager.allocate(context))
        NekoWindowManager.unregisterTask(context, 101)
        NekoWindowManager.unregisterTask(context, 102)
        // All windows gone (simulates clearing recents): numbering restarts at 1.
        assertEquals(1, NekoWindowManager.allocate(context))
    }

    @Test
    fun windowColorsAreDistinctAndCycleSafely() {
        val palette = (1..6).map { NekoWindowManager.colorFor(it) }.toSet()
        assertEquals(6, palette.size)
        assertEquals(NekoWindowManager.colorFor(1), NekoWindowManager.colorFor(7))
        assertNotEquals(NekoWindowManager.colorFor(1), NekoWindowManager.colorFor(2))
        assertNotEquals(NekoWindowManager.colorFor(0), NekoWindowManager.colorFor(1))
    }

    @Test
    fun registersTaskAndRemembersPath() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        NekoWindowManager.registerTask(context, 3, 42)
        assertEquals(3, NekoWindowManager.windowIdForTask(context, 42))
        NekoWindowManager.updatePath(context, 3, "/storage/emulated/0/Download")
        assertEquals(
            "/storage/emulated/0/Download",
            NekoWindowManager.pathFor(context, 3),
        )
        NekoWindowManager.unregisterTask(context, 42)
        assertEquals(0, NekoWindowManager.windowIdForTask(context, 42))
    }
}
