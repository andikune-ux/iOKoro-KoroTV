package dev.andikune.iokorokorotv.playback

import android.content.Context
import android.view.SurfaceView
import com.google.android.exoplayer2.ExoPlayer
import com.google.android.exoplayer2.MediaItem
import com.google.android.exoplayer2.SimpleExoPlayer

/** ExoPlayer 2.19.1 engine. Loaded only on API 16 and newer. */
class ExoPlayerEngine(context: Context) : PlaybackEngine {
    private val appContext = context.applicationContext
    private var player: ExoPlayer = SimpleExoPlayer.Builder(appContext).build()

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
}
