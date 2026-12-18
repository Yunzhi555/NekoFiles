package com.amaze.filemanager.adapters

import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.ImageButton
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.amaze.filemanager.R
import com.amaze.filemanager.ui.selection.FileTypeFilter
import com.amaze.filemanager.ui.selection.TimeFilter

data class StorageAnalyzerItem(
    val name: String,
    val path: String,
    val size: Long,
    val isDirectory: Boolean,
    val fraction: Float,
    val color: Int,
    val subtitle: String,
    val lastModified: Long = 0L,
)

class StorageAnalyzerAdapter(
    private val onClick: (StorageAnalyzerItem) -> Unit,
    private val onMore: (StorageAnalyzerItem, View) -> Unit = { _, _ -> },
    private val selectionListener: (Boolean, Int) -> Unit = { _, _ -> },
) : RecyclerView.Adapter<StorageAnalyzerAdapter.ViewHolder>() {

    private val items = ArrayList<StorageAnalyzerItem>()
    private val selectedPaths = LinkedHashSet<String>()
    private var selectionMode = false

    fun submitList(newItems: List<StorageAnalyzerItem>) {
        items.clear()
        items.addAll(newItems)
        val validPaths = newItems.mapTo(HashSet()) { it.path }
        selectedPaths.retainAll(validPaths)
        notifyDataSetChanged()
        notifySelection()
    }

    fun isSelectionMode(): Boolean = selectionMode

    fun selectedCount(): Int = selectedPaths.size

    fun selectedItems(): List<StorageAnalyzerItem> =
        items.filter { selectedPaths.contains(it.path) }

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
            if (filter.matches(item.name, item.isDirectory)) selectedPaths.add(item.path)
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
            LayoutInflater.from(parent.context)
                .inflate(R.layout.item_storage_analyzer, parent, false)
        return ViewHolder(view)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(items[position])
    }

    inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val colorDot: View = itemView.findViewById(R.id.colorDot)
        private val name: TextView = itemView.findViewById(R.id.itemName)
        private val size: TextView = itemView.findViewById(R.id.itemSize)
        private val bar: ProgressBar = itemView.findViewById(R.id.itemBar)
        private val subtitle: TextView = itemView.findViewById(R.id.itemSubtitle)
        private val more: ImageButton = itemView.findViewById(R.id.itemMore)
        private val check: CheckBox = itemView.findViewById(R.id.itemCheck)

        fun bind(item: StorageAnalyzerItem) {
            val context = itemView.context
            name.text = item.name
            size.text = Formatter.formatFileSize(context, item.size)
            subtitle.text = item.subtitle
            (colorDot.background as? GradientDrawable)?.setColor(item.color)
            if (colorDot.background == null) {
                colorDot.background =
                    GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(item.color)
                    }
            }
            val progress = (item.fraction.coerceIn(0f, 1f) * 1000f).toInt()
            bar.progress = progress
            bar.progressTintList = ColorStateList.valueOf(item.color)
            check.visibility = if (selectionMode) View.VISIBLE else View.GONE
            check.isChecked = selectedPaths.contains(item.path)
            more.visibility = if (selectionMode) View.GONE else View.VISIBLE
            itemView.setOnClickListener {
                if (selectionMode) toggleSelection(item.path) else onClick(item)
            }
            itemView.setOnLongClickListener {
                if (selectionMode) toggleSelection(item.path) else enterSelection(item.path)
                true
            }
            more.setOnClickListener { onMore(item, it) }
            itemView.isClickable = true
        }
    }
}
