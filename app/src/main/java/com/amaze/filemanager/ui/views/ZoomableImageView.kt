package com.amaze.filemanager.ui.views

import android.content.Context
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import androidx.appcompat.widget.AppCompatImageView
import kotlin.math.min

/**
 * Lightweight zoomable image view used by the built-in image viewer.
 *
 * Supports pinch-to-zoom, double-tap zoom (and reset), and panning while zoomed in.
 */
class ZoomableImageView
@JvmOverloads
constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : AppCompatImageView(context, attrs, defStyleAttr) {

    private val matrix = Matrix()
    private val tmpRect = RectF()
    private var currentScale = 1f
    private val minScale = 1f
    private val maxScale = 6f
    private var lastX = 0f
    private var lastY = 0f
    private var rotationDegrees = 0

    var onSingleTap: (() -> Unit)? = null
    var onSwipeLeft: (() -> Unit)? = null
    var onSwipeRight: (() -> Unit)? = null

    private val scaleDetector =
        ScaleGestureDetector(
            context,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    val newScale = (currentScale * detector.scaleFactor).coerceIn(minScale, maxScale)
                    val applied = newScale / currentScale
                    if (applied == 1f) return true
                    currentScale = newScale
                    matrix.postScale(applied, applied, detector.focusX, detector.focusY)
                    constrainMatrix()
                    imageMatrix = matrix
                    return true
                }
            },
        )

    private val gestureDetector =
        GestureDetector(
            context,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDoubleTap(e: MotionEvent): Boolean {
                    if (currentScale > minScale * 1.2f) {
                        configureBaseMatrix()
                    } else {
                        val target = (minScale * 2.5f).coerceAtMost(maxScale)
                        val factor = target / currentScale
                        currentScale = target
                        matrix.postScale(factor, factor, e.x, e.y)
                        constrainMatrix()
                        imageMatrix = matrix
                    }
                    return true
                }

                override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                    onSingleTap?.invoke()
                    return true
                }

                override fun onDown(e: MotionEvent): Boolean = true

                override fun onFling(
                    e1: MotionEvent?,
                    e2: MotionEvent,
                    velocityX: Float,
                    velocityY: Float,
                ): Boolean {
                    if (e1 == null) return false
                    if (currentScale > 1.05f) return false
                    val dx = e2.x - e1.x
                    val dy = e2.y - e1.y
                    if (kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.5f &&
                        kotlin.math.abs(velocityX) > 420f
                    ) {
                        if (dx < 0) onSwipeLeft?.invoke() else onSwipeRight?.invoke()
                        return true
                    }
                    return false
                }
            },
        )

    init {
        scaleType = ScaleType.MATRIX
    }

    override fun setImageDrawable(drawable: Drawable?) {
        super.setImageDrawable(drawable)
        post { configureBaseMatrix() }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        configureBaseMatrix()
    }

    fun reset() {
        rotationDegrees = 0
        configureBaseMatrix()
    }

    fun rotateClockwise() {
        rotationDegrees = (rotationDegrees + 90) % 360
        configureBaseMatrix()
    }

    fun getRotationDegrees(): Int = rotationDegrees

    private fun configureBaseMatrix() {
        val d = drawable ?: return
        val dw = d.intrinsicWidth
        val dh = d.intrinsicHeight
        if (dw <= 0 || dh <= 0) return
        val vw = (width - paddingLeft - paddingRight).toFloat()
        val vh = (height - paddingTop - paddingBottom).toFloat()
        if (vw <= 0f || vh <= 0f) return
        val swapped = rotationDegrees % 180 != 0
        val rw = if (swapped) dh else dw
        val rh = if (swapped) dw else dh
        val scale = min(vw / rw, vh / rh)
        matrix.reset()
        matrix.postTranslate(-dw / 2f, -dh / 2f)
        matrix.postRotate(rotationDegrees.toFloat())
        matrix.postScale(scale, scale)
        matrix.postTranslate(paddingLeft + vw / 2f, paddingTop + vh / 2f)
        currentScale = 1f
        imageMatrix = matrix
    }

    private fun constrainMatrix() {
        val d = drawable ?: return
        tmpRect.set(0f, 0f, d.intrinsicWidth.toFloat(), d.intrinsicHeight.toFloat())
        matrix.mapRect(tmpRect)
        val vw = (width - paddingLeft - paddingRight).toFloat()
        val vh = (height - paddingTop - paddingBottom).toFloat()
        var dx = 0f
        var dy = 0f
        val leftBound = paddingLeft.toFloat()
        val topBound = paddingTop.toFloat()
        if (tmpRect.width() <= vw) {
            dx = leftBound + (vw - tmpRect.width()) / 2f - tmpRect.left
        } else if (tmpRect.left > leftBound) {
            dx = leftBound - tmpRect.left
        } else if (tmpRect.right < leftBound + vw) {
            dx = leftBound + vw - tmpRect.right
        }
        if (tmpRect.height() <= vh) {
            dy = topBound + (vh - tmpRect.height()) / 2f - tmpRect.top
        } else if (tmpRect.top > topBound) {
            dy = topBound - tmpRect.top
        } else if (tmpRect.bottom < topBound + vh) {
            dy = topBound + vh - tmpRect.bottom
        }
        if (dx != 0f || dy != 0f) matrix.postTranslate(dx, dy)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        gestureDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = event.x
                lastY = event.y
            }
            MotionEvent.ACTION_MOVE -> {
                if (!scaleDetector.isInProgress &&
                    event.pointerCount == 1 &&
                    currentScale > minScale + 0.01f
                ) {
                    val dx = event.x - lastX
                    val dy = event.y - lastY
                    matrix.postTranslate(dx, dy)
                    constrainMatrix()
                    imageMatrix = matrix
                }
                lastX = event.x
                lastY = event.y
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val index = event.actionIndex
                val newIndex = if (index == 0) 1 else 0
                if (newIndex < event.pointerCount) {
                    lastX = event.getX(newIndex)
                    lastY = event.getY(newIndex)
                }
            }
            else -> {}
        }
        return true
    }
}
