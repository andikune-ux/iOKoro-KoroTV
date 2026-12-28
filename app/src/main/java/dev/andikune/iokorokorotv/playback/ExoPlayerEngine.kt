package dev.andikune.iokorokorotv.playback

import android.content.Context
import android.view.SurfaceView
import com.google.android.exoplayer2.ExoPlayer
import com.google.android.exoplayer2.MediaItem
import com.google.android.exoplayer2.SimpleExoPlayer
import com.google.android.exoplayer2.C
import com.google.android.exoplayer2.Player
import com.google.android.exoplayer2.PlaybackException

/** ExoPlayer 2.19.1 engine. Loaded only on API 16 and newer. */
class ExoPlayerEngine(context: Context) : PlaybackEngine {
    private val appContext = context.applicationContext
    private var completionListener: (() -> Unit)? = null
    private var errorListener: ((String) -> Unit)? = null
    private var statusListener: ((String?) -> Unit)? = null
    private var player: ExoPlayer = SimpleExoPlayer.Builder(appContext).build().also { exoPlayer ->
        exoPlayer.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_BUFFERING -> statusListener?.invoke("Memuat stream…")
                    Player.STATE_READY -> statusListener?.invoke(null)
                    Player.STATE_ENDED -> completionListener?.invoke()
                }
            }
            override fun onPlayerError(error: PlaybackException) {
                errorListener?.invoke(error.message ?: "Pemutaran stream gagal.")
            }
        })
    }

    override fun attachSurface(surface: SurfaceView) {
        player.setVideoSurfaceView(surface)
    }

    override fun playUrl(url: String) {
        player.setMediaItem(MediaItem.fromUri(url))
        player.prepare()
        player.playWhenReady = true
    }

    override fun pause() { player.playWhenReady = false }
    override fun resume() { player.playWhenReady = true }
    override fun stop() { player.stop(); player.clearMediaItems() }
    override fun release() { player.release() }
    override fun isPlaying(): Boolean = player.isPlaying
    override fun durationMs(): Long = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
    override fun positionMs(): Long = player.currentPosition.coerceAtLeast(0L)
    override fun setOnCompletionListener(listener: (() -> Unit)?) { completionListener = listener }
    override fun setOnErrorListener(listener: ((String) -> Unit)?) { errorListener = listener }
    override fun setOnStatusListener(listener: ((String?) -> Unit)?) { statusListener = listener }
    override fun seekTo(positionMs: Long) {
        val duration = durationMs()
        player.seekTo(if (duration > 0L) positionMs.coerceIn(0L, duration) else positionMs.coerceAtLeast(0L))
    }
}
