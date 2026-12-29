package dev.andikune.iokorokorotv

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.animation.ValueAnimator
import kotlin.math.min
import kotlin.math.sin

/**
 * Lightweight native welcome artwork for the idle player surface.
 * Draws at a fixed 16:9 design ratio and scales uniformly for phone and TV.
 */
class WelcomeAnimationView(context: Context, private val ui: ResponsiveUi) : View(context) {
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 5f
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
    }
    private val logoPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val playPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val barRect = RectF()
    private val sparklePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private var phase = 0f
    private var attached = false
    private val animator = ValueAnimator.ofFloat(0f, (Math.PI * 2.0).toFloat()).apply {
        duration = 6200L
        repeatCount = ValueAnimator.INFINITE
        interpolator = AccelerateDecelerateInterpolator()
        addUpdateListener {
            phase = it.animatedValue as Float
            invalidate()
        }
    }

    init {
        setLayerType(View.LAYER_TYPE_SOFTWARE, null)
        isFocusable = false
        isClickable = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN) {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        contentDescription = null
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        attached = true
        if (visibility == VISIBLE && !animator.isStarted) animator.start()
    }

    override fun onDetachedFromWindow() {
        attached = false
        animator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (!attached) return
        if (visibility == VISIBLE) {
            if (!animator.isStarted) animator.start()
        } else animator.cancel()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val scale = min(width / 1200f, height / 675f)
        if (scale <= 0f) return
        val save = canvas.save()
        canvas.translate((width - 1200f * scale) / 2f, (height - 675f * scale) / 2f)
        canvas.scale(scale, scale)

        backgroundPaint.shader = LinearGradient(0f, 0f, 1200f, 675f,
            intArrayOf(Color.rgb(3, 10, 42), Color.rgb(7, 17, 65), Color.rgb(13, 8, 54)),
            null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 1200f, 675f, backgroundPaint)

        drawGlow(canvas, 120f + 25f * sin(phase), 100f, 95f, Color.rgb(120, 45, 255), 0.68f)
        drawGlow(canvas, 1060f, 80f + 18f * sin(phase + 1f), 110f, Color.rgb(0, 155, 255), 0.58f)
        drawGlow(canvas, 600f, 610f, 300f, Color.rgb(28, 67, 255), 0.34f)

        drawWave(canvas, 0.0f, Color.rgb(0, 174, 255), 0.82f)
        drawWave(canvas, 1.8f, Color.rgb(174, 58, 255), 0.58f)

        // Floating music notes and soft particles.
        drawNote(canvas, 285f, 210f, Color.rgb(231, 68, 255), 0.9f + 0.08f * sin(phase))
        drawNote(canvas, 915f, 205f, Color.rgb(0, 204, 255), 0.9f + 0.08f * sin(phase + 2f))
        drawNote(canvas, 840f, 345f, Color.rgb(255, 190, 64), 0.75f + 0.08f * sin(phase + 3f))
        drawSparkle(canvas, 380f, 265f, 9f, 0.55f + 0.35f * sin(phase + 1f))
        drawSparkle(canvas, 790f, 100f, 11f, 0.6f + 0.3f * sin(phase + 2f))
        drawSparkle(canvas, 205f, 480f, 7f, 0.5f + 0.35f * sin(phase + 4f))
        drawSparkle(canvas, 1015f, 485f, 8f, 0.5f + 0.35f * sin(phase + 3f))

        // iO mark: luminous play disc with a clean, high-contrast symbol.
        val pulse = 1f + 0.018f * sin(phase)
        canvas.save()
        canvas.translate(600f, 205f)
        canvas.scale(pulse, pulse)
        glowPaint.shader = RadialGradient(0f, 0f, 142f,
            intArrayOf(0x88B65CFF.toInt(), 0x335A55FF, Color.TRANSPARENT),
            null, Shader.TileMode.CLAMP)
        canvas.drawCircle(0f, 0f, 142f, glowPaint)
        logoPaint.shader = LinearGradient(-95f, -100f, 100f, 100f,
            intArrayOf(Color.rgb(255, 89, 190), Color.rgb(130, 66, 255), Color.rgb(0, 190, 255)),
            null, Shader.TileMode.CLAMP)
        canvas.drawCircle(0f, 0f, 112f, logoPaint)
        logoPaint.shader = null
        logoPaint.color = Color.rgb(5, 18, 67)
        canvas.drawCircle(0f, 0f, 75f, logoPaint)
        val triangle = Path().apply {
            moveTo(-20f, -43f); lineTo(48f, 0f); lineTo(-20f, 43f); close()
        }
        canvas.drawPath(triangle, playPaint)
        canvas.restore()

        textPaint.color = Color.WHITE
        textPaint.textSize = 58f
        canvas.drawText("Selamat Datang di", 600f, 405f, textPaint)
        textPaint.textSize = 78f
        textPaint.shader = LinearGradient(330f, 0f, 870f, 0f,
            intArrayOf(Color.WHITE, Color.WHITE, Color.rgb(222, 48, 255)),
            null, Shader.TileMode.CLAMP)
        canvas.drawText("iOKoro-KoroTV", 600f, 495f, textPaint)
        textPaint.shader = null

        drawEqualizer(canvas)

        canvas.restoreToCount(save)
    }

    private fun drawGlow(canvas: Canvas, x: Float, y: Float, radius: Float, color: Int, alpha: Float) {
        glowPaint.shader = RadialGradient(x, y, radius,
            intArrayOf((color and 0x00FFFFFF) or ((alpha * 105).toInt() shl 24), Color.TRANSPARENT),
            null, Shader.TileMode.CLAMP)
        canvas.drawCircle(x, y, radius, glowPaint)
        glowPaint.shader = null
    }

    private fun drawWave(canvas: Canvas, offset: Float, color: Int, alpha: Float) {
        val path = Path()
        for (x in 0..1200 step 12) {
            val y = 330f + 56f * sin(x / 105.0 + phase * 0.72 + offset).toFloat()
            if (x == 0) path.moveTo(x.toFloat(), y) else path.lineTo(x.toFloat(), y)
        }
        wavePaint.color = (color and 0x00FFFFFF) or ((alpha * 190).toInt() shl 24)
        wavePaint.strokeWidth = 5f
        wavePaint.setShadowLayer(18f, 0f, 0f, color)
        canvas.drawPath(path, wavePaint)
        wavePaint.clearShadowLayer()
    }

    private fun drawNote(canvas: Canvas, x: Float, y: Float, color: Int, scale: Float) {
        canvas.save()
        canvas.translate(x, y + 7f * sin(phase + x / 100f))
        canvas.scale(scale, scale)
        textPaint.shader = null
        textPaint.color = color
        textPaint.textSize = 68f
        canvas.drawText("♫", 0f, 0f, textPaint)
        canvas.restore()
    }

    private fun drawSparkle(canvas: Canvas, x: Float, y: Float, radius: Float, alpha: Float) {
        sparklePaint.alpha = (alpha * 255).toInt().coerceIn(0, 255)
        val path = Path().apply {
            moveTo(x, y - radius); lineTo(x + radius * 0.42f, y - radius * 0.42f)
            lineTo(x + radius, y); lineTo(x + radius * 0.42f, y + radius * 0.42f)
            lineTo(x, y + radius); lineTo(x - radius * 0.42f, y + radius * 0.42f)
            lineTo(x - radius, y); lineTo(x - radius * 0.42f, y - radius * 0.42f); close()
        }
        canvas.drawPath(path, sparklePaint)
    }

    private fun drawEqualizer(canvas: Canvas) {
        val count = 42
        val startX = 32f
        val gap = 6f
        val barWidth = 24f
        val baseY = 585f
        for (index in 0 until count) {
            val wave = (sin(index * 0.72 + phase * 1.65) + 1.0) / 2.0
            val accent = (sin(index * 0.25 + phase * 0.65) + 1.0) / 2.0
            val height = 18f + (wave * (0.28 + accent * 0.72) * 78f).toFloat()
            val x = startX + index * (barWidth + gap)
            barPaint.shader = LinearGradient(x, baseY - height, x, baseY,
                intArrayOf(Color.rgb(0, 220, 255), Color.rgb(186, 65, 255)),
                null, Shader.TileMode.CLAMP)
            barRect.set(x, baseY - height, x + barWidth, baseY)
            canvas.drawRoundRect(barRect, 6f, 6f, barPaint)
        }
        barPaint.shader = null
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x663C91FF
            strokeWidth = 3f
        }
        canvas.drawLine(25f, 605f, 1175f, 605f, linePaint)
    }
}
