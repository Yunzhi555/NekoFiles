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
package com.amaze.filemanager.ui.activities

import android.os.Bundle
import android.text.format.DateFormat
import android.text.format.Formatter
import android.view.MenuItem
import android.view.View
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.AppCompatButton
import androidx.appcompat.widget.AppCompatEditText
import androidx.appcompat.widget.SwitchCompat
import androidx.appcompat.widget.Toolbar
import androidx.preference.PreferenceManager
import com.afollestad.materialdialogs.MaterialDialog
import com.amaze.filemanager.R
import com.amaze.filemanager.searchindex.IndexStats
import com.amaze.filemanager.searchindex.SearchIndexManager
import com.amaze.filemanager.searchindex.SearchIndexManager.IndexProgress
import com.amaze.filemanager.ui.activities.superclasses.ThemedActivity
import java.util.Date
import kotlin.concurrent.thread

/** Management page for the optional background search index. */
class SearchIndexActivity : ThemedActivity() {

    private lateinit var indexSwitch: SwitchCompat
    private lateinit var descriptionText: TextView
    private lateinit var statusText: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var progressText: TextView
    private lateinit var rebuildButton: AppCompatButton
    private lateinit var pauseButton: AppCompatButton
    private lateinit var cancelButton: AppCompatButton
    private lateinit var clearButton: AppCompatButton
    private lateinit var excludedInput: AppCompatEditText
    private lateinit var saveExcludedButton: AppCompatButton

