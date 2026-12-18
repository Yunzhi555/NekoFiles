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
package com.amaze.filemanager.ui.dialogs.chooser

import android.content.Context
import android.text.Spannable
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.amaze.filemanager.R

/** Adapter for the chooser grid: section headers + 4/5/6-column app grid. */
class ChooserAppsAdapter(
    private val colors: ChooserColors,
    private val onTargetClick: (ChooserTarget) -> Unit,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    sealed class Row {
        data class Header(val title: String, val count: Int) : Row()
        data class App(val target: ChooserTarget) : Row()
    }

    private val rows = ArrayList<Row>()
    private var query = ""

    fun submit(newRows: List<Row>, searchQuery: String) {
        rows.clear()
        rows.addAll(newRows)
        query = searchQuery.trim()
        @Suppress("NotifyDataSetChanged")
        notifyDataSetChanged()
    }

    override fun getItemViewType(position: Int): Int =
        if (rows[position] is Row.Header) TYPE_HEADER else TYPE_APP

    override fun getItemCount(): Int = rows.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_HEADER) {
            HeaderHolder(inflater.inflate(R.layout.item_chooser_header, parent, false))
        } else {
            AppHolder(inflater.inflate(R.layout.item_chooser_app, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = rows[position]) {
            is Row.Header -> (holder as HeaderHolder).bind(row)
            is Row.App -> (holder as AppHolder).bind(row.target)
        }
    }

    inner class HeaderHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val title: TextView = view.findViewById(R.id.chooser_header_title)
        private val count: TextView = view.findViewById(R.id.chooser_header_count)

        fun bind(row: Row.Header) {
            title.text = row.title
            title.setTextColor(colors.textPrimary)
            count.text = row.count.toString()
            count.setTextColor(colors.textSecondary)
        }
    }

    inner class AppHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val iconBg: FrameLayout = view.findViewById(R.id.chooser_item_icon_bg)
        private val icon: ImageView = view.findViewById(R.id.chooser_item_icon)
        private val label: TextView = view.findViewById(R.id.chooser_item_label)

        fun bind(target: ChooserTarget) {
            iconBg.background = colors.iconBackground()
            icon.setImageDrawable(target.icon)
            label.setTextColor(colors.textPrimary)
            label.text = highlight(target.label, query)
            itemView.setOnClickListener { onTargetClick(target) }
            itemView.contentDescription = target.label
        }
    }

    private fun highlight(text: String, query: String): CharSequence {
        if (query.isEmpty()) return text
        val index = text.indexOf(query, ignoreCase = true)
        if (index < 0) return text
        val span = SpannableString(text)
        span.setSpan(
            ForegroundColorSpan(colors.accent),
            index,
            index + query.length,
            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE,
        )
        span.setSpan(
            StyleSpan(android.graphics.Typeface.BOLD),
            index,
            index + query.length,
            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE,
        )
        return span
    }

    companion object {
        private const val TYPE_HEADER = 0
        private const val TYPE_APP = 1
    }
}

/** Theme-aware colors for the chooser sheet. */
data class ChooserColors(
    val isLight: Boolean,
    val sheetBackground: Int,
    val textPrimary: Int,
    val textSecondary: Int,
    val fieldBackground: Int,
    val iconBackgroundColor: Int,
    val accent: Int,
) {
    fun iconBackground(): android.graphics.drawable.GradientDrawable =
        android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.RECTANGLE
            cornerRadius = 16f * density
            setColor(iconBackgroundColor)
        }

    var density: Float = 1f

    companion object {
        fun of(context: Context, isLight: Boolean, accent: Int): ChooserColors {
            val colors =
                if (isLight) {
                    ChooserColors(
                        isLight = true,
                        sheetBackground = 0xFFFFFFFF.toInt(),
                        textPrimary = 0xDE000000.toInt(),
                        textSecondary = 0x8A000000.toInt(),
                        fieldBackground = 0xFFF1F2F4.toInt(),
                        iconBackgroundColor = 0xFFF3F4F6.toInt(),
                        accent = accent,
                    )
                } else {
                    ChooserColors(
                        isLight = false,
                        sheetBackground = 0xFF141414.toInt(),
                        textPrimary = 0xFFFFFFFF.toInt(),
                        textSecondary = 0xB3FFFFFF.toInt(),
                        fieldBackground = 0xFF2A2A2A.toInt(),
                        iconBackgroundColor = 0xFF2C2C2C.toInt(),
                        accent = accent,
                    )
                }
            colors.density = context.resources.displayMetrics.density
            return colors
        }
    }
}
