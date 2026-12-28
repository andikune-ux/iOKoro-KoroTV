package dev.andikune.iokorokorotv.playback

import android.media.AudioManager
import android.media.MediaPlayer
import android.view.SurfaceView
import android.view.SurfaceHolder

/** Android framework fallback for API 14–15. Stream support depends on device codecs. */
class LegacyPlayerEngine : PlaybackEngine {
    private var player: MediaPlayer? = null
    private var surface: SurfaceView? = null
    private var surfaceCallback: SurfaceHolder.Callback? = null
    private var prepared = false
    private var playWhenReady = true
    private var completed = false
    private var completionListener: (() -> Unit)? = null
    private var errorListener: ((String) -> Unit)? = null
    private var statusListener: ((String?) -> Unit)? = null

    override fun attachSurface(surface: SurfaceView) {
        this.surface?.holder?.let { oldHolder -> surfaceCallback?.let { oldHolder.removeCallback(it) } }
        this.surface = surface
        val callback = object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                player?.setDisplay(holder)
            }
            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                player?.setDisplay(holder)
            }
            override fun surfaceDestroyed(holder: SurfaceHolder) {
                try { player?.setDisplay(null) } catch (_: IllegalStateException) { }
            }
        }
        surfaceCallback = callback
        surface.holder.addCallback(callback)
        if (surface.holder.surface?.isValid == true) player?.setDisplay(surface.holder)
    }

    override fun playUrl(url: String) {
        stop()
        val next = MediaPlayer()
        player = next
        next.setAudioStreamType(AudioManager.STREAM_MUSIC)
        surface?.let { next.setDisplay(it.holder) }
        playWhenReady = true
        completed = false
        statusListener?.invoke("Memuat stream…")
        next.setOnPreparedListener {
            prepared = true
            statusListener?.invoke(null)
            if (playWhenReady) it.start()
        }
        next.setOnCompletionListener {
            prepared = true
            completed = true
            playWhenReady = false
            completionListener?.invoke()
        }
        next.setOnErrorListener { mp, what, extra ->
            prepared = false
            playWhenReady = false
            val message = "Pemutaran gagal (kode $what/$extra)."
            statusListener?.invoke(message)
            errorListener?.invoke(message)
            mp.reset()
            true
        }
        try {
            next.setDataSource(url)
            next.prepareAsync()
        } catch (error: Exception) {
            prepared = false
            val message = error.message ?: "Sumber stream tidak dapat dibuka."
            statusListener?.invoke(message)
            errorListener?.invoke(message)
            next.release()
            if (player === next) player = null
        }
    }

    override fun pause() {
        playWhenReady = false
        if (isPlaying()) player?.pause()
    }
    override fun resume() {
        playWhenReady = true
        try {
            if (prepared && !isPlaying()) {
                if (completed) player?.seekTo(0)
                completed = false
                player?.start()
            }
        } catch (_: IllegalStateException) { }
    }
    override fun stop() {
        val old = player
        player = null
        prepared = false
        playWhenReady = false
        completed = false
        try { old?.stop() } catch (_: Exception) { }
        old?.release()
    }
    override fun release() {
        stop()
        surface?.holder?.let { holder -> surfaceCallback?.let { holder.removeCallback(it) } }
        surfaceCallback = null
        surface = null
    }
    override fun isPlaying(): Boolean = try { player?.isPlaying == true } catch (_: IllegalStateException) { false }
    override fun durationMs(): Long = try { if (prepared) (player?.duration ?: 0).toLong().coerceAtLeast(0L) else 0L } catch (_: IllegalStateException) { 0L }
    override fun positionMs(): Long = try { if (prepared) (player?.currentPosition ?: 0).toLong().coerceAtLeast(0L) else 0L } catch (_: IllegalStateException) { 0L }
    override fun setOnCompletionListener(listener: (() -> Unit)?) { completionListener = listener }
    override fun setOnErrorListener(listener: ((String) -> Unit)?) { errorListener = listener }
    override fun setOnStatusListener(listener: ((String?) -> Unit)?) { statusListener = listener }
    override fun seekTo(positionMs: Long) {
        try {
            if (prepared) player?.seekTo(positionMs.coerceIn(0L, durationMs()).toInt())
        } catch (_: IllegalStateException) { }
    }
}
