/*
 * Copyright (C) 2026 NekoFiles contributors.
 * This file is part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
 */

package com.amaze.filemanager.ui.batch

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
import com.amaze.filemanager.asynchronous.asynctasks.compress.ArchiveCompressor
import com.amaze.filemanager.asynchronous.asynctasks.compress.ArchiveProgressListener
import com.amaze.filemanager.filesystem.compressed.ArchiveCompressionOptions
import com.amaze.filemanager.filesystem.files.FileUtils
import com.amaze.filemanager.ui.quickaccess.SystemShortcutResolver
import com.amaze.filemanager.ui.theme.AppTheme
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Shared batch filesystem operations used by storage analyzer, recent files and search pages. */
object BatchFileOps {
    data class Result(val success: Int, val failed: Int)

    fun delete(files: List<File>): Result {
        var success = 0
        var failed = 0
        for (file in files) {
            if (deleteRecursive(file)) success++ else failed++
        }
        return Result(success, failed)
    }

    fun copyOrMove(files: List<File>, destination: File, copy: Boolean): Result {
        var success = 0
        var failed = 0
        for (file in files) {
            try {
                if (!file.exists()) {
                    failed++
                    continue
                }
                if (isInside(destination, file)) {
                    // Copying/moving a folder into itself would recurse forever.
                    failed++
                    continue
                }
                val samePlace = file.parentFile?.absolutePath == destination.absolutePath
                if (!copy && samePlace) {
                    success++
                    continue
                }
                val target = uniqueTarget(destination, file.name)
                val ok =
                    if (copy) {
                        copyRecursive(file, target)
                    } else {
                        if (file.renameTo(target)) true
                        else copyRecursive(file, target) && deleteRecursive(file)
                    }
                if (ok) success++ else failed++
            } catch (_: Exception) {
                failed++
            }
        }
        return Result(success, failed)
    }

    fun compress(files: List<File>, targetDir: File? = null): File? {
        val existing = files.filter { it.exists() }
        if (existing.isEmpty()) return null
        val dir = targetDir ?: existing.first().parentFile ?: return null
        dir.mkdirs()
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        var target = File(dir, "neko_$stamp.zip")
        var i = 1
        while (target.exists()) {
            target = File(dir, "neko_${stamp}_$i.zip")
            i++
        }
        return try {
            ArchiveCompressor.compress(
                existing,
                target,
                ArchiveCompressionOptions.DEFAULT,
                object : ArchiveProgressListener {},
            )
            target
        } catch (_: Exception) {
            target.delete()
            null
        }
    }

    fun share(activity: Activity, files: List<File>, appTheme: AppTheme, accent: Int) {
        val shareable = files.filter { it.exists() && it.isFile }
        if (shareable.isEmpty()) {
            Toast.makeText(activity, R.string.batch_share_empty, Toast.LENGTH_SHORT).show()
            return
        }
        try {
            FileUtils.shareFiles(ArrayList(shareable), activity, appTheme, accent)
        } catch (_: Exception) {
            Toast.makeText(activity, R.string.storage_action_failed, Toast.LENGTH_SHORT).show()
        }
    }

    fun deleteRecursive(file: File): Boolean {
        return try {
            if (!file.exists()) return true
            if (file.isDirectory) {
                val children = file.listFiles()
                if (children != null) {
                    for (child in children) {
                        if (!deleteRecursive(child)) return false
                    }
                }
            }
            file.delete()
        } catch (_: Exception) {
            false
        }
    }

    fun copyRecursive(src: File, dst: File): Boolean {
        return try {
            if (src.isDirectory) {
                if (!dst.exists() && !dst.mkdirs()) return false
                val children = src.listFiles() ?: return true
                for (child in children) {
                    if (!copyRecursive(child, File(dst, child.name))) return false
                }
                true
            } else {
                src.inputStream().use { input ->
                    dst.outputStream().use { output -> input.copyTo(output) }
                }
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun isInside(dir: File, file: File): Boolean {
        if (!file.isDirectory) return false
        val dirPath =
            try {
                dir.canonicalPath
            } catch (_: Exception) {
                dir.absolutePath
            }
        val filePath =
            try {
                file.canonicalPath
            } catch (_: Exception) {
                file.absolutePath
            }
        return dirPath == filePath || dirPath.startsWith(filePath + File.separator)
    }

    private fun uniqueTarget(dir: File, name: String): File {
        var candidate = File(dir, name)
        if (!candidate.exists()) return candidate
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 1
        while (candidate.exists() && i < 10000) {
            candidate = File(dir, "$base ($i)$ext")
            i++
        }
        return candidate
    }

    /** Reusable folder chooser for batch copy/move destinations. */
    fun showFolderPicker(
        activity: Activity,
        title: String,
        startDir: File,
        onPicked: (File) -> Unit,
    ) {
        val view = activity.layoutInflater.inflate(R.layout.dialog_folder_picker, null)
        val pathView = view.findViewById<TextView>(R.id.pickerPath)
        val rootSpinnerPicker = view.findViewById<Spinner>(R.id.pickerRootSpinner)
        val listView = view.findViewById<ListView>(R.id.pickerList)
        val upButton = view.findViewById<AppCompatButton>(R.id.pickerUp)
        val chooseButton = view.findViewById<AppCompatButton>(R.id.pickerChoose)

        val roots = SystemShortcutResolver.storageRoots(activity)
        val rootList = if (roots.isEmpty()) listOf(startDir) else roots
        var current = startDir
        var subdirs: List<File> = emptyList()
        val labels = ArrayList<String>()
        val listAdapter =
            ArrayAdapter(activity, android.R.layout.simple_list_item_1, labels)
        listView.adapter = listAdapter

        fun withinRoots(dir: File): Boolean =
            rootList.any {
                dir.absolutePath == it.absolutePath ||
                    dir.absolutePath.startsWith(it.absolutePath + File.separator)
            }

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
            upButton.isEnabled = parent != null && withinRoots(parent)
        }

        if (rootList.size > 1) {
            rootSpinnerPicker.visibility = View.VISIBLE
            val rootLabels = rootList.map { SystemShortcutResolver.volumeLabel(activity, it) }
            rootSpinnerPicker.adapter =
                ArrayAdapter(activity, android.R.layout.simple_spinner_item, rootLabels).apply {
                    setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
                }
            rootSpinnerPicker.onItemSelectedListener =
                object : AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(
                        parent: AdapterView<*>?,
                        v: View?,
                        position: Int,
                        id: Long,
                    ) {
                        rootList.getOrNull(position)?.let { load(it) }
                    }

                    override fun onNothingSelected(parent: AdapterView<*>?) {}
                }
        } else {
            rootSpinnerPicker.visibility = View.GONE
            load(startDir)
        }

        listView.setOnItemClickListener { _, _, position, _ ->
            subdirs.getOrNull(position)?.let { load(it) }
        }
        upButton.setOnClickListener {
            val parent = current.parentFile
            if (parent != null && withinRoots(parent)) load(parent)
        }

        val dialog =
            AlertDialog.Builder(activity)
                .setTitle(title)
                .setView(view)
                .setNegativeButton(R.string.cancel, null)
                .create()
        chooseButton.setOnClickListener {
            if (!current.canWrite()) {
                Toast.makeText(activity, R.string.storage_action_failed, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            dialog.dismiss()
            onPicked(current)
        }
        dialog.show()
    }
}
