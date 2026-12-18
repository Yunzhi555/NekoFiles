/*
 * Copyright (C) 2014-2026 NekoFiles contributors.
 * This file is part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
 */
package com.amaze.filemanager.ui.activities

import android.os.Bundle
import android.os.Environment
import android.text.format.Formatter
import android.view.View
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.AppCompatButton
import androidx.appcompat.widget.Toolbar
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.amaze.filemanager.R
import com.amaze.filemanager.logging.LogTag
import com.amaze.filemanager.logging.NekoLog
import com.amaze.filemanager.ui.activities.superclasses.ThemedActivity
import com.amaze.filemanager.ui.cleanup.CleanupAdapter
import com.amaze.filemanager.ui.cleanup.CleanupAdvisor
import com.amaze.filemanager.ui.cleanup.CleanupGroup
import com.amaze.filemanager.ui.cleanup.CleanupKind
import java.io.File
import java.util.concurrent.Executors

/**
 * Cleanup suggestions page: scans the current storage root, groups reclaimable items into
 * checkable suggestions and deletes the selected ones after confirmation.
 */
class CleanupAdvisorActivity : ThemedActivity() {
    private lateinit var summary: TextView
    private lateinit var progress: ProgressBar
    private lateinit var emptyView: TextView
    private lateinit var list: RecyclerView
    private lateinit var executeButton: AppCompatButton
    private lateinit var adapter: CleanupAdapter

    private val executor = Executors.newSingleThreadExecutor()
    private var root: File? = null
    private var scanning = false
    private var groups: List<CleanupGroup> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_cleanup_advisor)

        val toolbar = findViewById<Toolbar>(R.id.cleanupToolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.cleanup_advisor_title)
        initStatusBarResources(findViewById(R.id.cleanupRoot))

        summary = findViewById(R.id.cleanupSummary)
        progress = findViewById(R.id.cleanupProgress)
        emptyView = findViewById(R.id.cleanupEmpty)
        list = findViewById(R.id.cleanupList)
        executeButton = findViewById(R.id.cleanupExecuteButton)

        val path = intent.getStringExtra(EXTRA_ROOT)
        val chosen =
            if (!path.isNullOrBlank()) File(path) else Environment.getExternalStorageDirectory()
        root = chosen
        supportActionBar?.subtitle = chosen.absolutePath

        adapter =
            CleanupAdapter { group ->
                val count = group.files.size
                when (group.kind) {
                    CleanupKind.JUNK_FILES ->
                        getString(R.string.cleanup_kind_junk_files) to
                            getString(R.string.cleanup_detail_files, count)
                    CleanupKind.JUNK_FOLDERS ->
                        getString(R.string.cleanup_kind_junk_folders) to
                            getString(R.string.cleanup_detail_folders, count)
                    CleanupKind.DUPLICATE_COPIES ->
                        getString(R.string.cleanup_kind_duplicates) to
                            getString(R.string.cleanup_detail_duplicates, count)
                    CleanupKind.EMPTY_FOLDERS ->
                        getString(R.string.cleanup_kind_empty_folders) to
                            getString(R.string.cleanup_detail_folders, count)
                    CleanupKind.INSTALLERS ->
                        getString(R.string.cleanup_kind_installers) to
                            getString(R.string.cleanup_detail_files, count)
                }
            }
        list.layoutManager = LinearLayoutManager(this)
        list.adapter = adapter
        executeButton.setOnClickListener { confirmCleanup() }

        scan()
    }

    private fun scan() {
        val target = root ?: return
        if (scanning) return
        scanning = true
        groups = emptyList()
        adapter.submit(emptyList()) { false }
        progress.visibility = View.VISIBLE
        emptyView.visibility = View.GONE
        list.visibility = View.INVISIBLE
        summary.setText(R.string.cleanup_scanning)
        executeButton.isEnabled = false
        executeButton.setText(R.string.cleanup_execute)
        executor.execute {
            val result =
                try {
                    CleanupAdvisor.scan(target)
                } catch (e: Exception) {
                    NekoLog.w(LogTag.FILE_OP, "cleanup scan failed", e)
                    emptyList()
                }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                scanning = false
                progress.visibility = View.GONE
                groups = result
                adapter.submit(result) { group -> group.kind != CleanupKind.INSTALLERS }
                val empty = result.isEmpty()
                emptyView.visibility = if (empty) View.VISIBLE else View.GONE
                list.visibility = if (empty) View.GONE else View.VISIBLE
                val totalBytes = result.sumOf { it.totalBytes }
                val totalFiles = result.sumOf { it.files.size }
                summary.text =
                    getString(
                        R.string.cleanup_summary,
                        Formatter.formatFileSize(this, totalBytes),
                        totalFiles,
                    )
                executeButton.isEnabled = result.isNotEmpty()
            }
        }
    }

    private fun confirmCleanup() {
        val files = adapter.selectedFiles()
        if (files.isEmpty()) {
            Toast.makeText(this, R.string.cleanup_nothing_selected, Toast.LENGTH_SHORT).show()
            return
        }
        val bytes = adapter.selectedBytes()
        AlertDialog.Builder(this)
            .setTitle(R.string.cleanup_confirm_title)
            .setMessage(
                getString(
                    R.string.cleanup_confirm_message,
                    files.size,
                    Formatter.formatFileSize(this, bytes),
                ),
            )
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.cleanup_confirm_action) { _, _ -> executeCleanup(files) }
            .show()
    }

    private fun executeCleanup(files: List<File>) {
        if (scanning) return
        scanning = true
        executeButton.isEnabled = false
        progress.visibility = View.VISIBLE
        executor.execute {
            var deleted = 0
            var failed = 0
            for (file in files) {
                val ok =
                    try {
                        if (file.isDirectory) deleteRecursive(file) else !file.exists() || file.delete()
                    } catch (e: Exception) {
                        NekoLog.w(LogTag.FILE_OP, "cleanup delete failed", e)
                        false
                    }
                if (ok) deleted++ else failed++
            }
            NekoLog.i(LogTag.FILE_OP, "cleanup finished deleted=$deleted failed=$failed")
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                scanning = false
                Toast.makeText(
                    this,
                    getString(R.string.cleanup_result, deleted, failed),
                    Toast.LENGTH_SHORT,
                ).show()
                scan()
            }
        }
    }

    private fun deleteRecursive(file: File): Boolean {
        if (!file.exists()) return true
        if (file.isDirectory) {
            val children = file.listFiles()
            if (children != null) {
                for (child in children) {
                    if (!deleteRecursive(child)) return false
                }
            }
        }
        return file.delete()
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    companion object {
        const val EXTRA_ROOT = "neko_cleanup_root"
    }
}
