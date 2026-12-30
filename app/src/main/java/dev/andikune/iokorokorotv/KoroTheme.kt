package dev.andikune.iokorokorotv

import android.graphics.Color
import android.view.View
import android.view.animation.DecelerateInterpolator

/** Shared visual system for the modern dark entertainment interface. */
object KoroTheme {
    val background = Color.rgb(10, 12, 18)
    val header = Color.rgb(15, 18, 27)
    val surface = Color.rgb(23, 27, 38)
    val surfaceRaised = Color.rgb(31, 36, 50)
    val surfaceSoft = Color.rgb(38, 43, 59)
    val accent = Color.rgb(139, 92, 246)
    val accentPressed = Color.rgb(109, 70, 205)
    val cyan = Color.rgb(56, 189, 248)
    val textPrimary = Color.rgb(248, 250, 252)
    val textSecondary = Color.rgb(165, 174, 191)
    val border = Color.rgb(52, 59, 77)
    val danger = Color.rgb(248, 113, 113)
}


/**
 * Lightweight platform animations. ViewPropertyAnimator is available from API 12,
 * so these transitions remain compatible with the application's API 14 minimum.
 */
object KoroMotion {
    private val easing = DecelerateInterpolator()

    fun animateIn(view: View, delayMs: Long = 0L, distancePx: Float = 14f, durationMs: Long = 280L) {
        view.alpha = 0f
        view.translationY = distancePx
        view.scaleX = 0.985f
        view.scaleY = 0.985f
        view.post {
            view.animate()
                .alpha(1f)
                .translationY(0f)
                .scaleX(1f)
                .scaleY(1f)
                .setStartDelay(delayMs)
                .setDuration(durationMs)
                .setInterpolator(easing)
                .start()
        }
    }

    fun animateFocus(view: View, hasFocus: Boolean, focusedScale: Float = 1.035f, durationMs: Long = 155L) {
        view.animate()
            .scaleX(if (hasFocus) focusedScale else 1f)
            .scaleY(if (hasFocus) focusedScale else 1f)
            .alpha(if (hasFocus) 1f else 0.96f)
            .setDuration(if (hasFocus) durationMs else durationMs + 35L)
            .setInterpolator(easing)
            .start()
    }

    fun bindFocus(view: View, focusedScale: Float = 1.035f, durationMs: Long = 155L) {
        view.setOnFocusChangeListener { target, hasFocus ->
            animateFocus(target, hasFocus, focusedScale, durationMs)
        }
    }

    fun bindPress(view: View, pressedScale: Float = 0.97f, focusedScale: Float = 1.035f) {
        view.setOnTouchListener { target, event ->
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> target.animate()
                    .scaleX(pressedScale).scaleY(pressedScale).alpha(0.88f)
                    .setDuration(90L).setInterpolator(easing).start()
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    // Restore focus styling after touch; focus may not change again.
                    animateFocus(target, target.isFocused, focusedScale, 130L)
                }
            }
            false
        }
    }

    fun reveal(view: View) {
        view.alpha = 0f
        view.animate().alpha(1f).setDuration(220L).setInterpolator(easing).start()
    }
}
