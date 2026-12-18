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

import android.app.Activity
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.ListView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.AppCompatButton
import com.amaze.filemanager.R
import java.io.File
import java.util.Locale

/** Reusable folder picker for choosing shortcut targets on internal storage / SD card / OTG. */
object QuickAccessFolderPicker {
    fun show(
        activity: Activity,
        title: String,
        startDir: File?,
        onPicked: (File) -> Unit,
    ) {
        val view = activity.layoutInflater.inflate(R.layout.dialog_folder_picker, null)
        val pathView = view.findViewById<TextView>(R.id.pickerPath)
        val rootSpinner = view.findViewById<Spinner>(R.id.pickerRootSpinner)
        val listView = view.findViewById<ListView>(R.id.pickerList)
        val upButton = view.findViewById<AppCompatButton>(R.id.pickerUp)
        val chooseButton = view.findViewById<AppCompatButton>(R.id.pickerChoose)

        val roots = SystemShortcutResolver.storageRoots(activity)
        if (roots.isEmpty()) {
            Toast.makeText(activity, R.string.quick_open_error, Toast.LENGTH_SHORT).show()
            return
        }

        fun isInsideRoot(file: File, root: File): Boolean {
            val path = file.absolutePath
            val rootPath = root.absolutePath
            return path == rootPath || path.startsWith(rootPath.trimEnd('/') + "/")
        }

        val initial =
            startDir?.let { dir ->
                if (roots.any { isInsideRoot(dir, it) }) dir else roots.first()
            } ?: roots.first()
        var current = initial
        var subdirs: List<File> = emptyList()
        val labels = ArrayList<String>()
        val listAdapter = ArrayAdapter(activity, android.R.layout.simple_list_item_1, labels)
        listView.adapter = listAdapter

        fun load(dir: File) {
            current = dir
            pathView.text = dir.absolutePath
            subdirs =
                try {
                    dir.listFiles()
                        ?.filter { it.isDirectory && !it.name.startsWith(".") }
                        ?.sortedBy { it.name.lowercase(Locale.getDefault()) }
                        ?: emptyList()
                } catch (_: Exception) {
                    emptyList()
                }
            labels.clear()
            labels.addAll(subdirs.map { it.name })
            listAdapter.notifyDataSetChanged()
            val parent = dir.parentFile
            upButton.isEnabled =
                parent != null &&
                    roots.any { parent.absolutePath == it.absolutePath || isInsideRoot(parent, it) }
        }

        if (roots.size > 1) {
            rootSpinner.visibility = View.VISIBLE
            val rootLabels = roots.map { SystemShortcutResolver.volumeLabel(activity, it) }
            rootSpinner.adapter =
                ArrayAdapter(activity, android.R.layout.simple_spinner_item, rootLabels).apply {
                    setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
                }
            rootSpinner.onItemSelectedListener =
                object : AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(
                        parent: AdapterView<*>?,
                        v: View?,
                        position: Int,
                        id: Long,
                    ) {
                        roots.getOrNull(position)?.let { load(it) }
                    }

                    override fun onNothingSelected(parent: AdapterView<*>?) {}
                }
        } else {
            rootSpinner.visibility = View.GONE
            load(initial)
        }

        listView.setOnItemClickListener { _, _, position, _ ->
            subdirs.getOrNull(position)?.let { load(it) }
        }
        upButton.setOnClickListener {
            val parent = current.parentFile
            if (parent != null &&
                roots.any { parent.absolutePath == it.absolutePath || isInsideRoot(parent, it) }
            ) {
                load(parent)
            }
        }

        val dialog =
            AlertDialog.Builder(activity)
                .setTitle(title)
                .setView(view)
                .setNegativeButton(R.string.cancel, null)
                .create()
        chooseButton.setOnClickListener {
            dialog.dismiss()
            onPicked(current)
        }
        dialog.show()
    }
}
