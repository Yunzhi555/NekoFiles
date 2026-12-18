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
package com.amaze.filemanager.ui.windows

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.amaze.filemanager.R
import com.amaze.filemanager.adapters.glide.appicon.AppIconModel
import com.amaze.filemanager.fileoperations.filesystem.OpenMode
import com.amaze.filemanager.filesystem.HybridFile
import com.amaze.filemanager.filesystem.HybridFileParcelable
import com.amaze.filemanager.filesystem.PasteHelper
import com.amaze.filemanager.asynchronous.asynctasks.movecopy.PreparePasteTask
import com.amaze.filemanager.ui.activities.MainActivity
import com.amaze.filemanager.ui.icons.AppIconResolver
import com.amaze.filemanager.ui.icons.Icons
import com.amaze.filemanager.ui.theme.AppTheme
import com.bumptech.glide.Glide
import java.io.File
import java.util.concurrent.Executors

/** One row shown in a [FloatingBrowserWindow]. */
data class FloatingEntry(
    val file: HybridFileParcelable,
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val size: Long,
    val appPackage: String?,
    val appLabel: String?
)

/** Lightweight browser adapter for floating windows (independent of MainFragment). */
class FloatingBrowserAdapter(
    private val window: FloatingBrowserWindow,
    private val theme: AppTheme
) : RecyclerView.Adapter<FloatingBrowserAdapter.Holder>() {

    private val items = ArrayList<FloatingEntry>()
    private val selected = HashSet<String>()
    private val primaryColor = if (theme == AppTheme.LIGHT) 0xDE000000.toInt() else Color.WHITE
    private val secondaryColor = if (theme == AppTheme.LIGHT) 0x8A000000.toInt() else 0xB3FFFFFF.toInt()

    fun setItems(newItems: List<FloatingEntry>) {
        items.clear()
        items.addAll(newItems)
        selected.retainAll(items.map { it.path }.toSet())
        notifyDataSetChanged()
        window.onSelectionChanged(selected.size, items.count { selected.contains(it.path) }.let { countAll(it) })
    }

    private fun countAll(allSelected: Int): Int {
        // Number of selected entries, but if every entry is selected report -1 (all).
        return if (items.isNotEmpty() && allSelected == items.size) -1 else allSelected
    }

    fun selectedEntries(): List<FloatingEntry> = items.filter { selected.contains(it.path) }

    fun toggle(path: String) {
        if (!selected.remove(path)) selected.add(path)
        val idx = items.indexOfFirst { it.path == path }
        if (idx >= 0) notifyItemChanged(idx)
        window.onSelectionChanged(selected.size, countAll(selected.size))
    }

    fun selectAll() {
        selected.clear()
        for (item in items) selected.add(item.path)
        notifyDataSetChanged()
        window.onSelectionChanged(selected.size, countAll(selected.size))
    }

    fun clearSelection() {
        selected.clear()
        notifyDataSetChanged()
        window.onSelectionChanged(0, 0)
    }

    fun isSelected(path: String): Boolean = selected.contains(path)

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val v = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_floating_browser_row, parent, false)
        return Holder(v)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onBindViewHolder(holder: Holder, position: Int) {
        val entry = items[position]
        val ctx = holder.itemView.context
        holder.name.text = entry.name
        holder.name.setTextColor(primaryColor)
        holder.meta.setTextColor(secondaryColor)
        holder.meta.text = when {
            entry.appPackage != null && !entry.appLabel.isNullOrEmpty() && entry.appLabel != entry.appPackage ->
                entry.appLabel
            entry.isDirectory -> ctx.getString(R.string.folder)
            else -> Formatter.formatShortFileSize(ctx, entry.size)
        }

        holder.check.setOnCheckedChangeListener(null)
        holder.check.isChecked = selected.contains(entry.path)
        holder.check.setOnCheckedChangeListener { _, _ -> toggle(entry.path) }

        if (entry.appPackage != null) {
            holder.icon.clearColorFilter()
            Glide.with(holder.icon).load(AppIconModel(entry.appPackage)).into(holder.icon)
        } else {
            holder.icon.setImageResource(Icons.loadMimeIcon(entry.path, entry.isDirectory))
            holder.icon.setColorFilter(
                if (theme == AppTheme.LIGHT) 0xFF546E7A.toInt() else Color.WHITE
            )
        }

        holder.itemView.setOnClickListener {
            if (entry.isDirectory) {
                window.openPath(entry.path)
            } else {
                toggle(entry.path)
            }
        }
        holder.itemView.setOnLongClickListener {
            toggle(entry.path)
            true
        }
    }

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val check: CheckBox = view.findViewById(R.id.floating_item_check)
        val icon: ImageView = view.findViewById(R.id.floating_item_icon)
        val name: TextView = view.findViewById(R.id.floating_item_name)
        val meta: TextView = view.findViewById(R.id.floating_item_meta)
    }
}

