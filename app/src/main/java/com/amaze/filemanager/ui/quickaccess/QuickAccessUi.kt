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

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.format.Formatter
import android.view.View
import com.amaze.filemanager.R

data class QuickUiColors(
    val pageBackground: Int,
    val cardBackground: Int,
    val textPrimary: Int,
    val textSecondary: Int,
    val accent: Int,
    val danger: Int,
    val invalidIcon: Int,
    val permissionCardBackground: Int,
) {
    companion object {
        fun forTheme(dark: Boolean, primary: Int): QuickUiColors =
            if (dark) {
                QuickUiColors(
                    pageBackground = Color.parseColor("#101114"),
                    cardBackground = Color.parseColor("#1C1E24"),
                    textPrimary = Color.parseColor("#F2F3F5"),
                    textSecondary = Color.parseColor("#9AA0A6"),
                    accent = primary,
                    danger = Color.parseColor("#FF6B6B"),
                    invalidIcon = Color.parseColor("#4A4F57"),
                    permissionCardBackground = Color.parseColor("#33291A"),
                )
            } else {
                QuickUiColors(
                    pageBackground = Color.parseColor("#F4F5F8"),
                    cardBackground = Color.WHITE,
                    textPrimary = Color.parseColor("#1A1C1E"),
                    textSecondary = Color.parseColor("#6B7280"),
                    accent = primary,
                    danger = Color.parseColor("#D93036"),
                    invalidIcon = Color.parseColor("#B4B9C2"),
                    permissionCardBackground = Color.parseColor("#FFF4E2"),
                )
            }
    }
}

internal fun Context.dpToPx(dp: Float): Int =
    (dp * resources.displayMetrics.density + 0.5f).toInt()

internal fun View.dpToPxF(dp: Float): Float = dp * resources.displayMetrics.density

private fun blendWithWhite(color: Int, factor: Float): Int {
    val r = Color.red(color)
    val g = Color.green(color)
    val b = Color.blue(color)
    val nr = (r + (255 - r) * factor).toInt().coerceIn(0, 255)
    val ng = (g + (255 - g) * factor).toInt().coerceIn(0, 255)
    val nb = (b + (255 - b) * factor).toInt().coerceIn(0, 255)
    return Color.rgb(nr, ng, nb)
}

internal fun parseColorSafe(hex: String?, fallback: Int): Int =
    try {
        if (hex.isNullOrBlank()) fallback else Color.parseColor(hex)
    } catch (_: Exception) {
        fallback
    }

internal fun iconBackgroundDrawable(view: View, colorHex: String?, invalid: Boolean = false): GradientDrawable {
    val base =
        if (invalid) parseColorSafe("#B4B9C2", Color.parseColor("#B4B9C2"))
        else parseColorSafe(colorHex, Color.parseColor("#3B82F6"))
    val radius = view.dpToPxF(14f)
    val light = blendWithWhite(base, 0.16f)
    return GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(light, base)).apply {
        cornerRadius = radius
    }
}

internal fun pillBackgroundDrawable(view: View, color: Int): GradientDrawable =
    GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = view.dpToPxF(20f)
        setColor(color)
    }

internal fun formatQuickStats(context: Context, stats: QuickStats?): String =
    when {
        stats == null -> context.getString(R.string.quick_stats_loading)
        stats.error -> context.getString(R.string.quick_stats_unavailable)
        else ->
            context.getString(
                R.string.quick_stats_format,
                Formatter.formatShortFileSize(context, stats.bytes),
                stats.count,
            )
    }
