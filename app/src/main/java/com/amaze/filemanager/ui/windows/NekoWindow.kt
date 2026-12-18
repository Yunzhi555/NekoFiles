/*
 * Copyright (C) 2014-2026 NekoFiles contributors.
 * This file is part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
 */
package com.amaze.filemanager.ui.windows

import android.content.Context
import android.content.res.Configuration

/**
 * Small helper describing the current window size so pages can adapt to phones, foldables and
 * tablets without duplicating configuration checks.
 */
object NekoWindow {
    const val WIDE_WIDTH_DP = 600
    const val EXPANDED_WIDTH_DP = 840

    fun widthDp(context: Context): Int {
        val config = context.resources.configuration
        val screen = config.screenWidthDp
        return if (screen > 0) screen else config.smallestScreenWidthDp
    }

    /** True on tablets, unfolded foldables and landscape phones wide enough for two panes. */
    fun isWide(context: Context): Boolean = widthDp(context) >= WIDE_WIDTH_DP

    /** True on large tablets / desktop-windowed devices where extra breathing room is available. */
    fun isExpanded(context: Context): Boolean = widthDp(context) >= EXPANDED_WIDTH_DP

    fun isLandscape(context: Context): Boolean =
        context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
}
