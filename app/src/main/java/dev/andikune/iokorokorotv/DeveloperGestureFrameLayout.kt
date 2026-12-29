package dev.andikune.iokorokorotv

import android.content.Context
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.FrameLayout
import kotlin.math.abs

/**
 * Two-finger zoom is opt-in. Normal one-finger input and D-pad events are
 * passed through unchanged. A pinch cancels the pending child touch sequence.
 */
class DeveloperGestureFrameLayout(
    context: Context,
    private val onScaleChanged: (Float) -> Unit
) : FrameLayout(context) {
    private var gestureEnabled = false
    private var currentScale = 1f
    private var cancelledChildGesture = false

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean =
                gestureEnabled && childCount > 0

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                if (!gestureEnabled) return false
                val next = (currentScale * detector.scaleFactor)
                    .coerceIn(ResponsiveUi.MIN_SCALE, ResponsiveUi.MAX_SCALE)
                if (abs(next - currentScale) >= 0.002f) {
                    currentScale = next
                    applyScale()
                }
                return true
            }

            override fun onScaleEnd(detector: ScaleGestureDetector) {
                onScaleChanged(currentScale)
            }
        }
    )

    init {
        clipChildren = false
        clipToPadding = false
        isFocusable = false
        isFocusableInTouchMode = false
    }

    fun setGestureEnabled(enabled: Boolean) {
        gestureEnabled = enabled
    }

    fun setScaleFactor(scale: Float) {
        currentScale = ResponsiveUi.normalizeScale(scale)
        applyScale()
    }

    private fun applyScale() {
        val child = getChildAt(0) ?: return
        child.pivotX = width / 2f
        child.pivotY = height / 2f
        child.scaleX = currentScale
        child.scaleY = currentScale
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        applyScale()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (gestureEnabled) {
            scaleDetector.onTouchEvent(event)
            if (scaleDetector.isInProgress) {
                if (!cancelledChildGesture) {
                    val cancel = MotionEvent.obtain(event)
                    cancel.action = MotionEvent.ACTION_CANCEL
                    super.dispatchTouchEvent(cancel)
                    cancel.recycle()
                    cancelledChildGesture = true
                }
                return true
            }
            if (cancelledChildGesture) {
                if (event.actionMasked == MotionEvent.ACTION_UP ||
                    event.actionMasked == MotionEvent.ACTION_CANCEL
                ) {
                    cancelledChildGesture = false
                }
                return true
            }
        }
        return super.dispatchTouchEvent(event)
    }
}
