/*
 * Copyright (C) 2014-2026 NekoFiles contributors.
 * This file is part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
 */
package com.amaze.filemanager.ui.cleanup

import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.amaze.filemanager.R
import java.io.File

class CleanupAdapter(
    private val labelFor: (CleanupGroup) -> Pair<String, String>,
) : RecyclerView.Adapter<CleanupAdapter.Holder>() {
    class Row(val group: CleanupGroup, var checked: Boolean)

    private val rows = ArrayList<Row>()

    fun submit(groups: List<CleanupGroup>, checked: (CleanupGroup) -> Boolean) {
        rows.clear()
        groups.forEach { rows.add(Row(it, checked(it))) }
        notifyDataSetChanged()
    }

    fun selectedFiles(): List<File> {
        val result = ArrayList<File>()
        rows.filter { it.checked }.forEach { result.addAll(it.group.files) }
        return result
    }

    fun selectedBytes(): Long = rows.filter { it.checked }.sumOf { it.group.totalBytes }

    fun selectedGroupCount(): Int = rows.count { it.checked }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view =
            LayoutInflater.from(parent.context)
                .inflate(R.layout.item_cleanup_suggestion, parent, false)
        return Holder(view)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val row = rows[position]
        val (title, detail) = labelFor(row.group)
        holder.title.text = title
        holder.detail.text = detail
        holder.size.text =
            if (row.group.totalBytes > 0) {
                Formatter.formatFileSize(holder.itemView.context, row.group.totalBytes)
            } else {
                ""
            }
        holder.check.setOnCheckedChangeListener(null)
        holder.check.isChecked = row.checked
        holder.check.setOnCheckedChangeListener { _, isChecked -> row.checked = isChecked }
        holder.itemView.setOnClickListener { holder.check.toggle() }
    }

    override fun getItemCount(): Int = rows.size

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val check: CheckBox = view.findViewById(R.id.cleanupCheck)
        val title: TextView = view.findViewById(R.id.cleanupItemTitle)
        val detail: TextView = view.findViewById(R.id.cleanupItemDetail)
        val size: TextView = view.findViewById(R.id.cleanupItemSize)
    }
}
