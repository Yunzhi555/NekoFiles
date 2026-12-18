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

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.util.LruCache
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.Toolbar
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.amaze.filemanager.R
import com.amaze.filemanager.logging.LogTag
import com.amaze.filemanager.logging.NekoLog
import com.amaze.filemanager.ui.activities.superclasses.ThemedActivity
import com.amaze.filemanager.ui.views.ZoomableImageView
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import kotlin.math.max

/**
 * Built-in PDF viewer powered by the platform [PdfRenderer]. Pages are rendered lazily off the main
 * thread, support pinch zoom and swipe between pages.
 */
class PdfViewerActivity : ThemedActivity() {

    private lateinit var pager: ViewPager2
    private lateinit var progress: ProgressBar
    private lateinit var counter: TextView
    private lateinit var prevButton: ImageButton
    private lateinit var nextButton: ImageButton

    private var renderer: PdfRenderer? = null
    private var descriptor: ParcelFileDescriptor? = null
    private var tempFile: File? = null
    private var pageCount = 0

    private val renderLock = Any()
    private val executor = Executors.newSingleThreadExecutor()
    private val pageCache: LruCache<Int, Bitmap> = object : LruCache<Int, Bitmap>(24) {
        override fun sizeOf(key: Int, value: Bitmap): Int = value.byteCount / 1024
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_pdf_viewer)

