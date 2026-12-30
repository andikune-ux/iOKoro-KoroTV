package dev.andikune.iokorokorotv

import android.app.Activity
import android.content.res.Configuration
import kotlin.math.roundToInt

/**
 * Satu baseline UI TV untuk semua perangkat.
 * Semua ukuran komponen menggunakan kanvas 16:9 yang sama; ukuran layar hanya
 * menentukan faktor fit kanvas, sedangkan pinch zoom menjadi faktor tambahan.
 */
class ResponsiveUi(activity: Activity, userScale: Float = DEFAULT_SCALE) {
    private val density = activity.resources.displayMetrics.density

    val widthDp: Int = TV_CANVAS_WIDTH_DP
    val heightDp: Int = TV_CANVAS_HEIGHT_DP
    val smallestWidthDp: Int = minOf(widthDp, heightDp)

    val isTelevision: Boolean =
        (activity.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION ||
            activity.packageManager.hasSystemFeature("android.software.leanback")

    // Tidak ada layout ringkas khusus HP. HP dan TV memakai komposisi yang sama.
    val isCompactPhone: Boolean = false
    val isNarrowPhone: Boolean = false
    val isShortWindow: Boolean = false

    val scale: Float = normalizeScale(userScale)
    val spacingScale: Float = scale
    val typographyScale: Float = scale

    fun dp(value: Int): Int = (value * density * scale).roundToInt().coerceAtLeast(1)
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
        // 960 x 540 dp adalah kanvas TV 16:9 untuk acuan desain 1920 x 1080.
        const val TV_CANVAS_WIDTH_DP = 960
        const val TV_CANVAS_HEIGHT_DP = 540

        const val DEFAULT_SCALE = 1.0f
        const val MIN_SCALE = 0.75f
        const val MAX_SCALE = 1.35f
        const val SCALE_STEP = 0.05f
        const val TV_PLAYER_WEIGHT = 0.45f
        const val TV_CONTENT_WEIGHT = 0.55f

        fun normalizeScale(value: Float): Float =
            (value.takeIf { it.isFinite() } ?: DEFAULT_SCALE).coerceIn(MIN_SCALE, MAX_SCALE)

        /** Faktor fit agar seluruh kanvas terlihat tanpa terpotong. */
        fun calculateFitScale(
            viewportWidthPx: Int,
            viewportHeightPx: Int,
            canvasWidthPx: Int,
            canvasHeightPx: Int
        ): Float {
            if (viewportWidthPx <= 0 || viewportHeightPx <= 0 ||
                canvasWidthPx <= 0 || canvasHeightPx <= 0
            ) return 1f
            return minOf(
                viewportWidthPx.toFloat() / canvasWidthPx,
                viewportHeightPx.toFloat() / canvasHeightPx
            )
        }

        // Dipertahankan untuk kompatibilitas pemanggil lama; ukuran perangkat
        // tidak lagi menghasilkan skala layout khusus HP.
        internal fun calculateScale(widthDp: Int, heightDp: Int, isTelevision: Boolean): Float =
            DEFAULT_SCALE
    }
}
