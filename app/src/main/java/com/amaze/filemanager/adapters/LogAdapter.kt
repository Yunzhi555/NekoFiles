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

package com.amaze.filemanager.adapters

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.amaze.filemanager.R
import com.amaze.filemanager.logging.LogEntry
import com.amaze.filemanager.logging.LogLevel

class LogAdapter(
    private val entries: MutableList<LogEntry>,
    private var redactPaths: Boolean,
) : RecyclerView.Adapter<LogAdapter.LogViewHolder>() {
    class LogViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val text: TextView = view.findViewById(R.id.logText)
    }

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int,
    ): LogViewHolder {
        val view =
            LayoutInflater
                .from(parent.context)
                .inflate(R.layout.item_log, parent, false)
        return LogViewHolder(view)
    }

    override fun getItemCount(): Int = entries.size

    override fun onBindViewHolder(
        holder: LogViewHolder,
        position: Int,
    ) {
        val entry = entries[position]
        holder.text.text = entry.format(redactPaths)
        holder.text.setTextColor(colorForLevel(entry.level))
    }

    fun replaceAll(newEntries: List<LogEntry>) {
        entries.clear()
        entries.addAll(newEntries)
        notifyDataSetChanged()
    }

    fun append(entry: LogEntry) {
        entries.add(entry)
        notifyItemInserted(entries.size - 1)
    }

    fun setRedactPaths(redact: Boolean) {
        if (redactPaths != redact) {
            redactPaths = redact
            notifyDataSetChanged()
        }
    }

    private fun colorForLevel(level: LogLevel): Int =
        when (level) {
            LogLevel.ERROR -> Color.parseColor("#EF5350")
            LogLevel.WARN -> Color.parseColor("#FFA726")
            LogLevel.INFO -> Color.parseColor("#42A5F5")
            LogLevel.DEBUG -> Color.parseColor("#9E9E9E")
        }
}
