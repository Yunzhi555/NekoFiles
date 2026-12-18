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

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.provider.OpenableColumns
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.amaze.filemanager.R
import com.amaze.filemanager.logging.LogTag
import com.amaze.filemanager.logging.NekoLog
import com.amaze.filemanager.ui.activities.superclasses.ThemedActivity
import com.amaze.filemanager.ui.base.BaseBottomSheetFragment
import com.amaze.filemanager.ui.theme.AppTheme
import com.amaze.filemanager.utils.queryIntentActivitiesCompat
import java.text.Collator
import java.util.Locale

enum class ChooserMode { SHARE, OPEN }

/**
 * Shared UI + logic for the share sheet and "Open with" sheet:
 * search, system-recommended section, all-apps section, recents, and a system chooser fallback.
 */
class ChooserSheetController(
    private val fragment: BaseBottomSheetFragment,
    private val root: View,
    private val mode: ChooserMode,
    private val uris: ArrayList<Uri>,
    private val mime: String,
    private val useNewStack: Boolean,
    private val onOpenAs: (() -> Unit)? = null,
) {
    private val activity = fragment.requireActivity()
    private val context: Context = fragment.requireContext()
    private val prefs = context.getSharedPreferences("neko_chooser", Context.MODE_PRIVATE)
    private val recentKey = "recent_" + mode.name.lowercase(Locale.US)
    private val recentIds = ArrayList<String>()

    private lateinit var colors: ChooserColors
    private lateinit var titleView: TextView
    private lateinit var subtitleView: TextView
    private lateinit var searchInput: EditText
    private lateinit var clearButton: ImageButton
    private lateinit var recycler: RecyclerView
    private lateinit var loading: ProgressBar
    private lateinit var emptyView: LinearLayout
    private lateinit var emptyText: TextView
    private lateinit var footerOpenAs: TextView
    private lateinit var footerSystem: TextView
    private lateinit var rememberCheck: CheckBox
    private lateinit var adapter: ChooserAppsAdapter
    private lateinit var columnsForLookup: () -> Int

    private var allTargets: ArrayList<ChooserTarget> = ArrayList()
    private var recommendedPool: ArrayList<ChooserTarget> = ArrayList()
    private var loaded = false

    fun bind() {
        recentIds.clear()
        prefs.getString(recentKey, "")
            ?.split(';')
            ?.filter { it.isNotBlank() }
            ?.let { recentIds.addAll(it) }

        colors = resolveColors()
        applyTheme()
        bindViews()
        loadTargets()
    }

    private fun resolveColors(): ChooserColors {
        val themed = activity as? ThemedActivity
        val isLight =
            when (themed?.appTheme) {
                AppTheme.LIGHT -> true
                AppTheme.DARK, AppTheme.BLACK -> false
                null ->
                    (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) !=
                        Configuration.UI_MODE_NIGHT_YES
            }
        val accent =
            try {
                themed?.accent ?: ContextCompat.getColor(context, R.color.accent_blue)
            } catch (e: Exception) {
                ContextCompat.getColor(context, R.color.accent_blue)
            }
        return ChooserColors.of(context, isLight, accent)
    }

    private fun applyTheme() {
        val radius = 24f * context.resources.displayMetrics.density
        val sheetColor = colors.sheetBackground
        root.background =
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)
                setColor(sheetColor)
            }
        val height = (context.resources.displayMetrics.heightPixels * 0.84f).toInt()
        root.layoutParams?.let {
            it.height = height
            root.layoutParams = it
        }
    }

    private fun bindViews() {
        titleView = root.findViewById(R.id.chooser_title)
        subtitleView = root.findViewById(R.id.chooser_subtitle)
        searchInput = root.findViewById(R.id.chooser_search_input)
        clearButton = root.findViewById(R.id.chooser_search_clear)
        recycler = root.findViewById(R.id.chooser_recycler)
        loading = root.findViewById(R.id.chooser_loading)
        emptyView = root.findViewById(R.id.chooser_empty)
        emptyText = root.findViewById(R.id.chooser_empty_text)
        footerOpenAs = root.findViewById(R.id.chooser_open_as)
        footerSystem = root.findViewById(R.id.chooser_system)
        rememberCheck = root.findViewById(R.id.chooser_remember)
        val closeButton = root.findViewById<ImageButton>(R.id.chooser_close)
        val searchIcon = root.findViewById<ImageView>(R.id.chooser_search_icon)
        val searchBox = root.findViewById<LinearLayout>(R.id.chooser_search_box)

        val radius = 22f * context.resources.displayMetrics.density
        val fieldColor = colors.fieldBackground
        searchBox.background =
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radius
                setColor(fieldColor)
            }
        titleView.setTextColor(colors.textPrimary)
        subtitleView.setTextColor(colors.textSecondary)
        searchInput.setTextColor(colors.textPrimary)
        searchInput.setHintTextColor(colors.textSecondary)
        emptyText.setTextColor(colors.textSecondary)
        closeButton.setColorFilter(colors.textSecondary)
        clearButton.setColorFilter(colors.textSecondary)
        searchIcon.setColorFilter(colors.textSecondary)
        footerOpenAs.setTextColor(colors.accent)
        footerSystem.setTextColor(colors.accent)
        rememberCheck.setTextColor(colors.textPrimary)
        val rememberCategory = NekoDefaultOpen.classify(mime, displayName(uris[0]))
        rememberCheck.text =
            context.getString(
                R.string.chooser_remember_default,
                context.getString(rememberCategory.labelRes),
            )
        rememberCheck.visibility =
            if (mode == ChooserMode.OPEN && uris.size == 1) View.VISIBLE else View.GONE

        titleView.setText(if (mode == ChooserMode.SHARE) R.string.share else R.string.open_with)
        subtitleView.text = buildSubtitle()

        closeButton.setOnClickListener { dismissSheet() }
        clearButton.setOnClickListener {
            searchInput.setText("")
            searchInput.requestFocus()
        }
        footerSystem.setText(
            if (mode == ChooserMode.SHARE) R.string.chooser_system_share
            else R.string.chooser_system_open,
        )
        footerSystem.setOnClickListener { launchSystemChooser() }
        if (mode == ChooserMode.OPEN && onOpenAs != null) {
            footerOpenAs.visibility = View.VISIBLE
            footerOpenAs.setOnClickListener {
                dismissSheet()
                onOpenAs.invoke()
            }
        } else {
            footerOpenAs.visibility = View.GONE
        }

        val screenWidthDp = context.resources.configuration.screenWidthDp
        val spanCount =
            when {
                screenWidthDp >= 600 -> 6
                screenWidthDp >= 420 -> 5
                else -> 4
            }
        val layoutManager =
            GridLayoutManager(context, spanCount).apply {
                spanSizeLookup =
                    object : GridLayoutManager.SpanSizeLookup() {
                        override fun getSpanSize(position: Int): Int =
                            if (adapter.getItemViewType(position) == 0) spanCount else 1
                    }
            }
        recycler.layoutManager = layoutManager
        recycler.setHasFixedSize(false)
        adapter = ChooserAppsAdapter(colors) { target -> launchTarget(target) }
        recycler.adapter = adapter

        searchInput.addTextChangedListener(
            object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    val query = s?.toString().orEmpty()
                    clearButton.visibility = if (query.isEmpty()) View.GONE else View.VISIBLE
                    if (loaded) applyFilter(query)
                }
            },
        )
    }

    private fun buildSubtitle(): String {
        val name =
            if (uris.size == 1) {
                displayName(uris[0])
            } else {
                null
            }
        return if (uris.size == 1 && !name.isNullOrEmpty()) {
            context.getString(R.string.chooser_subtitle_single, name)
        } else {
            context.getString(R.string.chooser_subtitle_multiple, uris.size)
        }
    }

    private fun displayName(uri: Uri): String? {
        if (uri.scheme == "file") return uri.lastPathSegment
        try {
            context.contentResolver
                .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) return cursor.getString(idx)
                    }
                }
        } catch (e: Exception) {
            // fall through
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun buildBaseIntent(): Intent {
        return if (mode == ChooserMode.SHARE) {
            val action =
                if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE
            Intent(action).apply {
                type = mime
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (uris.size == 1) {
                    putExtra(Intent.EXTRA_STREAM, uris[0])
                    clipData = ClipData.newUri(context.contentResolver, "file", uris[0])
                } else {
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                    val clip = ClipData.newUri(context.contentResolver, "file", uris[0])
                    for (i in 1 until uris.size) {
                        clip.addItem(ClipData.Item(uris[i]))
                    }
                    clipData = clip
                }
            }
        } else {
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uris[0], mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (useNewStack) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
                }
            }
        }
    }

    private fun loadTargets() {
        loading.visibility = View.VISIBLE
        recycler.visibility = View.INVISIBLE
        val baseIntent = buildBaseIntent()
        val appContext = context.applicationContext
        val selfPackage = appContext.packageName
        Thread {
            val targets = resolveTargets(appContext, baseIntent, selfPackage)
            root.post {
                if (!fragment.isAdded) return@post
                loading.visibility = View.GONE
                recycler.visibility = View.VISIBLE
                allTargets = targets.all
                recommendedPool = targets.recommended
                loaded = true
                applyFilter(searchInput.text?.toString().orEmpty())
            }
        }.start()
    }

    private data class Resolved(val all: ArrayList<ChooserTarget>, val recommended: ArrayList<ChooserTarget>)

    private fun resolveTargets(
        appContext: Context,
        baseIntent: Intent,
        selfPackage: String,
    ): Resolved {
        val pm = appContext.packageManager
        val infos =
            try {
                pm.queryIntentActivitiesCompat(baseIntent, PackageManager.MATCH_DEFAULT_ONLY)
            } catch (e: Exception) {
                emptyList()
            }
        val seen = HashSet<String>()
        val targets = ArrayList<ChooserTarget>()
        for (info in infos) {
            val pkg = info.activityInfo?.packageName ?: continue
            if (pkg == selfPackage) continue
            if (!seen.add(pkg)) continue
            val label =
                try {
                    info.loadLabel(pm)?.toString()?.ifBlank { pkg } ?: pkg
                } catch (e: Exception) {
                    pkg
                }
            val icon =
                try {
                    info.loadIcon(pm)
                } catch (e: Exception) {
                    null
                }
            targets.add(
                ChooserTarget(
                    id = pkg + "/" + info.activityInfo.name,
                    label = label,
                    packageName = pkg,
                    activityName = info.activityInfo.name,
                    icon = icon,
                    priority = info.priority,
                    preferredOrder = info.preferredOrder,
                    isDefault = info.isDefault,
                ),
            )
        }

        if (mode == ChooserMode.SHARE && targets.none { it.packageName?.contains("bluetooth") == true }) {
            try {
                val btPkg = "com.android.bluetooth"
                @Suppress("DEPRECATION")
                val appInfo = pm.getApplicationInfo(btPkg, 0)
                if (appInfo.enabled) {
                    val icon =
                        try {
                            pm.getApplicationIcon(btPkg)
                        } catch (e: Exception) {
                            null
                        }
                    targets.add(
                        ChooserTarget(
                            id = "$btPkg/com.android.bluetooth.opp.BluetoothOppLauncherActivity",
                            label = appContext.getString(R.string.bluetooth),
                            packageName = btPkg,
                            activityName = "com.android.bluetooth.opp.BluetoothOppLauncherActivity",
                            icon = icon,
                        ),
                    )
                }
            } catch (e: Exception) {
                // Bluetooth not present
            }
        }

        val collator = Collator.getInstance(Locale.getDefault())
        val recentOrder = HashMap<String, Int>()
        recentIds.forEachIndexed { index, id ->
            val pkg = id.substringBefore('/')
            if (!recentOrder.containsKey(id)) recentOrder[id] = index
            if (!recentOrder.containsKey(pkg)) recentOrder[pkg] = index
        }

        val recommended = ArrayList(targets)
        recommended.sortWith { a, b ->
            val ra = recentOrder[a.id] ?: recentOrder[a.packageName] ?: Int.MAX_VALUE
            val rb = recentOrder[b.id] ?: recentOrder[b.packageName] ?: Int.MAX_VALUE
            when {
                ra != rb -> ra.compareTo(rb)
                a.isDefault != b.isDefault -> if (a.isDefault) -1 else 1
                a.priority != b.priority -> b.priority.compareTo(a.priority)
                a.preferredOrder != b.preferredOrder -> b.preferredOrder.compareTo(a.preferredOrder)
                else -> collator.compare(a.label, b.label)
            }
        }
        val recommendedLimited = ArrayList(recommended.take(RECOMMENDED_LIMIT))

        val all = ArrayList(targets)
        all.sortWith { a, b ->
            val ra = recentOrder[a.id] ?: recentOrder[a.packageName] ?: Int.MAX_VALUE
            val rb = recentOrder[b.id] ?: recentOrder[b.packageName] ?: Int.MAX_VALUE
            when {
                ra != rb -> ra.compareTo(rb)
                else -> collator.compare(a.label, b.label)
            }
        }
        return Resolved(all, recommendedLimited)
    }

    private fun applyFilter(rawQuery: String) {
        val query = rawQuery.trim()
        val matches: (ChooserTarget) -> Boolean = { target ->
            query.isEmpty() ||
                target.label.contains(query, ignoreCase = true) ||
                (target.packageName?.contains(query, ignoreCase = true) == true)
        }
        val filteredAll = allTargets.filter(matches)
        val filteredRecommended = recommendedPool.filter(matches)
        val rows = ArrayList<ChooserAppsAdapter.Row>()
        val showRecommended =
            filteredRecommended.isNotEmpty() &&
                allTargets.size > RECOMMENDED_LIMIT &&
                filteredAll.size > RECOMMENDED_LIMIT
        if (showRecommended) {
            rows.add(
                ChooserAppsAdapter.Row.Header(
                    context.getString(R.string.chooser_section_recommended),
                    filteredRecommended.size,
                ),
            )
            filteredRecommended.forEach { rows.add(ChooserAppsAdapter.Row.App(it)) }
        }
        if (filteredAll.isNotEmpty()) {
            rows.add(
                ChooserAppsAdapter.Row.Header(
                    context.getString(R.string.chooser_section_all),
                    filteredAll.size,
                ),
            )
            filteredAll.forEach { rows.add(ChooserAppsAdapter.Row.App(it)) }
        }
        adapter.submit(rows, query)
        if (rows.isEmpty()) {
            emptyView.visibility = View.VISIBLE
            recycler.visibility = View.INVISIBLE
            emptyText.setText(
                if (query.isEmpty()) R.string.chooser_no_app else R.string.chooser_no_match,
            )
        } else {
            emptyView.visibility = View.GONE
            recycler.visibility = View.VISIBLE
        }
    }

    private fun launchTarget(target: ChooserTarget) {
        val pkg = target.packageName
        val cls = target.activityName
        if (pkg == null || cls == null) return
        val base = buildBaseIntent()
        val intent =
            Intent(base).apply {
                component = ComponentName(pkg, cls)
                setPackage(pkg)
            }
        try {
            for (uri in uris) {
                try {
                    activity.grantUriPermission(
                        pkg,
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                    )
                } catch (e: Exception) {
                    // ignore
                }
            }
            rememberRecent(target)
            if (mode == ChooserMode.OPEN && rememberCheck.visibility == View.VISIBLE && rememberCheck.isChecked) {
                val category = NekoDefaultOpen.classify(mime, displayName(uris[0]))
                NekoDefaultOpen.remember(context, category, pkg, cls)
                Toast.makeText(
                    context,
                    context.getString(
                        R.string.open_default_saved,
                        target.label,
                        context.getString(category.labelRes),
                    ),
                    Toast.LENGTH_SHORT,
                ).show()
            }
            NekoLog.i(LogTag.SHARE, "chooser launched ${target.packageName}")
            dismissSheet()
            activity.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            NekoLog.w(LogTag.SHARE, "no activity for ${target.packageName}", e)
            Toast.makeText(context, R.string.no_app_found, Toast.LENGTH_SHORT).show()
        } catch (e: SecurityException) {
            NekoLog.w(LogTag.SHARE, "security exception launching ${target.packageName}", e)
            Toast.makeText(context, R.string.no_app_found, Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            NekoLog.w(LogTag.SHARE, "failed to launch ${target.packageName}", e)
            Toast.makeText(context, R.string.no_app_found, Toast.LENGTH_SHORT).show()
        }
    }

    private fun launchSystemChooser() {
        val chooser = Intent.createChooser(buildBaseIntent(), titleView.text.toString())
        try {
            NekoLog.i(LogTag.SHARE, "chooser opened system chooser")
            dismissSheet()
            activity.startActivity(chooser)
        } catch (e: Exception) {
            NekoLog.w(LogTag.SHARE, "failed to open system chooser", e)
            Toast.makeText(context, R.string.no_app_found, Toast.LENGTH_SHORT).show()
        }
    }

    private fun rememberRecent(target: ChooserTarget) {
        val id = target.id
        recentIds.remove(id)
        recentIds.removeAll { it.substringBefore('/') == target.packageName }
        recentIds.add(0, id)
        while (recentIds.size > RECENT_LIMIT) {
            recentIds.removeAt(recentIds.size - 1)
        }
        prefs.edit().putString(recentKey, recentIds.joinToString(";")).apply()
    }

    private fun dismissSheet() {
        try {
            fragment.dismissAllowingStateLoss()
        } catch (e: Exception) {
            // ignore
        }
    }

    companion object {
        private const val RECOMMENDED_LIMIT = 4
        private const val RECENT_LIMIT = 12
    }
}
