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

import android.graphics.PorterDuff
import android.graphics.Typeface
import android.text.Spannable
import android.text.SpannableString
import android.text.format.DateFormat
import android.text.format.Formatter
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import androidx.appcompat.widget.AppCompatImageView
import androidx.appcompat.widget.AppCompatTextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.amaze.filemanager.R
import com.amaze.filemanager.application.AppConfig
import com.amaze.filemanager.asynchronous.asynctasks.searchfilesystem.SearchResult
import com.amaze.filemanager.ui.activities.MainActivity
import com.amaze.filemanager.ui.selection.FileTypeFilter
import com.amaze.filemanager.ui.selection.TimeFilter
import java.util.Date

class SearchRecyclerViewAdapter :
    ListAdapter<SearchResult, SearchRecyclerViewAdapter.ViewHolder>(
        object : DiffUtil.ItemCallback<SearchResult>() {
            override fun areItemsTheSame(
                oldItem: SearchResult,
                newItem: SearchResult,
            ): Boolean {
                return oldItem.file.path == newItem.file.path &&
                    oldItem.file.name == newItem.file.name
            }

            override fun areContentsTheSame(
                oldItem: SearchResult,
                newItem: SearchResult,
            ): Boolean {
                return oldItem.file.path == newItem.file.path &&
                    oldItem.file.name == newItem.file.name &&
                    oldItem.matchRange == newItem.matchRange &&
                    oldItem.contentSnippet == newItem.contentSnippet &&
                    oldItem.contentRange == newItem.contentRange
            }
        },
    ) {

    /** Reports selection-mode changes to the search view. */
    fun interface SelectionListener {
        fun onSelectionChanged(count: Int, allSelected: Boolean)
    }

    var selectionListener: SelectionListener? = null

    private var selectionMode = false
    private val selectedPaths = LinkedHashSet<String>()

    fun isSelectionMode(): Boolean = selectionMode

    fun selectedResults(): List<SearchResult> =
        currentList.filter { selectedPaths.contains(it.file.path) }

    fun enterSelection(path: String?) {
        selectionMode = true
        if (path != null) selectedPaths.add(path)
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

    fun toggleSelection(path: String) {
        if (!selectedPaths.remove(path)) selectedPaths.add(path)
        if (selectedPaths.isEmpty()) selectionMode = false
        notifyDataSetChanged()
        notifySelection()
    }

    fun selectAll() {
        selectionMode = true
        currentList.forEach { selectedPaths.add(it.file.path) }
        notifyDataSetChanged()
        notifySelection()
    }

    fun selectInverse() {
        selectionMode = true
        val inverse = LinkedHashSet<String>()
        currentList.forEach {
            if (!selectedPaths.contains(it.file.path)) inverse.add(it.file.path)
        }
        selectedPaths.clear()
        selectedPaths.addAll(inverse)
        notifyDataSetChanged()
        notifySelection()
    }

    fun selectByType(filter: FileTypeFilter) {
        selectionMode = true
        currentList.forEach {
            if (filter.matches(it.file.name, it.file.isDirectory)) selectedPaths.add(it.file.path)
        }
        notifyDataSetChanged()
        notifySelection()
    }

    fun selectByTime(filter: TimeFilter) {
        selectionMode = true
        currentList.forEach {
            if (filter.matches(it.file.getDate())) selectedPaths.add(it.file.path)
        }
        notifyDataSetChanged()
        notifySelection()
    }

    private fun notifySelection() {
        val validPaths = currentList.mapTo(HashSet()) { it.file.path }
        selectedPaths.retainAll(validPaths)
        val allSelected = currentList.isNotEmpty() && selectedPaths.size == currentList.size
        selectionListener?.onSelectionChanged(selectedPaths.size, allSelected)
    }

    override fun submitList(list: MutableList<SearchResult>?) {
        super.submitList(list)
        val validPaths = (list ?: emptyList()).mapTo(HashSet()) { it.file.path }
        if (selectedPaths.retainAll(validPaths)) {
            notifyDataSetChanged()
        }
        notifySelection()
    }

    override fun onCreateViewHolder(
        parent: ViewGroup,
        type: Int,
    ): ViewHolder {
        val v: View =
            LayoutInflater.from(parent.context)
                .inflate(R.layout.search_row_item, parent, false)
        return ViewHolder(v)
    }

    override fun onBindViewHolder(
        holder: SearchRecyclerViewAdapter.ViewHolder,
        position: Int,
    ) {
        val item = getItem(position)
        val file = item.file
        val matchResult = item.matchRange

        val colorPreference =
            (AppConfig.getInstance().mainActivityContext as MainActivity).currentColorPreference
        val accent = colorPreference.accent

        val fileName = SpannableString(file.name)
        if (item.contentSnippet == null && matchResult.first >= 0) {
            val start = matchResult.first.coerceIn(0, fileName.length)
            val end = (matchResult.last + 1).coerceIn(start, fileName.length)
            if (end > start) {
                fileName.setSpan(
                    ForegroundColorSpan(accent),
                    start,
                    end,
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
            }
        }
        holder.fileNameTV.text = fileName

        val ctx = holder.itemView.context
        val meta = StringBuilder(file.path.substringBeforeLast('/', "/"))
        if (!file.isDirectory) {
            meta.append(" · ").append(Formatter.formatShortFileSize(ctx, file.getSize()))
        }
        if (file.getDate() > 0) {
            meta.append(" · ").append(DateFormat.getDateFormat(ctx).format(Date(file.getDate())))
        }
        holder.filePathTV.text = meta.toString()

        val snippet = item.contentSnippet
        if (snippet != null) {
            holder.contentTV.visibility = View.VISIBLE
            holder.contentTV.text = highlight(snippet, item.contentRange, accent)
        } else {
            holder.contentTV.visibility = View.GONE
        }

        val isDir = file.isDirectory
        holder.colorView.setBackgroundColor(
            if (isDir) colorPreference.primaryFirstTab else accent
        )
        holder.teleportIV.setColorFilter(accent, PorterDuff.Mode.SRC_ATOP)
        holder.teleportIV.visibility =
            if (isDir || selectionMode) View.GONE else View.VISIBLE
        holder.checkBox.visibility = if (selectionMode) View.VISIBLE else View.GONE
        holder.checkBox.isChecked = selectedPaths.contains(file.path)

        holder.itemView.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos == RecyclerView.NO_POSITION) return@setOnClickListener
            val result = getItem(pos)
            if (selectionMode) {
                toggleSelection(result.file.path)
                return@setOnClickListener
            }
            val activity = AppConfig.getInstance().mainActivityContext as MainActivity?
            if (result.file.isDirectory) {
                activity?.goToMain(result.file.path)
            } else {
                // Jump to the containing folder and highlight the result instead of
                // opening the file directly.
                activity?.teleportToFile(result.file)
            }
            activity?.appbar?.searchView?.hideSearchView()
        }
        holder.itemView.setOnLongClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos == RecyclerView.NO_POSITION) return@setOnLongClickListener false
            val result = getItem(pos)
            if (!selectionMode) {
                enterSelection(result.file.path)
            } else {
                toggleSelection(result.file.path)
            }
            true
        }
        holder.teleportIV.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos == RecyclerView.NO_POSITION) return@setOnClickListener
            val result = getItem(pos)
            if (!result.file.isDirectory) {
                val activity = AppConfig.getInstance().mainActivityContext as MainActivity?
                activity?.teleportToFile(result.file)
                activity?.appbar?.searchView?.hideSearchView()
            }
        }
    }

    private fun highlight(
        text: String,
        range: IntProgression?,
        color: Int,
    ): CharSequence {
        if (range == null) return text
        val start = range.first.coerceIn(0, text.length)
        val end = (range.last + 1).coerceIn(start, text.length)
        if (end <= start) return text
        val spannable = SpannableString(text)
        spannable.setSpan(
            ForegroundColorSpan(color),
            start,
            end,
            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE,
        )
        spannable.setSpan(
            StyleSpan(Typeface.BOLD),
            start,
            end,
            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE,
        )
        return spannable
    }

    inner class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val fileNameTV: AppCompatTextView
        val filePathTV: AppCompatTextView
        val contentTV: AppCompatTextView
        val colorView: View
        val teleportIV: AppCompatImageView
        val checkBox: CheckBox

        init {
            fileNameTV = view.findViewById(R.id.searchItemFileNameTV)
            filePathTV = view.findViewById(R.id.searchItemFilePathTV)
            contentTV = view.findViewById(R.id.searchItemContentTV)
            colorView = view.findViewById(R.id.searchItemSampleColorView)
            teleportIV = view.findViewById(R.id.searchItemTeleportIV)
            checkBox = view.findViewById(R.id.searchItemCheck)
        }
    }
}
