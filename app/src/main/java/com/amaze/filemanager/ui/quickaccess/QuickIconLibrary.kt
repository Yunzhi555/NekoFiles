/*
 * Copyright (C) 2014-2026 NekoFiles contributors.
 * This file is part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
 */
package com.amaze.filemanager.ui.quickaccess

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.util.LruCache
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/** A user-created icon stored only inside the app (never touches the shortcut folder itself). */
data class CustomQuickIcon(val id: String, val name: String)

/**
 * In-app icon library for folder shortcuts. Imported pictures or generated emoji/letter icons are
 * baked into rounded 192x192 PNG files under the app's private storage, so they are visible only
 * inside NekoFiles and can be freely removed without affecting the folders they point at.
 */
object QuickIconLibrary {
    const val KEY_PREFIX = "custom:"
    private const val PREFS = "neko_quick_icons"
    private const val KEY_LIST = "icons"
    private const val DIR_NAME = "neko_quick_icons"
    private const val SIZE = 192
    private const val CORNER = 44f

    private val cache = LruCache<String, Bitmap>(16)

    fun isCustomKey(key: String?): Boolean = key != null && key.startsWith(KEY_PREFIX)

    fun idOf(key: String?): String? =
        if (isCustomKey(key)) key!!.removePrefix(KEY_PREFIX).takeIf { it.isNotEmpty() } else null

    fun keyFor(id: String): String = KEY_PREFIX + id

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun dir(context: Context): File =
        File(context.applicationContext.filesDir, DIR_NAME).apply { mkdirs() }

    fun iconFile(context: Context, id: String): File = File(dir(context), "$id.png")

    fun list(context: Context): List<CustomQuickIcon> {
        val result = ArrayList<CustomQuickIcon>()
        val raw = prefs(context).getString(KEY_LIST, null) ?: return result
        try {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val id = obj.optString("id", "")
                if (id.isBlank()) continue
                if (!iconFile(context, id).isFile) continue
                result.add(CustomQuickIcon(id, obj.optString("name", "icon")))
            }
        } catch (_: Exception) {
            // corrupted index, start clean
        }
        return result
    }

    private fun save(context: Context, icons: List<CustomQuickIcon>) {
        val array = JSONArray()
        icons.forEach {
            array.put(JSONObject().put("id", it.id).put("name", it.name))
        }
        prefs(context).edit().putString(KEY_LIST, array.toString()).apply()
    }

    fun resolveBitmap(context: Context, key: String?): Bitmap? {
        val id = idOf(key) ?: return null
        cache.get(id)?.let { return it }
        val file = iconFile(context, id)
        if (!file.isFile) return null
        val bitmap =
            try {
                BitmapFactory.decodeFile(file.absolutePath)
            } catch (_: Exception) {
                null
            } ?: return null
        cache.put(id, bitmap)
        return bitmap
    }

    /** Decodes the picked picture, center-crops it to a square and stores it as a rounded icon. */
    fun importImage(context: Context, uri: Uri): CustomQuickIcon? {
        val bitmap = decodeSquare(context, uri) ?: return null
        return addBitmap(context, bitmap, context.getString(com.amaze.filemanager.R.string.quick_icon_imported_name))
    }

    /** Generates an icon from 1-2 characters / an emoji on a colored rounded background. */
    fun createFromText(context: Context, text: String, colorHex: String): CustomQuickIcon? {
        val label = text.trim()
        if (label.isEmpty()) return null
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val base = parseColorSafe(colorHex, Color.parseColor("#3B82F6"))
        val light = blend(base, 0.16f)
        val path = Path().apply { addRoundRect(RectF(0f, 0f, SIZE.toFloat(), SIZE.toFloat()), CORNER, CORNER, Path.Direction.CW) }
        val bgPaint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader =
                    LinearGradient(
                        0f,
                        0f,
                        SIZE.toFloat(),
                        SIZE.toFloat(),
                        light,
                        base,
                        Shader.TileMode.CLAMP,
                    )
            }
        canvas.drawPath(path, bgPaint)

        val chars = label.codePointCount(0, label.length)
        val textPaint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                typeface = Typeface.DEFAULT_BOLD
                textAlign = Paint.Align.CENTER
                textSize = when {
                    chars <= 1 -> SIZE * 0.50f
                    chars == 2 -> SIZE * 0.38f
                    else -> SIZE * 0.28f
                }
            }
        val shown =
            if (chars > 3) {
                val end = label.offsetByCodePoints(0, 3)
                label.substring(0, end)
            } else {
                label
            }
        val metrics = textPaint.fontMetrics
        val baseline = SIZE / 2f - (metrics.ascent + metrics.descent) / 2f
        canvas.drawText(shown, SIZE / 2f, baseline, textPaint)
        val name = if (chars > 2) shown else label
        return addBitmap(context, bitmap, name)
    }

    fun delete(context: Context, id: String): Boolean {
        cache.remove(id)
        val file = iconFile(context, id)
        val removed = if (file.exists()) file.delete() else true
        val icons = list(context).filter { it.id != id }
        save(context, icons)
        return removed
    }

    private fun addBitmap(context: Context, source: Bitmap, name: String): CustomQuickIcon? {
        return try {
            val rounded = roundCorners(source)
            val id = UUID.randomUUID().toString()
            val file = iconFile(context, id)
            FileOutputStream(file).use { out ->
                if (!rounded.compress(Bitmap.CompressFormat.PNG, 100, out)) return null
            }
            cache.put(id, rounded)
            val icons = list(context).toMutableList()
            icons.add(CustomQuickIcon(id, name))
            save(context, icons)
            CustomQuickIcon(id, name)
        } catch (_: Exception) {
            null
        }
    }

    private fun roundCorners(source: Bitmap): Bitmap {
        val output = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = shader }
        val path =
            Path().apply {
                addRoundRect(RectF(0f, 0f, SIZE.toFloat(), SIZE.toFloat()), CORNER, CORNER, Path.Direction.CW)
            }
        canvas.drawPath(path, paint)
        return output
    }

    private fun decodeSquare(context: Context, uri: Uri): Bitmap? {
        return try {
            val resolver = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= SIZE * 2 && bounds.outHeight / (sample * 2) >= SIZE * 2) {
                sample *= 2
            }
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) } ?: return null
            val side = minOf(decoded.width, decoded.height)
            val cropX = (decoded.width - side) / 2
            val cropY = (decoded.height - side) / 2
            val cropped = Bitmap.createBitmap(decoded, cropX, cropY, side, side)
            Bitmap.createScaledBitmap(cropped, SIZE, SIZE, true)
        } catch (_: Exception) {
            null
        }
    }

    private fun blend(color: Int, factor: Float): Int {
        val r = Color.red(color)
        val g = Color.green(color)
        val b = Color.blue(color)
        val nr = (r + (255 - r) * factor).toInt().coerceIn(0, 255)
        val ng = (g + (255 - g) * factor).toInt().coerceIn(0, 255)
        val nb = (b + (255 - b) * factor).toInt().coerceIn(0, 255)
        return Color.rgb(nr, ng, nb)
    }
}
