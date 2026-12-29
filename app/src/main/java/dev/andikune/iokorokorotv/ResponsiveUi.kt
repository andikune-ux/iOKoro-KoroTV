package dev.andikune.iokorokorotv

import android.app.Activity
import android.content.res.Configuration
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Shared responsive metrics for landscape phones and Android TV.
 * Width and available height both influence spacing and typography so controls
 * remain usable without letting short phone screens inherit TV-sized elements.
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

    // A phone remains a phone in landscape even when its width exceeds 760dp.
    val isCompactPhone: Boolean = !isTelevision && (smallestWidthDp < 600 || widthDp < 600)

    val scale: Float = calculateScale(widthDp, heightDp, isTelevision)
    val spacingScale: Float = (scale * if (heightDp < 420) 0.96f else 1f)
        .coerceIn(if (isTelevision) 0.90f else 0.76f, if (isTelevision) 1.18f else 0.96f)

    fun dp(value: Int): Int = (value * scale).roundToInt().coerceAtLeast(1)

    fun gap(value: Int): Int = (value * spacingScale).roundToInt().coerceAtLeast(1)

    fun sp(value: Float): Float = (value * scale).coerceAtLeast(if (isCompactPhone) 10f else 11f)

    /** Preserve comfortable phone touch targets and larger TV remote targets. */
    fun touchHeight(value: Int = 48): Int =
        dp(value).coerceAtLeast(if (isTelevision) 52 else 48)

    /** Convert design dp to pixels for View translation/animation properties. */
    fun px(valueDp: Int): Int = (valueDp * density).roundToInt().coerceAtLeast(1)

    val playerWeight: Float = if (isTelevision) 0.90f else 0.92f
    val contentWeight: Float = if (isTelevision) 1.10f else 1.08f
    val focusScale: Float = if (isTelevision) 1.055f else 1.025f
    val focusDurationMs: Long = if (isTelevision) 170L else 145L
    val entranceDurationMs: Long = if (isTelevision) 300L else 240L

    companion object {
        internal fun calculateScale(widthDp: Int, heightDp: Int, isTelevision: Boolean): Float {
            val widthScale = widthDp.coerceAtLeast(1) / 960f
            val heightScale = heightDp.coerceAtLeast(1) / 540f
            val combined = widthScale * 0.72f + heightScale * 0.28f
            return if (isTelevision) combined.coerceIn(0.90f, 1.18f)
            else combined.coerceIn(0.78f, 0.96f)
        }
    }
}
