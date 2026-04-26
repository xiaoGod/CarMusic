package com.xiao.cardmusic.ui

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout

class DesignCanvasLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {
    private val designWidthDp = 1280
    private val designHeightDp = 1606
    private var designWidth = 1280
    private var designHeight = 1606
    private var scale = 1f
    private var offsetX = 0f
    private var offsetY = 0f

    init {
        clipChildren = false
        clipToPadding = false
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val measuredWidth = MeasureSpec.getSize(widthMeasureSpec)
        val measuredHeight = MeasureSpec.getSize(heightMeasureSpec)
        val density = resources.displayMetrics.density
        designWidth = (designWidthDp * density).toInt()
        designHeight = (designHeightDp * density).toInt()
        scale = minOf(measuredWidth / designWidth.toFloat(), measuredHeight / designHeight.toFloat())
        offsetX = (measuredWidth - designWidth * scale) / 2f
        offsetY = (measuredHeight - designHeight * scale) / 2f

        val childWidthSpec = MeasureSpec.makeMeasureSpec(designWidth, MeasureSpec.EXACTLY)
        val childHeightSpec = MeasureSpec.makeMeasureSpec(designHeight, MeasureSpec.EXACTLY)
        for (index in 0 until childCount) {
            getChildAt(index).measure(childWidthSpec, childHeightSpec)
        }
        setMeasuredDimension(measuredWidth, measuredHeight)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        for (index in 0 until childCount) {
            getChildAt(index).layout(0, 0, designWidth, designHeight)
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        canvas.save()
        canvas.translate(offsetX, offsetY)
        canvas.scale(scale, scale)
        super.dispatchDraw(canvas)
        canvas.restore()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val transformed = MotionEvent.obtain(event)
        transformed.offsetLocation(-offsetX, -offsetY)
        transformed.setLocation(transformed.x / scale, transformed.y / scale)
        val handled = super.dispatchTouchEvent(transformed)
        transformed.recycle()
        return handled
    }

    override fun drawChild(canvas: Canvas, child: View, drawingTime: Long): Boolean {
        return super.drawChild(canvas, child, drawingTime)
    }
}
