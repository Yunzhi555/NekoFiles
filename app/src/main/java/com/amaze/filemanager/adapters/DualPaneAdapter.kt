/*
 * Copyright (C) 2014-2026 NekoFiles contributors.
 * This file is part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
 */
package com.amaze.filemanager.adapters

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.text.format.DateFormat
import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.widget.AppCompatImageView
import androidx.recyclerview.widget.RecyclerView
import com.amaze.filemanager.R
import java.io.File
import java.util.Date

data class DualPaneEntry(val file: File, val isDirectory: Boolean, val size: Long, val modified: Long)

/** Simple adapter for one side of the dual-pane browser. */
class DualPaneAdapter(
    private val context: Context,
    private val onClick: (DualPaneEntry) -> Unit,
    private val onLongClick: (DualPaneEntry) -> Unit,
    private val onSelectionChanged: (Int) -> Unit,
) : RecyclerView.Adapter<DualPaneAdapter.ViewHolder>() {
    private val items = ArrayList<DualPaneEntry>()
    private val selected = LinkedHashSet<String>()
    private var selectionMode = false

    fun submit(entries: List<DualPaneEntry>) {
        items.clear()
        items.addAll(entries)
        if (selectionMode) {
            val valid = entries.mapTo(HashSet()) { it.file.absolutePath }
            selected.retainAll(valid)
        }
        @Suppress("NotifyDataSetChanged")
        notifyDataSetChanged()
        if (selectionMode) onSelectionChanged(selected.size)
    }

    fun isSelectionMode(): Boolean = selectionMode

    fun selectedCount(): Int = selected.size

    fun selectedEntries(): List<DualPaneEntry> = items.filter { it.file.absolutePath in selected }

    fun enterSelection(entry: DualPaneEntry) {
        selectionMode = true
        selected.clear()
        selected.add(entry.file.absolutePath)
        @Suppress("NotifyDataSetChanged")
        notifyDataSetChanged()
        onSelectionChanged(selected.size)
    }

    fun toggle(entry: DualPaneEntry) {
        val path = entry.file.absolutePath
        if (!selected.remove(path)) selected.add(path)
        @Suppress("NotifyDataSetChanged")
        notifyDataSetChanged()
        onSelectionChanged(selected.size)
    }

    fun exitSelection() {
        if (!selectionMode && selected.isEmpty()) return
        selectionMode = false
        selected.clear()
        @Suppress("NotifyDataSetChanged")
        notifyDataSetChanged()
        onSelectionChanged(0)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view =
            LayoutInflater.from(parent.context).inflate(R.layout.item_dual_pane, parent, false)
        return ViewHolder(view)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(items[position])
    }

    inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val check: CheckBox = itemView.findViewById(R.id.dualCheck)
        private val icon: AppCompatImageView = itemView.findViewById(R.id.dualIcon)
        private val name: TextView = itemView.findViewById(R.id.dualName)
        private val subtitle: TextView = itemView.findViewById(R.id.dualSubtitle)

        fun bind(entry: DualPaneEntry) {
            val checked = entry.file.absolutePath in selected
            check.visibility = if (selectionMode) View.VISIBLE else View.GONE
            check.isChecked = checked

            val accent = resolveAccent()
            icon.setImageResource(
                if (entry.isDirectory) R.drawable.ic_folder_white_24dp else R.drawable.ic_file_white_24dp,
            )
            icon.imageTintList = ColorStateList.valueOf(accent)
            name.text = entry.file.name
            subtitle.text =
                if (entry.isDirectory) {
                    context.getString(R.string.dual_pane_folder)
                } else {
                    val size = Formatter.formatShortFileSize(context, entry.size)
                    val date =
                        DateFormat.format("yyyy-MM-dd HH:mm", Date(entry.modified)).toString()
                    "$size · $date"
                }
            itemView.alpha = if (selectionMode && !checked) 0.75f else 1f
            itemView.setOnClickListener {
                if (selectionMode) toggle(entry) else onClick(entry)
            }
            itemView.setOnLongClickListener {
                if (!selectionMode) {
                    enterSelection(entry)
                    true
                } else {
                    false
                }
            }
        }

        private fun resolveAccent(): Int {
            val typed = context.obtainStyledAttributes(intArrayOf(android.R.attr.colorAccent))
            val color =
                try {
                    typed.getColor(0, Color.parseColor("#FF7A59"))
                } finally {
                    typed.recycle()
                }
            return if (color == 0) Color.parseColor("#FF7A59") else color
        }
    }
}
