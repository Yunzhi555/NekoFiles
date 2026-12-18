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
package com.amaze.filemanager.ui.activities

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Bundle
import android.text.format.Formatter
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.ImageButton
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.Toolbar
import java.text.DateFormat
import java.util.Date
import androidx.core.content.FileProvider
import com.amaze.filemanager.R
import com.amaze.filemanager.filesystem.files.FileUtils
import com.amaze.filemanager.logging.LogTag
import com.amaze.filemanager.logging.NekoLog
import com.amaze.filemanager.ui.dialogs.chooser.NekoChooserSheet
import com.amaze.filemanager.ui.activities.superclasses.ThemedActivity
import com.amaze.filemanager.ui.views.ZoomableImageView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.target.Target
import java.io.File
import java.util.Locale

/**
 * Built-in image viewer with pinch-to-zoom, double-tap zoom, panning and previous/next navigation
 * between images in the same folder. Replaces relying on external apps for opening pictures.
 */
class ImageViewerActivity : ThemedActivity() {

    private lateinit var imageView: ZoomableImageView
    private lateinit var progressBar: ProgressBar
    private lateinit var counterView: TextView
    private lateinit var prevButton: ImageButton
    private lateinit var nextButton: ImageButton
    private lateinit var toolbar: Toolbar
    private lateinit var navBar: View

