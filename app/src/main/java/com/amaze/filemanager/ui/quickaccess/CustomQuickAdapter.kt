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
import java.util.Collections

/** Grid adapter for user-defined folder shortcuts ("My shortcuts"), with a trailing "+ Add" cell. */
class CustomQuickAdapter(
    private val colors: QuickUiColors,
    private val statsProvider: (CustomQuickAccess) -> QuickStats?,
    private val validityProvider: (CustomQuickAccess) -> Boolean,
    private val onClick: (CustomQuickAccess) -> Unit,
    private val onLongClick: (CustomQuickAccess) -> Unit,
    private val onAddClick: () -> Unit,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    var dragMode: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                @Suppress("NotifyDataSetChanged")
                notifyDataSetChanged()
            }
        }

    private val items = ArrayList<CustomQuickAccess>()
    private val stats = HashMap<String, QuickStats>()
    private val validity = HashMap<String, Boolean>()

    fun submit(newItems: List<CustomQuickAccess>) {
        items.clear()
        items.addAll(newItems)
        @Suppress("NotifyDataSetChanged")
        notifyDataSetChanged()
    }

    fun currentItems(): List<CustomQuickAccess> = ArrayList(items)

    fun moveItem(from: Int, to: Int): Boolean {
        if (from !in items.indices || to !in items.indices) return false
        Collections.swap(items, from, to)
        notifyItemMoved(from, to)
        return true
    }

    fun setStats(id: String, value: QuickStats) {
        stats[id] = value
        val index = items.indexOfFirst { it.id == id }
        if (index >= 0) notifyItemChanged(index)
    }

    fun clearStats(id: String) {
        if (stats.remove(id) != null) {
            val index = items.indexOfFirst { it.id == id }
            if (index >= 0) notifyItemChanged(index)
        }
    }

    fun setValidity(id: String, valid: Boolean) {
        validity[id] = valid
        val index = items.indexOfFirst { it.id == id }
        if (index >= 0) notifyItemChanged(index)
    }

    fun invalidateAll() {
        validity.clear()
        @Suppress("NotifyDataSetChanged")
        notifyDataSetChanged()
    }

    override fun getItemViewType(position: Int): Int =
        if (position == items.size) TYPE_ADD else TYPE_ITEM

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_ADD) {
            val view = inflater.inflate(R.layout.item_quick_add, parent, false)
            AddViewHolder(view)
        } else {
            val view = inflater.inflate(R.layout.item_quick_access, parent, false)
            ItemViewHolder(view)
        }
    }

    override fun getItemCount(): Int = items.size + 1

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        if (holder is AddViewHolder) {
            val iconTint = ColorStateList.valueOf(colors.textSecondary)
            holder.addIcon.imageTintList = iconTint
            holder.addLabel.setTextColor(colors.textSecondary)
            holder.addRoot.setOnClickListener { onAddClick() }
            holder.addRoot.setOnLongClickListener(null)
            return
        }
        val itemHolder = holder as ItemViewHolder
        val item = items[position]
        val context = itemHolder.itemView.context
        val valid = validity[item.id] ?: validityProvider(item)
        val style = QuickIcons.byKey(item.iconKey)
        itemHolder.card.setCardBackgroundColor(colors.cardBackground)
        itemHolder.title.text = item.name
        itemHolder.title.setTextColor(if (valid) colors.textPrimary else colors.textSecondary)
        itemHolder.subtitle.text =
            if (!valid) context.getString(R.string.quick_invalid)
            else formatQuickStats(context, stats[item.id] ?: statsProvider(item))
        itemHolder.subtitle.setTextColor(if (valid) colors.textSecondary else colors.danger)
        val customBitmap = QuickIconLibrary.resolveBitmap(context, item.iconKey)
        if (customBitmap != null) {
            itemHolder.customIcon.visibility = View.VISIBLE
            itemHolder.customIcon.setImageBitmap(customBitmap)
            itemHolder.customIcon.alpha = if (valid) 1f else 0.45f
            itemHolder.icon.visibility = View.GONE
            itemHolder.iconWrap.background = null
        } else {
            itemHolder.customIcon.visibility = View.GONE
            itemHolder.customIcon.setImageDrawable(null)
            itemHolder.icon.visibility = View.VISIBLE
            itemHolder.icon.setImageResource(style.iconRes)
            itemHolder.icon.imageTintList =
                ColorStateList.valueOf(if (valid) Color.WHITE else 0xCCFFFFFF.toInt())
            itemHolder.iconWrap.background =
                iconBackgroundDrawable(itemHolder.iconWrap, item.colorHex, invalid = !valid)
        }
        itemHolder.itemView.setOnClickListener {
            if (!dragMode) onClick(item)
        }
        itemHolder.itemView.setOnLongClickListener {
            if (dragMode) {
                false
            } else {
                onLongClick(item)
                true
            }
        }
    }

    class ItemViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val card: CardView = view.findViewById(R.id.quickCard)
        val iconWrap: View = view.findViewById(R.id.iconWrap)
        val icon: AppCompatImageView = view.findViewById(R.id.quickIcon)
        val customIcon: AppCompatImageView = view.findViewById(R.id.quickCustomIcon)
        val title: AppCompatTextView = view.findViewById(R.id.quickTitle)
        val subtitle: AppCompatTextView = view.findViewById(R.id.quickSubtitle)
    }

    class AddViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val addRoot: View = view.findViewById(R.id.addRoot)
        val addIcon: AppCompatImageView = view.findViewById(R.id.addIcon)
        val addLabel: AppCompatTextView = view.findViewById(R.id.addLabel)
    }

    companion object {
        private const val TYPE_ITEM = 0
        private const val TYPE_ADD = 1
    }
}
