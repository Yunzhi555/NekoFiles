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

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.amaze.filemanager.R
import java.util.Locale

/** File categories that can each remember their own preferred "Open with" app. */
enum class OpenCategory(val key: String, val labelRes: Int) {
    VIDEO("video", R.string.open_category_video),
    AUDIO("audio", R.string.open_category_audio),
    IMAGE("image", R.string.open_category_image),
    DOCUMENT("document", R.string.open_category_document),
    ARCHIVE("archive", R.string.open_category_archive),
    INSTALLER("installer", R.string.open_category_installer),
    OTHER("other", R.string.open_category_other),
}

/**
 * Remembers the app chosen from the "Open with" sheet per file category (video, audio, image,
 * document, archive, installer and everything else) so later files of the same category can be
 * opened directly without showing the chooser again.
 */
object NekoDefaultOpen {
    private const val PREFS = "neko_chooser"
    private const val KEY_PREFIX = "default_open_"

    private val VIDEO_EXTS =
        setOf("mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "m4v", "3gp", "ts", "mpg", "mpeg", "rmvb")
    private val AUDIO_EXTS =
        setOf("mp3", "flac", "wav", "aac", "ogg", "m4a", "wma", "ape", "opus", "mid", "midi", "amr")
    private val IMAGE_EXTS =
        setOf("jpg", "jpeg", "png", "gif", "bmp", "webp", "heic", "heif", "svg", "tif", "tiff", "ico", "avif")
    private val DOCUMENT_EXTS =
        setOf(
            "txt", "md", "markdown", "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx",
            "csv", "rtf", "epub", "mobi", "odt", "ods", "odp", "json", "xml", "html", "htm",
            "log", "ini", "yaml", "yml", "java", "kt", "py", "js", "css", "sh",
        )
    private val ARCHIVE_EXTS =
        setOf("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "zst", "iso", "cab", "lz4")
    private val INSTALLER_EXTS = setOf("apk", "apks", "xapk", "apkm", "obb", "aab")

    fun classify(mime: String?, fileName: String?): OpenCategory {
        val m = mime?.lowercase(Locale.US).orEmpty()
        val ext = fileName?.substringAfterLast('.', "")?.lowercase(Locale.US).orEmpty()
        if (m.startsWith("video/") || ext in VIDEO_EXTS) return OpenCategory.VIDEO
        if (m.startsWith("audio/") || ext in AUDIO_EXTS) return OpenCategory.AUDIO
        if (m.startsWith("image/") || ext in IMAGE_EXTS) return OpenCategory.IMAGE
        if (ext in ARCHIVE_EXTS ||
            m.contains("zip") ||
            m.contains("rar") ||
            m.contains("7z-compressed") ||
            m.contains("tar") ||
            m.contains("gzip") ||
            m.contains("x-bzip") ||
            m.contains("x-xz")
        ) {
            return OpenCategory.ARCHIVE
        }
        if (ext in INSTALLER_EXTS || m == "application/vnd.android.package-archive") {
            return OpenCategory.INSTALLER
        }
        if (m.startsWith("text/") ||
            ext in DOCUMENT_EXTS ||
            m == "application/pdf" ||
            m.contains("msword") ||
            m.contains("officedocument") ||
            m.contains("opendocument") ||
            m.contains("rtf") ||
            m.contains("json") ||
            m.contains("xml") ||
            m.contains("epub")
        ) {
            return OpenCategory.DOCUMENT
        }
        return OpenCategory.OTHER
    }

    private fun keyFor(category: OpenCategory): String = KEY_PREFIX + category.key

    fun remember(context: Context, category: OpenCategory, packageName: String, className: String) {
        if (packageName.isBlank() || className.isBlank()) return
        context
            .getApplicationContext()
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(keyFor(category), "$packageName/$className")
            .apply()
    }

    fun remembered(context: Context, category: OpenCategory): ComponentName? {
        val raw =
            context
                .getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(keyFor(category), null) ?: return null
        val pkg = raw.substringBefore('/')
        val cls = raw.substringAfter('/', "")
        if (pkg.isBlank() || cls.isBlank()) return null
        return ComponentName(pkg, cls)
    }

    fun clear(context: Context, category: OpenCategory) {
        context
            .getApplicationContext()
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove(keyFor(category))
            .apply()
    }

    /**
     * Opens [uri] with the app remembered for this category. Returns false when nothing is
     * remembered or the remembered app is no longer available (the stale entry is cleared so the
     * caller can fall back to the normal flow).
     */
    fun openWithRemembered(context: Context, uri: Uri, mime: String, fileName: String?): Boolean {
        val category = classify(mime, fileName)
        val component = remembered(context, category) ?: return false
        val intent =
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                this.component = component
            }
        return try {
            context.grantUriPermission(
                component.packageName,
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            clear(context, category)
            false
        }
    }
}
