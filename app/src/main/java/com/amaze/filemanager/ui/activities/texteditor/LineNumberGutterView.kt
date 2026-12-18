/*
 * Copyright (C) 2014-2026 NekoFiles contributors.
 * This file is part of NekoFiles (based on Amaze File Manager), GPL-3.0-or-later.
 */
package com.amaze.filemanager.ui.activities.texteditor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Editable
import android.text.TextWatcher
import android.util.AttributeSet
import android.view.View
import android.widget.EditText
import android.widget.ScrollView
import kotlin.math.max

/**
 * Line-number gutter drawn next to the editor. Lines of wrapped text share the logical line number
 * of their first visual line, matching how editors display soft-wrapped code.
 */
class LineNumberGutterView
@JvmOverloads
constructor(context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0) :
    View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private var editText: EditText? = null
    private var scrollView: ScrollView? = null

    private val numberPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.MONOSPACE
            textAlign = Paint.Align.RIGHT
            textSize = 12f * resources.displayMetrics.scaledDensity
        }
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 1f }

    private var lastWidth = -1

    fun setColors(background: Int, numberColor: Int, dividerColor: Int) {
        backgroundPaint.color = background
        numberPaint.color = numberColor
        dividerPaint.color = dividerColor
        invalidate()
    }

    fun bind(edit: EditText, scroller: ScrollView) {
        editText = edit
        scrollView = scroller
        edit.addTextChangedListener(
            object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit

                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit

                override fun afterTextChanged(s: Editable?) {
                    updateWidth(s?.length ?: 0, s)
                    invalidate()
                }
            },
        )
        edit.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> invalidate() }
        scroller.viewTreeObserver.addOnScrollChangedListener { invalidate() }
        updateWidth(edit.text?.length ?: 0, edit.text)
        post { invalidate() }
    }

    /** Call when text is replaced programmatically or line wrapping changes. */
    fun refresh() {
        updateWidth(editText?.text?.length ?: 0, editText?.text)
        invalidate()
    }

    private fun updateWidth(length: Int, text: CharSequence?) {
        val lines = max(1, countLines(text))
        val digits = max(2, lines.toString().length)
        val charWidth = numberPaint.measureText("0")
        val desired = (digits * charWidth + 16f * density).toInt()
        if (desired != lastWidth) {
            lastWidth = desired
            val params = layoutParams
            if (params != null && params.width != desired) {
                params.width = desired
                layoutParams = params
            }
        }
    }

    private fun countLines(text: CharSequence?): Int {
        if (text == null) return 1
        var count = 1
        for (i in 0 until text.length) {
            if (text[i] == '\n') count++
        }
        return count
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        canvas.drawRect(0f, 0f, w, h, backgroundPaint)
        canvas.drawLine(w - 0.5f, 0f, w - 0.5f, h, dividerPaint)

        val edit = editText ?: return
        val layout = edit.layout ?: return
        val text = edit.text ?: return
        val scrollY = scrollView?.scrollY ?: 0
        val topOffset = edit.top + edit.totalPaddingTop
        val lineHeight = edit.lineHeight
        val right = w - 7f * density

        var logical = 0
        for (i in 0 until layout.lineCount) {
            val lineStart = layout.getLineStart(i)
            val isNewLine = i == 0 || (lineStart > 0 && lineStart - 1 < text.length && text[lineStart - 1] == '\n')
            if (isNewLine) logical++
            if (!isNewLine) continue
            val baseline = topOffset + layout.getLineBaseline(i) - scrollY
            if (baseline < -lineHeight || baseline > height + lineHeight) continue
            canvas.drawText(logical.toString(), right, baseline.toFloat(), numberPaint)
        }
    }

    @Suppress("unused")
    private fun defaultColors() = Triple(Color.TRANSPARENT, Color.GRAY, Color.LTGRAY)
}
