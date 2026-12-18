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
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.widget.AppCompatImageView
import androidx.appcompat.widget.AppCompatTextView
import androidx.cardview.widget.CardView
import androidx.recyclerview.widget.RecyclerView
import com.amaze.filemanager.R

/** Grid adapter for the built-in public directory shortcuts ("Common places"). */
class SystemQuickAdapter(
    private val colors: QuickUiColors,
    private val onClick: (SystemShortcutId) -> Unit,
    private val onLongClick: (SystemShortcutId) -> Unit,
) : RecyclerView.Adapter<SystemQuickAdapter.ViewHolder>() {

    private val items = ArrayList<SystemShortcutId>()
    private val stats = HashMap<SystemShortcutId, QuickStats>()

    fun submit(newItems: List<SystemShortcutId>) {
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    fun setStats(id: SystemShortcutId, value: QuickStats) {
        stats[id] = value
        val index = items.indexOf(id)
        if (index >= 0) notifyItemChanged(index)
    }

    fun indexOf(id: SystemShortcutId): Int = items.indexOf(id)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view =
            LayoutInflater.from(parent.context).inflate(R.layout.item_quick_access, parent, false)
        return ViewHolder(view)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val id = items[position]
        val context = holder.itemView.context
        holder.card.setCardBackgroundColor(colors.cardBackground)
        holder.title.setText(id.titleRes)
        holder.title.setTextColor(colors.textPrimary)
        holder.subtitle.setTextColor(colors.textSecondary)
        holder.icon.setImageResource(id.iconRes)
        holder.icon.imageTintList = ColorStateList.valueOf(Color.WHITE)
        holder.iconWrap.background = iconBackgroundDrawable(holder.iconWrap, id.colorHex)
        holder.subtitle.text = formatQuickStats(context, stats[id])
        holder.itemView.setOnClickListener { onClick(id) }
        holder.itemView.setOnLongClickListener {
            onLongClick(id)
            true
        }
    }

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val card: CardView = view.findViewById(R.id.quickCard)
        val iconWrap: View = view.findViewById(R.id.iconWrap)
        val icon: AppCompatImageView = view.findViewById(R.id.quickIcon)
        val title: AppCompatTextView = view.findViewById(R.id.quickTitle)
        val subtitle: AppCompatTextView = view.findViewById(R.id.quickSubtitle)
    }
}
