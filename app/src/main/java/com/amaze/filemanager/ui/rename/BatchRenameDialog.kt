/*
 * Copyright (C) 2026 NekoFiles contributors.
 * This file is part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
 */

package com.amaze.filemanager.ui.rename

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.amaze.filemanager.R
import java.io.File
import java.util.concurrent.Executors

/**
 * Full-featured batch rename dialog with live preview, conflict handling and a rule engine
 * supporting sequence numbering, find/replace, affixes, extension changes and regex.
 */
object BatchRenameDialog {
    private const val MAX_PREVIEW_ROWS = 200

    @JvmStatic
    fun show(context: Context, files: List<File>, onDone: () -> Unit = {}) {
        val inputs = files.distinctBy { it.absolutePath }
        if (inputs.isEmpty()) {
            Toast.makeText(context, R.string.batch_rename_nothing, Toast.LENGTH_SHORT).show()
            return
        }

        val view = View.inflate(context, R.layout.dialog_batch_rename, null)
        val modeSpinner = view.findViewById<Spinner>(R.id.batchModeSpinner)
        val policySpinner = view.findViewById<Spinner>(R.id.batchPolicySpinner)
        val seqPanel = view.findViewById<View>(R.id.batchSeqPanel)
        val replacePanel = view.findViewById<View>(R.id.batchReplacePanel)
        val affixPanel = view.findViewById<View>(R.id.batchAffixPanel)
        val extPanel = view.findViewById<View>(R.id.batchExtPanel)
        val regexPanel = view.findViewById<View>(R.id.batchRegexPanel)
        val seqPrefix = view.findViewById<EditText>(R.id.batchSeqPrefix)
        val seqStart = view.findViewById<EditText>(R.id.batchSeqStart)
        val seqStep = view.findViewById<EditText>(R.id.batchSeqStep)
        val seqDigits = view.findViewById<EditText>(R.id.batchSeqDigits)
        val seqKeepExt = view.findViewById<CheckBox>(R.id.batchSeqKeepExt)
        val findInput = view.findViewById<EditText>(R.id.batchFindInput)
        val replaceInput = view.findViewById<EditText>(R.id.batchReplaceInput)
        val caseSensitive = view.findViewById<CheckBox>(R.id.batchCaseSensitive)
        val affixLabel = view.findViewById<TextView>(R.id.batchAffixLabel)
        val affixInput = view.findViewById<EditText>(R.id.batchAffixInput)
        val newExtInput = view.findViewById<EditText>(R.id.batchNewExtInput)
        val regexPattern = view.findViewById<EditText>(R.id.batchRegexPattern)
        val regexReplacement = view.findViewById<EditText>(R.id.batchRegexReplacement)
        val previewSummary = view.findViewById<TextView>(R.id.batchPreviewSummary)
        val previewError = view.findViewById<TextView>(R.id.batchPreviewError)
        val previewContainer = view.findViewById<LinearLayout>(R.id.batchPreviewContainer)

        val modes = BatchRenameMode.entries
        modeSpinner.adapter =
            ArrayAdapter(
                context,
                android.R.layout.simple_spinner_item,
                modes.map { context.getString(modeTitle(it)) },
            ).apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }

