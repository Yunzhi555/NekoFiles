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

package com.amaze.filemanager.ui.quickaccess

import android.content.res.ColorStateList
import android.graphics.Color
import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.widget.AppCompatCheckBox
import androidx.appcompat.widget.AppCompatImageView
import androidx.appcompat.widget.AppCompatTextView
import androidx.cardview.widget.CardView
import androidx.recyclerview.widget.RecyclerView
import com.amaze.filemanager.R
import com.amaze.filemanager.ui.selection.FileTypeFilter
import com.amaze.filemanager.ui.selection.TimeFilter
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.Locale

class RecentAdapter(
    private val colors: QuickUiColors,
    private val onClick: (RecentFile) -> Unit,
    private val selectionListener: (Boolean, Int) -> Unit = { _, _ -> },
) : RecyclerView.Adapter<RecentAdapter.ViewHolder>() {

    private val items = ArrayList<RecentFile>()
    private val selectedPaths = LinkedHashSet<String>()
    private var selectionMode = false

    fun submit(newItems: List<RecentFile>) {
        items.clear()
        items.addAll(newItems)
        val validPaths = newItems.mapTo(HashSet()) { it.path }
        selectedPaths.retainAll(validPaths)
        notifyDataSetChanged()
        notifySelection()
    }

    fun isSelectionMode(): Boolean = selectionMode

    fun selectedItems(): List<RecentFile> = items.filter { selectedPaths.contains(it.path) }

    fun enterSelection(path: String? = null) {
        selectionMode = true
        if (path != null) selectedPaths.add(path)
        notifyDataSetChanged()
        notifySelection()
    }

    fun toggleSelection(path: String) {
        if (!selectedPaths.remove(path)) selectedPaths.add(path)
        notifyDataSetChanged()
        notifySelection()
    }

    fun exitSelection() {
        if (!selectionMode && selectedPaths.isEmpty()) return
        selectionMode = false
        selectedPaths.clear()
        notifyDataSetChanged()
        notifySelection()
    }

    fun selectAll() {
        selectionMode = true
        items.forEach { selectedPaths.add(it.path) }
        notifyDataSetChanged()
        notifySelection()
    }

    fun selectInverse() {
        selectionMode = true
        val inverse = LinkedHashSet<String>()
        for (item in items) {
            if (!selectedPaths.contains(item.path)) inverse.add(item.path)
        }
        selectedPaths.clear()
        selectedPaths.addAll(inverse)
        notifyDataSetChanged()
        notifySelection()
    }

    fun selectByType(filter: FileTypeFilter) {
        selectionMode = true
        for (item in items) {
            val isDir = File(item.path).isDirectory
            if (filter.matches(item.name, isDir)) selectedPaths.add(item.path)
        }
        notifyDataSetChanged()
        notifySelection()
    }

    fun selectByTime(filter: TimeFilter) {
        selectionMode = true
        for (item in items) {
            if (filter.matches(item.lastModified)) selectedPaths.add(item.path)
        }
        notifyDataSetChanged()
        notifySelection()
    }

    private fun notifySelection() {
        selectionListener(selectionMode, selectedPaths.size)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view =
            LayoutInflater.from(parent.context).inflate(R.layout.item_recent_file, parent, false)
        return ViewHolder(view)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = items[position]
        val context = holder.itemView.context
        val (iconRes, colorHex) = iconFor(item.name)
        holder.card.setCardBackgroundColor(colors.cardBackground)
        holder.name.text = item.name
        holder.name.setTextColor(colors.textPrimary)
        holder.path.text = File(item.path).parent ?: item.path
        holder.path.setTextColor(colors.textSecondary)
        val time =
            try {
                DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                    .format(Date(item.lastModified))
            } catch (_: Exception) {
                ""
            }
        holder.meta.text =
            context.getString(
                R.string.quick_recent_meta,
                Formatter.formatShortFileSize(context, item.size),
                time,
            )
        holder.meta.setTextColor(colors.textSecondary)
        holder.icon.setImageResource(iconRes)
        holder.icon.imageTintList = ColorStateList.valueOf(Color.WHITE)
        holder.iconWrap.background = iconBackgroundDrawable(holder.iconWrap, colorHex)
        holder.check.visibility = if (selectionMode) View.VISIBLE else View.GONE
        holder.check.isChecked = selectedPaths.contains(item.path)
        holder.itemView.setOnClickListener {
            if (selectionMode) toggleSelection(item.path) else onClick(item)
        }
        holder.itemView.setOnLongClickListener {
            if (selectionMode) toggleSelection(item.path) else enterSelection(item.path)
            true
        }
    }

    private fun iconFor(name: String): Pair<Int, String> {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return when (ext) {
            "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "avif" ->
                R.drawable.ic_photo_library_white_24dp to "#8B5CF6"
            "mp4", "mkv", "webm", "avi", "mov", "3gp", "flv", "ts", "m4v" ->
                R.drawable.ic_video_library_white_24dp to "#6366F1"
            "mp3", "flac", "wav", "m4a", "aac", "ogg", "opus" ->
                R.drawable.ic_library_music_white_24dp to "#EC4899"
            "zip", "rar", "7z", "tar", "gz", "bz2", "xz", "apk", "xapk", "apks", "apkm" ->
                if (ext == "apk" || ext == "xapk" || ext == "apks" || ext == "apkm") {
                    R.drawable.ic_android_white_24dp to "#22C55E"
                } else {
                    R.drawable.ic_zip_box_white to "#0EA5E9"
                }
            "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "md", "json", "xml" ->
                R.drawable.ic_library_books_white_24dp to "#14B8A6"
            else -> R.drawable.ic_library_books_white_24dp to "#3B82F6"
        }
    }

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val card: CardView = view.findViewById(R.id.recentCard)
        val iconWrap: View = view.findViewById(R.id.recentIconWrap)
        val icon: AppCompatImageView = view.findViewById(R.id.recentIcon)
        val name: AppCompatTextView = view.findViewById(R.id.recentName)
        val path: AppCompatTextView = view.findViewById(R.id.recentPath)
        val meta: AppCompatTextView = view.findViewById(R.id.recentMeta)
        val check: AppCompatCheckBox = view.findViewById(R.id.recentCheck)
    }
}
