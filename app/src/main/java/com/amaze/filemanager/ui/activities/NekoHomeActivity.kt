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
 *
 * NekoFiles is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package com.amaze.filemanager.ui.activities

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import android.text.format.Formatter
import android.view.View
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.AppCompatEditText
import androidx.appcompat.widget.AppCompatImageView
import androidx.appcompat.widget.AppCompatTextView
import androidx.cardview.widget.CardView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.widget.NestedScrollView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.amaze.filemanager.R
import com.amaze.filemanager.ui.activities.superclasses.ThemedActivity
import com.amaze.filemanager.ui.quickaccess.CustomQuickAccess
import com.amaze.filemanager.ui.quickaccess.CustomQuickAdapter
import com.amaze.filemanager.ui.quickaccess.QuickAccessFolderPicker
import com.amaze.filemanager.ui.quickaccess.QuickAccessIntents
import com.amaze.filemanager.ui.quickaccess.QuickAccessStatsManager
import com.amaze.filemanager.ui.quickaccess.QuickAccessStore
import com.amaze.filemanager.ui.quickaccess.QuickIcons
import com.amaze.filemanager.ui.quickaccess.QuickStats
import com.amaze.filemanager.ui.quickaccess.QuickUiColors
import com.amaze.filemanager.ui.quickaccess.SystemQuickAdapter
import com.amaze.filemanager.ui.quickaccess.SystemShortcutId
import com.amaze.filemanager.ui.quickaccess.SystemShortcutResolver
import com.amaze.filemanager.ui.quickaccess.dpToPx
import com.amaze.filemanager.ui.quickaccess.dpToPxF
import com.amaze.filemanager.ui.quickaccess.iconBackgroundDrawable
import com.amaze.filemanager.ui.quickaccess.parseColorSafe
import com.amaze.filemanager.ui.quickaccess.pillBackgroundDrawable
import com.amaze.filemanager.ui.theme.AppTheme
import java.io.File

/**
 * NekoFiles home page: shows the built-in public directory shortcuts ("Common places") and the
 * user-defined folder shortcuts ("My shortcuts") as two independent, co-existing sections.
 */
class NekoHomeActivity : ThemedActivity() {

    private lateinit var store: QuickAccessStore
    private lateinit var statsManager: QuickAccessStatsManager
    private lateinit var uiColors: QuickUiColors

    private lateinit var rootView: View
    private lateinit var headerView: View
    private lateinit var browsePill: View
    private lateinit var settingsButton: View
    private lateinit var storageCard: CardView
    private lateinit var storagePercent: TextView
    private lateinit var storageProgress: ProgressBar
    private lateinit var storageDetail: TextView
    private lateinit var permissionCard: CardView
    private lateinit var permissionText: TextView
    private lateinit var grantButton: TextView
    private lateinit var systemHeader: TextView
    private lateinit var manageSystemButton: TextView
    private lateinit var systemGrid: RecyclerView
    private lateinit var systemHiddenHint: TextView
    private lateinit var customHeader: TextView
    private lateinit var sortCustomButton: TextView
    private lateinit var dragHintBar: View
    private lateinit var dragHintText: TextView
    private lateinit var finishSortButton: TextView
    private lateinit var customGrid: RecyclerView
    private lateinit var homeScroll: NestedScrollView

    private lateinit var systemAdapter: SystemQuickAdapter
    private lateinit var customAdapter: CustomQuickAdapter
    private lateinit var touchHelper: ItemTouchHelper

    private val customItems = ArrayList<CustomQuickAccess>()
    private val systemItems = ArrayList<SystemShortcutId>()
    private val systemStats = HashMap<SystemShortcutId, QuickStats>()
    private val customStats = HashMap<String, QuickStats>()

