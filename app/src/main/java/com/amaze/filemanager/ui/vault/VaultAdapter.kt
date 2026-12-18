/*
 * Copyright (C) 2014-2026 NekoFiles contributors.
 * This file is part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
 */
package com.amaze.filemanager.ui.vault

import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.amaze.filemanager.R
import java.text.DateFormat
import java.util.Date

class VaultAdapter(
    private val onExport: (VaultItem) -> Unit,
    private val onDelete: (VaultItem) -> Unit,
) : RecyclerView.Adapter<VaultAdapter.Holder>() {
    private val items = ArrayList<VaultItem>()

    fun submit(list: List<VaultItem>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view =
            LayoutInflater.from(parent.context).inflate(R.layout.item_vault_item, parent, false)
        return Holder(view)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        holder.name.text = item.name
        val size = Formatter.formatFileSize(holder.itemView.context, item.size)
        val date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(item.addedAt))
        holder.meta.text = "${size} · $date"
        holder.itemView.setOnClickListener { onExport(item) }
        holder.delete.setOnClickListener { onDelete(item) }
    }

    override fun getItemCount(): Int = items.size

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val name: TextView = view.findViewById(R.id.vaultItemName)
        val meta: TextView = view.findViewById(R.id.vaultItemMeta)
        val delete: TextView = view.findViewById(R.id.vaultItemDelete)
    }
}