        policySpinner.adapter =
            ArrayAdapter(
                context,
                android.R.layout.simple_spinner_item,
                BatchRenameConflictPolicy.entries.map { context.getString(policyTitle(it)) },
            ).apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }

        val dark =
            (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        val textPrimary = resolveTextColor(context, dark)

        var currentPlan =
            BatchRenamePlan(emptyList(), 0, 0)

        fun updatePanels() {
            val mode = modes.getOrNull(modeSpinner.selectedItemPosition) ?: BatchRenameMode.SEQUENCE
            seqPanel.visibility = if (mode == BatchRenameMode.SEQUENCE) View.VISIBLE else View.GONE
            replacePanel.visibility = if (mode == BatchRenameMode.REPLACE) View.VISIBLE else View.GONE
            val affixMode = mode == BatchRenameMode.ADD_PREFIX || mode == BatchRenameMode.ADD_SUFFIX
            affixPanel.visibility = if (affixMode) View.VISIBLE else View.GONE
            if (mode == BatchRenameMode.ADD_PREFIX) affixLabel.setText(R.string.batch_prefix_value)
            if (mode == BatchRenameMode.ADD_SUFFIX) affixLabel.setText(R.string.batch_suffix_value)
            extPanel.visibility = if (mode == BatchRenameMode.CHANGE_EXT) View.VISIBLE else View.GONE
            regexPanel.visibility = if (mode == BatchRenameMode.REGEX) View.VISIBLE else View.GONE
        }

        fun buildRule(): BatchRenameRule {
            val mode = modes.getOrNull(modeSpinner.selectedItemPosition) ?: BatchRenameMode.SEQUENCE
            return BatchRenameRule(
                mode = mode,
                seqPrefix = seqPrefix.text.toString(),
                seqStart = seqStart.text.toString().trim().toLongOrNull() ?: 1L,
                seqStep = seqStep.text.toString().trim().toLongOrNull() ?: 1L,
                seqDigits = (seqDigits.text.toString().trim().toIntOrNull() ?: 3).coerceIn(1, 12),
                seqKeepExtension = seqKeepExt.isChecked,
                find = findInput.text.toString(),
                replacement = replaceInput.text.toString(),
                caseSensitive = caseSensitive.isChecked,
                affix = affixInput.text.toString(),
                newExtension = newExtInput.text.toString(),
                regexPattern = regexPattern.text.toString(),
                regexReplacement = regexReplacement.text.toString(),
            )
        }

        fun rebuildPreview() {
            val rule = buildRule()
            val policy =
                BatchRenameConflictPolicy.entries.getOrNull(policySpinner.selectedItemPosition)
                    ?: BatchRenameConflictPolicy.SKIP
            val plan = BatchRenameEngine.buildPlan(inputs, rule, policy)
            currentPlan = plan
            previewContainer.removeAllViews()
            if (plan.error != null) {
                previewSummary.text = ""
                previewError.text = context.getString(R.string.batch_regex_invalid)
                previewError.visibility = View.VISIBLE
                return
            }
            previewError.visibility = View.GONE
            val summary = StringBuilder()
            summary.append(
                context.getString(
                    R.string.batch_preview_summary,
                    plan.renameCount,
                    plan.entries.size,
                ),
            )
            if (plan.conflictCount > 0) {
                summary
                    .append("  ")
                    .append(context.getString(R.string.batch_preview_conflicts, plan.conflictCount))
            }
            previewSummary.text = summary.toString()
            if (plan.entries.size > MAX_PREVIEW_ROWS) {
                val truncated = TextView(context).apply {
                    text =
                        context.getString(R.string.batch_preview_truncated, MAX_PREVIEW_ROWS)
                    textSize = 11f
                    setTextColor(textPrimary)
                    setPadding(0, 0, 0, 4)
                }
                previewContainer.addView(truncated)
            }
            val density = context.resources.displayMetrics.density
            plan.entries.take(MAX_PREVIEW_ROWS).forEach { entry ->
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding((12 * density).toInt(), (8 * density).toInt(), (12 * density).toInt(), (8 * density).toInt())
                    background = androidx.core.content.ContextCompat.getDrawable(context, R.drawable.neko_item_ripple)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { bottomMargin = (6 * density).toInt() }
                }
                val change = TextView(context).apply {
                    text = "${entry.source.name}  →  ${entry.targetName}"
                    textSize = 12.5f
                    setTextColor(textPrimary)
                    maxLines = 2
                }
                row.addView(change)
                if (entry.status != BatchRenameStatus.OK &&
                    entry.status != BatchRenameStatus.UNCHANGED
                ) {
                    val status = TextView(context).apply {
                        text = context.getString(statusTitle(entry.status))
                        textSize = 11f
                        setTextColor(Color.parseColor("#D93036"))
                    }
                    row.addView(status)
                }
                previewContainer.addView(row)
            }
        }

        val watcher =
            object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}

                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}

                override fun afterTextChanged(s: Editable?) {
                    rebuildPreview()
                }
            }
        listOf(seqPrefix, seqStart, seqStep, seqDigits, findInput, replaceInput, affixInput, newExtInput, regexPattern, regexReplacement)
            .forEach { it.addTextChangedListener(watcher) }
        seqKeepExt.setOnCheckedChangeListener { _, _ -> rebuildPreview() }
        caseSensitive.setOnCheckedChangeListener { _, _ -> rebuildPreview() }
        modeSpinner.onItemSelectedListener =
            object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, v: View?, position: Int, id: Long) {
                    updatePanels()
                    rebuildPreview()
                }

                override fun onNothingSelected(parent: AdapterView<*>?) {}
            }
        policySpinner.onItemSelectedListener =
            object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, v: View?, position: Int, id: Long) {
                    rebuildPreview()
                }

                override fun onNothingSelected(parent: AdapterView<*>?) {}
            }

        val dialog =
            AlertDialog.Builder(context)
                .setTitle(context.getString(R.string.batch_rename_title, inputs.size))
                .setView(view)
                .setPositiveButton(R.string.batch_rename_run, null)
                .setNegativeButton(R.string.cancel, null)
                .create()

        fun runRename() {
            val plan = currentPlan
            dialog.dismiss()
            val appContext = context.applicationContext
            val executor = Executors.newSingleThreadExecutor()
            executor.execute {
                val result = BatchRenameEngine.execute(plan)
                Handler(Looper.getMainLooper())
                    .post {
                        val msg =
                            when {
                                result.success == 0 ->
                                    appContext.getString(R.string.batch_rename_failed)
                                result.failures.isEmpty() ->
                                    appContext.getString(
                                        R.string.batch_rename_done,
                                        result.success,
                                    )
                                else ->
                                    appContext.getString(
                                        R.string.batch_rename_partial,
                                        result.success,
                                        result.failures.size,
                                    )
                            }
                        Toast.makeText(appContext, msg, Toast.LENGTH_LONG).show()
                        if (result.success > 0) onDone()
                    }
                executor.shutdown()
            }
        }

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val plan = currentPlan
                if (plan.error != null) {
                    Toast.makeText(context, R.string.batch_regex_invalid, Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                if (plan.renameCount == 0) {
                    Toast.makeText(context, R.string.batch_rename_nothing, Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val policy =
                    BatchRenameConflictPolicy.entries.getOrNull(policySpinner.selectedItemPosition)
                        ?: BatchRenameConflictPolicy.SKIP
                if (policy == BatchRenameConflictPolicy.OVERWRITE) {
                    val sourcePaths = plan.executableEntries.map { it.source.absolutePath }.toSet()
                    val overwriteCount =
                        plan.executableEntries.count { entry ->
                            val target = File(entry.source.parentFile, entry.targetName)
                            target.exists() && target.absolutePath !in sourcePaths
                        }
                    if (overwriteCount > 0) {
                        AlertDialog.Builder(context)
                            .setTitle(R.string.batch_policy_overwrite)
                            .setMessage(R.string.batch_rename_confirm_overwrite)
                            .setPositiveButton(R.string.ok) { _, _ -> runRename() }
                            .setNegativeButton(R.string.cancel, null)
                            .show()
                        return@setOnClickListener
                    }
                }
                runRename()
            }
        }
        dialog.show()
        updatePanels()
        rebuildPreview()
    }

    @JvmStatic
    fun showWithRunnable(context: Context, files: List<File>, onDone: Runnable?) {
        show(context, files) { onDone?.run() }
    }

    private fun resolveTextColor(context: Context, dark: Boolean): Int {
        val attrs = intArrayOf(android.R.attr.textColorPrimary)
        val typed = context.obtainStyledAttributes(attrs)
        return try {
            val color = typed.getColor(0, if (dark) Color.WHITE else Color.BLACK)
            if (color == 0) (if (dark) Color.WHITE else Color.BLACK) else color
        } finally {
            typed.recycle()
        }
    }

    private fun modeTitle(mode: BatchRenameMode): Int =
        when (mode) {
            BatchRenameMode.SEQUENCE -> R.string.batch_mode_sequence
            BatchRenameMode.REPLACE -> R.string.batch_mode_replace
            BatchRenameMode.ADD_PREFIX -> R.string.batch_mode_prefix
            BatchRenameMode.ADD_SUFFIX -> R.string.batch_mode_suffix
            BatchRenameMode.CHANGE_EXT -> R.string.batch_mode_ext
            BatchRenameMode.REGEX -> R.string.batch_mode_regex
        }

    private fun policyTitle(policy: BatchRenameConflictPolicy): Int =
        when (policy) {
            BatchRenameConflictPolicy.SKIP -> R.string.batch_policy_skip
            BatchRenameConflictPolicy.AUTO_RENAME -> R.string.batch_policy_auto
            BatchRenameConflictPolicy.OVERWRITE -> R.string.batch_policy_overwrite
        }

    private fun statusTitle(status: BatchRenameStatus): Int =
        when (status) {
            BatchRenameStatus.OK -> R.string.batch_status_ok
            BatchRenameStatus.UNCHANGED -> R.string.batch_status_unchanged
            BatchRenameStatus.INVALID -> R.string.batch_status_invalid
            BatchRenameStatus.DUPLICATE -> R.string.batch_status_duplicate
            BatchRenameStatus.EXISTS -> R.string.batch_status_exists
        }
}
