package dev.andikune.iokorokorotv

import android.content.Context
import android.graphics.Color
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import dev.andikune.iokorokorotv.data.QueueItem
import dev.andikune.iokorokorotv.playback.PlaybackManager
import dev.andikune.iokorokorotv.youtube.ResolvedKaraokeStream

/**
 * Player dock that stays outside the scrolling content column.
 * Playback is owned here while MainActivity remains alive, so scrolling and
 * changing Home sections never recreate the playback surface.
 */
class PersistentPlayerPanel(
    context: Context,
    private val ui: ResponsiveUi
) : LinearLayout(context) {
    private val playback = PlaybackManager(context.applicationContext)
    private val titleLabel = TextView(context)
    private val channelLabel = TextView(context)
    private val statusLabel = TextView(context)
    private lateinit var playButton: Button
    private lateinit var surface: SurfaceView
    private lateinit var placeholder: TextView
    private lateinit var welcomeView: WelcomeAnimationView
    private lateinit var upcomingPreview: LinearLayout
    private lateinit var upcomingPreviewThumbnail: ImageView
    private lateinit var upcomingPreviewTitle: TextView
    private var upcomingVideoTitle: String? = null
    var onLoadUpcomingThumbnail: ((String?, ImageView) -> Unit)? = null
    private val handler = Handler(Looper.getMainLooper())
    private var released = false
    private var playbackErrorHandler: ((String, Long) -> Unit)? = null
    private lateinit var videoFrame: FrameLayout
    private lateinit var detailsPanel: LinearLayout
    private var fullscreenPresentation = false
    private var celebrationActive = false
    private var lastUserActivityAt = android.os.SystemClock.elapsedRealtime()
    private var wasPlaying = false
    private var originalPadding = intArrayOf(0, 0, 0, 0)
    private val upcomingQueuePanel = LinearLayout(context).apply {
        orientation = VERTICAL
        setPadding(ui.dp(if (ui.isCompactPhone) 8 else 14), ui.dp(4), ui.dp(if (ui.isCompactPhone) 8 else 14), ui.dp(4))
        setBackgroundDrawable(android.graphics.drawable.GradientDrawable().apply {
            setColor(KoroTheme.surface)
            cornerRadius = ui.dp(16).toFloat()
        })
    }
    private val upcomingQueueItems = LinearLayout(context).apply {
        orientation = VERTICAL
        descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
    }
    private val upcomingQueueScroll = android.widget.ScrollView(context).apply {
        isFillViewport = false
        isVerticalScrollBarEnabled = true
        overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        isFocusable = false
        addView(upcomingQueueItems, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))
    }

    var onPrevious: (() -> Unit)? = null
    var onNext: (() -> Unit)? = null
    var onPlaybackCompleted: (() -> Unit)? = null
    var onQueueItemSelected: ((QueueItem) -> Unit)? = null
    var onRequestFullscreen: (() -> Unit)? = null
    var onRequestExitFullscreen: (() -> Unit)? = null
    var canAutoEnterFullscreen: (() -> Boolean)? = null

    private val ticker = object : Runnable {
        override fun run() {
            if (released) return
            if (playback.isPlaying()) {
                updateUpcomingPreviewForPosition()
                val now = android.os.SystemClock.elapsedRealtime()
                if (!wasPlaying) {
                    wasPlaying = true
                    lastUserActivityAt = now
                } else if (!fullscreenPresentation && !celebrationActive &&
                    canAutoEnterFullscreen?.invoke() == true &&
                    now - lastUserActivityAt >= 5_000L) {
                    // Jangan mengulang permintaan saat kondisi UI sedang berubah.
                    lastUserActivityAt = now
                    onRequestFullscreen?.invoke()
                }
                statusLabel.text = "SEDANG DIPUTAR  •  " + formatTime(playback.positionMs()) +
                    " / " + formatTime(playback.durationMs())
                playButton.text = if (ui.isCompactPhone) "Ⅱ" else "Ⅱ  JEDA"
                if (welcomeView.visibility == View.VISIBLE) {
                    welcomeView.animate().alpha(0f).setDuration(260L)
                        .setListener(object : android.animation.Animator.AnimatorListener {
                            override fun onAnimationStart(animation: android.animation.Animator) {}
                            override fun onAnimationCancel(animation: android.animation.Animator) {}
                            override fun onAnimationRepeat(animation: android.animation.Animator) {}
                            override fun onAnimationEnd(animation: android.animation.Animator) {
                                if (!released && welcomeView.alpha <= 0.01f) welcomeView.visibility = View.GONE
                            }
                        }).start()
                }
                if (placeholder.visibility == View.VISIBLE) {
                    placeholder.animate().alpha(0f).setDuration(190L)
                        .setListener(object : android.animation.Animator.AnimatorListener {
                            override fun onAnimationStart(animation: android.animation.Animator) {}
                            override fun onAnimationCancel(animation: android.animation.Animator) {}
                            override fun onAnimationRepeat(animation: android.animation.Animator) {}
                            override fun onAnimationEnd(animation: android.animation.Animator) {
                                if (!released) placeholder.visibility = View.GONE
                            }
                        }).start()
                }
            } else {
                wasPlaying = false
                playButton.text = if (ui.isCompactPhone) "▶" else "▶  PUTAR"
            }
            handler.postDelayed(this, 500L)
        }
    }

    init {
        orientation = VERTICAL
        gravity = Gravity.TOP
        if (ui.isCompactPhone) setPadding(ui.gap(2), ui.gap(1), ui.gap(2), ui.gap(1)) else setPadding(ui.gap(8), ui.gap(8), ui.gap(8), ui.gap(6))
        setBackgroundDrawable(android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
            intArrayOf(KoroTheme.header, KoroTheme.surface)
        ).apply { cornerRadius = ui.dp(22).toFloat() })
        descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS

        videoFrame = object : FrameLayout(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val measuredWidth = MeasureSpec.getSize(widthMeasureSpec)
                val desiredHeight = (measuredWidth * 9f / 16f).toInt()
                val resolvedHeight = if (fullscreenPresentation && MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY)
                    MeasureSpec.getSize(heightMeasureSpec) else resolveSize(desiredHeight, heightMeasureSpec)
                setMeasuredDimension(measuredWidth, resolvedHeight)
                val childWidth = MeasureSpec.makeMeasureSpec(measuredWidth, MeasureSpec.EXACTLY)
                val childHeight = MeasureSpec.makeMeasureSpec(resolvedHeight, MeasureSpec.EXACTLY)
                for (index in 0 until childCount) {
                    val child = getChildAt(index)
                    val childWidthSpec = if (child.layoutParams.width == ViewGroup.LayoutParams.WRAP_CONTENT) {
                        MeasureSpec.makeMeasureSpec(measuredWidth, MeasureSpec.AT_MOST)
                    } else childWidth
                    val childHeightSpec = if (child.layoutParams.height == ViewGroup.LayoutParams.WRAP_CONTENT) {
                        MeasureSpec.makeMeasureSpec(resolvedHeight, MeasureSpec.AT_MOST)
                    } else childHeight
                    child.measure(childWidthSpec, childHeightSpec)
                }
            }
        }.apply { setBackgroundColor(Color.BLACK) }
        surface = SurfaceView(context).apply {
            isFocusable = false
            isFocusableInTouchMode = false
            contentDescription = "Video karaoke"
        }
        videoFrame.addView(surface, FrameLayout.LayoutParams(-1, -1))
        videoFrame.setOnTouchListener { _, event ->
            if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN || event.actionMasked == android.view.MotionEvent.ACTION_UP) registerUserActivity()
            false
        }
        welcomeView = WelcomeAnimationView(context, ui).apply {
            isFocusable = false
            isFocusableInTouchMode = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN) {
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            contentDescription = null
        }
        videoFrame.addView(welcomeView, FrameLayout.LayoutParams(-1, -1))
        placeholder = TextView(context).apply {
            text = "VIDEO KARAOKE\n\nPilih lagu untuk mulai memutar"
            gravity = Gravity.CENTER
            textSize = ui.sp(13f)
            setTextColor(KoroTheme.textSecondary)
            setBackgroundColor(0xFF090B11.toInt())
        }
        placeholder.visibility = View.GONE
        videoFrame.addView(placeholder, FrameLayout.LayoutParams(-1, -1))

        upcomingPreviewThumbnail = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundDrawable(android.graphics.drawable.GradientDrawable().apply {
                setColor(KoroTheme.surfaceRaised)
                cornerRadius = ui.dp(8).toFloat()
            })
            contentDescription = "Thumbnail video berikutnya"
        }
        upcomingPreviewTitle = TextView(context).apply {
            textSize = ui.sp(if (ui.isCompactPhone) 9f else 12f)
            setTextColor(KoroTheme.textPrimary)
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        upcomingPreview = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ui.dp(7), ui.dp(6), ui.dp(9), ui.dp(6))
            setBackgroundDrawable(android.graphics.drawable.GradientDrawable().apply {
                setColor(0xE6101726.toInt())
                cornerRadius = ui.dp(12).toFloat()
                setStroke(ui.dp(1), 0x665E6D89)
            })
            visibility = View.GONE
            isFocusable = false
            isClickable = false
            addView(upcomingPreviewThumbnail, LayoutParams(
                ui.dp(if (ui.isCompactPhone) 58 else 88),
                ui.dp(if (ui.isCompactPhone) 38 else 54)
            ))
            val previewDetails = LinearLayout(context).apply {
                orientation = VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(ui.dp(7), 0, 0, 0)
                addView(TextView(context).apply {
                    text = "BERIKUTNYA"
                    textSize = ui.sp(if (ui.isCompactPhone) 7f else 9f)
                    setTextColor(KoroTheme.accent)
                    typeface = Typeface.DEFAULT_BOLD
                }, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
                addView(upcomingPreviewTitle, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
            }
            addView(previewDetails, LayoutParams(
                ui.dp(if (ui.isCompactPhone) 112 else 190),
                LayoutParams.WRAP_CONTENT
            ))
        }
        addView(videoFrame, LayoutParams(-1, -2))
        playback.attach(surface)

        detailsPanel = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            if (ui.isCompactPhone) {
                setPadding(ui.gap(5), ui.gap(3), ui.gap(5), ui.gap(3))
                setBackgroundColor(0xB8090B11.toInt())
            }
        }

        titleLabel.text = "Belum ada lagu diputar"
        titleLabel.textSize = ui.sp(if (ui.isCompactPhone) 10f else 16f)
        titleLabel.maxLines = if (ui.isCompactPhone) 1 else 2
        titleLabel.setTextColor(KoroTheme.textPrimary)
        titleLabel.typeface = Typeface.DEFAULT_BOLD
        titleLabel.setPadding(0, if (ui.isCompactPhone) 0 else ui.gap(2), 0, 0)
        detailsPanel.addView(titleLabel, LayoutParams(-1, -2))

        channelLabel.text = "Player akan tetap berada di sini"
        if (ui.isCompactPhone) channelLabel.visibility = View.GONE
        channelLabel.textSize = ui.sp(11f)
        channelLabel.setTextColor(KoroTheme.textSecondary)
        detailsPanel.addView(channelLabel, LayoutParams(-1, -2))

        statusLabel.text = "SIAP"
        if (ui.isCompactPhone) statusLabel.visibility = View.GONE
        statusLabel.textSize = ui.sp(10f)
        statusLabel.setTextColor(KoroTheme.accent)
        statusLabel.typeface = Typeface.DEFAULT_BOLD
        statusLabel.setPadding(0, ui.gap(1), 0, 0)
        detailsPanel.addView(statusLabel, LayoutParams(-1, -2))

        val controls = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
            descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        }
        controls.addView(makeButton(if (ui.isCompactPhone) "‹" else "⏮") { onPrevious?.invoke() }, LayoutParams(0, if (ui.isCompactPhone) ui.dp(30).coerceAtLeast(30) else ui.dp(38), 1f))
        playButton = makeButton(if (ui.isCompactPhone) "▶" else "▶  PUTAR") {
            if (playback.isPlaying()) {
                playback.pause()
                keepScreenOn = false
            } else {
                keepScreenOn = true
                playback.resume()
            }
            updatePlayButton()
        }
        controls.addView(playButton, LayoutParams(0, if (ui.isCompactPhone) ui.dp(30).coerceAtLeast(30) else ui.dp(38), 1.5f).apply {
            leftMargin = ui.gap(5); rightMargin = ui.gap(5)
        })
        controls.addView(makeButton(if (ui.isCompactPhone) "›" else "⏭") { onNext?.invoke() }, LayoutParams(0, if (ui.isCompactPhone) ui.dp(30).coerceAtLeast(30) else ui.dp(38), 1f))
        detailsPanel.addView(controls, LayoutParams(-1, if (ui.isCompactPhone) ui.dp(30).coerceAtLeast(30) else ui.dp(40)))
        if (ui.isCompactPhone) {
            // Keep the video at the left; put title and controls over its lower edge.
            videoFrame.addView(detailsPanel, FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM
            ))
        } else {
            addView(detailsPanel, LayoutParams(-1, -2))
        }

        // Watermark berada di dalam videoFrame agar tetap tampil pada mode biasa
        // maupun fullscreen, termasuk saat kontrol pemutar disembunyikan.
        // Watermark transparan: hanya simbol foreground, tanpa background ikon atau kartu.
        val watermarkIconSize = ui.dp(if (ui.isCompactPhone) 15 else 20)
        val watermarkText = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(context).apply {
                text = "iOKoro-KoroTV"
                textSize = ui.sp(if (ui.isCompactPhone) 8f else 10f)
                setTextColor(Color.WHITE)
                typeface = Typeface.DEFAULT_BOLD
                includeFontPadding = false
                maxLines = 1
            }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            addView(TextView(context).apply {
                text = "Build app by andikune-ux"
                textSize = (if (ui.isTelevision) 4f else 3f) * ui.typographyScale
                setTextColor(0xFFE0E3EE.toInt())
                includeFontPadding = false
                maxLines = 1
            }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        }
        val watermark = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = false
            isFocusableInTouchMode = false
            isClickable = false
            isLongClickable = false
            alpha = 0.94f
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN) {
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            addView(ImageView(context).apply {
                // Gunakan ikon launcher asli. Latar putih/abu-abu di luar logo
                // dibuat transparan melalui flood-fill dari tepi bitmap, sehingga
                // detail putih di dalam logo tetap utuh.
                setImageBitmap(createTransparentLauncherWatermark(context))
                scaleType = ImageView.ScaleType.FIT_CENTER
                isFocusable = false
                contentDescription = "Ikon iOKoro-KoroTV"
            }, LayoutParams(watermarkIconSize, watermarkIconSize).apply {
                rightMargin = ui.dp(4)
            })
            addView(watermarkText, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        }
        videoFrame.addView(watermark, FrameLayout.LayoutParams(
            LayoutParams.WRAP_CONTENT,
            LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.START
        ).apply {
            leftMargin = ui.dp(if (ui.isCompactPhone) 8 else 12)
            topMargin = ui.dp(if (ui.isCompactPhone) 8 else 12)
        })

        upcomingQueuePanel.addView(TextView(context).apply {
            text = "ANTRIAN BERIKUTNYA"
            textSize = ui.sp(if (ui.isCompactPhone) 10f else 12f)
            setTextColor(KoroTheme.accent)
            typeface = Typeface.DEFAULT_BOLD
        })
        upcomingQueuePanel.addView(upcomingQueueScroll, LayoutParams(
            LayoutParams.MATCH_PARENT,
            ui.dp(if (ui.isCompactPhone) 116 else 190)
        ).apply { topMargin = ui.dp(3) })
        addView(upcomingQueuePanel, LayoutParams(-1, -2).apply {
            topMargin = ui.dp(3)
        })
        setUpcomingQueue(emptyList())

        playback.setOnStatusListener { message ->
            post {
                if (released) return@post
                if (message != null) statusLabel.text = message
                else {
                    placeholder.visibility = View.GONE
                    statusLabel.text = "PEMUTAR SIAP"
                }
            }
        }
        playback.setOnErrorListener { message ->
            post {
                if (!released) {
                    keepScreenOn = false
                    val retry = playbackErrorHandler
                    playbackErrorHandler = null
                    if (retry != null) retry(message, playback.positionMs()) else showError(message)
                }
            }
        }
        playback.setOnCompletionListener {
            post {
                if (!released) {
                    setUpcomingPreviewVisible(false)
                    keepScreenOn = false
                    celebrationActive = true
                    if (fullscreenPresentation) onRequestExitFullscreen?.invoke()
                    onPlaybackCompleted?.invoke()
                }
            }
        }
        KoroMotion.animateIn(this, 90L, ui.px(12).toFloat(), ui.entranceDurationMs)
        handler.post(ticker)
    }

    private fun makeButton(text: String, action: () -> Unit): Button =
        Button(context).apply {
            this.text = text
            isAllCaps = false
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
            minWidth = ui.dp(42)
            minHeight = if (ui.isCompactPhone) ui.dp(30).coerceAtLeast(30) else ui.dp(34)
            textSize = ui.sp(if (ui.isCompactPhone) 11f else 12f)
            setPadding(ui.dp(4), 0, ui.dp(4), 0)
            setTextColor(KoroTheme.textPrimary)
            setBackgroundDrawable(android.graphics.drawable.StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), android.graphics.drawable.GradientDrawable().apply {
                    setColor(KoroTheme.accent); cornerRadius = ui.dp(12).toFloat()
                })
                addState(intArrayOf(android.R.attr.state_pressed), android.graphics.drawable.GradientDrawable().apply {
                    setColor(KoroTheme.accentPressed); cornerRadius = ui.dp(12).toFloat()
                })
                addState(intArrayOf(), android.graphics.drawable.GradientDrawable().apply {
                    setColor(KoroTheme.surfaceRaised); cornerRadius = ui.dp(12).toFloat()
                })
            })
            KoroMotion.bindFocus(this, ui.focusScale, ui.focusDurationMs)
            KoroMotion.bindPress(this)
            setOnClickListener { action() }
        }

    fun setUpcomingQueue(items: List<QueueItem>) {
        upcomingQueueItems.removeAllViews()
        if (items.isEmpty()) {
            upcomingQueueItems.addView(TextView(context).apply {
                text = "Belum ada lagu dalam antrean."
                textSize = ui.sp(if (ui.isCompactPhone) 10f else 12f)
                setTextColor(KoroTheme.textSecondary)
                setPadding(ui.dp(2), ui.dp(7), ui.dp(2), ui.dp(7))
            }, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
            return
        }
        items.forEachIndexed { index, item ->
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                isFocusable = true
                isFocusableInTouchMode = true
                isClickable = true
                setPadding(ui.dp(8), ui.dp(4), ui.dp(8), ui.dp(4))
                setBackgroundDrawable(android.graphics.drawable.GradientDrawable().apply {
                    setColor(if (index == 0) KoroTheme.surfaceRaised else Color.TRANSPARENT)
                    cornerRadius = ui.dp(10).toFloat()
                })
                contentDescription = "Putar lagu berikutnya: ${item.title}"
                setOnClickListener { onQueueItemSelected?.invoke(item) }
                KoroMotion.bindFocus(this, ui.focusScale, ui.focusDurationMs)
            }
            row.addView(TextView(context).apply {
                text = (index + 1).toString()
                textSize = ui.sp(11f)
                setTextColor(KoroTheme.accent)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
            }, LayoutParams(ui.dp(24), LayoutParams.WRAP_CONTENT))
            val details = LinearLayout(context).apply {
                orientation = VERTICAL
                gravity = Gravity.CENTER_VERTICAL
            }
            details.addView(TextView(context).apply {
                text = item.title
                textSize = ui.sp(if (ui.isCompactPhone) 10f else 13f)
                setTextColor(KoroTheme.textPrimary)
                typeface = Typeface.DEFAULT_BOLD
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
            }, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
            if (!ui.isCompactPhone) details.addView(TextView(context).apply {
                text = item.channel
                textSize = ui.sp(10f)
                setTextColor(KoroTheme.textSecondary)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
            row.addView(details, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            upcomingQueueItems.addView(row, LayoutParams(-1, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = ui.dp(2)
            })
            KoroMotion.animateIn(row, index * 32L, ui.px(5).toFloat(), 220L)
        }
    }

    fun attachUpcomingPreviewToScreen(screenOverlay: FrameLayout) {
        (upcomingPreview.parent as? ViewGroup)?.removeView(upcomingPreview)
        screenOverlay.addView(upcomingPreview, FrameLayout.LayoutParams(
            LayoutParams.WRAP_CONTENT,
            LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.RIGHT
        ).apply {
            rightMargin = ui.dp(if (ui.isCompactPhone) 10 else 18)
            bottomMargin = ui.dp(if (ui.isCompactPhone) 10 else 18)
            leftMargin = ui.dp(8)
        })
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            upcomingPreview.elevation = ui.dp(12).toFloat()
        }
    }

    fun isVideoSurfaceFocusTarget(view: View): Boolean =
        view === videoFrame || view === surface

    fun setUpcomingVideo(title: String?, thumbnailUrl: String?) {
        upcomingVideoTitle = title?.takeIf { it.isNotBlank() }
        upcomingPreviewTitle.text = upcomingVideoTitle.orEmpty()
        val thumbnailChanged = upcomingPreviewThumbnail.tag != thumbnailUrl
        if (thumbnailChanged) {
            upcomingPreviewThumbnail.setImageDrawable(null)
            upcomingPreviewThumbnail.tag = thumbnailUrl
        }
        if (upcomingVideoTitle == null) {
            upcomingPreviewThumbnail.setImageDrawable(null)
            upcomingPreviewThumbnail.tag = null
            setUpcomingPreviewVisible(false)
        } else if (!thumbnailUrl.isNullOrBlank()) {
            // Tetap minta loader memeriksa cache walaupun URL tidak berubah.
            onLoadUpcomingThumbnail?.invoke(thumbnailUrl, upcomingPreviewThumbnail)
        } else {
            upcomingPreviewThumbnail.setImageDrawable(null)
            upcomingPreviewThumbnail.tag = null
        }
    }

    fun clearUpcomingVideo() {
        upcomingVideoTitle = null
        upcomingPreviewTitle.text = ""
        upcomingPreviewThumbnail.setImageDrawable(null)
        upcomingPreviewThumbnail.tag = null
        setUpcomingPreviewVisible(false)
    }

    private fun setUpcomingPreviewVisible(show: Boolean, animate: Boolean = true) {
        if (show) {
            if (upcomingPreview.visibility == View.VISIBLE && upcomingPreview.alpha >= 0.99f) return
            upcomingPreview.animate().cancel()
            upcomingPreview.visibility = View.VISIBLE
            if (!animate) {
                upcomingPreview.alpha = 1f
                upcomingPreview.translationY = 0f
                return
            }
            upcomingPreview.alpha = 0f
            upcomingPreview.translationY = ui.dp(10).toFloat()
            upcomingPreview.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(260L)
                .setInterpolator(android.view.animation.DecelerateInterpolator())
                .start()
        } else {
            if (upcomingPreview.visibility != View.VISIBLE) return
            upcomingPreview.animate().cancel()
            if (!animate) {
                upcomingPreview.visibility = View.GONE
                upcomingPreview.alpha = 1f
                upcomingPreview.translationY = 0f
                return
            }
            upcomingPreview.animate()
                .alpha(0f)
                .translationY(ui.dp(8).toFloat())
                .setDuration(180L)
                .setInterpolator(android.view.animation.DecelerateInterpolator())
                .setListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) {
                        upcomingPreview.animate().setListener(null)
                        if (!released && upcomingPreview.alpha < 0.05f) {
                            upcomingPreview.visibility = View.GONE
                            upcomingPreview.alpha = 1f
                            upcomingPreview.translationY = 0f
                        }
                    }
                })
                .start()
        }
    }

    private fun updateUpcomingPreviewForPosition() {
        val duration = playback.durationMs()
        val remaining = duration - playback.positionMs()
        val shouldShow = !celebrationActive &&
            !upcomingVideoTitle.isNullOrBlank() &&
            duration > 0L &&
            remaining in 1L..30_000L
        setUpcomingPreviewVisible(shouldShow)
    }

    fun registerUserActivity() {
        lastUserActivityAt = android.os.SystemClock.elapsedRealtime()
    }

    fun setCelebrationActive(active: Boolean) {
        celebrationActive = active
        registerUserActivity()
    }

    fun setFullscreenPresentation(enabled: Boolean) {
        if (fullscreenPresentation == enabled) return
        fullscreenPresentation = enabled
        if (enabled) {
            originalPadding = intArrayOf(paddingLeft, paddingTop, paddingRight, paddingBottom)
            setPadding(0, 0, 0, 0)
            setBackgroundColor(Color.BLACK)
            for (index in 1 until childCount) getChildAt(index).visibility = View.GONE
            detailsPanel.visibility = View.GONE
            videoFrame.layoutParams = LayoutParams(-1, -1)
            isFocusable = true
            isFocusableInTouchMode = true
        } else {
            setPadding(originalPadding[0], originalPadding[1], originalPadding[2], originalPadding[3])
            setBackgroundDrawable(android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                intArrayOf(KoroTheme.header, KoroTheme.surface)
            ).apply { cornerRadius = ui.dp(22).toFloat() })
            for (index in 1 until childCount) getChildAt(index).visibility = View.VISIBLE
            detailsPanel.visibility = if (ui.isCompactPhone) View.VISIBLE else View.VISIBLE
            videoFrame.layoutParams = LayoutParams(-1, -2)
            isFocusable = false
            isFocusableInTouchMode = false
            registerUserActivity()
        }
        requestLayout()
    }

    fun isFullscreenPresentation(): Boolean = fullscreenPresentation

    fun showLoading(title: String, channel: String, message: String = "MENGAMBIL STREAM VIDEO…") {
        setUpcomingPreviewVisible(false)
        keepScreenOn = true
        if (fullscreenPresentation) onRequestExitFullscreen?.invoke()
        titleLabel.text = title
        channelLabel.text = channel
        statusLabel.text = message
        welcomeView.visibility = View.GONE
        placeholder.text = "VIDEO KARAOKE\n\n$message"
        placeholder.alpha = 1f
        placeholder.visibility = View.VISIBLE
    }

    fun showError(message: String) {
        keepScreenOn = false
        playbackErrorHandler = null
        statusLabel.text = "VIDEO GAGAL DIPUTAR"
        welcomeView.visibility = View.GONE
        placeholder.text = "VIDEO GAGAL DIPUTAR\n\n$message"
        placeholder.alpha = 1f
        placeholder.visibility = View.VISIBLE
        updatePlayButton()
    }

    fun play(
        url: String,
        title: String,
        channel: String,
        onPlaybackError: ((String, Long) -> Unit)? = null,
        audioStreamUrl: String? = null,
        videoMimeType: String? = null,
        audioMimeType: String? = null,
        videoDashManifest: String? = null,
        audioDashManifest: String? = null,
        resumePositionMs: Long = 0L
    ) {
        if (fullscreenPresentation) onRequestExitFullscreen?.invoke()
        setCelebrationActive(false)
        showLoading(title, channel, "MENYIAPKAN PEMUTARAN…")
        playbackErrorHandler = onPlaybackError
        playback.play(url, audioStreamUrl, videoMimeType, audioMimeType, videoDashManifest, audioDashManifest)
        if (resumePositionMs > 0L) playback.seekTo(resumePositionMs)
        updatePlayButton()
    }

    fun prefetchUpcoming(streams: List<ResolvedKaraokeStream>) {
        playback.prefetchUpcoming(streams.take(2))
    }

    fun cancelPrefetch() {
        playback.cancelPrefetch()
    }

    fun requestPlayFocus() {
        playButton.requestFocus()
    }

    fun isPlaying(): Boolean = playback.isPlaying()

    private fun updatePlayButton() {
        playButton.text = if (ui.isCompactPhone) { if (playback.isPlaying()) "Ⅱ" else "▶" } else if (playback.isPlaying()) "Ⅱ  JEDA" else "▶  PUTAR"
    }

    fun release() {
        if (released) return
        released = true
        setUpcomingPreviewVisible(false, animate = false)
        handler.removeCallbacks(ticker)
        playback.release()
    }

    private fun formatTime(milliseconds: Long): String {
        val seconds = milliseconds.coerceAtLeast(0L) / 1000L
        return String.format(java.util.Locale.US, "%02d:%02d", seconds / 60L, seconds % 60L)
    }
}


