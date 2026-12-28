package dev.andikune.iokorokorotv.playback

import android.media.AudioManager
import android.media.MediaPlayer
import android.view.SurfaceView

/** Android framework fallback for API 14–15. Stream support depends on device codecs. */
class LegacyPlayerEngine : PlaybackEngine {
    private var player: MediaPlayer? = null
    private var surface: SurfaceView? = null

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
        next.setOnPreparedListener { it.start() }
        next.setOnErrorListener { mp, _, _ -> mp.reset(); true }
        try {
            next.setDataSource(url)
            next.prepareAsync()
        } catch (_: Exception) {
            next.release()
            if (player === next) player = null
        }
    }

    override fun pause() { if (isPlaying()) player?.pause() }
    override fun resume() { try { player?.start() } catch (_: IllegalStateException) { } }
    override fun stop() {
        val old = player
        player = null
        try { old?.stop() } catch (_: Exception) { }
        old?.release()
    }
    override fun release() = stop()
    override fun isPlaying(): Boolean = try { player?.isPlaying == true } catch (_: IllegalStateException) { false }
}