        val root = findViewById<View>(R.id.pdf_viewer_root)
        val toolbar = findViewById<Toolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.pdf_viewer_title)
        initStatusBarResources(root)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK

        pager = findViewById(R.id.pdf_pager)
        progress = findViewById(R.id.pdf_progress)
        counter = findViewById(R.id.pdf_counter)
        prevButton = findViewById(R.id.pdf_prev)
        nextButton = findViewById(R.id.pdf_next)

        if (!openDocument()) {
            Toast.makeText(this, R.string.pdf_open_failed, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        val pages = pageCount
        if (pages <= 0) {
            Toast.makeText(this, R.string.pdf_open_failed, Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        val adapter = PdfPageAdapter(pages)
        pager.adapter = adapter
        pager.offscreenPageLimit = 1
        progress.visibility = View.GONE
        updateCounter(0)

        pager.registerOnPageChangeCallback(
            object : ViewPager2.OnPageChangeCallback() {
                override fun onPageSelected(position: Int) {
                    updateCounter(position)
                }
            },
        )
        prevButton.setOnClickListener {
            val cur = pager.currentItem
            if (cur > 0) pager.setCurrentItem(cur - 1, true)
        }
        nextButton.setOnClickListener {
            val cur = pager.currentItem
            if (cur < pages - 1) pager.setCurrentItem(cur + 1, true)
        }
    }

    private fun updateCounter(position: Int) {
        counter.text = getString(R.string.pdf_page_counter, position + 1, pageCount)
        prevButton.alpha = if (position > 0) 1f else 0.35f
        nextButton.alpha = if (position < pageCount - 1) 1f else 0.35f
    }

    private fun openDocument(): Boolean {
        val path = intent.getStringExtra(EXTRA_PATH)
        val uriString = intent.getStringExtra(EXTRA_URI)
        try {
            if (!path.isNullOrEmpty()) {
                val file = File(path)
                if (!file.exists() || !file.canRead()) return false
                descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            } else if (!uriString.isNullOrEmpty()) {
                val uri = Uri.parse(uriString)
                var pfd: ParcelFileDescriptor? = null
                try {
                    pfd = contentResolver.openFileDescriptor(uri, "r")
                } catch (e: Exception) {
                    NekoLog.w(LogTag.UI, "pdf openFileDescriptor failed, will fallback copy", e)
                }
                val statSize = try {
                    pfd?.statSize ?: -1L
                } catch (e: Exception) {
                    -1L
                }
                if (pfd != null && statSize > 0) {
                    descriptor = pfd
                } else {
                    // Non-seekable provider: copy to cache so PdfRenderer can seek.
                    pfd?.close()
                    val copy = File(cacheDir, "pdf_preview_${System.currentTimeMillis()}.pdf")
                    contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(copy).use { output -> input.copyTo(output) }
                    } ?: return false
                    tempFile = copy
                    descriptor = ParcelFileDescriptor.open(
                        copy,
                        ParcelFileDescriptor.MODE_READ_ONLY,
                    )
                }
            } else {
                return false
            }
            val pfd = descriptor ?: return false
            renderer = PdfRenderer(pfd)
            pageCount = renderer?.pageCount ?: 0
            return true
        } catch (e: Exception) {
            NekoLog.e(LogTag.UI, "failed to open pdf", e)
            return false
        }
    }

    private fun renderPage(index: Int): Bitmap? {
        val cached = pageCache.get(index)
        if (cached != null) return cached
        synchronized(renderLock) {
            val r = renderer ?: return null
            try {
                if (index >= r.pageCount) return null
                val page = r.openPage(index)
                try {
                    val targetWidth = max(resources.displayMetrics.widthPixels * 2, 1080)
                        .coerceAtMost(1800)
                    val scale = targetWidth.toFloat() / page.width.toFloat()
                    val width = max(1, (page.width * scale).toInt())
                    val height = max(1, (page.height * scale).toInt())
                    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(Color.WHITE)
                    val matrix = Matrix()
                    matrix.postScale(scale, scale)
                    page.render(bitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    pageCache.put(index, bitmap)
                    return bitmap
                } finally {
                    page.close()
                }
            } catch (e: Exception) {
                NekoLog.w(LogTag.UI, "pdf render failed page=$index", e)
                return null
            }
        }
    }

    private inner class PdfPageAdapter(private val count: Int) :
        RecyclerView.Adapter<PdfPageAdapter.PageHolder>() {

        inner class PageHolder(view: View) : RecyclerView.ViewHolder(view) {
            val image: ZoomableImageView = view.findViewById(R.id.pdf_page_image)
            val spinner: ProgressBar = view.findViewById(R.id.pdf_page_progress)
            var boundPage: Int = -1
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageHolder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_pdf_page, parent, false)
            return PageHolder(view)
        }

        override fun getItemCount(): Int = count

        override fun onBindViewHolder(holder: PageHolder, position: Int) {
            holder.boundPage = position
            val cached = pageCache.get(position)
            if (cached != null) {
                holder.image.setImageBitmap(cached)
                holder.spinner.visibility = View.GONE
                return
            }
            holder.image.setImageDrawable(null)
            holder.spinner.visibility = View.VISIBLE
            executor.execute {
                val bitmap = renderPage(position)
                runOnUiThread {
                    if (holder.boundPage != position) return@runOnUiThread
                    holder.spinner.visibility = View.GONE
                    if (bitmap != null) {
                        holder.image.setImageBitmap(bitmap)
                    } else {
                        holder.spinner.visibility = View.GONE
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        executor.shutdownNow()
        try {
            renderer?.close()
        } catch (e: Exception) {
            // ignore
        }
        try {
            descriptor?.close()
        } catch (e: Exception) {
            // ignore
        }
        tempFile?.delete()
        pageCache.evictAll()
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_PATH = "nekofiles_pdf_path"
        private const val EXTRA_URI = "nekofiles_pdf_uri"

        fun open(context: Context, path: String, name: String?) {
            val intent =
                Intent(context, PdfViewerActivity::class.java).apply {
                    putExtra(EXTRA_PATH, path)
                }
            context.startActivity(intent)
        }

        fun openUri(context: Context, uri: Uri, name: String?) {
            val intent =
                Intent(context, PdfViewerActivity::class.java).apply {
                    putExtra(EXTRA_URI, uri.toString())
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            context.startActivity(intent)
        }
    }
}
