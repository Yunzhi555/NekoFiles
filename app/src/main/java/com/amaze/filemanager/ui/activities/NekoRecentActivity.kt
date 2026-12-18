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

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.AppCompatImageView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.amaze.filemanager.R
import com.amaze.filemanager.ui.activities.superclasses.ThemedActivity
import com.amaze.filemanager.ui.batch.BatchFileOps
import com.amaze.filemanager.ui.quickaccess.QuickAccessStatsManager
import com.amaze.filemanager.ui.quickaccess.QuickUiColors
import com.amaze.filemanager.ui.quickaccess.RecentAdapter
import com.amaze.filemanager.ui.quickaccess.RecentFile
import com.amaze.filemanager.ui.rename.BatchRenameDialog
import com.amaze.filemanager.ui.selection.showTimeFilterDialog
import com.amaze.filemanager.ui.selection.showTypeFilterDialog
import com.amaze.filemanager.ui.theme.AppTheme
import java.io.File
import java.util.concurrent.Executors

/** List of recently modified files, opened from the "Recent" public shortcut. */
class NekoRecentActivity : ThemedActivity() {
    private val executor = Executors.newSingleThreadExecutor()
    private val statsManager by lazy { QuickAccessStatsManager(this) }
    private lateinit var adapter: RecentAdapter
    private lateinit var emptyView: TextView
    private lateinit var selectionBar: View
    private lateinit var selectionCount: TextView
    private lateinit var selectButton: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_neko_recent)

        val colors = QuickUiColors.forTheme(appTheme != AppTheme.LIGHT, getAccent())
        val root = findViewById<View>(R.id.recentRoot)
        val header = findViewById<View>(R.id.recentHeader)
        val title = findViewById<TextView>(R.id.recentTitle)
        val back = findViewById<AppCompatImageView>(R.id.recentBack)
        val list = findViewById<RecyclerView>(R.id.recentList)
        emptyView = findViewById(R.id.recentEmpty)
        selectButton = findViewById(R.id.recentSelect)
        selectionBar = findViewById(R.id.selectionBarRoot)
        selectionCount = findViewById(R.id.selectionCount)

        root.setBackgroundColor(colors.pageBackground)
        header.setBackgroundColor(getPrimary())
        title.setTextColor(android.graphics.Color.WHITE)
        back.imageTintList = android.content.res.ColorStateList.valueOf(android.graphics.Color.WHITE)
        back.setOnClickListener { finish() }
        emptyView.setTextColor(colors.textSecondary)
        selectButton.setTextColor(android.graphics.Color.WHITE)
        selectButton.setOnClickListener {
            adapter.enterSelection()
            updateSelectButton()
        }

        adapter =
            RecentAdapter(
                colors,
                onClick = { file ->
                    startActivity(
                        Intent(this, MainActivity::class.java).apply {
                            putExtra("path", file.path)
                        },
                    )
                },
                selectionListener = { active, count ->
                    if (active) com.amaze.filemanager.ui.NekoAnim.slideIn(selectionBar)
                    else com.amaze.filemanager.ui.NekoAnim.slideOut(selectionBar)
                    selectionCount.text = getString(R.string.selection_selected_count, count)
                    updateSelectButton()
                },
            )
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter

        setupSelectionBar()
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (adapter.isSelectionMode()) adapter.exitSelection() else finish()
                }
            },
        )

        reload()
        initStatusBarResources(root)
    }

    private fun updateSelectButton() {
        if (!::selectButton.isInitialized) return
        selectButton.visibility = if (adapter.isSelectionMode()) View.GONE else View.VISIBLE
    }

    private fun setupSelectionBar() {
        findViewById<View>(R.id.selectionSelectAll).setOnClickListener { adapter.selectAll() }
        findViewById<View>(R.id.selectionInverse).setOnClickListener { adapter.selectInverse() }
        findViewById<View>(R.id.selectionByType).setOnClickListener {
            showTypeFilterDialog(this) { filter ->
                if (!adapter.isSelectionMode()) adapter.enterSelection()
                adapter.selectByType(filter)
            }
        }
        findViewById<View>(R.id.selectionByTime).setOnClickListener {
            showTimeFilterDialog(this) { filter ->
                if (!adapter.isSelectionMode()) adapter.enterSelection()
                adapter.selectByTime(filter)
            }
        }
        findViewById<View>(R.id.selectionClose).setOnClickListener { adapter.exitSelection() }
        findViewById<View>(R.id.selectionCopy).setOnClickListener { batchCopyOrMove(true) }
        findViewById<View>(R.id.selectionMove).setOnClickListener { batchCopyOrMove(false) }
        findViewById<View>(R.id.selectionDelete).setOnClickListener { confirmBatchDelete() }
        findViewById<View>(R.id.selectionCompress).setOnClickListener { batchCompress() }
        findViewById<View>(R.id.selectionShare).setOnClickListener { batchShare() }
        findViewById<View>(R.id.selectionRename).setOnClickListener { batchRename() }
    }

    private fun reload() {
        executor.execute {
            val files = statsManager.queryRecent(200)
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    adapter.submit(files)
                    emptyView.visibility = if (files.isEmpty()) View.VISIBLE else View.GONE
                }
            }
        }
    }

    private fun selectedFiles(): List<File> =
        adapter.selectedItems().mapNotNull { File(it.path).takeIf { file -> file.exists() } }

    private fun showBatchResult(success: Int, failed: Int, doneRes: Int) {
        val msg =
            when {
                success > 0 && failed > 0 ->
                    getString(doneRes, success) + "，" + getString(R.string.batch_operation_failed, failed)
                success > 0 -> getString(doneRes, success)
                else -> getString(R.string.storage_action_failed)
            }
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    private fun batchCopyOrMove(copy: Boolean) {
        val files = selectedFiles()
        if (files.isEmpty()) return
        val startDir = files.first().parentFile ?: return
        BatchFileOps.showFolderPicker(
            this,
            getString(
                if (copy) R.string.storage_action_copy_to else R.string.storage_action_move_to
            ),
            startDir,
        ) { dest ->
            executor.execute {
                val result = BatchFileOps.copyOrMove(files, dest, copy)
                runOnUiThread {
                    showBatchResult(
                        result.success,
                        result.failed,
                        if (copy) R.string.batch_copy_done else R.string.batch_move_done,
                    )
                    adapter.exitSelection()
                    reload()
                }
            }
        }
    }

    private fun confirmBatchDelete() {
        val files = selectedFiles()
        if (files.isEmpty()) return
        AlertDialog.Builder(this)
            .setTitle(R.string.batch_delete_confirm_title)
            .setMessage(getString(R.string.batch_delete_confirm_content, files.size))
            .setPositiveButton(R.string.delete) { _, _ ->
                executor.execute {
                    val result = BatchFileOps.delete(files)
                    runOnUiThread {
                        showBatchResult(result.success, result.failed, R.string.batch_delete_done)
                        adapter.exitSelection()
                        reload()
                    }
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun batchShare() {
        val files = selectedFiles().filter { it.isFile }
        if (files.isEmpty()) {
            Toast.makeText(this, R.string.batch_share_empty, Toast.LENGTH_SHORT).show()
            return
        }
        BatchFileOps.share(this, files, appTheme, getAccent())
        adapter.exitSelection()
    }

    private fun batchCompress() {
        val files = selectedFiles()
        if (files.isEmpty()) return
        val targetDir = files.first().parentFile
        executor.execute {
            val target = BatchFileOps.compress(files, targetDir)
            runOnUiThread {
                if (target != null) {
                    Toast.makeText(
                            this,
                            getString(R.string.batch_compress_done, target.absolutePath),
                            Toast.LENGTH_LONG,
                        )
                        .show()
                    adapter.exitSelection()
                    reload()
                } else {
                    Toast.makeText(this, R.string.batch_compress_failed, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun batchRename() {
        val files = selectedFiles()
        if (files.isEmpty()) return
        BatchRenameDialog.show(this, files) {
            adapter.exitSelection()
            reload()
        }
    }

    override fun onDestroy() {
        statsManager.shutdown()
        executor.shutdownNow()
        super.onDestroy()
    }
}