    private var suppressSwitchCallback = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_search_index)

        val toolbar = findViewById<Toolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.search_index_title)
        initStatusBarResources(findViewById(R.id.search_index_root))

        indexSwitch = findViewById(R.id.searchIndexSwitch)
        descriptionText = findViewById(R.id.searchIndexDescription)
        statusText = findViewById(R.id.searchIndexStatusText)
        progressBar = findViewById(R.id.searchIndexProgress)
        progressText = findViewById(R.id.searchIndexProgressText)
        rebuildButton = findViewById(R.id.searchIndexRebuildButton)
        pauseButton = findViewById(R.id.searchIndexPauseButton)
        cancelButton = findViewById(R.id.searchIndexCancelButton)
        clearButton = findViewById(R.id.searchIndexClearButton)
        excludedInput = findViewById(R.id.searchIndexExcludedInput)
        saveExcludedButton = findViewById(R.id.searchIndexSaveExcludedButton)

        indexSwitch.isChecked = SearchIndexManager.isEnabled(this)
        indexSwitch.setOnCheckedChangeListener { _, checked ->
            if (suppressSwitchCallback) return@setOnCheckedChangeListener
            if (checked) {
                if (!SearchIndexManager.isIntroShown(this)) {
                    showIntroDialog()
                } else {
                    enableIndex(true)
                }
            } else {
                SearchIndexManager.setEnabled(this, false)
                if (SearchIndexManager.building) SearchIndexManager.cancel(this)
                refresh()
                updateButtons()
            }
        }

        excludedInput.setText(
            PreferenceManager.getDefaultSharedPreferences(this)
                .getString(SearchIndexManager.PREF_EXCLUDED, SearchIndexManager.DEFAULT_EXCLUDED)
        )

        rebuildButton.setOnClickListener {
            if (SearchIndexManager.building) {
                Toast.makeText(this, R.string.search_index_building_busy, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            confirm(
                R.string.search_index_rebuild_confirm_title,
                R.string.search_index_rebuild_confirm_content,
                R.string.search_index_update_now,
            ) {
                thread {
                    SearchIndexManager.clearIndex(this)
                    runOnUiThread {
                        refresh()
                        if (SearchIndexManager.isEnabled(this)) SearchIndexManager.start(this)
                    }
                }
            }
        }

        pauseButton.setOnClickListener {
            if (!SearchIndexManager.building) return@setOnClickListener
            if (SearchIndexManager.paused) {
                SearchIndexManager.resume(this)
            } else {
                SearchIndexManager.pause(this)
            }
            updateButtons()
        }

        cancelButton.setOnClickListener {
            if (SearchIndexManager.building) {
                SearchIndexManager.cancel(this)
                Toast.makeText(this, R.string.search_index_cancelling, Toast.LENGTH_SHORT).show()
            }
        }

        clearButton.setOnClickListener {
            if (SearchIndexManager.building) {
                Toast.makeText(this, R.string.search_index_building_busy, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            confirm(
                R.string.search_index_clear_confirm_title,
                R.string.search_index_clear_confirm_content,
                R.string.search_index_clear,
            ) {
                thread {
                    SearchIndexManager.clearIndex(this)
                    runOnUiThread {
                        Toast.makeText(this, R.string.search_index_cleared, Toast.LENGTH_SHORT)
                            .show()
                        refresh()
                        updateButtons()
                    }
                }
            }
        }

        saveExcludedButton.setOnClickListener {
            val raw = excludedInput.text?.toString()?.trim().orEmpty()
            SearchIndexManager.setExcludedNames(this, raw)
            Toast.makeText(this, R.string.search_index_excluded_saved, Toast.LENGTH_SHORT).show()
        }

        SearchIndexManager.progress.observe(this) { progress -> applyProgress(progress) }
    }

    override fun onResume() {
        super.onResume()
        refresh()
        updateButtons()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    private fun enableIndex(startBuild: Boolean) {
        SearchIndexManager.setEnabled(this, true)
        if (startBuild) SearchIndexManager.start(this)
        refresh()
        updateButtons()
    }

    private fun showIntroDialog() {
        val builder = MaterialDialog.Builder(this)
        builder.theme(appTheme.materialDialogTheme)
        builder.title(R.string.search_index_intro_title)
        builder.content(R.string.search_index_intro_content)
        builder.positiveText(R.string.search_index_intro_enable)
        builder.negativeText(R.string.cancel)
        builder.positiveColor(getAccent())
        builder.negativeColor(getAccent())
        builder.onPositive { dialog, _ ->
            SearchIndexManager.markIntroShown(this)
            dialog.dismiss()
            enableIndex(true)
        }
        builder.onNegative { dialog, _ ->
            dialog.dismiss()
            revertSwitch()
        }
        builder.cancelListener { revertSwitch() }
        builder.show()
    }

    private fun revertSwitch() {
        suppressSwitchCallback = true
        indexSwitch.isChecked = false
        suppressSwitchCallback = false
    }

    private fun confirm(
        titleRes: Int,
        contentRes: Int,
        positiveRes: Int,
        action: () -> Unit,
    ) {
        val builder = MaterialDialog.Builder(this)
        builder.theme(appTheme.materialDialogTheme)
        builder.title(titleRes)
        builder.content(contentRes)
        builder.positiveText(positiveRes)
        builder.negativeText(R.string.cancel)
        builder.positiveColor(getAccent())
        builder.negativeColor(getAccent())
        builder.onPositive { dialog, _ ->
            dialog.dismiss()
            action()
        }
        builder.show()
    }

    private fun refresh() {
        thread {
            val stats =
                try {
                    SearchIndexManager.stats(this)
                } catch (t: Throwable) {
                    null
                }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                applyStats(stats)
            }
        }
    }

    private fun applyStats(stats: IndexStats?) {
        if (stats == null) {
            statusText.setText(R.string.search_index_status_unavailable)
            return
        }
        val sb = StringBuilder()
        sb.append(
            getString(
                if (stats.enabled) R.string.search_index_status_enabled
                else R.string.search_index_status_disabled
            )
        )
        sb.append('\n')
        if (stats.entryCount > 0) {
            sb.append(getString(R.string.search_index_stats_count, stats.entryCount))
            sb.append('\n')
            sb.append(
                getString(
                    R.string.search_index_stats_size,
                    Formatter.formatShortFileSize(this, stats.databaseBytes),
                )
            )
            sb.append('\n')
            if (stats.lastScanTime > 0) {
                val date = Date(stats.lastScanTime)
                val formatted =
                    DateFormat.getDateFormat(this).format(date) +
                        " " +
                        DateFormat.getTimeFormat(this).format(date)
                sb.append(getString(R.string.search_index_stats_last, formatted))
            }
        } else {
            sb.append(getString(R.string.search_index_stats_empty))
        }
        statusText.text = sb.toString()
        updateButtons()
    }

    private fun updateButtons() {
        val building = SearchIndexManager.building
        pauseButton.isEnabled = building
        pauseButton.alpha = if (building) 1f else 0.4f
        pauseButton.setText(
            if (SearchIndexManager.paused) R.string.search_index_resume
            else R.string.search_index_pause
        )
        cancelButton.isEnabled = building
        cancelButton.alpha = if (building) 1f else 0.4f
        val enabled = SearchIndexManager.isEnabled(this)
        rebuildButton.isEnabled = !building
        rebuildButton.alpha = if (building) 0.4f else 1f
        rebuildButton.setText(
            if (enabled) R.string.search_index_update_now else R.string.search_index_build
        )
        clearButton.isEnabled = !building
        clearButton.alpha = if (building) 0.4f else 1f
    }

    private fun applyProgress(progress: IndexProgress) {
        if (progress.running) {
            progressBar.visibility = View.VISIBLE
            progressText.visibility = View.VISIBLE
            if (progress.total > 0) {
                progressBar.progress = (progress.processed * 100 / progress.total).coerceIn(0, 100)
            } else {
                progressBar.progress = 0
            }
            progressText.text =
                if (progress.paused) {
                    getString(
                        R.string.search_index_progress_paused,
                        progress.processed,
                        progress.currentPath,
                    )
                } else {
                    getString(
                        R.string.search_index_progress,
                        progress.processed,
                        progress.total.coerceAtLeast(progress.processed),
                        progress.currentPath,
                    )
                }
        } else {
            progressBar.visibility = View.GONE
            progressText.visibility = View.GONE
            refresh()
        }
        updateButtons()
    }
}
