/*
 * Copyright (C) 2014-2026 NekoFiles contributors.
 * This file is part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
 */
package com.amaze.filemanager.filesystem

import java.util.concurrent.atomic.AtomicLong

/**
 * Process-wide clipboard shared by every NekoFiles window (each window is its own
 * [com.amaze.filemanager.ui.activities.MainActivity]). Copying or cutting in one window makes the
 * selection available to paste in any other window immediately.
 */
object NekoClipboard {
    private val versionCounter = AtomicLong(0)

    @Volatile
    private var currentOperation: Int = PasteHelper.OPERATION_COPY

    @Volatile
    private var paths: Array<HybridFileParcelable> = emptyArray()

    /** Monotonic version incremented on every publish/clear, used to sync window snackbars. */
    @Volatile
    private var clipboardVersion: Long = 0

    @JvmStatic
    fun publish(operation: Int, newPaths: Array<HybridFileParcelable>) {
        if (newPaths.isEmpty()) return
        this.currentOperation = operation
        this.paths = newPaths.copyOf()
        clipboardVersion = versionCounter.incrementAndGet()
    }

    @JvmStatic
    fun clear() {
        paths = emptyArray()
        clipboardVersion = versionCounter.incrementAndGet()
    }

    @JvmStatic
    fun isEmpty(): Boolean = paths.isEmpty()

    @JvmStatic
    fun getPaths(): Array<HybridFileParcelable> = paths.copyOf()

    @JvmStatic
    fun getOperation(): Int = currentOperation

    @JvmStatic
    fun getVersion(): Long = clipboardVersion
}