    private var imageFiles: MutableList<File> = mutableListOf()
    private var currentIndex = 0
    private var contentUri: Uri? = null
    private var chromeVisible = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_image_viewer)

        val root = findViewById<View>(R.id.image_viewer_root)
        toolbar = findViewById(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.image_viewer_title)
        initStatusBarResources(root)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK

        imageView = findViewById(R.id.viewer_image)
        progressBar = findViewById(R.id.viewer_progress)
        counterView = findViewById(R.id.viewer_counter)
        prevButton = findViewById(R.id.viewer_prev)
        nextButton = findViewById(R.id.viewer_next)
        navBar = findViewById(R.id.viewer_nav_bar)

        val pathExtra = intent.getStringExtra(EXTRA_PATH)
        val uriExtra = intent.getStringExtra(EXTRA_URI)

        if (!pathExtra.isNullOrEmpty()) {
            val current = File(pathExtra)
            val parent = current.parentFile
            val siblings = parent?.listFiles()
            if (siblings != null) {
                for (file in siblings) {
                    if (file.isFile && FileUtils.isImageFile(file)) {
                        imageFiles.add(file)
                    }
                }
            }
            if (!imageFiles.contains(current)) {
                imageFiles.clear()
                imageFiles.add(current)
            }
            imageFiles.sortWith { a, b ->
                a.name.lowercase(Locale.getDefault()).compareTo(b.name.lowercase(Locale.getDefault()))
            }
            val savedIndex = savedInstanceState?.getInt(KEY_INDEX, -1) ?: -1
            currentIndex =
                if (savedIndex in imageFiles.indices) savedIndex else imageFiles.indexOf(current).coerceAtLeast(0)
        } else if (!uriExtra.isNullOrEmpty()) {
            contentUri = Uri.parse(uriExtra)
            currentIndex = 0
        } else {
            finish()
            return
        }

        imageView.onSingleTap = { toggleChrome() }
        imageView.onSwipeLeft = {
            if (currentIndex < imageFiles.size - 1) {
                currentIndex++
                loadCurrent()
            }
        }
        imageView.onSwipeRight = {
            if (currentIndex > 0) {
                currentIndex--
                loadCurrent()
            }
        }

        prevButton.setOnClickListener {
            if (currentIndex > 0) {
                currentIndex--
                loadCurrent()
            }
        }
        nextButton.setOnClickListener {
            if (currentIndex < imageFiles.size - 1) {
                currentIndex++
                loadCurrent()
            }
        }

        updateNavigationUi()
        loadCurrent()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_INDEX, currentIndex)
    }

    private fun updateNavigationUi() {
        val total = if (contentUri != null) 1 else imageFiles.size
        val hasMultiple = total > 1
        navBar.visibility = if (hasMultiple) View.VISIBLE else View.GONE
        counterView.text = getString(R.string.image_viewer_counter, currentIndex + 1, total)
        prevButton.isEnabled = currentIndex > 0
        nextButton.isEnabled = currentIndex < imageFiles.size - 1
        prevButton.alpha = if (prevButton.isEnabled) 1f else 0.35f
        nextButton.alpha = if (nextButton.isEnabled) 1f else 0.35f
        val name =
            if (contentUri != null) {
                intent.getStringExtra(EXTRA_NAME) ?: ""
            } else {
                imageFiles.getOrNull(currentIndex)?.name ?: ""
            }
        supportActionBar?.title =
            if (name.isEmpty()) getString(R.string.image_viewer_title) else name
    }

    private fun loadCurrent() {
        updateNavigationUi()
        val model: Any? =
            if (contentUri != null) {
                contentUri
            } else {
                imageFiles.getOrNull(currentIndex)
            }
        if (model == null) {
            finish()
            return
        }
        progressBar.visibility = View.VISIBLE
        imageView.reset()
        imageView.alpha = 0f
        Glide.with(this)
            .load(model)
            .override(2560, 2560)
            .listener(
                object : RequestListener<Drawable> {
                    override fun onLoadFailed(
                        e: GlideException?,
                        model: Any?,
                        target: Target<Drawable>,
                        isFirstResource: Boolean,
                    ): Boolean {
                        progressBar.visibility = View.GONE
                        imageView.alpha = 1f
                        NekoLog.w(LogTag.UI, "image viewer failed to load image")
                        Toast.makeText(this@ImageViewerActivity, R.string.image_load_failed, Toast.LENGTH_SHORT)
                            .show()
                        return false
                    }

                    override fun onResourceReady(
                        resource: Drawable,
                        model: Any,
                        target: Target<Drawable>,
                        dataSource: DataSource,
                        isFirstResource: Boolean,
                    ): Boolean {
                        progressBar.visibility = View.GONE
                        imageView.animate().alpha(1f).setDuration(220).start()
                        return false
                    }
                },
            )
            .into(imageView)
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_image_viewer, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        menu.findItem(R.id.action_delete)?.isVisible =
            contentUri == null && imageFiles.getOrNull(currentIndex)?.exists() == true
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            android.R.id.home -> {
                finish()
                true
            }
            R.id.action_rotate -> {
                imageView.rotateClockwise()
                true
            }
            R.id.action_info -> {
                showImageInfo()
                true
            }
            R.id.action_delete -> {
                confirmDelete()
                true
            }
            R.id.action_share -> {
                shareCurrent()
                true
            }
            R.id.action_open_with -> {
                openWithExternal()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun toggleChrome() {
        chromeVisible = !chromeVisible
        val targetAlpha = if (chromeVisible) 1f else 0f
        val targetVisibility = if (chromeVisible) View.VISIBLE else View.INVISIBLE
        toolbar.animate().alpha(targetAlpha).setDuration(180).start()
        navBar.animate().alpha(targetAlpha).setDuration(180).start()
        if (chromeVisible) {
            toolbar.visibility = View.VISIBLE
            navBar.visibility = if (contentUri == null && imageFiles.size > 1) View.VISIBLE else View.GONE
        } else {
            toolbar.postDelayed({ if (!chromeVisible) toolbar.visibility = targetVisibility }, 180)
            navBar.postDelayed({ if (!chromeVisible) navBar.visibility = targetVisibility }, 180)
        }
    }

    private fun currentFileName(): String =
        if (contentUri != null) {
            intent.getStringExtra(EXTRA_NAME) ?: ""
        } else {
            imageFiles.getOrNull(currentIndex)?.name ?: ""
        }

    private fun showImageInfo() {
        val name = currentFileName()
        val file = if (contentUri != null) null else imageFiles.getOrNull(currentIndex)
        val uri = contentUri
        Thread {
            var width = 0
            var height = 0
            try {
                if (file != null) {
                    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(file.absolutePath, options)
                    width = options.outWidth
                    height = options.outHeight
                } else if (uri != null) {
                    contentResolver.openInputStream(uri)?.use { stream ->
                        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeStream(stream, null, options)
                        width = options.outWidth
                        height = options.outHeight
                    }
                }
            } catch (e: Exception) {
                NekoLog.w(LogTag.UI, "image info decode failed")
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val lines = ArrayList<String>()
                if (width > 0 && height > 0) {
                    lines.add(getString(R.string.image_info_dimensions, width, height))
                }
                if (file != null) {
                    lines.add(
                        getString(
                            R.string.image_info_size,
                            Formatter.formatShortFileSize(this, file.length()),
                        ),
                    )
                    lines.add(
                        getString(
                            R.string.image_info_modified,
                            DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                                .format(Date(file.lastModified())),
                        ),
                    )
                    lines.add(getString(R.string.image_info_path, file.absolutePath))
                }
                if (lines.isEmpty()) lines.add(getString(R.string.image_viewer_no_info))
                AlertDialog
                    .Builder(this)
                    .setTitle(name.ifEmpty { getString(R.string.image_viewer_info) })
                    .setMessage(lines.joinToString("\n"))
                    .setPositiveButton(R.string.ok, null)
                    .show()
            }
        }.start()
    }

    private fun confirmDelete() {
        val file = imageFiles.getOrNull(currentIndex) ?: return
        AlertDialog
            .Builder(this)
            .setTitle(R.string.image_viewer_delete)
            .setMessage(getString(R.string.image_viewer_delete_confirm_message, file.name))
            .setPositiveButton(R.string.delete) { _, _ -> deleteCurrent(file) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun deleteCurrent(file: File) {
        if (file.delete()) {
            Toast.makeText(this, R.string.image_viewer_deleted, Toast.LENGTH_SHORT).show()
            imageFiles.removeAt(currentIndex)
            if (imageFiles.isEmpty()) {
                finish()
                return
            }
            if (currentIndex >= imageFiles.size) currentIndex = imageFiles.size - 1
            updateNavigationUi()
            loadCurrent()
        } else {
            Toast.makeText(this, R.string.image_viewer_delete_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun currentUri(): Uri? {
        contentUri?.let {
            return it
        }
        val file = imageFiles.getOrNull(currentIndex) ?: return null
        return try {
            FileProvider.getUriForFile(this, packageName, file)
        } catch (e: IllegalArgumentException) {
            Uri.fromFile(file)
        }
    }

    private fun shareCurrent() {
        val uri = currentUri() ?: return
        val send = Intent(Intent.ACTION_SEND)
        send.type = "image/*"
        send.putExtra(Intent.EXTRA_STREAM, uri)
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            val uris = arrayListOf(uri)
            if (!NekoChooserSheet.showShare(this, uris, send.type ?: "image/*")) {
                startActivity(Intent.createChooser(send, getString(R.string.share)))
            }
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, R.string.no_app_found, Toast.LENGTH_SHORT).show()
        }
    }

    private fun openWithExternal() {
        val uri = currentUri() ?: return
        val view = Intent(Intent.ACTION_VIEW)
        view.setDataAndType(uri, "image/*")
        view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            if (!NekoChooserSheet.showOpen(this, arrayListOf(uri), "image/*", false)) {
                startActivity(Intent.createChooser(view, getString(R.string.open_with)))
            }
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, R.string.no_app_found, Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        private const val EXTRA_PATH = "nekofiles_image_path"
        private const val EXTRA_URI = "nekofiles_image_uri"
        private const val EXTRA_NAME = "nekofiles_image_name"
        private const val KEY_INDEX = "nekofiles_image_index"

        fun open(context: Context, path: String, name: String?) {
            val intent =
                Intent(context, ImageViewerActivity::class.java).apply {
                    putExtra(EXTRA_PATH, path)
                    if (!name.isNullOrEmpty()) putExtra(EXTRA_NAME, name)
                }
            context.startActivity(intent)
        }

        fun openUri(context: Context, uri: Uri, name: String?) {
            val intent =
                Intent(context, ImageViewerActivity::class.java).apply {
                    putExtra(EXTRA_URI, uri.toString())
                    if (!name.isNullOrEmpty()) putExtra(EXTRA_NAME, name)
                }
            context.startActivity(intent)
        }
    }
}
