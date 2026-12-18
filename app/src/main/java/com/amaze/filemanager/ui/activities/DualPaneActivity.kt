/*
 * Copyright (C) 2014-2026 NekoFiles contributors.
 * This file is part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
 */
package com.amaze.filemanager.ui.activities

import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.os.Environment
import android.text.format.Formatter
import android.view.GestureDetector
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.AppCompatButton
import androidx.appcompat.widget.AppCompatImageView
import androidx.appcompat.widget.Toolbar
import androidx.core.content.FileProvider
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.amaze.filemanager.R
import com.amaze.filemanager.adapters.DualPaneAdapter
import com.amaze.filemanager.adapters.DualPaneEntry
import com.amaze.filemanager.filesystem.files.FileUtils
import com.amaze.filemanager.logging.LogTag
import com.amaze.filemanager.logging.NekoLog
import com.amaze.filemanager.ui.activities.superclasses.ThemedActivity
import com.amaze.filemanager.ui.dualpanel.DualPaneOps
import com.amaze.filemanager.ui.icons.MimeTypes
import com.amaze.filemanager.ui.windows.NekoWindow
import java.io.File
import java.util.Locale

/**
 * Two-pane local file browser. Side by side on wide screens (tablets / unfolded foldables) and one
 * pane at a time with a switcher (plus horizontal swipe) on phones.
 */
class DualPaneActivity : ThemedActivity() {
    private inner class Pane(val root: View) {
        val path: TextView = root.findViewById(R.id.panePath)
        val list: RecyclerView = root.findViewById(R.id.paneList)
        val empty: TextView = root.findViewById(R.id.paneEmpty)
        val up: View = root.findViewById(R.id.paneUp)
        lateinit var adapter: DualPaneAdapter
        var dir: File = defaultRoot()
    }

