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

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.text.format.Formatter
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.widget.AppCompatButton
import androidx.appcompat.widget.AppCompatTextView
import androidx.appcompat.widget.Toolbar
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.preference.PreferenceManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.amaze.filemanager.R
import com.amaze.filemanager.adapters.StorageAnalyzerAdapter
import com.amaze.filemanager.adapters.StorageAnalyzerItem
import com.amaze.filemanager.filesystem.files.FileUtils
import com.amaze.filemanager.logging.LogTag
import com.amaze.filemanager.logging.NekoLog
import com.amaze.filemanager.ui.activities.superclasses.ThemedActivity
import com.amaze.filemanager.ui.batch.BatchFileOps
import com.amaze.filemanager.ui.dialogs.chooser.NekoChooserSheet
import com.amaze.filemanager.ui.dialogs.chooser.NekoDefaultOpen
import com.amaze.filemanager.ui.rename.BatchRenameDialog
import com.amaze.filemanager.ui.selection.showTimeFilterDialog
import com.amaze.filemanager.ui.selection.showTypeFilterDialog
import com.amaze.filemanager.ui.fragments.preferencefragments.PreferencesConstants
import com.amaze.filemanager.ui.icons.MimeTypes
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import java.util.PriorityQueue
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max

/**
 * Built-in storage analyzer: scans a storage volume and visualizes space usage by folder and by
 * largest files, with drill-down into sub folders. Items can be managed directly (open, rename,
 * copy, move, delete, share, properties) and the whole storage can be searched, including a
 * folders-only search mode and a global hidden-files toggle.
 */
class StorageAnalyzerActivity : ThemedActivity() {

    private lateinit var adapter: StorageAnalyzerAdapter
    private lateinit var recycler: RecyclerView
    private lateinit var pathText: TextView
    private lateinit var summarySizeText: TextView
    private lateinit var summaryDetailText: TextView
    private lateinit var scanProgress: ProgressBar
    private lateinit var scanStatusText: TextView
    private lateinit var tabFolders: AppCompatTextView
    private lateinit var tabLargeFiles: AppCompatTextView
    private lateinit var tabDuplicates: AppCompatTextView
    private lateinit var tabJunk: AppCompatTextView
    private lateinit var rootSpinner: Spinner
    private lateinit var searchInput: EditText
    private lateinit var searchClear: TextView
    private lateinit var searchScopeCurrent: AppCompatTextView
    private lateinit var searchScopeAll: AppCompatTextView
    private lateinit var searchOnlyFolders: AppCompatTextView
    private lateinit var selectionBar: View
    private lateinit var selectionCount: TextView

