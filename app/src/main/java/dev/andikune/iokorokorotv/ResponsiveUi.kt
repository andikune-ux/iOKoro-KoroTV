package dev.andikune.iokorokorotv

import android.app.Activity
import android.content.res.Configuration
import kotlin.math.roundToInt

/**
 * Shared responsive sizing for TV screens and phones running in landscape.
 * All values are Android dp/sp design units, scaled from a 960dp reference width.
 */
class ResponsiveUi(activity: Activity) {
    val widthDp: Int = activity.resources.configuration.screenWidthDp
        .takeIf { it > 0 }
        ?: (activity.resources.displayMetrics.widthPixels / activity.resources.displayMetrics.density).roundToInt()

    val isTelevision: Boolean =
        (activity.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK) ==
            Configuration.UI_MODE_TYPE_TELEVISION

    val heightDp: Int = activity.resources.configuration.screenHeightDp
        .takeIf { it > 0 }
        ?: (activity.resources.displayMetrics.heightPixels / activity.resources.displayMetrics.density).roundToInt()

    val isCompactPhone: Boolean = !isTelevision && widthDp < 760

    // Phones use a denser layout; TVs retain larger typography and focus targets.
    val scale: Float = if (isTelevision) {
        (widthDp / 960f).coerceIn(1f, 1.22f)
    } else {
        (widthDp / 960f).coerceIn(0.68f, 0.94f)
    }

    fun dp(value: Int): Int = (value * scale).roundToInt().coerceAtLeast(1)

    fun sp(value: Float): Float = (value * scale).coerceAtLeast(11f)

    /** Keeps interactive controls comfortably tappable on phones and focusable on TV. */
    fun touchHeight(value: Int = 48): Int = dp(value).coerceAtLeast(48)

    /** Avoids excessively wide text rows on very large televisions. */
    val contentWidthDp: Int = widthDp.coerceAtMost(1280)
}
