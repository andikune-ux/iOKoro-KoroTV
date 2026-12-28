package dev.andikune.iokorokorotv

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import dev.andikune.iokorokorotv.playback.PlaybackManager

/** Custom karaoke player shell. A resolved, permitted media URL is required to start playback. */
class PlayerActivity : Activity() {
    private lateinit var playback: PlaybackManager
    private lateinit var overlay: LinearLayout
    private lateinit var root: FrameLayout
    private var controlsVisible = true
    private var fullscreen = false
    private val handler = Handler(Looper.getMainLooper())
    private val enterFullscreen = Runnable { setFullscreen(true) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val surface = SurfaceView(this)
        root.addView(surface, FrameLayout.LayoutParams(-1, -1))
        playback = PlaybackManager(this)
        playback.attach(surface)

        overlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 18, 24, 18)
            setBackgroundColor(0xB5101030.toInt())
        }
        val title = TextView(this).apply {
            text = intent.getStringExtra(EXTRA_TITLE) ?: "iOKoro-KoroTV"
            textSize = 20f
            setTextColor(Color.WHITE)
        }
        overlay.addView(title)
        val actions = LinearLayout(this).apply { gravity = Gravity.CENTER; orientation = LinearLayout.HORIZONTAL }
        actions.addView(action("KEMBALI") { finish() })
        actions.addView(action("PUTAR / JEDA") { togglePlayback() })
        actions.addView(action("FULLSCREEN") { setFullscreen(!fullscreen) })
        overlay.addView(actions)
        val params = FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM)
        root.addView(overlay, params)
        root.isFocusableInTouchMode = true
        root.requestFocus()
        root.setOnTouchListener { _, _ -> registerActivity(); false }
        setContentView(root)
        registerActivity()

        val url = intent.getStringExtra(EXTRA_MEDIA_URL)
        if (!url.isNullOrBlank()) playback.play(url)
    }

    private fun action(text: String, click: () -> Unit): TextView =
        TextView(this).apply {
            this.text = text
            textSize = 14f
            setTextColor(Color.WHITE)
            setPadding(18, 14, 18, 14)
            isFocusable = true
            isClickable = true
            setOnClickListener { click() }
        }

    private fun togglePlayback() {
        if (playback.isPlaying()) playback.pause() else playback.resume()
        registerActivity()
    }

    private fun registerActivity() {
        handler.removeCallbacks(enterFullscreen)
        if (!fullscreen) handler.postDelayed(enterFullscreen, 30_000L)
        if (fullscreen && !controlsVisible) showControls()
    }

    private fun setFullscreen(enabled: Boolean) {
        fullscreen = enabled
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

    private fun hideControls() {
        controlsVisible = false
        overlay.visibility = View.GONE
    }

    private fun showControls() {
        controlsVisible = true
        overlay.visibility = View.VISIBLE
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                togglePlayback()
                return true
            }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (fullscreen && !controlsVisible) showControls()
                registerActivity()
                return true
            }
            KeyEvent.KEYCODE_BACK -> {
                if (fullscreen) { setFullscreen(false); return true }
            }
        }
        registerActivity()
        return super.onKeyDown(keyCode, event)
    }

    override fun onDestroy() {
        handler.removeCallbacks(enterFullscreen)
        if (::playback.isInitialized) playback.release()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onDestroy()
    }

    companion object {
        const val EXTRA_MEDIA_URL = "media_url"
        const val EXTRA_TITLE = "media_title"
        const val EXTRA_VIDEO_ID = "media_video_id"
    }
}