/**
 * Draggable, resizable in-app floating file browser. Used to create secondary windows for
 * convenient copy/move across directories while the main browser stays visible underneath.
 */
class FloatingBrowserWindow private constructor(
    private val activity: MainActivity,
    initialPath: String,
    private val openMode: OpenMode
) {
    private val context: Context = activity
    private var currentPath: String = initialPath

    private val root: View =
        LayoutInflater.from(activity).inflate(R.layout.floating_browser_window, null)
    private val card = root.findViewById<View>(R.id.floating_card)
    private val header = root.findViewById<View>(R.id.floating_header)
    private val title = root.findViewById<TextView>(R.id.floating_title)
    private val pathView = root.findViewById<TextView>(R.id.floating_path)
    private val upButton = root.findViewById<ImageView>(R.id.floating_up)
    private val selectionView = root.findViewById<TextView>(R.id.floating_selection)
    private val copyButton = root.findViewById<TextView>(R.id.floating_copy)
    private val moveButton = root.findViewById<TextView>(R.id.floating_move)
    private val pasteButton = root.findViewById<TextView>(R.id.floating_paste)
    private val list = root.findViewById<RecyclerView>(R.id.floating_list)
    private val resizeHandle = root.findViewById<ImageView>(R.id.floating_resize)

    private val adapter = FloatingBrowserAdapter(this, activity.appTheme)
    private val accent: Int = activity.accent

    init {
        applyTheme()
        list.layoutManager = LinearLayoutManager(context)
        list.adapter = adapter
        pathView.text = currentPath

        header.setOnTouchListener(DragListener())
        resizeHandle.setOnTouchListener(ResizeListener())
        upButton.setOnClickListener { parentOf(currentPath)?.let { openPath(it) } }
        pathView.setOnClickListener { openPath(currentPath) }
        root.findViewById<View>(R.id.floating_close).setOnClickListener { dismiss() }
        root.findViewById<View>(R.id.floating_add).setOnClickListener {
            show(activity, currentPath, openMode)
        }
        copyButton.setOnClickListener { copyOrMove(PasteHelper.OPERATION_COPY) }
        moveButton.setOnClickListener { copyOrMove(PasteHelper.OPERATION_CUT) }
        pasteButton.setOnClickListener { pasteHere() }

        attach()
        openPath(initialPath)
    }

    private fun applyTheme() {
        val theme = activity.appTheme
        val bg = when (theme) {
            AppTheme.LIGHT -> 0xFFFFFFFF.toInt()
            AppTheme.DARK -> 0xFF1E1E1E.toInt()
            AppTheme.BLACK -> 0xFF0A0A0A.toInt()
        }
        val fg = if (theme == AppTheme.LIGHT) 0xDE000000.toInt() else Color.WHITE
        val secondary = if (theme == AppTheme.LIGHT) 0x8A000000.toInt() else 0xB3FFFFFF.toInt()
        val divider = if (theme == AppTheme.LIGHT) 0x1F000000 else 0x33FFFFFF
        val iconTint = if (theme == AppTheme.LIGHT) 0xDE000000.toInt() else Color.WHITE

        (card as? androidx.cardview.widget.CardView)?.setCardBackgroundColor(bg)
        header.setBackgroundColor(bg)
        title.setTextColor(fg)
        pathView.setTextColor(secondary)
        selectionView.setTextColor(secondary)
        list.setBackgroundColor(bg)
        for (id in intArrayOf(R.id.floating_divider_1, R.id.floating_divider_2, R.id.floating_divider_3)) {
            root.findViewById<View>(id).setBackgroundColor(divider)
        }
        upButton.setColorFilter(iconTint)
        root.findViewById<ImageView>(R.id.floating_add).setColorFilter(iconTint)
        root.findViewById<ImageView>(R.id.floating_close).setColorFilter(iconTint)
        root.findViewById<ImageView>(R.id.floating_resize).setColorFilter(iconTint)
        for (b in listOf(copyButton, moveButton, pasteButton)) b.setTextColor(accent)
    }

    private fun attach() {
        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        val dm = activity.resources.displayMetrics
        val maxW = if (content.width > 0) content.width else dm.widthPixels
        val maxH = if (content.height > 0) content.height else dm.heightPixels
        val width = minOf(maxW - dp(24), dp(340))
        val height = minOf(maxH - dp(48), maxOf(dp(360), (maxH * 0.58f).toInt()))
        val step = dp(20) * (cascadeIndex++ % 4)
        val left = maxOf(dp(8), (maxW - width) / 2 + step)
        val top = maxOf(dp(8), (maxH - height) / 2 + step)
        val lp = FrameLayout.LayoutParams(width, height)
        lp.leftMargin = left
        lp.topMargin = top
        content.addView(root, lp)
        root.alpha = 0f
        root.scaleX = 0.88f
        root.scaleY = 0.88f
        root.translationY = dp(24).toFloat()
        root.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .translationY(0f)
            .setDuration(260)
            .setInterpolator(DecelerateInterpolator(1.6f))
            .start()
    }

    private fun dp(value: Int): Int =
        (value * activity.resources.displayMetrics.density + 0.5f).toInt()

    fun openPath(path: String) {
        currentPath = path
        pathView.text = path
        upButton.alpha = if (parentOf(path) != null) 1f else 0.35f
        adapter.clearSelection()
        adapter.setItems(emptyList())
        executor.execute {
            val showHidden = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
                .getBoolean(
                    com.amaze.filemanager.ui.fragments.preferencefragments.PreferencesConstants
                        .PREFERENCE_SHOW_HIDDENFILES,
                    false
                )
            val result = ArrayList<FloatingEntry>()
            try {
                val hf = HybridFile(openMode, path)
                hf.forEachChildrenFile(context, openMode == OpenMode.ROOT) { f ->
                    val p = f.path ?: return@forEachChildrenFile
                    var name = f.name
                    if (name.isNullOrEmpty()) name = File(p).name.ifEmpty { p.trimEnd('/').substringAfterLast('/') }
                    if (name.isNullOrEmpty()) return@forEachChildrenFile
                    if (!showHidden && name.startsWith(".")) return@forEachChildrenFile
                    val isDir = f.isDirectory
                    val pkg = if (isDir) AppIconResolver.packageNameForAppFolder(p) else null
                    result.add(
                        FloatingEntry(
                            file = f,
                            path = p,
                            name = name!!,
                            isDirectory = isDir,
                            size = f.getSize(),
                            appPackage = pkg,
                            appLabel = if (pkg != null) appLabel(pkg) else null
                        )
                    )
                }
            } catch (t: Throwable) {
                // ignore, result is what we could gather
            }
            result.sortWith(compareBy<FloatingEntry> { !it.isDirectory }.thenBy { it.name.lowercase() })
            activity.runOnUiThread {
                if (currentPath == path) {
                    pathView.text = path
                    adapter.setItems(result)
                }
            }
        }
    }

    private fun appLabel(pkg: String): String? = try {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (t: Throwable) {
        null
    }

    private fun parentOf(path: String): String? {
        val p = path.trimEnd('/')
        if (p.isEmpty() || p == "/") return null
        val idx = p.lastIndexOf('/')
        if (idx < 0) return null
        if (idx == 0) return "/"
        return p.substring(0, idx)
    }

    fun onSelectionChanged(count: Int, allSelected: Int) {
        selectionView.text =
            if (count == 0) context.getString(R.string.floating_selected_none)
            else if (allSelected == -1) context.getString(R.string.floating_selected_all, count)
            else context.getString(R.string.floating_selected_count, count)
        val enabled = count > 0
        copyButton.alpha = if (enabled) 1f else 0.35f
        moveButton.alpha = if (enabled) 1f else 0.35f
        copyButton.isEnabled = enabled
        moveButton.isEnabled = enabled
        pasteButton.alpha = if (activity.paste != null) 1f else 0.35f
    }

    private fun copyOrMove(op: Int) {
        val entries = adapter.selectedEntries()
        if (entries.isEmpty()) return
        val files = entries.map { it.file }.toTypedArray()
        val helper = PasteHelper(activity, op, files)
        activity.paste = helper
        val word = if (op == PasteHelper.OPERATION_COPY) context.getString(R.string.copy)
        else context.getString(R.string.move)
        Toast.makeText(
            context,
            context.getString(R.string.floating_clipboard_ready, word, entries.size),
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun pasteHere() {
        val helper = activity.paste
        if (helper == null) {
            Toast.makeText(context, R.string.floating_clipboard_empty, Toast.LENGTH_SHORT).show()
            return
        }
        val src = helper.paths
        if (src == null || src.isEmpty()) return
        val list = ArrayList<HybridFileParcelable>()
        for (f in src) if (f != null) list.add(f)
        if (list.isEmpty()) return
        val move = helper.operation == PasteHelper.OPERATION_CUT
        PreparePasteTask(activity)
            .execute(currentPath, move, activity.isRootExplorer, openMode, list)
        if (move) {
            helper.snackbar?.dismiss()
            activity.paste = null
        }
        Toast.makeText(
            context,
            context.getString(R.string.floating_pasting, currentPath),
            Toast.LENGTH_SHORT
        ).show()
        root.postDelayed({ openPath(currentPath) }, 900)
    }

    private fun dismiss() {
        val parent = root.parent as? ViewGroup ?: return
        root.animate()
            .alpha(0f)
            .scaleX(0.92f)
            .scaleY(0.92f)
            .translationY(dp(16).toFloat())
            .setDuration(160)
            .setInterpolator(AccelerateInterpolator(1.2f))
            .withEndAction { parent.removeView(root) }
            .start()
    }

    private inner class DragListener : View.OnTouchListener {
        private var downRawX = 0f
        private var downRawY = 0f
        private var startLeft = 0
        private var startTop = 0

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, event: MotionEvent): Boolean {
            val lp = root.layoutParams as? FrameLayout.LayoutParams ?: return false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startLeft = lp.leftMargin
                    startTop = lp.topMargin
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val parent = root.parent as? ViewGroup ?: return true
                    val maxX = maxOf(0, parent.width - root.width)
                    val maxY = maxOf(0, parent.height - root.height)
                    lp.leftMargin = (startLeft + (event.rawX - downRawX)).toInt().coerceIn(0, maxX)
                    lp.topMargin = (startTop + (event.rawY - downRawY)).toInt().coerceIn(0, maxY)
                    root.layoutParams = lp
                    return true
                }
            }
            return false
        }
    }

    private inner class ResizeListener : View.OnTouchListener {
        private var downRawX = 0f
        private var downRawY = 0f
        private var startW = 0
        private var startH = 0

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, event: MotionEvent): Boolean {
            val lp = root.layoutParams as? FrameLayout.LayoutParams ?: return false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startW = root.width
                    startH = root.height
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val parent = root.parent as? ViewGroup ?: return true
                    val maxW = maxOf(dp(240), parent.width - lp.leftMargin)
                    val maxH = maxOf(dp(220), parent.height - lp.topMargin)
                    lp.width = (startW + (event.rawX - downRawX)).toInt()
                        .coerceIn(dp(240), maxW)
                    lp.height = (startH + (event.rawY - downRawY)).toInt()
                        .coerceIn(dp(220), maxH)
                    root.layoutParams = lp
                    return true
                }
            }
            return false
        }
    }

    companion object {
        private var cascadeIndex = 0
        private val executor = Executors.newSingleThreadExecutor()

        @JvmStatic
        fun show(activity: MainActivity, initialPath: String, openMode: OpenMode) {
            FloatingBrowserWindow(activity, initialPath, openMode)
        }
    }
}
