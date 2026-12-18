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

package com.amaze.filemanager.ui.activities

import android.content.Context
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.amaze.filemanager.R
import com.amaze.filemanager.ui.quickaccess.CustomQuickAccess
import com.amaze.filemanager.ui.quickaccess.QuickAccessStore
import com.amaze.filemanager.ui.quickaccess.SystemShortcutId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24])
class NekoHomeActivityTest {
    @Test
    fun showsSystemShortcutsAndCustomSection() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = QuickAccessStore(context)
        store.saveHiddenSystemKeys(emptySet())
        store.saveCustom(
            listOf(
                CustomQuickAccess("c1", "Docs", "/storage/emulated/0/Documents", "doc", "#14B8A6"),
                CustomQuickAccess("c2", "Work", "/storage/emulated/0/Work", "star", "#F59E0B"),
            ),
        )

        ActivityScenario.launch(NekoHomeActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val systemGrid = activity.findViewById<RecyclerView>(R.id.systemGrid)
                val customGrid = activity.findViewById<RecyclerView>(R.id.customGrid)
                assertNotNull(systemGrid.adapter)
                assertNotNull(customGrid.adapter)
                assertEquals(SystemShortcutId.values().size, systemGrid.adapter!!.itemCount)
                // 2 custom shortcuts + 1 "+ Add" cell
                assertEquals(3, customGrid.adapter!!.itemCount)
                assertEquals(android.view.View.VISIBLE, systemGrid.visibility)
                assertTrue(activity.findViewById<android.view.View>(R.id.storageCard) != null)
            }
        }
    }
}
