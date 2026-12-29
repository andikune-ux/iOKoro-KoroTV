package dev.andikune.iokorokorotv

import android.app.Activity
import android.content.res.Configuration
import kotlin.math.roundToInt

/**
 * Uses one TV-sized UI baseline on every form factor.
 * The developer-mode zoom is a user-controlled multiplier, never an automatic
 * phone-specific compact layout.
 */
class ResponsiveUi(activity: Activity, userScale: Float = DEFAULT_SCALE) {
    private val configuration = activity.resources.configuration
    private val density = activity.resources.displayMetrics.density

    val widthDp: Int = configuration.screenWidthDp.takeIf { it > 0 }
        ?: (activity.resources.displayMetrics.widthPixels / density).roundToInt()

    val heightDp: Int = configuration.screenHeightDp.takeIf { it > 0 }
        ?: (activity.resources.displayMetrics.heightPixels / density).roundToInt()

    val smallestWidthDp: Int = configuration.smallestScreenWidthDp.takeIf { it > 0 }
        ?: minOf(widthDp, heightDp)

    val isTelevision: Boolean =
        (configuration.uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION ||
            activity.packageManager.hasSystemFeature("android.software.leanback")

    // All devices use the TV layout; no automatic compact-phone rearrangement.
    val isCompactPhone: Boolean = false
    val isNarrowPhone: Boolean = false
    val isShortWindow: Boolean = false

    val scale: Float = normalizeScale(userScale)
    val spacingScale: Float = scale
    val typographyScale: Float = scale

    fun dp(value: Int): Int = (value * scale).roundToInt().coerceAtLeast(1)
    fun gap(value: Int): Int = (value * spacingScale).roundToInt().coerceAtLeast(1)
    fun sp(value: Float): Float = (value * typographyScale).coerceAtLeast(8f)
    fun touchHeight(value: Int = 48): Int = dp(value.coerceAtLeast(52))

    fun px(valueDp: Int): Int = (valueDp * density).roundToInt().coerceAtLeast(1)

    val compactPlayerVideoHeight: Int = 0
    val compactPlayerDockHeight: Int = 0

    val playerWeight: Float = TV_PLAYER_WEIGHT
    val contentWeight: Float = TV_CONTENT_WEIGHT
    val focusScale: Float = 1.055f
    val focusDurationMs: Long = 170L
    val entranceDurationMs: Long = 300L

    companion object {
        const val DEFAULT_SCALE = 1.0f
        const val MIN_SCALE = 0.75f
        const val MAX_SCALE = 1.35f
        const val SCALE_STEP = 0.05f
        const val TV_PLAYER_WEIGHT = 0.90f
        const val TV_CONTENT_WEIGHT = 1.10f

        fun normalizeScale(value: Float): Float =
            (value.takeIf { it.isFinite() } ?: DEFAULT_SCALE).coerceIn(MIN_SCALE, MAX_SCALE)

        internal fun calculateScale(widthDp: Int, heightDp: Int, isTelevision: Boolean): Float =
            DEFAULT_SCALE
    }
}