    private var dragMode = false
    private var lastPermissionGranted: Boolean? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_neko_home)

        store = QuickAccessStore(this)
        statsManager = QuickAccessStatsManager(this)
        uiColors = QuickUiColors.forTheme(appTheme != AppTheme.LIGHT, getAccent())

        bindViews()
        applyTheme()
        setupAdapters()
        setupTouchHelper()
        setupListeners()
        loadCustomItems()
        refreshSystemItems()
        initStatusBarResources(rootView)
    }

    private fun bindViews() {
        rootView = findViewById(R.id.home_root)
        headerView = findViewById(R.id.home_header)
        browsePill = findViewById(R.id.browsePill)
        settingsButton = findViewById(R.id.settingsButton)
        storageCard = findViewById(R.id.storageCard)
        storagePercent = findViewById(R.id.storagePercent)
        storageProgress = findViewById(R.id.storageProgress)
        storageDetail = findViewById(R.id.storageDetail)
        permissionCard = findViewById(R.id.permissionCard)
        permissionText = findViewById(R.id.permissionText)
        grantButton = findViewById(R.id.grantButton)
        systemHeader = findViewById(R.id.systemHeader)
        manageSystemButton = findViewById(R.id.manageSystemButton)
        systemGrid = findViewById(R.id.systemGrid)
        systemHiddenHint = findViewById(R.id.systemHiddenHint)
        customHeader = findViewById(R.id.customHeader)
        sortCustomButton = findViewById(R.id.sortCustomButton)
        dragHintBar = findViewById(R.id.dragHintBar)
        dragHintText = findViewById(R.id.dragHintText)
        finishSortButton = findViewById(R.id.finishSortButton)
        customGrid = findViewById(R.id.customGrid)
        homeScroll = findViewById(R.id.homeScroll)
    }

    private fun applyTheme() {
        rootView.setBackgroundColor(uiColors.pageBackground)
        headerView.setBackgroundColor(getPrimary())
        browsePill.background = pillBackgroundDrawable(browsePill, Color.argb(42, 255, 255, 255))

        storageCard.setCardBackgroundColor(uiColors.cardBackground)
        (findViewById<TextView>(R.id.storageTitle)).apply {
            setTextColor(uiColors.textPrimary)
        }
        storagePercent.setTextColor(uiColors.accent)
        storageDetail.setTextColor(uiColors.textSecondary)
        storageProgress.progressTintList = ColorStateList.valueOf(uiColors.accent)
        storageProgress.progressBackgroundTintList =
            ColorStateList.valueOf(Color.argb(38, 128, 128, 128))

        permissionCard.setCardBackgroundColor(uiColors.permissionCardBackground)
        permissionText.setTextColor(uiColors.textPrimary)
        grantButton.setTextColor(uiColors.accent)

        systemHeader.setTextColor(uiColors.textPrimary)
        manageSystemButton.setTextColor(uiColors.accent)
        systemHiddenHint.setTextColor(uiColors.textSecondary)
        customHeader.setTextColor(uiColors.textPrimary)
        sortCustomButton.setTextColor(uiColors.accent)
        dragHintText.setTextColor(uiColors.textSecondary)
        finishSortButton.setTextColor(uiColors.accent)
    }

    private fun setupAdapters() {
        val columns = gridColumns()
        systemAdapter =
            SystemQuickAdapter(
                colors = uiColors,
                onClick = { openSystemShortcut(it) },
                onLongClick = { confirmHideSystem(it) },
            )
        systemGrid.layoutManager = GridLayoutManager(this, columns)
        systemGrid.adapter = systemAdapter

        customAdapter =
            CustomQuickAdapter(
                colors = uiColors,
                statsProvider = { customStats[it.id] },
                validityProvider = { isCustomValid(it) },
                onClick = { openCustomShortcut(it) },
                onLongClick = { showCustomMenu(it) },
                onAddClick = { addCustomShortcut() },
            )
        customGrid.layoutManager = GridLayoutManager(this, columns)
        customGrid.adapter = customAdapter
    }

    private fun gridColumns(): Int {
        val widthDp = resources.configuration.screenWidthDp
        return (widthDp / 110).coerceIn(3, 6)
    }

    private fun setupTouchHelper() {
        val callback =
            object : ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP or ItemTouchHelper.DOWN or ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT, 0) {
                override fun isLongPressDragEnabled(): Boolean = dragMode

                override fun onMove(
                    recyclerView: RecyclerView,
                    viewHolder: RecyclerView.ViewHolder,
                    target: RecyclerView.ViewHolder,
                ): Boolean {
                    if (!dragMode) return false
                    val from = viewHolder.bindingAdapterPosition
                    val to = target.bindingAdapterPosition
                    if (from == RecyclerView.NO_POSITION || to == RecyclerView.NO_POSITION) return false
                    if (from >= customItems.size || to >= customItems.size) return false
                    if (!customAdapter.moveItem(from, to)) return false
                    customItems.clear()
                    customItems.addAll(customAdapter.currentItems())
                    persistCustom()
                    return true
                }

                override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {}

                override fun onSelectedChanged(viewHolder: RecyclerView.ViewHolder?, actionState: Int) {
                    super.onSelectedChanged(viewHolder, actionState)
                    if (actionState == ItemTouchHelper.ACTION_STATE_DRAG && viewHolder != null) {
                        viewHolder.itemView.alpha = 0.85f
                        viewHolder.itemView.scaleX = 1.03f
                        viewHolder.itemView.scaleY = 1.03f
                    }
                }

                override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
                    super.clearView(recyclerView, viewHolder)
                    viewHolder.itemView.alpha = 1f
                    viewHolder.itemView.scaleX = 1f
                    viewHolder.itemView.scaleY = 1f
                    persistCustom()
                }
            }
        touchHelper = ItemTouchHelper(callback)
        touchHelper.attachToRecyclerView(customGrid)
    }

    private fun setupListeners() {
        browsePill.setOnClickListener {
            startActivity(Intent(this, MainActivity::class.java))
        }
        settingsButton.setOnClickListener {
            startActivity(Intent(this, PreferencesActivity::class.java))
        }
        storageCard.setOnClickListener {
            startActivity(Intent(this, StorageAnalyzerActivity::class.java))
        }
        permissionCard.setOnClickListener { requestStorageAccess() }
        grantButton.setOnClickListener { requestStorageAccess() }
        manageSystemButton.setOnClickListener { showManageSystemDialog() }
        sortCustomButton.setOnClickListener {
            if (dragMode) exitDragMode() else enterDragMode()
        }
        finishSortButton.setOnClickListener { exitDragMode() }
    }

    private fun loadCustomItems() {
        customItems.clear()
        customItems.addAll(store.loadCustom())
        customAdapter.submit(customItems)
    }

    private fun persistCustom() {
        store.saveCustom(customItems)
    }

    private fun refreshSystemItems() {
        val hidden = store.hiddenSystemKeys()
        systemItems.clear()
        systemItems.addAll(SystemShortcutId.values().filter { it.key !in hidden })
        systemAdapter.submit(systemItems)
        val empty = systemItems.isEmpty()
        systemGrid.visibility = if (empty) View.GONE else View.VISIBLE
        systemHiddenHint.visibility = if (empty) View.VISIBLE else View.GONE
    }

    // region permission / lifecycle

    private fun hasFullAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        }

    private fun requestStorageAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                startActivity(
                    Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                        data = Uri.parse("package:$packageName")
                    },
                )
            } catch (_: Exception) {
                try {
                    startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                } catch (_: Exception) {
                    // ignore
                }
            }
        } else {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE),
                REQUEST_STORAGE,
            )
        }
    }

    private fun ensurePermission(): Boolean {
        if (hasFullAccess()) return true
        requestStorageAccess()
        Toast.makeText(this, R.string.quick_permission_msg, Toast.LENGTH_SHORT).show()
        return false
    }

    /** Returns true when permission was just granted and cached data must be refreshed. */
    private fun updatePermissionUi(): Boolean {
        val granted = hasFullAccess()
        permissionCard.visibility = if (granted) View.GONE else View.VISIBLE
        val changed = lastPermissionGranted != null && lastPermissionGranted != granted
        lastPermissionGranted = granted
        if (changed) {
            statsManager.invalidate()
            customAdapter.invalidateAll()
        }
        return changed && granted
    }

    override fun onResume() {
        super.onResume()
        val forceRefresh = updatePermissionUi()
        updateStorageOverview()
        refreshValidity()
        requestAllStats(forceRefresh)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_STORAGE) {
            updatePermissionUi()
            refreshValidity()
            requestAllStats(true)
        }
    }

    override fun onDestroy() {
        statsManager.shutdown()
        super.onDestroy()
    }

    // endregion

    private fun updateStorageOverview() {
        try {
            val path = Environment.getExternalStorageDirectory()?.path ?: return
            val stat = StatFs(path)
            val total = stat.totalBytes
            val available = stat.availableBytes
            val used = (total - available).coerceAtLeast(0L)
            val percent = if (total > 0) ((used * 100) / total).toInt() else 0
            storageProgress.progress = percent
            storagePercent.text = "$percent%"
            storageDetail.text =
                getString(
                    R.string.quick_storage_used,
                    Formatter.formatShortFileSize(this, used),
                    Formatter.formatShortFileSize(this, total),
                )
        } catch (_: Exception) {
            // ignore storage stats failures
        }
    }

    private fun isCustomValid(item: CustomQuickAccess): Boolean {
        // Without full access we cannot reliably inspect the file system, so never grey out entries.
        if (!hasFullAccess()) return true
        val file = File(item.path)
        return file.exists() && file.isDirectory
    }

    private fun refreshValidity() {
        customItems.forEach { item ->
            customAdapter.setValidity(item.id, isCustomValid(item))
        }
    }

    private fun requestAllStats(force: Boolean) {
        requestSystemStats(force)
        requestCustomStats(force)
    }

    private fun requestSystemStats(force: Boolean) {
        systemItems.forEach { id ->
            val key = "sys:${id.key}"
            if (id == SystemShortcutId.RECENT) {
                statsManager.request(
                    key = key,
                    maxAgeMs = STATS_MAX_AGE_MS,
                    force = force,
                    compute = { statsManager.scanRecent(7) },
                    callback = { stats -> updateSystemStats(id, stats) },
                )
            } else {
                val dir = SystemShortcutResolver.directoryFor(this, id) ?: return@forEach
                val extensions = SystemShortcutResolver.extensionsFor(id)
                statsManager.request(
                    key = key,
                    maxAgeMs = STATS_MAX_AGE_MS,
                    force = force,
                    compute = { QuickAccessStatsManager.scanDirectory(dir, extensions) },
                    callback = { stats -> updateSystemStats(id, stats) },
                )
            }
        }
    }

    private fun requestCustomStats(force: Boolean) {
        customItems.forEach { item ->
            if (!isCustomValid(item)) return@forEach
            requestCustomStats(item, force)
        }
    }

    private fun requestCustomStats(item: CustomQuickAccess, force: Boolean) {
        val key = "custom:${item.id}"
        val dir = File(item.path)
        statsManager.request(
            key = key,
            maxAgeMs = STATS_MAX_AGE_MS,
            force = force,
            compute = { QuickAccessStatsManager.scanDirectory(dir) },
            callback = { stats -> updateCustomStats(item.id, stats) },
        )
    }

    private fun updateSystemStats(id: SystemShortcutId, stats: QuickStats) {
        if (isFinishing || isDestroyed) return
        systemStats[id] = stats
        systemAdapter.setStats(id, stats)
    }

    private fun updateCustomStats(id: String, stats: QuickStats) {
        if (isFinishing || isDestroyed) return
        customStats[id] = stats
        customAdapter.setStats(id, stats)
    }

    // region actions

    private fun openSystemShortcut(id: SystemShortcutId) {
        if (!ensurePermission()) return
        if (id == SystemShortcutId.RECENT) {
            startActivity(Intent(this, NekoRecentActivity::class.java))
            return
        }
        val dir = SystemShortcutResolver.directoryFor(this, id)
        if (dir == null || !dir.exists() || !dir.isDirectory) {
            Toast.makeText(this, R.string.quick_open_error, Toast.LENGTH_SHORT).show()
            return
        }
        openBrowser(
            path = dir.absolutePath,
            extensions = SystemShortcutResolver.extensionsFor(id),
            label = if (SystemShortcutResolver.extensionsFor(id) != null) getString(id.titleRes) else null,
        )
    }

    private fun openCustomShortcut(item: CustomQuickAccess) {
        if (!ensurePermission()) return
        if (!isCustomValid(item)) {
            showInvalidDialog(item)
            return
        }
        openBrowser(path = item.path)
    }

    private fun openBrowser(path: String, extensions: Set<String>? = null, label: String? = null) {
        val intent =
            Intent(this, MainActivity::class.java).apply {
                putExtra("path", path)
                if (!extensions.isNullOrEmpty()) {
                    putStringArrayListExtra(
                        QuickAccessIntents.EXTRA_FILTER_EXTS,
                        ArrayList(extensions),
                    )
                    putExtra(QuickAccessIntents.EXTRA_FILTER_LABEL, label)
                }
            }
        startActivity(intent)
    }

    // endregion

    // region system section management

    private fun confirmHideSystem(id: SystemShortcutId) {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.quick_hide_title, getString(id.titleRes)))
            .setPositiveButton(R.string.quick_hide) { _, _ ->
                store.setSystemVisible(id, false)
                refreshSystemItems()
                requestSystemStats(false)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showManageSystemDialog() {
        val all = SystemShortcutId.values()
        val labels = all.map { getString(it.titleRes) }.toTypedArray()
        val checked = all.map { store.isSystemVisible(it) }.toBooleanArray()
        AlertDialog.Builder(this)
            .setTitle(R.string.quick_manage_system_title)
            .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                checked[which] = isChecked
            }
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val hidden = HashSet<String>()
                all.forEachIndexed { index, id ->
                    if (!checked[index]) hidden.add(id.key)
                }
                store.saveHiddenSystemKeys(hidden)
                refreshSystemItems()
                requestSystemStats(false)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    // endregion

    // region custom section management

    private fun addCustomShortcut() {
        if (!ensurePermission()) return
        val roots = SystemShortcutResolver.storageRoots(this)
        QuickAccessFolderPicker.show(this, getString(R.string.quick_choose_folder), roots.firstOrNull()) { picked ->
            if (customItems.any { it.path == picked.absolutePath }) {
                Toast.makeText(this, R.string.quick_duplicate, Toast.LENGTH_SHORT).show()
            } else {
                val style = QuickIcons.styles.first()
                val item =
                    CustomQuickAccess(
                        id = store.newId(),
                        name = picked.name.ifBlank { picked.absolutePath },
                        path = picked.absolutePath,
                        iconKey = style.key,
                        colorHex = style.colorHex,
                    )
                customItems.add(item)
                persistCustom()
                customAdapter.submit(customItems)
                requestCustomStats(item, false)
                customGrid.post { customGrid.smoothScrollToPosition(customItems.size) }
            }
        }
    }

    private fun showCustomMenu(item: CustomQuickAccess) {
        val options =
            arrayOf(
                R.string.quick_rename,
                R.string.quick_change_icon,
                R.string.quick_rebind,
                R.string.quick_drag_sort,
                R.string.quick_remove,
            ).map { getString(it) }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(item.name)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> showRenameDialog(item)
                    1 -> showIconPicker(item)
                    2 -> rebindCustomShortcut(item)
                    3 -> enterDragMode()
                    4 -> confirmRemoveCustom(item)
                }
            }
            .show()
    }

    private fun showRenameDialog(item: CustomQuickAccess) {
        val editText =
            AppCompatEditText(this).apply {
                setText(item.name)
                setSelection(item.name.length)
                hint = getString(R.string.quick_name_hint)
                setSingleLine(true)
            }
        val container =
            FrameLayout(this).apply {
                setPadding(dpToPx(24f), dpToPx(8f), dpToPx(24f), 0)
                addView(
                    editText,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                    ),
                )
            }
        val dialog =
            AlertDialog.Builder(this)
                .setTitle(R.string.quick_rename_title)
                .setView(container)
                .setPositiveButton(android.R.string.ok, null)
                .setNegativeButton(R.string.cancel, null)
                .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val newName = editText.text?.toString()?.trim().orEmpty()
                if (newName.isEmpty()) {
                    Toast.makeText(this, R.string.quick_name_empty, Toast.LENGTH_SHORT).show()
                } else {
                    item.name = newName
                    persistCustom()
                    customAdapter.submit(customItems)
                    dialog.dismiss()
                }
            }
        }
        dialog.show()
    }

    private fun showIconPicker(item: CustomQuickAccess) {
        val view = layoutInflater.inflate(R.layout.dialog_quick_icon_picker, null)
        val grid = view.findViewById<GridLayout>(R.id.iconGrid)
        val dialog = AlertDialog.Builder(this).setTitle(R.string.quick_change_icon).setView(view).create()
        QuickIcons.styles.forEach { style ->
            val iconSize = dpToPx(48f)
            val icon =
                AppCompatImageView(this).apply {
                    setImageResource(style.iconRes)
                    imageTintList = ColorStateList.valueOf(Color.WHITE)
                    background = iconBackgroundDrawable(this, style.colorHex)
                    scaleType = ImageView.ScaleType.CENTER_INSIDE
                    setPadding(dpToPx(13f), dpToPx(13f), dpToPx(13f), dpToPx(13f))
                    setOnClickListener {
                        item.iconKey = style.key
                        item.colorHex = style.colorHex
                        persistCustom()
                        customAdapter.submit(customItems)
                        dialog.dismiss()
                    }
                }
            val params =
                GridLayout.LayoutParams().apply {
                    width = iconSize
                    height = iconSize
                    setMargins(dpToPx(6f), dpToPx(6f), dpToPx(6f), dpToPx(6f))
                }
            grid.addView(icon, params)
        }
        dialog.show()
    }

    private fun rebindCustomShortcut(item: CustomQuickAccess) {
        if (!ensurePermission()) return
        val current = File(item.path)
        val start =
            when {
                current.exists() && current.isDirectory -> current
                current.parentFile?.exists() == true -> current.parentFile
                else -> null
            }
        QuickAccessFolderPicker.show(this, getString(R.string.quick_choose_folder), start) { picked ->
            val duplicate = customItems.any { it.id != item.id && it.path == picked.absolutePath }
            if (duplicate) {
                Toast.makeText(this, R.string.quick_duplicate, Toast.LENGTH_SHORT).show()
            } else {
                item.path = picked.absolutePath
                persistCustom()
                statsManager.invalidate("custom:${item.id}")
                customStats.remove(item.id)
                customAdapter.clearStats(item.id)
                customAdapter.setValidity(item.id, true)
                customAdapter.submit(customItems)
                requestCustomStats(item, true)
            }
        }
    }

    private fun confirmRemoveCustom(item: CustomQuickAccess) {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.quick_remove_title, item.name))
            .setMessage(R.string.quick_remove_msg)
            .setPositiveButton(R.string.quick_remove) { _, _ -> removeCustom(item) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun removeCustom(item: CustomQuickAccess) {
        customItems.removeAll { it.id == item.id }
        customStats.remove(item.id)
        statsManager.invalidate("custom:${item.id}")
        persistCustom()
        customAdapter.submit(customItems)
        if (dragMode && customItems.size < 2) exitDragMode()
    }

    private fun showInvalidDialog(item: CustomQuickAccess) {
        AlertDialog.Builder(this)
            .setTitle(R.string.quick_invalid_title)
            .setMessage(getString(R.string.quick_invalid_msg, item.name))
            .setPositiveButton(R.string.quick_rebind_action) { _, _ -> rebindCustomShortcut(item) }
            .setNegativeButton(R.string.quick_remove_action) { _, _ -> removeCustom(item) }
            .setNeutralButton(android.R.string.cancel, null)
            .show()
    }

    // endregion

    // region drag sorting

    private fun enterDragMode() {
        if (customItems.size < 2) return
        dragMode = true
        customAdapter.dragMode = true
        dragHintBar.visibility = View.VISIBLE
        sortCustomButton.setText(R.string.quick_sort_done)
        homeScroll.post {
            homeScroll.smoothScrollTo(0, customGrid.top)
        }
    }

    private fun exitDragMode() {
        if (!dragMode) return
        dragMode = false
        customAdapter.dragMode = false
        dragHintBar.visibility = View.GONE
        sortCustomButton.setText(R.string.quick_sort)
        persistCustom()
    }

    // endregion

    companion object {
        private const val REQUEST_STORAGE = 4101
        private const val STATS_MAX_AGE_MS = 60_000L
    }
}
