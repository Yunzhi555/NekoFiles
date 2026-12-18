/*
 * Copyright (C) 2014-2026 Arpit Khurana <arpitkh96@gmail.com>, Vishal Nehra <vishalmeham2@gmail.com>,
 * Emmanuel Messulam<emmanuelbendavid@gmail.com>, Raymond Lai <airwave209gt at gmail.com> and Contributors.
 *
 * This file is part of Amaze File Manager.
 *
 * Amaze File Manager is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package com.amaze.filemanager.ui.activities

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.MenuItem
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.SwitchCompat
import androidx.appcompat.widget.Toolbar
import androidx.core.content.FileProvider
import androidx.preference.PreferenceManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.amaze.filemanager.R
import com.amaze.filemanager.adapters.LogAdapter
import com.amaze.filemanager.logging.LogEntry
import com.amaze.filemanager.logging.LogLevel
import com.amaze.filemanager.logging.LogStore
import com.amaze.filemanager.logging.NekoLog
import com.amaze.filemanager.ui.activities.superclasses.ThemedActivity
import com.amaze.filemanager.ui.fragments.preferencefragments.PreferencesConstants

class LogViewerActivity : ThemedActivity(), LogStore.Listener {
    private lateinit var levelSpinner: Spinner
    private lateinit var searchEditText: EditText
    private lateinit var redactSwitch: SwitchCompat
    private lateinit var sizeText: TextView
    private lateinit var logRecycler: RecyclerView
    private lateinit var adapter: LogAdapter
    private lateinit var store: LogStore

    private var allEntries: List<LogEntry> = emptyList()
    private var selectedLevel: LogLevel? = null
    private var keyword: String = ""
    private var redactPaths: Boolean = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_log_viewer)

        store = LogStore.getInstance()
        redactPaths =
            PreferenceManager.getDefaultSharedPreferences(this)
                .getBoolean(PreferencesConstants.PREFERENCE_LOG_REDACT_PATHS, true)

        val toolbar = findViewById<Toolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.log_viewer_title)
        initStatusBarResources(findViewById(R.id.log_root))

        levelSpinner = findViewById(R.id.levelSpinner)
        searchEditText = findViewById(R.id.searchEditText)
        redactSwitch = findViewById(R.id.redactSwitch)
        sizeText = findViewById(R.id.sizeText)
        logRecycler = findViewById(R.id.logRecycler)

        setupLevelSpinner()
        setupList()
        setupFilters()
        setupActions()
        refreshEntries()
        updateSizeText()

        com.amaze.filemanager.ui.NekoAnim.stagger(findViewById(R.id.log_filter_bar), 0)
        com.amaze.filemanager.ui.NekoAnim.stagger(findViewById(R.id.logRecycler), 1)
        com.amaze.filemanager.ui.NekoAnim.stagger(findViewById(R.id.log_action_bar), 2)
    }

    override fun onStart() {
        super.onStart()
        store.addListener(this)
        refreshEntries()
        updateSizeText()
    }

    override fun onStop() {
        super.onStop()
        store.removeListener(this)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    private fun setupLevelSpinner() {
        val labels =
            listOf(
                getString(R.string.log_filter_all),
                getString(R.string.log_level_debug),
                getString(R.string.log_level_info),
                getString(R.string.log_level_warn),
                getString(R.string.log_level_error),
            )
        val spinnerAdapter =
            ArrayAdapter(this, android.R.layout.simple_spinner_item, labels).apply {
                setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
        levelSpinner.adapter = spinnerAdapter
        levelSpinner.onItemSelectedListener =
            object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(
                    parent: AdapterView<*>?,
                    view: View?,
                    position: Int,
                    id: Long,
                ) {
                    selectedLevel =
                        when (position) {
                            1 -> LogLevel.DEBUG
                            2 -> LogLevel.INFO
                            3 -> LogLevel.WARN
                            4 -> LogLevel.ERROR
                            else -> null
                        }
                    refreshEntries()
                }

                override fun onNothingSelected(parent: AdapterView<*>?) {
                    selectedLevel = null
                    refreshEntries()
                }
            }
    }

    private fun setupList() {
        adapter = LogAdapter(mutableListOf(), redactPaths)
        logRecycler.layoutManager = LinearLayoutManager(this)
        logRecycler.adapter = adapter
    }

    private fun setupFilters() {
        redactSwitch.isChecked = redactPaths
        redactSwitch.setOnCheckedChangeListener { _, isChecked ->
            redactPaths = isChecked
            PreferenceManager.getDefaultSharedPreferences(this)
                .edit()
                .putBoolean(PreferencesConstants.PREFERENCE_LOG_REDACT_PATHS, isChecked)
                .apply()
            adapter.setRedactPaths(isChecked)
            NekoLog.i(
                com.amaze.filemanager.logging.LogTag.LOG,
                "sensitive path redaction " + if (isChecked) "enabled" else "disabled",
            )
            updateSizeText()
        }

        searchEditText.addTextChangedListener(
            object : TextWatcher {
                override fun beforeTextChanged(
                    s: CharSequence?,
                    start: Int,
                    count: Int,
                    after: Int,
                ) = Unit

                override fun onTextChanged(
                    s: CharSequence?,
                    start: Int,
                    before: Int,
                    count: Int,
                ) = Unit

                override fun afterTextChanged(s: Editable?) {
                    keyword = s?.toString()?.trim()?.lowercase() ?: ""
                    refreshEntries()
                }
            },
        )
    }

    private fun setupActions() {
        findViewById<Button>(R.id.copyButton).setOnClickListener { copyLogs() }
        findViewById<Button>(R.id.exportButton).setOnClickListener { exportLogs() }
        findViewById<Button>(R.id.clearButton).setOnClickListener { confirmClear() }
    }

    private fun refreshEntries() {
        allEntries = store.snapshot()
        val filtered = allEntries.filter { matchesFilter(it) }
        adapter.setRedactPaths(redactPaths)
        adapter.replaceAll(filtered)
        if (filtered.isNotEmpty()) {
            logRecycler.scrollToPosition(filtered.size - 1)
        }
    }

    private fun matchesFilter(entry: LogEntry): Boolean {
        if (selectedLevel != null && entry.level.priority < selectedLevel!!.priority) {
            return false
        }
        if (keyword.isNotEmpty()) {
            val haystack =
                (entry.tag + " " + entry.level.label + " " + entry.message).lowercase()
            if (!haystack.contains(keyword)) return false
        }
        return true
    }

    private fun filteredEntries(): List<LogEntry> = allEntries.filter { matchesFilter(it) }

    private fun copyLogs() {
        val entries = filteredEntries()
        if (entries.isEmpty()) {
            Toast.makeText(this, R.string.log_copy_empty, Toast.LENGTH_SHORT).show()
            return
        }
        val text =
            entries.joinToString("\n") { it.format(redactPaths) }
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.log_clip_label), text))
        Toast.makeText(this, R.string.log_copied, Toast.LENGTH_SHORT).show()
    }

    private fun exportLogs() {
        val redact = redactPaths
        Toast.makeText(this, R.string.log_exporting, Toast.LENGTH_SHORT).show()
        Thread {
            try {
                val file = store.export(this, redact)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    shareExportedFile(file)
                }
            } catch (e: Exception) {
                NekoLog.e(com.amaze.filemanager.logging.LogTag.LOG, "log export failed", e)
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        Toast.makeText(
                            this,
                            R.string.log_export_failed,
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            }
        }.start()
    }

    private fun shareExportedFile(file: java.io.File) {
        try {
            val uri = FileProvider.getUriForFile(this, packageName, file)
            val intent =
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, getString(R.string.log_viewer_title))
                    clipData = ClipData.newRawUri("log", uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            startActivity(Intent.createChooser(intent, getString(R.string.log_export)))
        } catch (e: Exception) {
            NekoLog.e(com.amaze.filemanager.logging.LogTag.LOG, "share exported log failed", e)
            Toast.makeText(this, R.string.log_no_app_for_share, Toast.LENGTH_SHORT).show()
        }
    }

    private fun confirmClear() {
        AlertDialog
            .Builder(this)
            .setTitle(R.string.log_clear_confirm_title)
            .setMessage(R.string.log_clear_confirm_message)
            .setPositiveButton(R.string.log_clear) { _, _ ->
                store.clear()
                refreshEntries()
                updateSizeText()
                Toast.makeText(this, R.string.log_cleared, Toast.LENGTH_SHORT).show()
            }.setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun updateSizeText() {
        val size = LogStore.formatSize(store.getTotalLogSizeBytes())
        sizeText.text = getString(R.string.log_size_usage, size)
    }

    override fun onLogAdded(entry: LogEntry) {
        allEntries = store.snapshot()
        if (matchesFilter(entry)) {
            val wasAtBottom = !logRecycler.canScrollVertically(1)
            adapter.append(entry)
            if (wasAtBottom) {
                logRecycler.scrollToPosition(adapter.itemCount - 1)
            }
        }
        updateSizeText()
    }

    override fun onLogCleared() {
        allEntries = emptyList()
        adapter.replaceAll(emptyList())
        updateSizeText()
    }
}
