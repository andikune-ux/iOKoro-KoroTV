package dev.andikune.iokorokorotv

import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.animation.ValueAnimator
import android.view.animation.DecelerateInterpolator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Full-screen celebration shown once after a karaoke video completes.
 * The next button itself fills from left to right during the seven-second delay.
 */
class KaraokeCelebrationDialog(
    context: Context,
    private val score: Int,
    private val message: String,
    private val onRestart: () -> Unit,
    private val onNext: () -> Unit
) {
    private val dialog = Dialog(context)
    private val handler = Handler(Looper.getMainLooper())
    private var fillAnimator: ValueAnimator? = null
    private var celebrationView: CelebrationEffectView? = null
    private var soundTrack: AudioTrack? = null
    private var dismissed = false

    fun show() {
        val context = dialog.context
        val root = FrameLayout(context).apply {
            setBackgroundDrawable(GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(8, 13, 30), Color.rgb(28, 18, 55), Color.rgb(10, 22, 42))
            ))
            isFocusable = true
            isFocusableInTouchMode = true
        }
        val effects = CelebrationEffectView(context)
        celebrationView = effects
        root.addView(effects, FrameLayout.LayoutParams(-1, -1))

        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(context, 24), dp(context, 24), dp(context, 24), dp(context, 24))
        }
        val contentParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        root.addView(content, contentParams)

        val sparkle = TextView(context).apply {
            text = "✦  ✨  ✦"
            textSize = 28f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(255, 218, 120))
        }
        content.addView(sparkle, LinearLayout.LayoutParams(-1, dp(context, 48)))

        val title = TextView(context).apply {
            text = "PENAMPILAN SELESAI!"
            textSize = if (context.resources.configuration.smallestScreenWidthDp >= 600) 25f else 19f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) setLetterSpacing(0.06f)
        }
        content.addView(title, LinearLayout.LayoutParams(-1, -2))

        val praise = TextView(context).apply {
            text = message
            textSize = if (context.resources.configuration.smallestScreenWidthDp >= 600) 30f else 24f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(255, 218, 120))
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            setPadding(0, dp(context, 18), 0, dp(context, 10))
        }
        content.addView(praise, LinearLayout.LayoutParams(-1, -2))

        val scoreBackground = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.rgb(51, 42, 91), Color.rgb(32, 48, 79))
        )
        scoreBackground.cornerRadius = dp(context, 24).toFloat()
        scoreBackground.setStroke(dp(context, 1), Color.rgb(125, 111, 194))

        val scorePanel = LinearLayout(context)
        scorePanel.orientation = LinearLayout.VERTICAL
        scorePanel.gravity = Gravity.CENTER
        scorePanel.setPadding(dp(context, 30), dp(context, 16), dp(context, 30), dp(context, 16))
        scorePanel.setBackgroundDrawable(scoreBackground)

        val scoreCaption = TextView(context).apply {
            text = "SKOR PENAMPILAN"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(205, 202, 230))
            typeface = Typeface.DEFAULT_BOLD
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) setLetterSpacing(0.12f)
        }
        scorePanel.addView(scoreCaption)

        val scoreValue = TextView(context).apply {
            text = score.toString()
            textSize = if (context.resources.configuration.smallestScreenWidthDp >= 600) 66f else 54f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            setShadowLayer(18f, 0f, 3f, Color.rgb(104, 91, 235))
        }
        scorePanel.addView(scoreValue, LinearLayout.LayoutParams(-1, -2))

        val scoreUnit = TextView(context).apply {
            text = "POIN"
            textSize = 11f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(255, 218, 120))
            typeface = Typeface.DEFAULT_BOLD
        }
        scorePanel.addView(scoreUnit)
        val scoreParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(context, 12); bottomMargin = dp(context, 24) }
        content.addView(scorePanel, scoreParams)

        val actions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val restart = TextView(context).apply {
            text = "MULAI ULANG"
            textSize = if (context.resources.configuration.smallestScreenWidthDp >= 600) 16f else 12f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
            setPadding(dp(context, 8), 0, dp(context, 8), 0)
            setBackgroundDrawable(GradientDrawable().apply {
                setColor(Color.rgb(57, 64, 88))
                cornerRadius = dp(context, 14).toFloat()
                setStroke(dp(context, 1), Color.rgb(113, 124, 158))
            })
            setOnClickListener {
                dismiss()
                onRestart()
            }
        }
        val next = TimedFillButton(context).apply {
            label = "PUTAR BERIKUTNYA"
            textSizePx = sp(context, if (context.resources.configuration.smallestScreenWidthDp >= 600) 16f else 12f)
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
            contentDescription = "Putar Berikutnya"
            setOnClickListener {
                if (!dismissed) {
                    dismiss()
                    onNext()
                }
            }
        }
        val actionHeight = dp(context, if (context.resources.configuration.smallestScreenWidthDp >= 600) 58 else 52)
        actions.addView(restart, LinearLayout.LayoutParams(0, actionHeight, 1f).apply {
            rightMargin = dp(context, 7)
        })
        actions.addView(next, LinearLayout.LayoutParams(0, actionHeight, 1f).apply {
            leftMargin = dp(context, 7)
        })
        content.addView(actions, LinearLayout.LayoutParams(-1, actionHeight))

        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(root)
        dialog.setCancelable(false)
        dialog.setCanceledOnTouchOutside(false)
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            attributes = attributes.apply { dimAmount = 0f }
            var immersiveFlags = View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN) {
                immersiveFlags = immersiveFlags or
                    View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
                immersiveFlags = immersiveFlags or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            }
            decorView.systemUiVisibility = immersiveFlags
        }
        dialog.setOnDismissListener {
            dismissed = true
            fillAnimator?.cancel()
            fillAnimator = null
            celebrationView?.stop()
            celebrationView = null
            stopApplause()
        }
        dialog.show()
        dialog.window?.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
        effects.start()
        playApplause()
        root.post {
            if (dialog.isShowing && !dismissed) {
                next.requestFocus()
                fillAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 7000L
                    interpolator = DecelerateInterpolator(0.85f)
                    addUpdateListener { next.setFillProgress(it.animatedValue as Float) }
                    addListener(object : android.animation.AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: android.animation.Animator) {
                            if (!dismissed && dialog.isShowing) {
                                dismiss()
                                onNext()
                            }
                        }
                    })
                    start()
                }
            }
        }
        KoroMotion.animateIn(content, 0L, dp(context, 14).toFloat(), 420L)
    }

    fun dismiss() {
        if (dismissed) return
        dismissed = true
        fillAnimator?.cancel()
        fillAnimator = null
        celebrationView?.stop()
        stopApplause()
        if (dialog.isShowing) dialog.dismiss()
    }

    private fun playApplause() {
        Thread({
            val sampleRate = 22050
            val durationSeconds = 2.7
            val count = (sampleRate * durationSeconds).toInt()
            val samples = ShortArray(count)
            val random = Random(System.nanoTime())
            for (i in samples.indices) {
                val time = i.toFloat() / sampleRate
                val envelope = (1f - time / durationSeconds.toFloat()).coerceIn(0f, 1f)
                val clapPulse = if (random.nextFloat() < 0.055f) 1f else 0f
                val noise = (random.nextFloat() * 2f - 1f) * clapPulse * 0.62f
                val cheer = (sin(2.0 * PI * 420.0 * time) * 0.10 +
                    sin(2.0 * PI * 560.0 * time) * 0.08 +
                    sin(2.0 * PI * 690.0 * time) * 0.05)
                samples[i] = ((noise + cheer * envelope) * 12000.0).toInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
            try {
                val track = AudioTrack(
                    AudioManager.STREAM_MUSIC,
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    samples.size * 2,
                    AudioTrack.MODE_STATIC
                )
                track.write(samples, 0, samples.size)
                synchronized(this) {
                    if (dismissed) {
                        track.release()
                    } else {
                        soundTrack = track
                        track.play()
                    }
                }
                Thread.sleep(3100L)
                synchronized(this) {
                    if (soundTrack === track) {
                        track.stop()
                        track.release()
                        soundTrack = null
                    }
                }
            } catch (_: Exception) {
            }
        }, "KoroApplause").apply { isDaemon = true }.start()
    }

    private fun stopApplause() {
        synchronized(this) {
            try {
                soundTrack?.let { if (it.playState == AudioTrack.PLAYSTATE_PLAYING) it.stop(); it.release() }
            } catch (_: Exception) {
            }
            soundTrack = null
        }
    }

    private class TimedFillButton(context: Context) : View(context) {
        var label: String = ""
        var textSizePx: Float = sp(context, 13f)
        private var progress = 0f
        private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(44, 68, 105) }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(34, 158, 125) }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        private val rect = RectF()
        private val path = Path()

        init { setLayerType(View.LAYER_TYPE_SOFTWARE, null) }

        fun setFillProgress(value: Float) {
            progress = value.coerceIn(0f, 1f)
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            rect.set(0f, 0f, width.toFloat(), height.toFloat())
            val radius = dp(context, 14).toFloat()
            canvas.drawRoundRect(rect, radius, radius, basePaint)
            val save = canvas.save()
            path.reset()
            path.addRoundRect(rect, radius, radius, Path.Direction.CW)
            canvas.clipPath(path)
            canvas.drawRect(0f, 0f, width * progress, height.toFloat(), fillPaint)
            canvas.restoreToCount(save)
            textPaint.textSize = textSizePx
            val baseline = height / 2f - (textPaint.ascent() + textPaint.descent()) / 2f
            canvas.drawText(label, width / 2f, baseline, textPaint)
            if (hasFocus()) {
                val focusPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = dp(context, 2).toFloat()
                    color = Color.rgb(255, 220, 130)
                }
                canvas.drawRoundRect(rect, radius, radius, focusPaint)
            }
        }
    }

    private class CelebrationEffectView(context: Context) : View(context) {
        private data class Ribbon(val side: Int, val offset: Float, val color: Int, val width: Float, val phase: Float)
        private val colors = intArrayOf(
            Color.rgb(255, 205, 75), Color.rgb(255, 91, 133),
            Color.rgb(91, 210, 255), Color.rgb(135, 238, 170),
            Color.rgb(190, 135, 255), Color.WHITE
        )
        private val ribbons = ArrayList<Ribbon>()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var animator: ValueAnimator? = null
        private var progress = 0f

        init {
            repeat(42) { index ->
                ribbons.add(Ribbon(
                    if (index % 2 == 0) -1 else 1,
                    Random.nextFloat(),
                    colors[index % colors.size],
                    2.2f + Random.nextFloat() * 3.8f,
                    Random.nextFloat()
                ))
            }
        }

        fun start() {
            animator?.cancel()
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 2100L
                repeatCount = ValueAnimator.INFINITE
                addUpdateListener {
                    progress = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        fun stop() {
            animator?.cancel()
            animator = null
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            ribbons.forEach { ribbon ->
                val t = ((progress + ribbon.phase) % 1f)
                val startX = if (ribbon.side < 0) 0f else w
                val startY = ribbon.offset * h * 0.48f
                val endX = w * 0.5f + (if (ribbon.side < 0) 1f else -1f) * (1f - t) * w * 0.10f
                val endY = h * (0.42f + ribbon.offset * 0.24f)
                val x = startX + (endX - startX) * t
                val y = startY + (endY - startY) * t + sin(t * PI * 3.0).toFloat() * dp(context, 24)
                paint.color = ribbon.color
                paint.strokeWidth = dp(context, ribbon.width).toFloat()
                paint.style = Paint.Style.STROKE
                paint.strokeCap = Paint.Cap.ROUND
                val path = Path().apply {
                    moveTo(x, y)
                    cubicTo(
                        x + (endX - x) * 0.22f,
                        y - dp(context, 25),
                        x + (endX - x) * 0.72f,
                        endY + dp(context, 22),
                        endX, endY
                    )
                }
                canvas.drawPath(path, paint)
                paint.style = Paint.Style.FILL
                canvas.drawCircle(x, y, dp(context, 2.2f), paint)
            }
        }
    }

    companion object {
        private fun dp(context: Context, value: Int): Int =
            (value * context.resources.displayMetrics.density).toInt()
        private fun dp(context: Context, value: Float): Float =
            value * context.resources.displayMetrics.density
        private fun sp(context: Context, value: Float): Float =
            value * context.resources.displayMetrics.scaledDensity
    }
}
