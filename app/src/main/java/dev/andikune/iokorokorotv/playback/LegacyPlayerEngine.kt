package dev.andikune.iokorokorotv.playback

import android.media.AudioManager
import android.media.MediaPlayer
import android.view.SurfaceView

/** Android framework fallback for API 14–15. Stream support depends on device codecs. */
class LegacyPlayerEngine : PlaybackEngine {
    private var player: MediaPlayer? = null
    private var surface: SurfaceView? = null
    private var prepared = false
    private var completionListener: (() -> Unit)? = null
    private var errorListener: ((String) -> Unit)? = null
    private var statusListener: ((String?) -> Unit)? = null

    override fun attachSurface(surface: SurfaceView) {
        this.surface = surface
        player?.setDisplay(surface.holder)
    }

    override fun playUrl(url: String) {
        stop()
        val next = MediaPlayer()
        player = next
        next.setAudioStreamType(AudioManager.STREAM_MUSIC)
        surface?.let { next.setDisplay(it.holder) }
        statusListener?.invoke("Memuat stream…")
        next.setOnPreparedListener { prepared = true; statusListener?.invoke(null); it.start() }
        next.setOnCompletionListener { prepared = true; completionListener?.invoke() }
        next.setOnErrorListener { mp, what, extra ->
            prepared = false
            val message = "Pemutaran gagal (kode $what/$extra)."
            statusListener?.invoke(message)
            errorListener?.invoke(message)
            mp.reset()
            true
        }
        try {
            next.setDataSource(url)
            next.prepareAsync()
        } catch (_: Exception) {
            prepared = false
            next.release()
            if (player === next) player = null
        }
    }

    override fun pause() { if (isPlaying()) player?.pause() }
    override fun resume() { try { if (prepared) player?.start() } catch (_: IllegalStateException) { } }
    override fun stop() {
        val old = player
        player = null
        prepared = false
        try { old?.stop() } catch (_: Exception) { }
        old?.release()
    }
    override fun release() = stop()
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
