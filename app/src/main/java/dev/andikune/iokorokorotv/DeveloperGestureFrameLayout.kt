package dev.andikune.iokorokorotv

import android.content.Context
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.FrameLayout
import kotlin.math.abs

/**
 * Host untuk kanvas TV tetap. Kanvas selalu di-fit ke viewport terlebih dahulu,
 * lalu faktor pinch zoom diterapkan di atas faktor fit tersebut.
 * Input satu jari dan D-pad tetap diteruskan ke komponen seperti biasa.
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
        val childWidth = child.width.takeIf { it > 0 } ?: child.measuredWidth
        val childHeight = child.height.takeIf { it > 0 } ?: child.measuredHeight
        if (width <= 0 || height <= 0 || childWidth <= 0 || childHeight <= 0) return

        val fitScale = ResponsiveUi.calculateFitScale(width, height, childWidth, childHeight)
        child.pivotX = childWidth / 2f
        child.pivotY = childHeight / 2f
        child.scaleX = fitScale * currentScale
        child.scaleY = fitScale * currentScale
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        applyScale()
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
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
