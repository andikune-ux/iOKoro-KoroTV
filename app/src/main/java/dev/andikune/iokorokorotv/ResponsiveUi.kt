package dev.andikune.iokorokorotv

import android.app.Activity
import android.content.res.Configuration
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Central responsive layout engine for phone and Android TV.
 * Metrics are derived from the current usable window in dp, not device model
 * or pixel resolution. Phone touch targets stay accessible while spacing,
 * typography and media geometry adapt independently.
 */
class ResponsiveUi(activity: Activity) {
    private val configuration = activity.resources.configuration
    private val density = activity.resources.displayMetrics.density

    val widthDp: Int = configuration.screenWidthDp.takeIf { it > 0 }
        ?: (activity.resources.displayMetrics.widthPixels / density).roundToInt()

    val heightDp: Int = configuration.screenHeightDp.takeIf { it > 0 }
        ?: (activity.resources.displayMetrics.heightPixels / density).roundToInt()

    val smallestWidthDp: Int = configuration.smallestScreenWidthDp.takeIf { it > 0 }
        ?: min(widthDp, heightDp)

    val isTelevision: Boolean =
        (configuration.uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION ||
            activity.packageManager.hasSystemFeature("android.software.leanback")

    val isCompactPhone: Boolean = !isTelevision && (smallestWidthDp < 600 || widthDp < 600)
    val isNarrowPhone: Boolean = isCompactPhone && widthDp < 380
    val isShortWindow: Boolean = heightDp < 390

    val scale: Float = calculateScale(widthDp, heightDp, isTelevision)
    val spacingScale: Float = (scale * if (isShortWindow) 0.88f else 0.96f)
        .coerceIn(if (isTelevision) 0.90f else 0.72f, if (isTelevision) 1.18f else 0.96f)
    val typographyScale: Float = (scale * if (isNarrowPhone) 0.96f else 1f)
        .coerceIn(if (isTelevision) 0.90f else 0.82f, if (isTelevision) 1.18f else 0.98f)

    fun dp(value: Int): Int = (value * scale).roundToInt().coerceAtLeast(1)
    fun gap(value: Int): Int = (value * spacingScale).roundToInt().coerceAtLeast(1)
    fun sp(value: Float): Float = (value * typographyScale).coerceAtLeast(if (isCompactPhone) 10f else 11f)
    fun touchHeight(value: Int = 48): Int =
        dp(value).coerceAtLeast(if (isTelevision) 52 else 48)

    fun px(valueDp: Int): Int = (valueDp * density).roundToInt().coerceAtLeast(1)

    /** 16:9 player viewport width is 42% of the compact dock width. */
    val compactPlayerVideoHeight: Int = if (isCompactPhone) calculateCompactPlayerVideoHeight(widthDp) else 0

    /** Reserves enough height for both the video viewport and its control row. */
    val compactPlayerDockHeight: Int = if (isCompactPhone) {
        calculateCompactPlayerDockHeight(compactPlayerVideoHeight, dp(8))
    } else 0

    val playerWeight: Float = if (isTelevision) 0.90f else 0.92f
    val contentWeight: Float = if (isTelevision) 1.10f else 1.08f
    val focusScale: Float = if (isTelevision) 1.055f else 1.025f
    val focusDurationMs: Long = if (isTelevision) 170L else 145L
    val entranceDurationMs: Long = if (isTelevision) 300L else 240L

    companion object {
        internal fun calculateCompactPlayerVideoHeight(widthDp: Int): Int =
            ceil((widthDp - 16).coerceAtLeast(1) * 0.42f * 9f / 16f).toInt().coerceAtLeast(56)

        internal fun calculateCompactPlayerDockHeight(videoHeightDp: Int, verticalInsetDp: Int = 8): Int =
            max(88, videoHeightDp + verticalInsetDp).coerceAtMost(132)

        internal fun calculateScale(widthDp: Int, heightDp: Int, isTelevision: Boolean): Float {
            val safeWidth = widthDp.coerceAtLeast(1)
            val safeHeight = heightDp.coerceAtLeast(1)
            val widthScale = safeWidth / if (isTelevision) 1280f else 720f
            val heightScale = safeHeight / if (isTelevision) 720f else 400f
            val fitScale = min(widthScale, heightScale)
            return if (isTelevision) fitScale.coerceIn(0.90f, 1.18f)
            else fitScale.coerceIn(0.78f, 0.98f)
        }
    }
}