    private lateinit var paneA: Pane
    private lateinit var paneB: Pane
    private lateinit var paneSwitcher: View
    private lateinit var paneTabA: AppCompatButton
    private lateinit var paneTabB: AppCompatButton
    private lateinit var paneDivider: View
    private lateinit var selectionBar: View
    private lateinit var selectionCount: TextView
    private var activePane = 0
    private var busy = false
    private lateinit var gestureDetector: GestureDetector

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_dual_pane)

        val toolbar = findViewById<Toolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.dual_pane_title)
        initStatusBarResources(findViewById(R.id.dualPaneRoot))

        paneA = Pane(findViewById(R.id.paneA))
        paneB = Pane(findViewById(R.id.paneB))
        paneSwitcher = findViewById(R.id.paneSwitcher)
        paneTabA = findViewById(R.id.paneTabA)
        paneTabB = findViewById(R.id.paneTabB)
        paneDivider = findViewById(R.id.paneDivider)
        selectionBar = findViewById(R.id.selectionBar)
        selectionCount = findViewById(R.id.selectionCount)

        setupPane(paneA)
        setupPane(paneB)
        val start = defaultRoot()
        paneA.dir = start
        paneB.dir = start
        navigate(paneA, start, animate = false)
        navigate(paneB, start, animate = false)

        paneTabA.setOnClickListener { switchActivePane(0) }
        paneTabB.setOnClickListener { switchActivePane(1) }
        findViewById<AppCompatButton>(R.id.copyToOtherButton).setOnClickListener { copySelected(move = false) }
        findViewById<AppCompatButton>(R.id.moveToOtherButton).setOnClickListener { copySelected(move = true) }
        findViewById<AppCompatButton>(R.id.deleteSelectedButton).setOnClickListener { confirmDeleteSelected() }
        findViewById<AppCompatButton>(R.id.cancelSelectionButton).setOnClickListener { cancelSelection() }

        gestureDetector =
            GestureDetector(
                this,
                object : GestureDetector.SimpleOnGestureListener() {
                    override fun onDown(e: MotionEvent): Boolean = true

                    override fun onFling(
                        e1: MotionEvent?,
                        e2: MotionEvent,
                        velocityX: Float,
                        velocityY: Float,
                    ): Boolean {
                        if (e1 == null || NekoWindow.isWide(this@DualPaneActivity)) return false
                        val dx = e2.x - e1.x
                        val dy = e2.y - e1.y
                        if (kotlin.math.abs(dx) < 100f || kotlin.math.abs(dx) < kotlin.math.abs(dy) * 1.5f) {
                            return false
                        }
                        if (isSelectionMode()) return false
                        switchActivePane(if (dx < 0) 1 else 0)
                        return true
                    }
                },
            )

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (busy) return
                    val pane = activePane()
                    if (pane.adapter.isSelectionMode()) {
                        cancelSelection()
                        return
                    }
                    val parent = pane.dir.parentFile
                    if (parent != null && parent.canRead() && parent.absolutePath != pane.dir.absolutePath) {
                        navigate(pane, parent, animate = true)
                    } else {
                        finish()
                    }
                }
            },
        )

        applyResponsiveLayout()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyResponsiveLayout()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (::gestureDetector.isInitialized) gestureDetector.onTouchEvent(ev)
        return super.dispatchTouchEvent(ev)
    }

    private fun defaultRoot(): File {
        val primary = Environment.getExternalStorageDirectory()
        return if (primary != null && primary.exists() && primary.canRead()) {
            primary
        } else {
            filesDir
        }
    }

    private fun setupPane(pane: Pane) {
        pane.adapter =
            DualPaneAdapter(
                context = this,
                onClick = { entry -> onEntryClick(pane, entry) },
                onLongClick = { entry -> onEntryLongClick(pane, entry) },
                onSelectionChanged = { refreshSelectionBar() },
            )
        pane.list.layoutManager = LinearLayoutManager(this)
        pane.list.adapter = pane.adapter
        pane.up.setOnClickListener { up(pane) }
    }

    private fun activePane(): Pane = if (activePane == 0) paneA else paneB

    private fun otherPane(): Pane = if (activePane == 0) paneB else paneA

    private fun applyResponsiveLayout() {
        val wide = NekoWindow.isWide(this)
        if (wide) {
            paneSwitcher.visibility = View.GONE
            paneA.root.visibility = View.VISIBLE
            paneB.root.visibility = View.VISIBLE
            paneDivider.visibility = View.VISIBLE
        } else {
            paneSwitcher.visibility = View.VISIBLE
            paneDivider.visibility = View.GONE
            paneA.root.visibility = if (activePane == 0) View.VISIBLE else View.GONE
            paneB.root.visibility = if (activePane == 1) View.VISIBLE else View.GONE
            updatePaneTabs()
        }
    }

    private fun updatePaneTabs() {
        val activeBg = R.drawable.neko_primary_button
        val idleBg = R.drawable.neko_outline_button
        paneTabA.setBackgroundResource(if (activePane == 0) activeBg else idleBg)
        paneTabA.setTextColor(
            if (activePane == 0) 0xFFFFFFFF.toInt() else accentColor(),
        )
        paneTabB.setBackgroundResource(if (activePane == 1) activeBg else idleBg)
        paneTabB.setTextColor(
            if (activePane == 1) 0xFFFFFFFF.toInt() else accentColor(),
        )
    }

    private fun accentColor(): Int {
        val typed = obtainStyledAttributes(intArrayOf(android.R.attr.colorAccent))
        return try {
            typed.getColor(0, 0xFF7A59.toInt())
        } finally {
            typed.recycle()
        }
    }

    private fun switchActivePane(index: Int) {
        if (activePane == index) return
        cancelSelectionSilently()
        activePane = index
        applyResponsiveLayout()
    }

    private fun navigate(pane: Pane, dir: File, animate: Boolean) {
        if (!dir.exists() || !dir.isDirectory) {
            Toast.makeText(this, R.string.dual_pane_empty, Toast.LENGTH_SHORT).show()
            return
        }
        pane.dir = dir
        pane.path.text = dir.absolutePath
        val children =
            try {
                dir.listFiles()?.toList().orEmpty()
            } catch (_: Exception) {
                emptyList()
            }
        val entries =
            children
                .map { file ->
                    DualPaneEntry(
                        file = file,
                        isDirectory = file.isDirectory,
                        size = if (file.isFile) file.length() else 0L,
                        modified = file.lastModified(),
                    )
                }
                .sortedWith(
                    compareBy<DualPaneEntry> { !it.isDirectory }
                        .thenBy { it.file.name.lowercase(Locale.getDefault()) },
                )
        pane.adapter.submit(entries)
        pane.empty.visibility = if (entries.isEmpty()) View.VISIBLE else View.GONE
        pane.up.alpha = if (dir.parentFile != null) 1f else 0.4f
        if (animate) {
            pane.list.alpha = 0f
            pane.list.animate().alpha(1f).setDuration(140).start()
        }
    }

    private fun up(pane: Pane) {
        if (busy) return
        if (pane.adapter.isSelectionMode()) {
            cancelSelection()
            return
        }
        val parent = pane.dir.parentFile ?: return
        if (parent.canRead()) navigate(pane, parent, animate = true)
    }

    private fun onEntryClick(pane: Pane, entry: DualPaneEntry) {
        if (busy) return
        if (entry.isDirectory) {
            navigate(pane, entry.file, animate = true)
        } else {
            openFile(entry.file)
        }
    }

    private fun onEntryLongClick(pane: Pane, entry: DualPaneEntry) {
        if (busy) return
        // only one pane selects at a time
        val other = if (pane === paneA) paneB else paneA
        other.adapter.exitSelection()
        if (activePane != (if (pane === paneA) 0 else 1)) {
            activePane = if (pane === paneA) 0 else 1
            applyResponsiveLayout()
        }
        pane.adapter.enterSelection(entry)
        refreshSelectionBar()
    }

    private fun isSelectionMode(): Boolean = paneA.adapter.isSelectionMode() || paneB.adapter.isSelectionMode()

    private fun cancelSelectionSilently() {
        paneA.adapter.exitSelection()
        paneB.adapter.exitSelection()
        selectionBar.visibility = View.GONE
    }

    private fun cancelSelection() {
        cancelSelectionSilently()
    }

    private fun refreshSelectionBar() {
        val pane = activePane()
        val count = pane.adapter.selectedCount()
        if (!pane.adapter.isSelectionMode() || count == 0) {
            selectionBar.visibility = View.GONE
            return
        }
        selectionBar.visibility = View.VISIBLE
        selectionCount.text = getString(R.string.dual_pane_selected, count)
    }

    private fun openFile(file: File) {
        if (FileUtils.openWithBuiltIn(this, file)) return
        try {
            val uri = FileProvider.getUriForFile(this, packageName, file)
            val mime = MimeTypes.getMimeType(file.absolutePath, false)
            val intent =
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, mime)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(intent, getString(R.string.open_with)))
        } catch (e: Exception) {
            NekoLog.w(LogTag.FILE_OP, "dual pane open file failed", e)
            Toast.makeText(this, R.string.no_app_found, Toast.LENGTH_SHORT).show()
        }
    }

    private fun copySelected(move: Boolean) {
        if (busy) return
        val source = activePane()
        val dest = otherPane()
        val selected = source.adapter.selectedEntries()
        if (selected.isEmpty()) return
        val destDir = dest.dir
        if (source.dir.absolutePath == destDir.absolutePath) {
            Toast.makeText(this, R.string.dual_pane_same_dir, Toast.LENGTH_SHORT).show()
            return
        }
        busy = true
        Thread {
                var ok = 0
                var failed = 0
                var intoSelf = false
                for (entry in selected) {
                    if (entry.isDirectory && DualPaneOps.isInside(destDir, entry.file)) {
                        intoSelf = true
                        failed++
                        continue
                    }
                    val target =
                        if (move) DualPaneOps.moveInto(entry.file, destDir)
                        else DualPaneOps.copyInto(entry.file, destDir)
                    if (target != null) ok++ else failed++
                }
                runOnUiThread {
                    busy = false
                    if (!isFinishing) {
                        source.adapter.exitSelection()
                        navigate(source, source.dir, animate = false)
                        navigate(dest, destDir, animate = false)
                        refreshSelectionBar()
                        val message =
                            getString(
                                if (move) R.string.dual_pane_moved else R.string.dual_pane_copied,
                                ok,
                            ) + if (failed > 0) " · " + getString(R.string.dual_pane_failed, failed) else ""
                        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
                        if (intoSelf) {
                            Toast.makeText(this, R.string.dual_pane_into_self, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            .start()
    }

    private fun confirmDeleteSelected() {
        if (busy) return
        val pane = activePane()
        val selected = pane.adapter.selectedEntries()
        if (selected.isEmpty()) return
        AlertDialog.Builder(this)
            .setTitle(R.string.dual_pane_delete_confirm_title)
            .setMessage(getString(R.string.dual_pane_delete_confirm_msg, selected.size))
            .setPositiveButton(R.string.delete) { _, _ -> deleteSelected(pane, selected) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun deleteSelected(pane: Pane, selected: List<DualPaneEntry>) {
        busy = true
        Thread {
                var ok = 0
                var failed = 0
                for (entry in selected) {
                    if (DualPaneOps.deleteRecursive(entry.file)) ok++ else failed++
                }
                runOnUiThread {
                    busy = false
                    if (!isFinishing) {
                        pane.adapter.exitSelection()
                        navigate(pane, pane.dir, animate = false)
                        refreshSelectionBar()
                        val message =
                            getString(R.string.dual_pane_deleted, ok) +
                                if (failed > 0) " · " + getString(R.string.dual_pane_failed, failed) else ""
                        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .start()
    }

    /** Formats the total size of the current selection for accessibility announcements. */
    @Suppress("unused")
    private fun selectionSummary(pane: Pane): String =
        Formatter.formatShortFileSize(this, pane.adapter.selectedEntries().sumOf { it.size })
}
