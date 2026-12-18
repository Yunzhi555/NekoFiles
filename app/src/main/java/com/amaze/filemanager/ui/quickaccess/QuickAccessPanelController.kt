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

package com.amaze.filemanager.ui.quickaccess

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.InputFilter
import android.view.Gravity
import android.widget.LinearLayout
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.AppCompatEditText
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.amaze.filemanager.R
import com.amaze.filemanager.application.AppConfig
import com.amaze.filemanager.fileoperations.filesystem.OpenMode
import com.amaze.filemanager.ui.activities.MainActivity
import com.amaze.filemanager.ui.activities.NekoRecentActivity
import com.amaze.filemanager.ui.theme.AppTheme
import java.io.File

/**
 * Compact quick-access panel embedded at the top of the file browser root page. It combines the
 * built-in public directory shortcuts and user-defined folder shortcuts, and opens folders in the
 * same browser fragment so the Android back stack stays folder -> root (shortcut page).
 */
fun interface FolderOpener {
    fun open(path: String, extensions: Set<String>?, label: String?)
}

class QuickAccessPanelController(
    private val activity: MainActivity,
    private val container: FrameLayout,
    private val openFolder: FolderOpener,
) {
    private val store = QuickAccessStore(activity)
    private val statsManager = QuickAccessStatsManager(activity)
    private var uiColors: QuickUiColors = QuickUiColors.forTheme(false, activity.accent)

    private val rootView: View = LayoutInflater.from(activity).inflate(R.layout.view_quick_access_panel, container, true)
    private val systemHeader: TextView = rootView.findViewById(R.id.systemHeader)
    private val manageSystemButton: TextView = rootView.findViewById(R.id.manageSystemButton)
    private val systemGrid: RecyclerView = rootView.findViewById(R.id.systemGrid)
    private val systemHiddenHint: TextView = rootView.findViewById(R.id.systemHiddenHint)
    private val customHeader: TextView = rootView.findViewById(R.id.customHeader)
    private val sortCustomButton: TextView = rootView.findViewById(R.id.sortCustomButton)
    private val dragHintBar: View = rootView.findViewById(R.id.dragHintBar)
    private val dragHintText: TextView = rootView.findViewById(R.id.dragHintText)
    private val finishSortButton: TextView = rootView.findViewById(R.id.finishSortButton)
    private val customGrid: RecyclerView = rootView.findViewById(R.id.customGrid)

    private lateinit var systemAdapter: SystemQuickAdapter
    private lateinit var customAdapter: CustomQuickAdapter
    private lateinit var touchHelper: ItemTouchHelper

    private val customItems = ArrayList<CustomQuickAccess>()
    private val systemItems = ArrayList<SystemShortcutId>()
    private val customStats = HashMap<String, QuickStats>()

    private var dragMode = false
    private var attached = false
    private var lastPath: String? = null
    private var lastVisible = false

    init {
        activity.runOnUiThread { setup() }
    }

    private fun setup() {
        uiColors = resolveColors()
        applyTheme()
        setupAdapters()
        setupTouchHelper()
        setupListeners()
        container.visibility = View.GONE
    }

    private fun resolveColors(): QuickUiColors {
        val dark =
            try {
                val theme = AppConfig.getInstance()?.utilsProvider?.appTheme
                theme != null && theme != AppTheme.LIGHT
            } catch (_: Exception) {
                (activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES
            }
        return QuickUiColors.forTheme(dark, activity.accent)
    }

    private fun applyTheme() {
        rootView.setBackgroundColor(uiColors.cardBackground)
        systemHeader.setTextColor(uiColors.textPrimary)
        manageSystemButton.setTextColor(uiColors.accent)
        systemHiddenHint.setTextColor(uiColors.textSecondary)
        customHeader.setTextColor(uiColors.textPrimary)
        sortCustomButton.setTextColor(uiColors.accent)
        dragHintText.setTextColor(uiColors.textSecondary)
        finishSortButton.setTextColor(uiColors.accent)
    }

    private fun setupAdapters() {
        val columns = ((activity.resources.configuration.screenWidthDp - 24) / 68).coerceIn(4, 6)
        systemAdapter =
            SystemQuickAdapter(
                colors = uiColors,
                onClick = { openSystemShortcut(it) },
                onLongClick = { confirmHideSystem(it) },
            )
        systemGrid.layoutManager = GridLayoutManager(activity, columns)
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
        customGrid.layoutManager = GridLayoutManager(activity, columns)
        customGrid.adapter = customAdapter
    }

    private fun setupTouchHelper() {
        val callback =
            object :
                ItemTouchHelper.SimpleCallback(
                    ItemTouchHelper.UP or ItemTouchHelper.DOWN or ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT,
                    0,
                ) {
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
        manageSystemButton.setOnClickListener { showManageSystemDialog() }
        sortCustomButton.setOnClickListener {
            if (dragMode) exitDragMode() else enterDragMode()
        }
        finishSortButton.setOnClickListener { exitDragMode() }
    }

    // region public lifecycle

    fun onPathChanged(path: String?, openMode: OpenMode?, homePath: String?) {
        val root = primaryRootPath()
        val localMode =
            openMode == null || openMode == OpenMode.FILE || openMode == OpenMode.UNKNOWN
        val show =
            localMode &&
                path != null &&
                (path == root || path == homePath || path == "/storage/emulated/0")
        if (!show) {
            if (lastVisible) {
                com.amaze.filemanager.ui.NekoAnim.fadeOut(container)
            } else {
                container.visibility = View.GONE
            }
            lastVisible = false
            lastPath = path
            return
        }
        val becameVisible = !lastVisible || lastPath != path
        if (becameVisible) {
            com.amaze.filemanager.ui.NekoAnim.fadeIn(container)
        } else {
            container.visibility = View.VISIBLE
        }
        lastVisible = true
        lastPath = path
        if (becameVisible) {
            loadCustomItems()
            refreshSystemItems()
            refreshValidity()
            requestAllStats(false)
        }
    }

    fun onResume() {
        if (attached && lastVisible) {
            refreshValidity()
            requestAllStats(false)
        }
    }

    fun onDestroy() {
        attached = false
        statsManager.shutdown()
    }

    // endregion

    private fun primaryRootPath(): String? =
        try {
            Environment.getExternalStorageDirectory()?.absolutePath
        } catch (_: Exception) {
            null
        }

    private fun hasFullAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                Environment.isExternalStorageManager()
            } catch (_: Exception) {
                false
            }
        } else {
            ContextCompat.checkSelfPermission(activity, Manifest.permission.READ_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        }

    private fun ensurePermission(): Boolean {
        if (hasFullAccess()) {
            attached = true
            return true
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                activity.startActivity(
                    Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                        data = Uri.parse("package:${activity.packageName}")
                    },
                )
            } catch (_: Exception) {
                try {
                    activity.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                } catch (_: Exception) {
                    // ignore
                }
            }
        } else {
            ActivityCompat.requestPermissions(
                activity,
                arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE),
                REQUEST_STORAGE,
            )
        }
        Toast.makeText(activity, R.string.quick_permission_msg, Toast.LENGTH_SHORT).show()
        return false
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

    private fun isCustomValid(item: CustomQuickAccess): Boolean {
        if (!hasFullAccess()) return true
        val file = File(item.path)
        return file.exists() && file.isDirectory
    }

    private fun refreshValidity() {
        customItems.forEach { item -> customAdapter.setValidity(item.id, isCustomValid(item)) }
    }

    private fun requestAllStats(force: Boolean) {
        if (!hasFullAccess()) return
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
                val dir = SystemShortcutResolver.directoryFor(activity, id) ?: return@forEach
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
            if (isCustomValid(item)) requestCustomStats(item, force)
        }
    }

    private fun requestCustomStats(item: CustomQuickAccess, force: Boolean) {
        val dir = File(item.path)
        statsManager.request(
            key = "custom:${item.id}",
            maxAgeMs = STATS_MAX_AGE_MS,
            force = force,
            compute = { QuickAccessStatsManager.scanDirectory(dir) },
            callback = { stats -> updateCustomStats(item.id, stats) },
        )
    }

    private fun updateSystemStats(id: SystemShortcutId, stats: QuickStats) {
        systemAdapter.setStats(id, stats)
    }

    private fun updateCustomStats(id: String, stats: QuickStats) {
        if (activity.isFinishing || activity.isDestroyed) return
        customStats[id] = stats
        customAdapter.setStats(id, stats)
    }

    // region actions

    private fun openSystemShortcut(id: SystemShortcutId) {
        if (!ensurePermission()) return
        if (id == SystemShortcutId.RECENT) {
            activity.startActivity(Intent(activity, NekoRecentActivity::class.java))
            return
        }
        val dir = SystemShortcutResolver.directoryFor(activity, id)
        if (dir == null || !dir.exists() || !dir.isDirectory) {
            Toast.makeText(activity, R.string.quick_open_error, Toast.LENGTH_SHORT).show()
            return
        }
        val exts = SystemShortcutResolver.extensionsFor(id)
        val label = if (exts != null) activity.getString(id.titleRes) else null
        openFolder.open(dir.absolutePath, exts, label)
    }

    private fun openCustomShortcut(item: CustomQuickAccess) {
        if (!ensurePermission()) return
        if (!isCustomValid(item)) {
            showInvalidDialog(item)
            return
        }
        openFolder.open(item.path, null, null)
    }

    // region system section management

    private fun confirmHideSystem(id: SystemShortcutId) {
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.quick_hide_title, activity.getString(id.titleRes)))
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
        val labels = all.map { activity.getString(it.titleRes) }.toTypedArray()
        val checked = all.map { store.isSystemVisible(it) }.toBooleanArray()
        AlertDialog.Builder(activity)
            .setTitle(R.string.quick_manage_system_title)
            .setMultiChoiceItems(labels, checked) { _, which, isChecked -> checked[which] = isChecked }
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val hidden = HashSet<String>()
                all.forEachIndexed { index, id -> if (!checked[index]) hidden.add(id.key) }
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
        val roots = SystemShortcutResolver.storageRoots(activity)
        QuickAccessFolderPicker.show(activity, activity.getString(R.string.quick_choose_folder), roots.firstOrNull()) { picked ->
            if (customItems.any { it.path == picked.absolutePath }) {
                Toast.makeText(activity, R.string.quick_duplicate, Toast.LENGTH_SHORT).show()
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
            ).map { activity.getString(it) }.toTypedArray()
        AlertDialog.Builder(activity)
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
        val density = activity.resources.displayMetrics.density
        val editText =
            AppCompatEditText(activity).apply {
                setText(item.name)
                setSelection(item.name.length)
                hint = activity.getString(R.string.quick_name_hint)
                setSingleLine(true)
            }
        val containerView =
            FrameLayout(activity).apply {
                setPadding((24 * density).toInt(), (8 * density).toInt(), (24 * density).toInt(), 0)
                addView(
                    editText,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                    ),
                )
            }
        val dialog =
            AlertDialog.Builder(activity)
                .setTitle(R.string.quick_rename_title)
                .setView(containerView)
                .setPositiveButton(android.R.string.ok, null)
                .setNegativeButton(R.string.cancel, null)
                .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val newName = editText.text?.toString()?.trim().orEmpty()
                if (newName.isEmpty()) {
                    Toast.makeText(activity, R.string.quick_name_empty, Toast.LENGTH_SHORT).show()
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
        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_quick_icon_picker, null)
        val grid = view.findViewById<GridLayout>(R.id.iconGrid)
        val dialog = AlertDialog.Builder(activity).setTitle(R.string.quick_change_icon).setView(view).create()
        fillIconGrid(grid, item, dialog)
        dialog.show()
    }

    private fun fillIconGrid(grid: GridLayout, item: CustomQuickAccess, dialog: AlertDialog) {
        grid.removeAllViews()
        val density = activity.resources.displayMetrics.density
        val iconSize = (48 * density).toInt()
        val margin = (6 * density).toInt()
        fun addCell(cell: View) {
            val params =
                GridLayout.LayoutParams().apply {
                    width = iconSize
                    height = iconSize
                    setMargins(margin, margin, margin, margin)
                }
            grid.addView(cell, params)
        }

        QuickIcons.styles.forEach { style ->
            val icon =
                AppCompatImageView(activity).apply {
                    setImageResource(style.iconRes)
                    imageTintList = ColorStateList.valueOf(Color.WHITE)
                    background = iconBackgroundDrawable(this, style.colorHex)
                    scaleType = ImageView.ScaleType.CENTER_INSIDE
                    val pad = (13 * density).toInt()
                    setPadding(pad, pad, pad, pad)
                    setOnClickListener {
                        item.iconKey = style.key
                        item.colorHex = style.colorHex
                        persistCustom()
                        customAdapter.submit(customItems)
                        dialog.dismiss()
                    }
                }
            addCell(icon)
        }

        QuickIconLibrary.list(activity).forEach { custom ->
            val key = QuickIconLibrary.keyFor(custom.id)
            val icon =
                AppCompatImageView(activity).apply {
                    setImageBitmap(QuickIconLibrary.resolveBitmap(activity, key))
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    setOnClickListener {
                        item.iconKey = key
                        persistCustom()
                        customAdapter.submit(customItems)
                        dialog.dismiss()
                    }
                    setOnLongClickListener {
                        confirmDeleteCustomIcon(custom, grid, item, dialog)
                        true
                    }
                }
            addCell(icon)
        }

        val addTile =
            AppCompatImageView(activity).apply {
                setImageResource(R.drawable.ic_add_white_24dp)
                imageTintList = ColorStateList.valueOf(uiColors.accent)
                background =
                    GradientDrawable().apply {
                        cornerRadius = 14 * density
                        setColor(Color.TRANSPARENT)
                        setStroke((1.5f * density).toInt().coerceAtLeast(1), uiColors.accent)
                    }
                val pad = (13 * density).toInt()
                setPadding(pad, pad, pad, pad)
                setOnClickListener { showAddIconOptions(grid, item, dialog) }
            }
        addCell(addTile)
    }

    private fun showAddIconOptions(grid: GridLayout, item: CustomQuickAccess, dialog: AlertDialog) {
        val options =
            arrayOf(
                activity.getString(R.string.quick_icon_import),
                activity.getString(R.string.quick_icon_make),
            )
        AlertDialog.Builder(activity)
            .setTitle(R.string.quick_icon_add)
            .setItems(options) { _, which ->
                if (which == 0) startImportCustomIcon(grid, item, dialog)
                else showMakeIconDialog(grid, item, dialog)
            }
            .show()
    }

    private fun startImportCustomIcon(grid: GridLayout, item: CustomQuickAccess, dialog: AlertDialog) {
        activity.requestCustomIconImport { uri ->
            if (uri == null) return@requestCustomIconImport
            Thread {
                    val created = QuickIconLibrary.importImage(activity, uri)
                    activity.runOnUiThread {
                        if (created == null) {
                            Toast.makeText(activity, R.string.quick_icon_import_failed, Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(activity, R.string.quick_icon_added, Toast.LENGTH_SHORT).show()
                            if (dialog.isShowing) fillIconGrid(grid, item, dialog)
                        }
                    }
                }
                .start()
        }
    }

    private fun showMakeIconDialog(grid: GridLayout, item: CustomQuickAccess, dialog: AlertDialog) {
        val density = activity.resources.displayMetrics.density
        val root =
            LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding((24 * density).toInt(), (8 * density).toInt(), (24 * density).toInt(), 0)
            }
        val input =
            AppCompatEditText(activity).apply {
                hint = activity.getString(R.string.quick_icon_make_hint)
                setSingleLine(true)
                filters = arrayOf(InputFilter.LengthFilter(4))
            }
        root.addView(input)

        val palette =
            listOf("#3B82F6", "#F59E0B", "#EF4444", "#8B5CF6", "#EC4899", "#14B8A6", "#22C55E", "#F97316")
        var selected = 0
        val swatchRow =
            LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, (14 * density).toInt(), 0, (6 * density).toInt())
            }
        val swatches = ArrayList<Pair<View, Int>>()
        fun refreshSwatches() {
            swatches.forEach { (view, index) ->
                val hex = palette[index]
                view.background =
                    GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.parseColor(hex))
                        if (index == selected) {
                            setStroke((2.5f * density).toInt().coerceAtLeast(1), Color.WHITE)
                        } else {
                            setStroke((1f * density).toInt().coerceAtLeast(1), 0x33FFFFFF)
                        }
                    }
            }
        }
        val swatchSize = (34 * density).toInt()
        palette.forEachIndexed { index, _ ->
            val swatch = View(activity)
            val params = LinearLayout.LayoutParams(swatchSize, swatchSize)
            params.setMargins(0, 0, (8 * density).toInt(), 0)
            swatch.layoutParams = params
            swatch.setOnClickListener {
                selected = index
                refreshSwatches()
            }
            swatches.add(swatch to index)
            swatchRow.addView(swatch)
        }
        refreshSwatches()
        root.addView(swatchRow)

        val makeDialog =
            AlertDialog.Builder(activity)
                .setTitle(R.string.quick_icon_make)
                .setView(root)
                .setPositiveButton(android.R.string.ok, null)
                .setNegativeButton(R.string.cancel, null)
                .create()
        makeDialog.setOnShowListener {
            makeDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val text = input.text?.toString()?.trim().orEmpty()
                if (text.isEmpty()) {
                    Toast.makeText(activity, R.string.quick_icon_make_empty, Toast.LENGTH_SHORT).show()
                } else {
                    val colorHex = palette[selected]
                    makeDialog.dismiss()
                    Thread {
                            val created = QuickIconLibrary.createFromText(activity, text, colorHex)
                            activity.runOnUiThread {
                                if (created == null) {
                                    Toast.makeText(activity, R.string.quick_icon_import_failed, Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(activity, R.string.quick_icon_added, Toast.LENGTH_SHORT).show()
                                    if (dialog.isShowing) fillIconGrid(grid, item, dialog)
                                }
                            }
                        }
                        .start()
                }
            }
        }
        makeDialog.show()
    }

    private fun confirmDeleteCustomIcon(
        icon: CustomQuickIcon,
        grid: GridLayout,
        item: CustomQuickAccess,
        dialog: AlertDialog,
    ) {
        AlertDialog.Builder(activity)
            .setTitle(R.string.quick_icon_delete_title)
            .setMessage(activity.getString(R.string.quick_icon_delete_msg, icon.name))
            .setPositiveButton(R.string.delete) { _, _ ->
                val key = QuickIconLibrary.keyFor(icon.id)
                QuickIconLibrary.delete(activity, icon.id)
                var changed = false
                customItems.forEach { shortcut ->
                    if (shortcut.iconKey == key) {
                        val fallback = QuickIcons.styles.first()
                        shortcut.iconKey = fallback.key
                        shortcut.colorHex = fallback.colorHex
                        changed = true
                    }
                }
                if (changed) {
                    persistCustom()
                    customAdapter.submit(customItems)
                }
                if (dialog.isShowing) fillIconGrid(grid, item, dialog)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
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
        QuickAccessFolderPicker.show(activity, activity.getString(R.string.quick_choose_folder), start) { picked ->
            val duplicate = customItems.any { it.id != item.id && it.path == picked.absolutePath }
            if (duplicate) {
                Toast.makeText(activity, R.string.quick_duplicate, Toast.LENGTH_SHORT).show()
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
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.quick_remove_title, item.name))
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
        AlertDialog.Builder(activity)
            .setTitle(R.string.quick_invalid_title)
            .setMessage(activity.getString(R.string.quick_invalid_msg, item.name))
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
        private const val REQUEST_STORAGE = 4102
        private const val STATS_MAX_AGE_MS = 60_000L
    }
}
