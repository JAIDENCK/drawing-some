package com.gridline.app.ui

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout

/**
 * Vertical list whose rows can be dragged by a handle. Call [startDrag] from the
 * handle's ACTION_DOWN; [onMove] reports every swap as (from, to).
 */
class ReorderList(context: Context) : LinearLayout(context) {
    var onMove: ((Int, Int) -> Unit)? = null
    var onDrop: (() -> Unit)? = null
    private var drag: View? = null
    private var lastY = 0f
    private val dp = resources.displayMetrics.density

    init {
        orientation = VERTICAL
    }

    fun startDrag(row: View, rawY: Float) {
        drag = row
        lastY = rawY
        row.elevation = 8 * dp
        row.alpha = 0.92f
        parent?.requestDisallowInterceptTouchEvent(true)
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean = drag != null

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val v = drag ?: return super.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                v.translationY += e.rawY - lastY
                lastY = e.rawY
                val idx = indexOfChild(v)
                if (v.translationY > 0 && idx < childCount - 1) {
                    val next = getChildAt(idx + 1)
                    if (v.translationY > next.height / 2f) {
                        removeViewAt(idx + 1)
                        addView(next, idx)
                        v.translationY -= next.height
                        onMove?.invoke(idx, idx + 1)
                    }
                } else if (v.translationY < 0 && idx > 0) {
                    val prev = getChildAt(idx - 1)
                    if (-v.translationY > prev.height / 2f) {
                        removeViewAt(idx - 1)
                        addView(prev, idx)
                        v.translationY += prev.height
                        onMove?.invoke(idx, idx - 1)
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                v.animate().translationY(0f).setDuration(120).withEndAction {
                    v.elevation = 0f
                    v.alpha = 1f
                }.start()
                drag = null
                parent?.requestDisallowInterceptTouchEvent(false)
                onDrop?.invoke()
            }
        }
        return true
    }
}
