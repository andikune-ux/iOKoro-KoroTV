package dev.andikune.iokorokorotv

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.widget.HorizontalScrollView
import android.view.MotionEvent
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import dev.andikune.iokorokorotv.playback.PlaybackManager
import dev.andikune.iokorokorotv.data.KaraokeDatabase
import dev.andikune.iokorokorotv.youtube.NewPipeKaraokeSearchProvider
import java.util.Locale

/** Internal iOKoro-KoroTV player. NewPipe is used only to resolve the source stream. */
class PlayerActivity : Activity() {
    private lateinit var playback: PlaybackManager
    private lateinit var ui: ResponsiveUi
    private lateinit var database: KaraokeDatabase
    private var playbackMessage: String? = null
    private lateinit var overlay: LinearLayout
    private lateinit var progress: SeekBar
    private lateinit var timeLabel: TextView
    private lateinit var playButton: TextView
    private lateinit var titleLabel: TextView
    private lateinit var queueStatusLabel: TextView
    private val karaokeProvider = NewPipeKaraokeSearchProvider()
    private var queueIds: ArrayList<String> = arrayListOf()
    private var queueTitles: ArrayList<String> = arrayListOf()
    private var queueIndex = -1
    private var resolvingQueueItem = false
    private var currentVideoId: String? = null
    private var currentChannelName: String = ""
    private var pendingHistoryRecord = false
    @Volatile private var activityDestroyed = false
    private lateinit var root: FrameLayout
    private var controlsVisible = true
    private var fullscreen = false
    private var userSeeking = false
    private val handler = Handler(Looper.getMainLooper())
    private val enterFullscreen = Runnable { setFullscreen(true) }
    private val hideControlsRunnable = Runnable {
        if (fullscreen && (!ui.isTelevision || !overlay.hasFocus())) hideControls()
    }
    private val progressTicker = object : Runnable {
        override fun run() {
            if (::playback.isInitialized && !userSeeking) {
                val duration = playback.durationMs()
                val position = playback.positionMs()
                if (duration > 0L) {
                    progress.max = 1000
                    progress.progress = ((position.toDouble() / duration.toDouble()) * 1000.0).toInt().coerceIn(0, 1000)
                } else {
                    progress.progress = 0
                }
                timeLabel.text = playbackMessage ?: (formatTime(position) + " / " + formatTime(duration))
                playButton.text = if (playback.isPlaying()) "Ⅱ  JEDA" else "▶  PUTAR"
            }
            handler.postDelayed(this, 500L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = ResponsiveUi(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        database = KaraokeDatabase(this)
        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val surface = SurfaceView(this).apply {
            isClickable = true
            contentDescription = "Layar video. Ketuk untuk menampilkan kontrol saat fullscreen."
            setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> true
                    MotionEvent.ACTION_UP -> {
                        if (fullscreen && !controlsVisible) showControls()
                        registerActivity()
                        true
                    }
                    MotionEvent.ACTION_CANCEL -> true
                    else -> true
                }
            }
        }
        root.addView(surface, FrameLayout.LayoutParams(-1, -1))
        playback = PlaybackManager(this)
        playback.attach(surface)

        overlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ui.gap(28), ui.gap(20), ui.gap(28), ui.gap(20))
            setBackgroundColor(0xE610121B.toInt())
        }
        overlay.addView(TextView(this).apply {
            text = "SEDANG DIPUTAR  •  iOKORO"
            textSize = ui.sp(10f)
            setTextColor(Color.rgb(196, 170, 255))
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding(0, 0, 0, ui.gap(5))
        })
        titleLabel = TextView(this).apply {
            text = intent.getStringExtra(EXTRA_TITLE) ?: "iOKoro-KoroTV"
            textSize = ui.sp(22f)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(KoroTheme.textPrimary)
        }
        overlay.addView(titleLabel)
        overlay.addView(TextView(this).apply {
            text = intent.getStringExtra(EXTRA_CHANNEL).orEmpty()
            textSize = ui.sp(12f)
            setTextColor(KoroTheme.textSecondary)
            setPadding(0, ui.gap(3), 0, ui.gap(6))
        })
        timeLabel = TextView(this).apply {
            text = "00:00 / 00:00"
            textSize = ui.sp(13f)
            maxLines = 2
            setTextColor(KoroTheme.textSecondary)
        }
        overlay.addView(timeLabel)
        queueStatusLabel = TextView(this).apply {
            text = "PUTARAN LANGSUNG"
            textSize = ui.sp(10f)
            setTextColor(Color.rgb(196, 170, 255))
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding(0, ui.gap(8), 0, ui.gap(2))
        }
        overlay.addView(queueStatusLabel)
        progress = SeekBar(this).apply {
            max = 1000
            isFocusable = true
            isFocusableInTouchMode = true
            contentDescription = "Posisi pemutaran"
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onStartTrackingTouch(seekBar: SeekBar?) { userSeeking = true }
                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    val duration = playback.durationMs()
                    if (duration > 0L) playback.seekTo((duration * (seekBar?.progress ?: 0) / 1000L).coerceIn(0L, duration))
                    userSeeking = false
                    registerActivity()
                }
                override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) {
                    if (fromUser) {
                        val duration = playback.durationMs()
                        timeLabel.text = formatTime(duration * value / 1000L) + " / " + formatTime(duration)
                    }
                }
            })
        }
        overlay.addView(progress, LinearLayout.LayoutParams(-1, -2))
        val actions = LinearLayout(this).apply { gravity = Gravity.CENTER; orientation = LinearLayout.HORIZONTAL }
        actions.addView(action("‹  KEMBALI") { finish() }, actionLayoutParams())
        actions.addView(action("⏮  SEBELUMNYA") { playQueueIndex(queueIndex - 1) }, actionLayoutParams())
        playButton = action("▶  PUTAR") { togglePlayback() }.apply {
            setBackgroundDrawable(android.graphics.drawable.StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply { setColor(KoroTheme.accent); cornerRadius = ui.dp(16).toFloat() })
                addState(intArrayOf(android.R.attr.state_pressed), GradientDrawable().apply { setColor(KoroTheme.accentPressed); cornerRadius = ui.dp(16).toFloat() })
                addState(intArrayOf(), GradientDrawable().apply { setColor(KoroTheme.accentPressed); cornerRadius = ui.dp(16).toFloat() })
            })
        }
        actions.addView(playButton, actionLayoutParams())
        actions.addView(action("BERIKUTNYA  ⏭") { playQueueIndex(queueIndex + 1) }, actionLayoutParams())
        actions.addView(action("⛶  LAYAR PENUH") { setFullscreen(!fullscreen) }, actionLayoutParams())
        val actionsScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        }
        actionsScroll.addView(actions, FrameLayout.LayoutParams(-2, -2))
        keepFocusedChildVisible(actionsScroll, actions)
        overlay.addView(actionsScroll, LinearLayout.LayoutParams(-1, -2))
        val params = FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM)
        root.addView(overlay, params)
        root.isFocusableInTouchMode = true
        root.requestFocus()
        setContentView(root)
        registerActivity()
        queueIds = intent.getStringArrayListExtra(EXTRA_QUEUE_IDS) ?: arrayListOf()
        queueTitles = intent.getStringArrayListExtra(EXTRA_QUEUE_TITLES) ?: arrayListOf()
        queueIndex = intent.getIntExtra(EXTRA_QUEUE_INDEX, -1)
        updateQueueStatus()
        currentVideoId = intent.getStringExtra(EXTRA_VIDEO_ID)
        currentChannelName = intent.getStringExtra(EXTRA_CHANNEL).orEmpty()
        pendingHistoryRecord = !currentVideoId.isNullOrBlank()
        playback.setOnCompletionListener { runOnUiThread { playQueueIndex(queueIndex + 1) } }
        playback.setOnErrorListener { message ->
            runOnUiThread {
                if (activityDestroyed || isFinishing) return@runOnUiThread
                playbackMessage = message
                pendingHistoryRecord = false
                timeLabel.text = message
                val nextIndex = queueIndex + 1
                if (queueIndex >= 0 && nextIndex < queueIds.size && !resolvingQueueItem) {
                    handler.postDelayed({
                        if (!activityDestroyed && !isFinishing) playQueueIndex(nextIndex)
                    }, 900L)
                }
            }
        }
        playback.setOnStatusListener { message ->
            runOnUiThread {
                if (activityDestroyed || isFinishing) return@runOnUiThread
                playbackMessage = message
                if (message == null && pendingHistoryRecord) {
                    val videoId = currentVideoId
                    if (!videoId.isNullOrBlank()) {
                        database.recordPlayback(videoId, titleLabel.text.toString(), currentChannelName)
                    }
                    pendingHistoryRecord = false
                }
                if (message != null) timeLabel.text = message
            }
        }
        handler.post(progressTicker)

        val url = intent.getStringExtra(EXTRA_MEDIA_URL)
        if (!url.isNullOrBlank()) playback.play(url)
    }

    private fun keepFocusedChildVisible(scroll: HorizontalScrollView, container: ViewGroup) {
        fun bind(view: View) {
            if (view.isFocusable) {
                view.setOnFocusChangeListener { focused, hasFocus ->
                    if (hasFocus) {
                        scroll.post {
                            val rect = android.graphics.Rect(0, 0, focused.width, focused.height)
                            scroll.offsetDescendantRectToMyCoords(focused, rect)
                            scroll.smoothScrollTo((rect.left - ui.dp(12)).coerceAtLeast(0), 0)
                        }
                    }
                }
            }
            if (view is ViewGroup) {
                for (index in 0 until view.childCount) bind(view.getChildAt(index))
            }
        }
        bind(container)
    }

    private fun actionLayoutParams(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(-2, ui.touchHeight(50)).apply {
            leftMargin = ui.gap(4)
            rightMargin = ui.gap(4)
        }

    private fun action(text: String, click: () -> Unit): TextView =
        TextView(this).apply {
            this.text = text
            textSize = ui.sp(13f)
            setTextColor(Color.WHITE)
            setPadding(ui.gap(20), ui.gap(14), ui.gap(20), ui.gap(14))
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
            minHeight = ui.touchHeight(48)
            setBackgroundDrawable(android.graphics.drawable.StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply {
                    setColor(KoroTheme.accent)
                    cornerRadius = ui.dp(16).toFloat()
                })
                addState(intArrayOf(android.R.attr.state_pressed), GradientDrawable().apply {
                    setColor(KoroTheme.accentPressed)
                    cornerRadius = ui.dp(16).toFloat()
                })
                addState(intArrayOf(), GradientDrawable().apply {
                    setColor(KoroTheme.surfaceRaised)
                    cornerRadius = ui.dp(16).toFloat()
                })
            })
            setOnClickListener { click(); registerActivity() }
        }

    private fun updateQueueStatus() {
        if (!::queueStatusLabel.isInitialized) return
        queueStatusLabel.text = if (queueIndex >= 0 && queueIds.isNotEmpty()) {
            "ANTREAN • ${queueIndex + 1} / ${queueIds.size}"
        } else {
            "PUTARAN LANGSUNG"
        }
    }

    private fun playQueueIndex(index: Int) {
        if (resolvingQueueItem) return
        if (index !in queueIds.indices) {
            if (queueIds.isNotEmpty() && index >= queueIds.size) {
                playbackMessage = "Antrean selesai."
                timeLabel.text = playbackMessage
                queueStatusLabel.text = "ANTREAN SELESAI"
            }
            return
        }
        resolvingQueueItem = true
        playbackMessage = null
        titleLabel.text = queueTitles.getOrNull(index) ?: "Menyiapkan lagu…"
        timeLabel.text = "Menyiapkan lagu berikutnya…"
        karaokeProvider.resolve(queueIds[index]) { result ->
            runOnUiThread {
                if (activityDestroyed || isFinishing) return@runOnUiThread
                resolvingQueueItem = false
                result.onSuccess { stream ->
                    queueIndex = index
                    updateQueueStatus()
                    currentVideoId = queueIds[index]
                    currentChannelName = stream.channelName
                    pendingHistoryRecord = true
                    playbackMessage = null
                    titleLabel.text = stream.title
                    playback.play(stream.streamUrl)
                    registerActivity()
                }.onFailure { error ->
                    playbackMessage = error.message ?: "Lagu berikutnya gagal dimuat."
                    timeLabel.text = playbackMessage
                    val nextIndex = index + 1
                    if (nextIndex < queueIds.size) {
                        handler.postDelayed({
                            if (!activityDestroyed && !isFinishing) playQueueIndex(nextIndex)
                        }, 900L)
                    }
                }
            }
        }
    }

    private fun togglePlayback() {
        if (playback.isPlaying()) playback.pause() else playback.resume()
        registerActivity()
    }

    private fun registerActivity() {
        handler.removeCallbacks(enterFullscreen)
        handler.removeCallbacks(hideControlsRunnable)
        if (fullscreen) {
            if (!controlsVisible) showControls()
            handler.postDelayed(hideControlsRunnable, 5_000L)
        } else {
            handler.postDelayed(enterFullscreen, 30_000L)
        }
    }

    private fun setFullscreen(enabled: Boolean) {
        fullscreen = enabled
        handler.removeCallbacks(hideControlsRunnable)
        if (enabled) {
            window.setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN, WindowManager.LayoutParams.FLAG_FULLSCREEN)
            hideControls()
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
            showControls()
            handler.removeCallbacks(enterFullscreen)
            handler.postDelayed(enterFullscreen, 30_000L)
        }
    }

    private fun hideControls() { controlsVisible = false; overlay.visibility = View.GONE }
    private fun showControls() {
        controlsVisible = true
        overlay.visibility = View.VISIBLE
        playButton.requestFocus()
    }

    private fun formatTime(milliseconds: Long): String {
        val totalSeconds = milliseconds.coerceAtLeast(0L) / 1000L
        return String.format(Locale.US, "%02d:%02d", totalSeconds / 60L, totalSeconds % 60L)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                togglePlayback()
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                val focused = currentFocus
                if (focused?.isClickable == true || focused is SeekBar) return super.onKeyDown(keyCode, event)
                togglePlayback()
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (fullscreen && !controlsVisible) {
                    showControls()
                    registerActivity()
                    return true
                }
                if (currentFocus === root &&
                    (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT)) {
                    val offset = if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) 10_000L else -10_000L
                    val duration = playback.durationMs()
                    playback.seekTo((playback.positionMs() + offset).coerceIn(0L, duration.coerceAtLeast(0L)))
                    registerActivity()
                    return true
                }
                registerActivity()
                return super.onKeyDown(keyCode, event)
            }
            KeyEvent.KEYCODE_BACK -> {
                if (fullscreen) { setFullscreen(false); return true }
            }
        }
        registerActivity()
        return super.onKeyDown(keyCode, event)
    }

    override fun onDestroy() {
        activityDestroyed = true
        handler.removeCallbacks(enterFullscreen)
        handler.removeCallbacks(hideControlsRunnable)
        handler.removeCallbacks(progressTicker)
        if (::playback.isInitialized) playback.release()
        if (::database.isInitialized) database.close()
        karaokeProvider.shutdown()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onDestroy()
    }

    companion object {
        const val EXTRA_MEDIA_URL = "media_url"
        const val EXTRA_TITLE = "media_title"
        const val EXTRA_VIDEO_ID = "media_video_id"
        const val EXTRA_CHANNEL = "media_channel"
        const val EXTRA_QUEUE_IDS = "queue_ids"
        const val EXTRA_QUEUE_TITLES = "queue_titles"
        const val EXTRA_QUEUE_INDEX = "queue_index"
    }
}
