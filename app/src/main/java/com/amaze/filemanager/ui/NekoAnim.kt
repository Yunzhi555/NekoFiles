/*
 * Copyright (C) 2014-2026 NekoFiles contributors.
 * This file is part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
 */
package com.amaze.filemanager.ui

import android.view.View
import android.view.animation.DecelerateInterpolator

/** Lightweight, consistent motion helpers used across the NekoFiles UI. */
object NekoAnim {
    private const val DURATION_IN = 240L
    private const val DURATION_OUT = 170L

    @JvmStatic
    fun slideIn(view: View?) {
        if (view == null) return
        if (view.visibility == View.VISIBLE && view.alpha > 0.9f && view.translationY == 0f) return
        view.animate().cancel()
        val offset = 28f * view.resources.displayMetrics.density
        view.visibility = View.VISIBLE
        view.alpha = 0f
        view.translationY = offset
        view.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(DURATION_IN)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    @JvmStatic
    fun slideOut(view: View?) {
        if (view == null || view.visibility != View.VISIBLE) return
        view.animate().cancel()
        val offset = 24f * view.resources.displayMetrics.density
        view.animate()
            .alpha(0f)
            .translationY(offset)
            .setDuration(DURATION_OUT)
            .withEndAction {
                view.visibility = View.GONE
                view.alpha = 1f
                view.translationY = 0f
            }
            .start()
    }

    @JvmStatic
    fun fadeIn(view: View?) {
        if (view == null) return
        view.animate().cancel()
        val offset = 10f * view.resources.displayMetrics.density
        view.visibility = View.VISIBLE
        view.alpha = 0f
        view.translationY = -offset
        view.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(DURATION_IN)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    @JvmStatic
    fun fadeOut(view: View?) {
        if (view == null || view.visibility != View.VISIBLE) return
        view.animate().cancel()
        view.animate()
            .alpha(0f)
            .translationY(-8f * view.resources.displayMetrics.density)
            .setDuration(DURATION_OUT)
            .withEndAction {
                view.visibility = View.GONE
                view.alpha = 1f
                view.translationY = 0f
            }
            .start()
    }

    @JvmStatic
    fun popIn(view: View?) {
        if (view == null) return
        view.animate().cancel()
        view.visibility = View.VISIBLE
        view.alpha = 0f
        view.scaleX = 0.94f
        view.scaleY = 0.94f
        view.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(DURATION_IN)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    /** Pop-in with a per-index delay for staggered card entrances. */
    @JvmStatic
    fun stagger(view: View?, index: Int) {
        if (view == null) return
        if (index > 0) {
            view.postDelayed({ popIn(view) }, 55L * index.coerceAtMost(8))
        } else {
            popIn(view)
        }
    }
}