/**
 * Mengambil ikon launcher asli dan menghapus hanya latar terang yang tersambung
 * ke tepi gambar. Area terang di dalam logo tidak tersentuh.
 */
private fun createTransparentLauncherWatermark(context: Context): Bitmap? {
    val source = BitmapFactory.decodeResource(context.resources, R.mipmap.ic_launcher) ?: return null
    val width = source.width
    val height = source.height
    if (width <= 0 || height <= 0) return source

    val pixels = IntArray(width * height)
    source.getPixels(pixels, 0, width, 0, 0, width, height)
    val visited = BooleanArray(pixels.size)
    val queue = IntArray(pixels.size)
    var head = 0
    var tail = 0

    fun isOuterBackground(index: Int): Boolean {
        val color = pixels[index]
        val red = Color.red(color)
        val green = Color.green(color)
        val blue = Color.blue(color)
        val brightest = maxOf(red, green, blue)
        val darkest = minOf(red, green, blue)
        val luminance = (red * 299 + green * 587 + blue * 114) / 1000
        return brightest - darkest <= 52 && luminance >= 150
    }

    fun enqueue(index: Int) {
        if (!visited[index] && isOuterBackground(index)) {
            visited[index] = true
            queue[tail++] = index
        }
    }

    for (x in 0 until width) {
        enqueue(x)
        enqueue((height - 1) * width + x)
    }
    for (y in 1 until height - 1) {
        enqueue(y * width)
        enqueue(y * width + width - 1)
    }

    while (head < tail) {
        val index = queue[head++]
        val x = index % width
        val y = index / width
        if (x > 0) enqueue(index - 1)
        if (x + 1 < width) enqueue(index + 1)
        if (y > 0) enqueue(index - width)
        if (y + 1 < height) enqueue(index + width)
    }

    for (index in pixels.indices) {
        if (!visited[index]) continue
        val color = pixels[index]
        val luminance = (Color.red(color) * 299 +
            Color.green(color) * 587 + Color.blue(color) * 114) / 1000
        // Putih murni menjadi transparan; bayangan abu-abu di tepi dipudarkan.
        val alpha = ((238 - luminance) * 1.15f).toInt().coerceIn(0, 115)
        pixels[index] = (alpha shl 24) or (color and 0x00FFFFFF)
    }

    val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    output.setPixels(pixels, 0, width, 0, 0, width, height)
    source.recycle()
    return output
}
