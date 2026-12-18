/*
 * Copyright (C) 2014-2026 NekoFiles contributors.
 * This file is part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
 */
package com.amaze.filemanager.ui.views

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator

/** Viewfinder overlay for the QR scanner: corner brackets plus a soft animated scan line. */
class QrFinderView
@JvmOverloads
constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {
    private val density = resources.displayMetrics.density
    private var scanProgress = 0f

    private val cornerPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 4f * density
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

    private val borderPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x55FFFFFF
            style = Paint.Style.STROKE
            strokeWidth = 1f * density
        }

    private val linePaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f * density
            strokeCap = Paint.Cap.ROUND
        }

    private val glowPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }

    private val animator =
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 2200
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.RESTART
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener {
                scanProgress = it.animatedValue as Float
                invalidate()
            }
        }

    private val frame = RectF()

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!animator.isStarted) animator.start()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val inset = 6f * density
        val size = minOf(width, height).toFloat() - inset * 2
        val left = (width - size) / 2f
        val top = (height - size) / 2f
        frame.set(left, top, left + size, top + size)

        val radius = 18f * density
        canvas.drawRoundRect(frame, radius, radius, borderPaint)

        val arm = 30f * density
        val r = 18f * density
        // Top-left
        canvas.drawLine(left, top + arm, left, top + r, cornerPaint)
        canvas.drawArc(RectF(left, top, left + r * 2, top + r * 2), 180f, 90f, false, cornerPaint)
        canvas.drawLine(left + r, top, left + arm, top, cornerPaint)
        // Top-right
        canvas.drawLine(left + size - arm, top, left + size - r, top, cornerPaint)
        canvas.drawArc(RectF(left + size - r * 2, top, left + size, top + r * 2), 270f, 90f, false, cornerPaint)
        canvas.drawLine(left + size, top + r, left + size, top + arm, cornerPaint)
        // Bottom-right
        canvas.drawLine(left + size, top + size - arm, left + size, top + size - r, cornerPaint)
        canvas.drawArc(RectF(left + size - r * 2, top + size - r * 2, left + size, top + size), 0f, 90f, false, cornerPaint)
        canvas.drawLine(left + size - r, top + size, left + size - arm, top + size, cornerPaint)
        // Bottom-left
        canvas.drawLine(left + arm, top + size, left + r, top + size, cornerPaint)
        canvas.drawArc(RectF(left, top + size - r * 2, left + r * 2, top + size), 90f, 90f, false, cornerPaint)
        canvas.drawLine(left, top + size - r, left, top + size - arm, cornerPaint)

        val travelStart = top + 22f * density
        val travelEnd = top + size - 22f * density
        val y = travelStart + (travelEnd - travelStart) * scanProgress
        val lineLeft = left + 18f * density
        val lineRight = left + size - 18f * density
        linePaint.shader =
            LinearGradient(
                lineLeft,
                0f,
                lineRight,
                0f,
                intArrayOf(0x00FF7A59, 0xFFFF7A59.toInt(), 0xFFF0508A.toInt(), 0x00F0508A),
                floatArrayOf(0f, 0.35f, 0.65f, 1f),
                Shader.TileMode.CLAMP,
            )
        canvas.drawLine(lineLeft, y, lineRight, y, linePaint)
        glowPaint.shader =
            LinearGradient(
                0f,
                y - 26f * density,
                0f,
                y,
                intArrayOf(0x00FF7A59, 0x33FF7A59),
                null,
                Shader.TileMode.CLAMP,
            )
        canvas.drawRect(lineLeft, y - 26f * density, lineRight, y, glowPaint)
    }
}