    private val executor = Executors.newSingleThreadExecutor()
    private val searchExecutor = Executors.newSingleThreadExecutor()
    private val opExecutor = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())

    private val roots = ArrayList<File>()
    private var currentRoot: File? = null
    private var currentDir: File? = null
    private var selectedTab = TAB_FOLDERS
    private val duplicateCandidates = HashMap<Long, MutableList<File>>()
    private val junkFiles = ArrayList<File>()
    private val junkDirs = ArrayList<File>()
    private var duplicateItems: List<StorageAnalyzerItem> = emptyList()
    private var duplicatesComputed = false

    private var searchScopeAllStorage = false
    private var onlyFoldersSearch = false
    private var suppressSearchTextWatcher = false
    private var searchToken = 0

    private val dirSizeCache = HashMap<String, Long>()
    private val scannedFiles = AtomicLong(0)

    private class TopFile(val file: File, val size: Long)

    private val topFiles = PriorityQueue<TopFile> { a, b -> a.size.compareTo(b.size) }

    @Volatile private var cancelRequested = false
    @Volatile private var scanToken = 0
    private var isScanning = false
    private val progressTicker =
        object : Runnable {
            override fun run() {
                if (!isScanning) return
                scanStatusText.text =
                    getString(R.string.storage_analyzer_scanning, scannedFiles.get())
                handler.postDelayed(this, 300)
            }
        }

    private val searchRunnable = Runnable { performSearch() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_storage_analyzer)

        val rootView = findViewById<View>(R.id.storage_root)
        val toolbar = findViewById<Toolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.storage_analyzer_title)
        initStatusBarResources(rootView)

        pathText = findViewById(R.id.pathText)
        summarySizeText = findViewById(R.id.summarySizeText)
        summaryDetailText = findViewById(R.id.summaryDetailText)
        scanProgress = findViewById(R.id.scanProgress)
        scanStatusText = findViewById(R.id.scanStatusText)
        tabFolders = findViewById(R.id.tabFolders)
        tabLargeFiles = findViewById(R.id.tabLargeFiles)
        tabDuplicates = findViewById(R.id.tabDuplicates)
        tabJunk = findViewById(R.id.tabJunk)
        rootSpinner = findViewById(R.id.rootSpinner)
        recycler = findViewById(R.id.storageRecycler)
        searchInput = findViewById(R.id.searchInput)
        searchClear = findViewById(R.id.searchClear)
        searchScopeCurrent = findViewById(R.id.searchScopeCurrent)
        searchScopeAll = findViewById(R.id.searchScopeAll)
        searchOnlyFolders = findViewById(R.id.searchOnlyFolders)

        adapter =
            StorageAnalyzerAdapter(
                onClick = { item ->
                    if (!isScanning) {
                        handleItemClick(item)
                    }
                },
                onMore = { item, _ ->
                    if (!isScanning) {
                        showItemActions(item)
                    }
                },
                selectionListener = { active, count -> updateSelectionBar(active, count) },
            )
        recycler.layoutManager = LinearLayoutManager(this)
        recycler.adapter = adapter
        setupSelectionBar()

        tabFolders.setOnClickListener {
            if (isScanning) return@setOnClickListener
            clearSearchIfNeeded()
            switchTab(TAB_FOLDERS)
        }
        tabLargeFiles.setOnClickListener {
            if (isScanning) return@setOnClickListener
            clearSearchIfNeeded()
            switchTab(TAB_LARGE)
        }
        tabDuplicates.setOnClickListener {
            if (isScanning) return@setOnClickListener
            clearSearchIfNeeded()
            switchTab(TAB_DUPLICATES)
        }
        tabJunk.setOnClickListener {
            if (isScanning) return@setOnClickListener
            clearSearchIfNeeded()
            switchTab(TAB_JUNK)
        }

        searchInput.addTextChangedListener(
            object : TextWatcher {
                override fun beforeTextChanged(
                    s: CharSequence?,
                    start: Int,
                    count: Int,
                    after: Int,
                ) {}

                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}

                override fun afterTextChanged(s: Editable?) {
                    if (suppressSearchTextWatcher) return
                    val text = s?.toString() ?: ""
                    searchClear.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
                    scheduleSearch()
                }
            },
        )
        searchClear.setOnClickListener { searchInput.setText("") }
        searchScopeCurrent.setOnClickListener {
            if (!searchScopeAllStorage) return@setOnClickListener
            searchScopeAllStorage = false
            updateSearchOptionUi()
            rerunSearchIfNeeded()
        }
        searchScopeAll.setOnClickListener {
            if (searchScopeAllStorage) return@setOnClickListener
            searchScopeAllStorage = true
            updateSearchOptionUi()
            rerunSearchIfNeeded()
        }
        searchOnlyFolders.setOnClickListener {
            onlyFoldersSearch = !onlyFoldersSearch
            updateSearchOptionUi()
            rerunSearchIfNeeded()
        }
        updateSearchOptionUi()

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    handleBack()
                }
            },
        )

        setupPermissionNotice()
        discoverRoots()
        setupRootSpinner()

        val initialRoot = roots.firstOrNull()
        if (initialRoot != null) {
            startRootScan(initialRoot)
        } else {
            Toast.makeText(this, R.string.storage_analyzer_empty, Toast.LENGTH_SHORT).show()
        }
        updateTabUi()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_storage_analyzer, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        menu.findItem(R.id.action_hidden_toggle)?.isChecked = showHiddenFiles()
        val selectItem = menu.findItem(R.id.action_select)
        if (selectItem != null) {
            selectItem.isVisible = !(::adapter.isInitialized && adapter.isSelectionMode())
            selectItem.isEnabled = !isScanning
        }
        menu.findItem(R.id.action_cleanup)?.isEnabled = !isScanning
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onResume() {
        super.onResume()
        updatePermissionNotice()
        invalidateOptionsMenu()
        // If storage permission was just granted after the first scan failed, rescan.
        val root = currentRoot
        if (root != null && dirSizeCache.isEmpty() && !isScanning && hasFullAccess()) {
            startRootScan(root)
        }
    }

    override fun onDestroy() {
        cancelRequested = true
        searchToken++
        handler.removeCallbacksAndMessages(null)
        executor.shutdownNow()
        searchExecutor.shutdownNow()
        opExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun appPrefs() = PreferenceManager.getDefaultSharedPreferences(this)

    private fun showHiddenFiles(): Boolean =
        appPrefs()
            .getBoolean(
                PreferencesConstants.PREFERENCE_SHOW_HIDDENFILES,
                false,
            )

    private fun hasFullAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            true
        }
    }

    private fun setupPermissionNotice() {
        val grant = findViewById<AppCompatButton>(R.id.grantButton)
        grant.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                try {
                    val intent =
                        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                            data = Uri.parse("package:$packageName")
                        }
                    startActivity(intent)
                } catch (e: Exception) {
                    startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                }
            }
        }
        updatePermissionNotice()
    }

    private fun updatePermissionNotice() {
        val notice = findViewById<View>(R.id.permissionNotice)
        notice.visibility = if (hasFullAccess()) View.GONE else View.VISIBLE
    }

    private fun discoverRoots() {
        roots.clear()
        val found = LinkedHashSet<File>()
        try {
            val sm = getSystemService(Context.STORAGE_SERVICE) as? StorageManager
            if (sm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                for (volume in sm.storageVolumes) {
                    val dir = volume.directory
                    if (dir != null && dir.exists() && dir.canRead()) found.add(dir)
                }
            }
        } catch (e: Exception) {
            NekoLog.w(LogTag.UI, "storage volume discovery failed", e)
        }
        try {
            val external = ContextCompat.getExternalFilesDirs(this, null)
            for (dir in external) {
                if (dir == null) continue
                var p: File? = dir
                while (p != null && p.name != "Android") p = p.parentFile
                val root = p?.parentFile
                if (root != null && root.exists() && root.canRead()) found.add(root)
            }
        } catch (e: Exception) {
            // ignore
        }
        val primary = Environment.getExternalStorageDirectory()
        if (primary != null && primary.exists()) found.add(primary)
        val sorted = found.sortedBy { it.absolutePath.length }
        roots.addAll(sorted)
        // Ensure the primary storage is first.
        if (primary != null && roots.remove(primary)) roots.add(0, primary)
    }

    private fun volumeLabel(root: File): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                val sm = getSystemService(Context.STORAGE_SERVICE) as StorageManager
                for (v in sm.storageVolumes) {
                    val dir = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) v.directory else null
                    val desc = v.getDescription(this)
                    if (dir != null && dir.absolutePath == root.absolutePath) {
                        return if (desc.isNullOrBlank()) root.absolutePath else desc
                    }
                }
            } catch (e: Exception) {
                // ignore and fall through
            }
        }
        return root.absolutePath
    }

    private fun setupRootSpinner() {
        if (roots.size <= 1) {
            rootSpinner.visibility = View.GONE
            return
        }
        rootSpinner.visibility = View.VISIBLE
        val labels = roots.map { volumeLabel(it) }
        rootSpinner.adapter =
            ArrayAdapter(this, android.R.layout.simple_spinner_item, labels).apply {
                setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
        rootSpinner.onItemSelectedListener =
            object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    val selected = roots.getOrNull(position) ?: return
                    if (selected.absolutePath != currentRoot?.absolutePath) {
                        clearSearchQuietly()
                        startRootScan(selected)
                    }
                }

                override fun onNothingSelected(parent: AdapterView<*>?) {}
            }
    }

    private fun updateSearchOptionUi() {
        val accent = getAccent()
        val secondary = summaryDetailText.currentTextColor
        searchScopeCurrent.setTextColor(if (searchScopeAllStorage) secondary else accent)
        searchScopeCurrent.paint.isFakeBoldText = !searchScopeAllStorage
        searchScopeCurrent.invalidate()
        searchScopeAll.setTextColor(if (searchScopeAllStorage) accent else secondary)
        searchScopeAll.paint.isFakeBoldText = searchScopeAllStorage
        searchScopeAll.invalidate()
        searchOnlyFolders.setTextColor(if (onlyFoldersSearch) accent else secondary)
        searchOnlyFolders.paint.isFakeBoldText = onlyFoldersSearch
        searchOnlyFolders.invalidate()
    }

    private fun switchTab(tab: Int) {
        if (isScanning) return
        if (selectedTab == tab) return
        if (adapter.isSelectionMode()) {
            adapter.exitSelection()
            invalidateOptionsMenu()
        }
        selectedTab = tab
        updateTabUi()
        renderCurrentTab()
    }

    private fun updateTabUi() {
        val accent = getAccent()
        val dark = appTheme != com.amaze.filemanager.ui.theme.AppTheme.LIGHT
        val inactive = if (dark) 0xFFB9C2D2.toInt() else 0xFF454C5C.toInt()
        val density = resources.displayMetrics.density
        val tabs = listOf(tabFolders, tabLargeFiles, tabDuplicates, tabJunk)
        tabs.forEachIndexed { index, view ->
            val selected = index == selectedTab
            val bg =
                GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 999f * density
                    if (selected) {
                        setColor((accent and 0x00FFFFFF) or 0x2E000000)
                        setStroke((1.5f * density).toInt(), accent)
                    } else {
                        setColor(0x00000000)
                        setStroke((1f * density).toInt(), if (dark) 0x33FFFFFF else 0x33808080)
                    }
                }
            view.background = bg
            view.isSelected = selected
            view.setTextColor(if (selected) accent else inactive)
            view.paint.isFakeBoldText = selected
            view.invalidate()
        }
    }

    private fun renderCurrentTab() {
        when (selectedTab) {
            TAB_FOLDERS -> currentDir?.let { renderDirectory(it) }
            TAB_LARGE -> renderLargeFiles()
            TAB_DUPLICATES -> renderDuplicates()
            TAB_JUNK -> renderJunk()
        }
    }

    private fun startRootScan(root: File, openAfterDir: File? = null) {
        val token = ++scanToken
        cancelRequested = false
        isScanning = true
        scannedFiles.set(0)
        dirSizeCache.clear()
        synchronized(topFiles) { topFiles.clear() }
        duplicateCandidates.clear()
        junkFiles.clear()
        junkDirs.clear()
        duplicateItems = emptyList()
        duplicatesComputed = false
        if (adapter.isSelectionMode()) adapter.exitSelection()
        currentRoot = root
        currentDir = root
        selectedTab = TAB_FOLDERS
        updateTabUi()
        adapter.submitList(emptyList())
        scanProgress.visibility = View.VISIBLE
        pathText.text = root.absolutePath
        summarySizeText.text = "…"
        summaryDetailText.text = ""
        scanStatusText.text = getString(R.string.storage_analyzer_scanning, 0)
        handler.removeCallbacks(progressTicker)
        handler.post(progressTicker)

        NekoLog.i(LogTag.UI, "storage analysis started")
        executor.execute {
            val visited = HashSet<String>()
            val total = computeDirSize(root, token, visited)
            val stat = try {
                StatFs(root.absolutePath)
            } catch (e: Exception) {
                null
            }
            val totalBytes = stat?.totalBytes ?: 0L
            val availBytes = stat?.availableBytes ?: 0L
            handler.post {
                if (token != scanToken) return@post
                isScanning = false
                handler.removeCallbacks(progressTicker)
                scanProgress.visibility = View.GONE
                scanStatusText.text = ""
                summaryDetailText.text =
                    getString(
                        R.string.storage_analyzer_summary_detail,
                        scannedFiles.get(),
                        Formatter.formatFileSize(this, availBytes),
                        Formatter.formatFileSize(this, totalBytes),
                    )
                val target = openAfterDir?.takeIf { it.exists() } ?: root
                currentDir = target
                pathText.text = target.absolutePath
                val query = searchInput.text.toString().trim()
                if (query.isNotEmpty()) {
                    performSearch()
                } else {
                    renderDirectory(target)
                }
                NekoLog.i(LogTag.UI, "storage analysis finished")
            }
        }
    }

    /** Computes total size of [dir] recursively, recording per-directory sizes in the cache. */
    private fun computeDirSize(
        dir: File,
        token: Int,
        visited: MutableSet<String>,
        insideJunk: Boolean = false,
    ): Long {
        if (cancelRequested || token != scanToken) return 0
        val canonical =
            try {
                dir.canonicalPath
            } catch (e: Exception) {
                dir.absolutePath
            }
        if (!visited.add(canonical)) return 0
        val children =
            try {
                dir.listFiles()
            } catch (e: Exception) {
                null
            } ?: return 0
        var total = 0L
        for (child in children) {
            if (cancelRequested || token != scanToken) break
            try {
                if (child.isDirectory) {
                    val lowerName = child.name.lowercase(Locale.ROOT)
                    val isJunkDir =
                        !insideJunk && lowerName in JUNK_DIR_NAMES && dir.parentFile != null
                    if (isJunkDir) {
                        junkDirs.add(child)
                    }
                    total +=
                        computeDirSize(child, token, visited, insideJunk || isJunkDir)
                } else if (child.isFile) {
                    val len = max(0L, child.length())
                    total += len
                    scannedFiles.incrementAndGet()
                    if (!insideJunk) {
                        if (len == 0L || isJunkFileName(child.name)) {
                            junkFiles.add(child)
                        }
                        if (len > 0) {
                            duplicateCandidates.getOrPut(len) { ArrayList() }.add(child)
                        }
                    }
                    if (len > 0) {
                        synchronized(topFiles) {
                            if (topFiles.size < TOP_FILES_LIMIT) {
                                topFiles.add(TopFile(child, len))
                            } else {
                                val smallest = topFiles.peek()
                                if (smallest != null && len > smallest.size) {
                                    topFiles.poll()
                                    topFiles.add(TopFile(child, len))
                                }
                            }
                        }
                    }
                }
            } catch (e: SecurityException) {
                // Skip unreadable entries.
            } catch (e: Exception) {
                // Ignore malformed entries.
            }
        }
        if (!insideJunk && !cancelRequested && token == scanToken) {
            try {
                if (children.isEmpty() && dir.parentFile != null) {
                    junkDirs.add(dir)
                }
            } catch (_: Exception) {
                // ignore
            }
        }
        if (!cancelRequested && token == scanToken) {
            dirSizeCache[dir.absolutePath] = total
        }
        return total
    }

    private fun enterDirectory(dir: File) {
        val root = currentRoot ?: return
        // Restrict navigation to the current storage root.
        if (!isInsideRoot(dir, root)) return
        clearSearchQuietly()
        currentDir = dir
        selectedTab = TAB_FOLDERS
        updateTabUi()
        pathText.text = dir.absolutePath
        val children =
            try {
                dir.listFiles()
            } catch (e: Exception) {
                null
            } ?: emptyArray()
        val missing = children.any { it.isDirectory && !dirSizeCache.containsKey(it.absolutePath) }
        if (!missing) {
            renderDirectory(dir)
            return
        }
        // Only part of this tree has been measured (e.g. after switching root earlier); scan it.
        val token = ++scanToken
        isScanning = true
        scanProgress.visibility = View.VISIBLE
        adapter.submitList(emptyList())
        handler.post(progressTicker)
        executor.execute {
            val visited = HashSet<String>()
            for (child in children) {
                if (cancelRequested || token != scanToken) break
                try {
                    if (child.isDirectory && !dirSizeCache.containsKey(child.absolutePath)) {
                        computeDirSize(child, token, visited)
                    }
                } catch (e: Exception) {
                    // skip
                }
            }
            handler.post {
                if (token != scanToken) return@post
                isScanning = false
                handler.removeCallbacks(progressTicker)
                scanProgress.visibility = View.GONE
                scanStatusText.text = ""
                renderDirectory(dir)
            }
        }
    }

    private fun isInsideRoot(dir: File, root: File): Boolean {
        val dirPath = dir.absolutePath
        val rootPath = root.absolutePath
        return dirPath == rootPath || dirPath.startsWith(rootPath + File.separator)
    }

    private fun handleBack() {
        if (adapter.isSelectionMode()) {
            adapter.exitSelection()
            invalidateOptionsMenu()
            return
        }
        val query = searchInput.text.toString().trim()
        if (query.isNotEmpty()) {
            searchInput.setText("")
            return
        }
        val dir = currentDir
        val root = currentRoot
        if (dir != null && root != null && dir.absolutePath != root.absolutePath) {
            val parent = dir.parentFile
            if (parent != null && isInsideRoot(parent, root)) {
                enterDirectory(parent)
                return
            }
        }
        finish()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            android.R.id.home -> {
                handleBack()
                return true
            }
            R.id.action_select -> {
                if (!isScanning) {
                    adapter.enterSelection()
                    invalidateOptionsMenu()
                }
                return true
            }
            R.id.action_hidden_toggle -> {
                val newValue = !showHiddenFiles()
                appPrefs()
                    .edit()
                    .putBoolean(
                        PreferencesConstants.PREFERENCE_SHOW_HIDDENFILES,
                        newValue,
                    )
                    .apply()
                item.isChecked = newValue
                NekoLog.i(LogTag.UI, "storage hidden files toggle=$newValue")
                refreshCurrentView()
                return true
            }
            R.id.action_cleanup -> {
                val root = currentRoot
                if (root != null) {
                    val intent = Intent(this, CleanupAdvisorActivity::class.java)
                    intent.putExtra(CleanupAdvisorActivity.EXTRA_ROOT, root.absolutePath)
                    startActivity(intent)
                }
                return true
            }
            R.id.action_rescan -> {
                val root = currentRoot ?: return true
                if (!isScanning) {
                    val dir = currentDir
                    startRootScan(root, dir)
                }
                return true
            }
        }
        return super.onOptionsItemSelected(item)
    }

    private fun dp(value: Int): Int = (resources.displayMetrics.density * value).toInt()

    // ---------------------------------------------------------------- search

    private fun scheduleSearch() {
        searchToken++
        handler.removeCallbacks(searchRunnable)
        val query = searchInput.text.toString().trim()
        if (query.isEmpty()) {
            exitSearch()
            return
        }
        handler.postDelayed(searchRunnable, 200)
    }

    private fun rerunSearchIfNeeded() {
        val query = searchInput.text.toString().trim()
        if (query.isNotEmpty()) {
            searchToken++
            handler.removeCallbacks(searchRunnable)
            handler.post(searchRunnable)
        } else {
            refreshCurrentView()
        }
    }

    private fun performSearch() {
        val query = searchInput.text.toString().trim()
        if (query.isEmpty()) return
        val root = currentRoot ?: return
        val start = if (searchScopeAllStorage) root else (currentDir ?: root)
        val token = ++searchToken
        val onlyFolders = onlyFoldersSearch
        val includeHidden = showHiddenFiles()
        scanStatusText.text = getString(R.string.storage_search_searching)
        searchExecutor.execute {
            val results = ArrayList<File>()
            val visited = HashSet<String>()
            val stack = ArrayDeque<File>()
            stack.add(start)
            while (stack.isNotEmpty() && results.size < MAX_SEARCH_RESULTS) {
                if (token != searchToken) return@execute
                val dir = stack.removeLast()
                val canonical = try {
                    dir.canonicalPath
                } catch (e: Exception) {
                    dir.absolutePath
                }
                if (!visited.add(canonical)) continue
                val children = try {
                    dir.listFiles()
                } catch (e: Exception) {
                    null
                } ?: continue
                for (child in children) {
                    if (token != searchToken || results.size >= MAX_SEARCH_RESULTS) break
                    val hidden = child.name.startsWith(".")
                    if (hidden && !includeHidden) continue
                    val isDir = try {
                        child.isDirectory
                    } catch (e: Exception) {
                        false
                    }
                    if (child.name.contains(query, ignoreCase = true)) {
                        if (!onlyFolders || isDir) {
                            results.add(child)
                        }
                    }
                    if (isDir) {
                        stack.add(child)
                    }
                }
            }
            handler.post {
                if (token != searchToken) return@post
                renderSearchResults(results)
            }
        }
    }

    private fun renderSearchResults(results: List<File>) {
        val sorted =
            results.sortedWith(
                compareByDescending<File> {
                    try {
                        it.isDirectory
                    } catch (e: Exception) {
                        false
                    }
                }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name },
            )
        val sizes = sorted.map { sizeOf(it) }
        val maxSize = max(sizes.maxOrNull() ?: 1L, 1L)
        val items =
            sorted.mapIndexed { index, file ->
                val size = sizes[index]
                val fraction = size.toFloat() / maxSize.toFloat()
                val isDir = try {
                    file.isDirectory
                } catch (e: Exception) {
                    false
                }
                StorageAnalyzerItem(
                    name = file.name,
                    path = file.absolutePath,
                    size = size,
                    isDirectory = isDir,
                    fraction = fraction,
                    color = palette[index % palette.size],
                    subtitle = file.absolutePath,
                    lastModified =
                        try {
                            file.lastModified()
                        } catch (e: Exception) {
                            0L
                        },
                )
            }
        adapter.submitList(items)
        scanStatusText.text =
            if (items.isEmpty()) {
                getString(R.string.storage_analyzer_empty)
            } else {
                getString(R.string.storage_search_results_count, items.size)
            }
    }

    private fun sizeOf(file: File): Long {
        return try {
            if (file.isDirectory) {
                dirSizeCache[file.absolutePath] ?: 0L
            } else {
                max(0L, file.length())
            }
        } catch (e: Exception) {
            0L
        }
    }

    private fun exitSearch() {
        searchToken++
        handler.removeCallbacks(searchRunnable)
        if (isScanning) return
        renderCurrentTab()
    }

    private fun clearSearchQuietly() {
        if (searchInput.text.toString().isEmpty()) return
        suppressSearchTextWatcher = true
        searchInput.setText("")
        searchClear.visibility = View.GONE
        suppressSearchTextWatcher = false
        searchToken++
        handler.removeCallbacks(searchRunnable)
    }

    private fun clearSearchIfNeeded() {
        clearSearchQuietly()
    }

    private fun refreshCurrentView() {
        val query = searchInput.text.toString().trim()
        if (query.isNotEmpty()) {
            searchToken++
            handler.removeCallbacks(searchRunnable)
            handler.post(searchRunnable)
        } else {
            if (!isScanning) renderCurrentTab()
        }
    }

    // ---------------------------------------------------------------- item actions

    private fun handleItemClick(item: StorageAnalyzerItem) {
        val file = File(item.path)
        val searching = searchInput.text.toString().trim().isNotEmpty()
        if (searching) {
            if (file.isDirectory) {
                clearSearchQuietly()
                enterDirectory(file)
            } else {
                showItemActions(item)
            }
            return
        }
        if (item.isDirectory) {
            enterDirectory(file)
        } else {
            val parent = file.parentFile
            if (parent != null) {
                switchTab(TAB_FOLDERS)
                enterDirectory(parent)
            }
        }
    }

    private fun showItemActions(item: StorageAnalyzerItem) {
        val file = File(item.path)
        if (!file.exists()) {
            Toast.makeText(this, R.string.storage_action_failed, Toast.LENGTH_SHORT).show()
            refreshCurrentView()
            return
        }
        val isDir = file.isDirectory
        val labels = ArrayList<String>()
        val actions = ArrayList<() -> Unit>()

        labels.add(getString(if (isDir) R.string.storage_action_enter else R.string.storage_action_open))
        actions.add {
            if (isDir) enterDirectory(file) else openFile(file)
        }
        if (!isDir) {
            labels.add(getString(R.string.open_with))
            actions.add { openWithChooser(file) }
        }
        labels.add(getString(R.string.storage_action_rename))
        actions.add { renameItem(file) }
        labels.add(getString(R.string.storage_action_copy_to))
        actions.add { startCopyOrMove(file, true) }
        labels.add(getString(R.string.storage_action_move_to))
        actions.add { startCopyOrMove(file, false) }
        labels.add(getString(R.string.storage_action_delete))
        actions.add { confirmDelete(file) }
        if (!isDir) {
            labels.add(getString(R.string.storage_action_share))
            actions.add { shareFile(file) }
        }
        labels.add(getString(R.string.storage_action_properties))
        actions.add { showProperties(file) }

        AlertDialog.Builder(this)
            .setTitle(item.name)
            .setItems(labels.toTypedArray()) { _, which -> actions.getOrNull(which)?.invoke() }
            .show()
    }

    private fun openFile(file: File) {
        val mime = MimeTypes.getMimeType(file.absolutePath, false)
        try {
            val mediaUri = FileProvider.getUriForFile(this, packageName, file)
            if (NekoDefaultOpen.openWithRemembered(this, mediaUri, mime, file.name)) return
        } catch (e: Exception) {
            NekoLog.w(LogTag.FILE_OP, "storage open remembered app failed", e)
        }
        if (FileUtils.openWithBuiltIn(this, file)) return
        try {
            val uri = FileProvider.getUriForFile(this, packageName, file)
            if (!NekoChooserSheet.showOpen(this, arrayListOf(uri), mime, false)) {
                val intent =
                    Intent(Intent.ACTION_VIEW)
                        .setDataAndType(uri, mime)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                startActivity(Intent.createChooser(intent, getString(R.string.open_with)))
            }
        } catch (e: Exception) {
            Toast.makeText(this, R.string.no_app_found, Toast.LENGTH_SHORT).show()
        }
    }

    private fun openWithChooser(file: File) {
        try {
            val uri = FileProvider.getUriForFile(this, packageName, file)
            val mime = MimeTypes.getMimeType(file.absolutePath, false)
            if (!NekoChooserSheet.showOpen(this, arrayListOf(uri), mime, false)) {
                val intent =
                    Intent(Intent.ACTION_VIEW)
                        .setDataAndType(uri, mime)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                startActivity(Intent.createChooser(intent, getString(R.string.open_with)))
            }
        } catch (e: Exception) {
            NekoLog.w(LogTag.FILE_OP, "storage open with failed", e)
            Toast.makeText(this, R.string.no_app_found, Toast.LENGTH_SHORT).show()
        }
    }

    private fun renameItem(file: File) {
        val input =
            EditText(this).apply {
                setText(file.name)
                setSelection(text.length)
                isSingleLine = true
            }
        val container =
            FrameLayout(this).apply {
                setPadding(dp(24), dp(8), dp(24), 0)
                addView(input)
            }
        AlertDialog.Builder(this)
            .setTitle(R.string.storage_action_rename)
            .setView(container)
            .setPositiveButton(R.string.ok) { _, _ ->
                val newName = input.text.toString().trim()
                if (newName.isEmpty() || newName.contains("/") || newName == file.name) {
                    if (newName.isNotEmpty() && newName != file.name) {
                        Toast.makeText(this, R.string.storage_action_failed, Toast.LENGTH_SHORT).show()
                    }
                    return@setPositiveButton
                }
                opExecutor.execute {
                    val target = File(file.parentFile, newName)
                    val ok =
                        try {
                            !target.exists() && file.renameTo(target)
                        } catch (e: Exception) {
                            NekoLog.e(LogTag.FILE_OP, "storage rename failed name=$newName", e)
                            false
                        }
                    if (ok) NekoLog.i(LogTag.FILE_OP, "storage rename success newName=$newName")
                    handler.post {
                        Toast.makeText(
                                this,
                                if (ok) R.string.storage_action_rename_done else R.string.storage_action_failed,
                                Toast.LENGTH_SHORT,
                            )
                            .show()
                        refreshAfterMutation(file.parentFile)
                    }
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun confirmDelete(file: File) {
        val message = getString(R.string.storage_delete_confirm_message, file.name)
        AlertDialog.Builder(this)
            .setTitle(R.string.storage_delete_confirm_title)
            .setMessage(message)
            .setPositiveButton(R.string.delete) { _, _ ->
                opExecutor.execute {
                    val ok = deleteRecursive(file)
                    NekoLog.i(LogTag.FILE_OP, "storage delete ok=$ok name=${file.name}")
                    handler.post {
                        Toast.makeText(
                                this,
                                if (ok) R.string.storage_action_delete_done else R.string.storage_action_failed,
                                Toast.LENGTH_SHORT,
                            )
                            .show()
                        refreshAfterMutation(file.parentFile)
                    }
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun startCopyOrMove(file: File, copy: Boolean) {
        val startDir = currentDir ?: file.parentFile ?: currentRoot ?: return
        showFolderPicker(
            getString(if (copy) R.string.storage_action_copy_to else R.string.storage_action_move_to),
            startDir,
        ) { dest ->
            if (!copy && isInsideRoot(dest, file)) {
                // Moving a folder into itself would recurse forever.
                Toast.makeText(this, R.string.storage_action_failed, Toast.LENGTH_SHORT).show()
                return@showFolderPicker
            }
            val sourceDir = file.parentFile
            opExecutor.execute {
                val dst = uniqueTarget(dest, file.name)
                val ok =
                    try {
                        if (copy) {
                            copyRecursive(file, dst)
                        } else {
                            if (file.renameTo(dst)) true
                            else copyRecursive(file, dst) && deleteRecursive(file)
                        }
                    } catch (e: Exception) {
                        NekoLog.e(LogTag.FILE_OP, "storage ${if (copy) "copy" else "move"} failed", e)
                        false
                    }
                NekoLog.i(
                    LogTag.FILE_OP,
                    "storage ${if (copy) "copy" else "move"} ok=$ok name=${file.name}",
                )
                handler.post {
                    Toast.makeText(
                            this,
                            when {
                                !ok -> R.string.storage_action_failed
                                copy -> R.string.storage_action_copy_done
                                else -> R.string.storage_action_move_done
                            },
                            Toast.LENGTH_SHORT,
                        )
                        .show()
                    refreshAfterMutation(if (copy) dest else sourceDir)
                }
            }
        }
    }

    // ---------------------------------------------------------------- multi-select

    private fun setupSelectionBar() {
        selectionBar = findViewById(R.id.selectionBarRoot)
        selectionCount = findViewById(R.id.selectionCount)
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
        findViewById<View>(R.id.selectionClose).setOnClickListener {
            adapter.exitSelection()
            invalidateOptionsMenu()
        }
        findViewById<View>(R.id.selectionCopy).setOnClickListener { batchCopyOrMove(true) }
        findViewById<View>(R.id.selectionMove).setOnClickListener { batchCopyOrMove(false) }
        findViewById<View>(R.id.selectionDelete).setOnClickListener { confirmBatchDelete() }
        findViewById<View>(R.id.selectionCompress).setOnClickListener { batchCompress() }
        findViewById<View>(R.id.selectionShare).setOnClickListener { batchShare() }
        findViewById<View>(R.id.selectionRename).setOnClickListener { batchRename() }
    }

    private fun updateSelectionBar(active: Boolean, count: Int) {
        if (!::selectionBar.isInitialized) return
        if (active) com.amaze.filemanager.ui.NekoAnim.slideIn(selectionBar)
        else com.amaze.filemanager.ui.NekoAnim.slideOut(selectionBar)
        selectionCount.text = getString(R.string.selection_selected_count, count)
    }

    private fun selectedFiles(): List<File> =
        adapter.selectedItems().mapNotNull {
            File(it.path).takeIf { file -> file.exists() }
        }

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
        val startDir = currentDir ?: files.first().parentFile ?: currentRoot ?: return
        showFolderPicker(
            getString(
                if (copy) R.string.storage_action_copy_to else R.string.storage_action_move_to
            ),
            startDir,
        ) { dest ->
            opExecutor.execute {
                val result = BatchFileOps.copyOrMove(files, dest, copy)
                handler.post {
                    showBatchResult(
                        result.success,
                        result.failed,
                        if (copy) R.string.batch_copy_done else R.string.batch_move_done,
                    )
                    adapter.exitSelection()
                    invalidateOptionsMenu()
                    refreshAfterMutation(if (copy) dest else (currentDir ?: dest))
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
                opExecutor.execute {
                    val result = BatchFileOps.delete(files)
                    handler.post {
                        showBatchResult(result.success, result.failed, R.string.batch_delete_done)
                        adapter.exitSelection()
                        invalidateOptionsMenu()
                        refreshAfterMutation(currentDir)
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
        invalidateOptionsMenu()
    }

    private fun batchCompress() {
        val files = selectedFiles()
        if (files.isEmpty()) return
        val targetDir = currentDir ?: files.first().parentFile
        opExecutor.execute {
            val target = BatchFileOps.compress(files, targetDir)
            handler.post {
                if (target != null) {
                    Toast.makeText(
                            this,
                            getString(R.string.batch_compress_done, target.absolutePath),
                            Toast.LENGTH_LONG,
                        )
                        .show()
                    adapter.exitSelection()
                    invalidateOptionsMenu()
                    refreshAfterMutation(targetDir)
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
            invalidateOptionsMenu()
            refreshAfterMutation(currentDir)
        }
    }

    private fun refreshAfterMutation(dirToOpen: File?) {
        val root = currentRoot ?: return
        startRootScan(root, dirToOpen ?: currentDir)
    }

    private fun showFolderPicker(title: String, startDir: File, onPicked: (File) -> Unit) {
        val view = layoutInflater.inflate(R.layout.dialog_folder_picker, null)
        val pathView = view.findViewById<TextView>(R.id.pickerPath)
        val rootSpinnerPicker = view.findViewById<Spinner>(R.id.pickerRootSpinner)
        val listView = view.findViewById<ListView>(R.id.pickerList)
        val upButton = view.findViewById<AppCompatButton>(R.id.pickerUp)
        val chooseButton = view.findViewById<AppCompatButton>(R.id.pickerChoose)

        var current = startDir
        var subdirs: List<File> = emptyList()
        val labels = ArrayList<String>()
        val listAdapter =
            ArrayAdapter(this, android.R.layout.simple_list_item_1, labels)
        listView.adapter = listAdapter

        val rootList = roots.toList()
        fun load(dir: File) {
            current = dir
            pathView.text = dir.absolutePath
            val showHidden = showHiddenFiles()
            subdirs =
                try {
                    dir.listFiles()
                        ?.filter {
                            it.isDirectory && (showHidden || !it.name.startsWith("."))
                        }
                        ?.sortedBy { it.name.lowercase(Locale.getDefault()) }
                        ?: emptyList()
                } catch (e: Exception) {
                    emptyList()
                }
            labels.clear()
            labels.addAll(subdirs.map { it.name })
            listAdapter.notifyDataSetChanged()
            val parent = dir.parentFile
            upButton.isEnabled =
                parent != null &&
                    rootList.any { parent.absolutePath == it.absolutePath || isInsideRoot(parent, it) }
        }

        if (rootList.size > 1) {
            rootSpinnerPicker.visibility = View.VISIBLE
            val rootLabels = rootList.map { volumeLabel(it) }
            rootSpinnerPicker.adapter =
                ArrayAdapter(this, android.R.layout.simple_spinner_item, rootLabels).apply {
                    setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
                }
            rootSpinnerPicker.onItemSelectedListener =
                object : AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(
                        parent: AdapterView<*>?,
                        v: View?,
                        position: Int,
                        id: Long,
                    ) {
                        rootList.getOrNull(position)?.let { load(it) }
                    }

                    override fun onNothingSelected(parent: AdapterView<*>?) {}
                }
        } else {
            rootSpinnerPicker.visibility = View.GONE
            load(startDir)
        }

        listView.setOnItemClickListener { _, _, position, _ ->
            subdirs.getOrNull(position)?.let { load(it) }
        }
        upButton.setOnClickListener {
            val parent = current.parentFile
            if (parent != null &&
                rootList.any { parent.absolutePath == it.absolutePath || isInsideRoot(parent, it) }
            ) {
                load(parent)
            }
        }

        val dialog =
            AlertDialog.Builder(this)
                .setTitle(title)
                .setView(view)
                .setNegativeButton(R.string.cancel, null)
                .create()
        chooseButton.setOnClickListener {
            if (!current.canWrite()) {
                Toast.makeText(this, R.string.storage_action_failed, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            dialog.dismiss()
            onPicked(current)
        }
        dialog.show()
    }

    private fun showProperties(file: File) {
        val isDir = file.isDirectory
        val size = sizeOf(file)
        val modified =
            try {
                DateFormat.getDateTimeInstance().format(Date(file.lastModified()))
            } catch (e: Exception) {
                ""
            }
        val builder = StringBuilder()
        builder.append(getString(R.string.storage_properties_path)).append(": ").append(file.absolutePath).append('\n')
        builder.append(getString(R.string.storage_properties_type))
            .append(": ")
            .append(getString(if (isDir) R.string.storage_properties_folder else R.string.storage_properties_file))
            .append('\n')
        builder.append(getString(R.string.storage_properties_size)).append(": ")
            .append(Formatter.formatFileSize(this, size)).append('\n')
        builder.append(getString(R.string.storage_properties_modified)).append(": ").append(modified)
        if (isDir) {
            val count = try {
                file.listFiles()?.size ?: 0
            } catch (e: Exception) {
                0
            }
            builder.append('\n')
            builder.append(getString(R.string.storage_properties_items)).append(": ").append(count)
        }
        AlertDialog.Builder(this)
            .setTitle(file.name)
            .setMessage(builder.toString())
            .setPositiveButton(R.string.ok, null)
            .show()
    }

    private fun shareFile(file: File) {
        try {
            val uri = FileProvider.getUriForFile(this, packageName, file)
            val mime = MimeTypes.getMimeType(file.absolutePath, false)
            val send =
                Intent(Intent.ACTION_SEND)
                    .setType(mime)
                    .putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (!NekoChooserSheet.showShare(this, arrayListOf(uri), mime)) {
                startActivity(Intent.createChooser(send, getString(R.string.storage_action_share)))
            }
        } catch (e: Exception) {
            Toast.makeText(this, R.string.no_app_found, Toast.LENGTH_SHORT).show()
        }
    }

    private fun deleteRecursive(file: File): Boolean {
        return try {
            if (file.isDirectory) {
                val children = file.listFiles()
                if (children != null) {
                    for (child in children) {
                        if (!deleteRecursive(child)) return false
                    }
                }
            }
            file.delete()
        } catch (e: Exception) {
            false
        }
    }

    private fun copyRecursive(src: File, dst: File): Boolean {
        return try {
            if (src.isDirectory) {
                if (!dst.exists() && !dst.mkdirs()) return false
                val children = src.listFiles() ?: return true
                for (child in children) {
                    if (!copyRecursive(child, File(dst, child.name))) return false
                }
                true
            } else {
                src.inputStream().use { input ->
                    dst.outputStream().use { output -> input.copyTo(output) }
                }
                true
            }
        } catch (e: Exception) {
            NekoLog.w(LogTag.FILE_OP, "storage copy failed", e)
            false
        }
    }

    private fun uniqueTarget(dir: File, name: String): File {
        var candidate = File(dir, name)
        if (!candidate.exists()) return candidate
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 1
        while (candidate.exists() && i < 10000) {
            candidate = File(dir, "$base ($i)$ext")
            i++
        }
        return candidate
    }

    // ---------------------------------------------------------------- rendering

    private val palette =
        intArrayOf(
            Color.parseColor("#4C8DF6"),
            Color.parseColor("#22B8A0"),
            Color.parseColor("#A66BF0"),
            Color.parseColor("#F5A623"),
            Color.parseColor("#F06595"),
            Color.parseColor("#4DD0E1"),
            Color.parseColor("#7ED321"),
            Color.parseColor("#FF7043"),
            Color.parseColor("#5C6BC0"),
            Color.parseColor("#26A69A"),
        )

    private fun renderDirectory(dir: File) {
        pathText.text = dir.absolutePath
        val children =
            try {
                dir.listFiles()
            } catch (e: Exception) {
                null
            } ?: emptyArray()
        val showHidden = showHiddenFiles()
        data class Entry(val file: File, val size: Long, val isDir: Boolean)

        val entries = ArrayList<Entry>()
        var visibleTotal = 0L
        for (child in children) {
            if (!showHidden && child.name.startsWith(".")) continue
            val isDir = try { child.isDirectory } catch (e: Exception) { false }
            val size =
                try {
                    if (isDir) dirSizeCache[child.absolutePath] ?: 0L else max(0L, child.length())
                } catch (e: Exception) {
                    0L
                }
            entries.add(Entry(child, size, isDir))
            visibleTotal += size
        }
        entries.sortByDescending { it.size }
        val denom = max(visibleTotal, 1L)
        val items =
            entries
                .filter { it.size > 0 || entries.isEmpty() }
                .take(MAX_LIST_ITEMS)
                .mapIndexed { index, entry ->
                    val fraction = entry.size.toFloat() / denom.toFloat()
                    val percent = String.format(Locale.getDefault(), "%.1f", fraction * 100f)
                    StorageAnalyzerItem(
                        name = entry.file.name,
                        path = entry.file.absolutePath,
                        size = entry.size,
                        isDirectory = entry.isDir,
                        fraction = fraction,
                        color = palette[index % palette.size],
                        subtitle =
                            getString(
                                if (entry.isDir) R.string.storage_analyzer_subtitle_dir
                                else R.string.storage_analyzer_subtitle_file,
                                percent,
                            ),
                        lastModified =
                            try {
                                entry.file.lastModified()
                            } catch (e: Exception) {
                                0L
                            },
                    )
                }
        summarySizeText.text =
            Formatter.formatFileSize(this, dirSizeCache[dir.absolutePath] ?: visibleTotal)
        adapter.submitList(items)
        if (items.isEmpty()) {
            scanStatusText.text = getString(R.string.storage_analyzer_empty)
        } else {
            scanStatusText.text = ""
        }
    }

    private fun renderDuplicates() {
        if (isScanning) return
        if (duplicatesComputed) {
            submitDuplicateItems()
            return
        }
        adapter.submitList(emptyList())
        scanStatusText.text = getString(R.string.storage_analyzer_duplicates_scanning)
        val token = scanToken
        val groupsSnapshot =
            duplicateCandidates.values
                .filter { it.size > 1 }
                .map { ArrayList(it) }
        searchExecutor.execute {
            val resultGroups = ArrayList<List<File>>()
            for (group in groupsSnapshot) {
                if (token != scanToken) return@execute
                val byHash = HashMap<String, MutableList<File>>()
                for (file in group) {
                    val hash = quickHash(file) ?: continue
                    byHash.getOrPut(hash) { ArrayList() }.add(file)
                }
                byHash.values.filter { it.size > 1 }.forEach { resultGroups.add(it) }
            }
            resultGroups.sortByDescending { (it.size - 1) * it[0].length() }
            handler.post {
                if (token != scanToken || selectedTab != TAB_DUPLICATES) return@post
                duplicateItems = buildDuplicateItems(resultGroups)
                duplicatesComputed = true
                submitDuplicateItems()
            }
        }
    }

    private fun submitDuplicateItems() {
        adapter.submitList(duplicateItems)
        scanStatusText.text =
            if (duplicateItems.isEmpty()) {
                getString(R.string.storage_analyzer_duplicates_empty)
            } else {
                getString(R.string.storage_analyzer_duplicates_count, duplicateItems.size)
            }
    }

    private fun buildDuplicateItems(groups: List<List<File>>): List<StorageAnalyzerItem> {
        val items = ArrayList<StorageAnalyzerItem>()
        var maxSize = 1L
        for (group in groups) {
            val size = group.firstOrNull()?.length() ?: 0L
            if (size > maxSize) maxSize = size
        }
        var groupNo = 0
        for (group in groups) {
            groupNo++
            val size = group.firstOrNull()?.length() ?: 0L
            val sorted = group.sortedBy { it.absolutePath }
            for (file in sorted) {
                if (items.size >= MAX_LIST_ITEMS) return items
                items.add(
                    StorageAnalyzerItem(
                        name = file.name,
                        path = file.absolutePath,
                        size = size,
                        isDirectory = false,
                        fraction = size.toFloat() / maxSize.toFloat(),
                        color = palette[items.size % palette.size],
                        subtitle = "${file.parent ?: ""} · #$groupNo (${group.size})",
                        lastModified =
                            try {
                                file.lastModified()
                            } catch (e: Exception) {
                                0L
                            },
                    ),
                )
            }
        }
        return items
    }

    private fun quickHash(file: File): String? {
        return try {
            if (!file.isFile) return null
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            FileInputStream(file).use { input ->
                val first = input.read(buffer)
                if (first > 0) digest.update(buffer, 0, first)
                val length = file.length()
                if (length > 128L * 1024) {
                    try {
                        input.channel.position(length - 64L * 1024)
                        val last = input.read(buffer)
                        if (last > 0) digest.update(buffer, 0, last)
                    } catch (_: Exception) {
                        // Fall back to the prefix-only fingerprint.
                    }
                }
            }
            digest.digest().joinToString("") { byte -> "%02x".format(byte) }
        } catch (_: Exception) {
            null
        }
    }

    private fun renderJunk() {
        if (isScanning) return
        val all = ArrayList<File>()
        all.addAll(junkFiles)
        all.addAll(junkDirs)
        val entries =
            all.filter { it.exists() }
                .map { file ->
                    val size =
                        try {
                            if (file.isDirectory) dirSizeCache[file.absolutePath] ?: 0L
                            else max(0L, file.length())
                        } catch (_: Exception) {
                            0L
                        }
                    file to size
                }
                .sortedByDescending { it.second }
                .take(MAX_LIST_ITEMS)
        val maxSize = max(entries.maxOfOrNull { it.second } ?: 1L, 1L)
        val items =
            entries.mapIndexed { index, (file, size) ->
                StorageAnalyzerItem(
                    name = file.name,
                    path = file.absolutePath,
                    size = size,
                    isDirectory =
                        try {
                            file.isDirectory
                        } catch (_: Exception) {
                            false
                        },
                    fraction = size.toFloat() / maxSize.toFloat(),
                    color = palette[index % palette.size],
                    subtitle = file.parent ?: file.absolutePath,
                    lastModified =
                        try {
                            file.lastModified()
                        } catch (_: Exception) {
                            0L
                        },
                )
            }
        adapter.submitList(items)
        scanStatusText.text =
            if (items.isEmpty()) {
                getString(R.string.storage_analyzer_junk_empty)
            } else {
                getString(R.string.storage_analyzer_junk_count, items.size)
            }
    }

    private fun renderLargeFiles() {
        val showHidden = showHiddenFiles()
        val list =
            synchronized(topFiles) { topFiles.toMutableList() }
                .filter { showHidden || !it.file.name.startsWith(".") }
                .sortedByDescending { it.size }
        val maxSize = max(list.firstOrNull()?.size ?: 1L, 1L)
        val items =
            list.mapIndexed { index, top ->
                val fraction = top.size.toFloat() / maxSize.toFloat()
                val parent = top.file.parent ?: ""
                StorageAnalyzerItem(
                    name = top.file.name,
                    path = top.file.absolutePath,
                    size = top.size,
                    isDirectory = false,
                    fraction = fraction,
                    color = palette[index % palette.size],
                    subtitle = parent,
                    lastModified =
                        try {
                            top.file.lastModified()
                        } catch (e: Exception) {
                            0L
                        },
                )
            }
        adapter.submitList(items)
        scanStatusText.text =
            if (items.isEmpty()) getString(R.string.storage_analyzer_empty)
            else getString(R.string.storage_analyzer_large_files_count, items.size)
    }

    companion object {
        private const val MAX_LIST_ITEMS = 300
        private const val TOP_FILES_LIMIT = 200
        private const val MAX_SEARCH_RESULTS = 800
        private const val TAB_FOLDERS = 0
        private const val TAB_LARGE = 1
        private const val TAB_DUPLICATES = 2
        private const val TAB_JUNK = 3
        private val JUNK_DIR_NAMES =
            setOf(".thumbnails", ".cache", "cache", "temp", "tmp", ".trash", "logs")

        private fun isJunkFileName(name: String): Boolean {
            val lower = name.lowercase(Locale.ROOT)
            return lower == ".ds_store" ||
                lower == "thumbs.db" ||
                lower == "desktop.ini" ||
                lower.endsWith(".tmp") ||
                lower.endsWith(".temp") ||
                lower.endsWith(".bak") ||
                lower.endsWith(".log") ||
                lower.endsWith(".part") ||
                lower.startsWith("~$")
        }
    }
}
