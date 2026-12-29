package dev.andikune.iokorokorotv.playback

import android.content.Context
import android.view.SurfaceView
import com.google.android.exoplayer2.ExoPlayer
import com.google.android.exoplayer2.MediaItem
import com.google.android.exoplayer2.SimpleExoPlayer
import com.google.android.exoplayer2.C
import com.google.android.exoplayer2.Player
import com.google.android.exoplayer2.PlaybackException
import com.google.android.exoplayer2.upstream.DefaultDataSource
import com.google.android.exoplayer2.upstream.DefaultHttpDataSource
import com.google.android.exoplayer2.source.DefaultMediaSourceFactory
import com.google.android.exoplayer2.source.MergingMediaSource

/** ExoPlayer 2.19.1 engine. Loaded only on API 16 and newer. */
class ExoPlayerEngine(context: Context) : PlaybackEngine {
    private val appContext = context.applicationContext
    private var completionListener: (() -> Unit)? = null
    private var errorListener: ((String) -> Unit)? = null
    private var statusListener: ((String?) -> Unit)? = null
    private val httpDataSourceFactory = DefaultHttpDataSource.Factory()
        .setUserAgent(USER_AGENT)
        .setConnectTimeoutMs(20_000)
        .setReadTimeoutMs(35_000)
        .setAllowCrossProtocolRedirects(true)
    private val mediaDataSourceFactory = DefaultDataSource.Factory(appContext, httpDataSourceFactory)
    private var player: ExoPlayer = SimpleExoPlayer.Builder(appContext)
        .setMediaSourceFactory(DefaultMediaSourceFactory(mediaDataSourceFactory))
        .build().also { exoPlayer ->
        exoPlayer.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_BUFFERING -> statusListener?.invoke("Memuat stream…")
                    Player.STATE_READY -> statusListener?.invoke(null)
                    Player.STATE_ENDED -> completionListener?.invoke()
                }
            }
            override fun onPlayerError(error: PlaybackException) {
                val cause = error.cause?.message
                val detail = error.message ?: error.errorCodeName
                errorListener?.invoke(if (!cause.isNullOrBlank()) "$detail ($cause)" else detail)
            }
        })
    }

    override fun attachSurface(surface: SurfaceView) {
        player.setVideoSurfaceView(surface)
    }

    override fun playUrl(url: String) = playUrls(url, null)

    override fun playUrls(videoUrl: String, audioUrl: String?, videoMimeType: String?, audioMimeType: String?) {
        fun mediaItem(url: String, mimeType: String?): MediaItem {
            val builder = MediaItem.Builder().setUri(url)
            if (!mimeType.isNullOrBlank()) builder.setMimeType(mimeType)
            return builder.build()
        }
        if (audioUrl.isNullOrBlank()) {
            player.setMediaSource(DefaultMediaSourceFactory(mediaDataSourceFactory)
                .createMediaSource(mediaItem(videoUrl, videoMimeType)))
        } else {
            val factory = DefaultMediaSourceFactory(mediaDataSourceFactory)
            val videoSource = factory.createMediaSource(mediaItem(videoUrl, videoMimeType))
            val audioSource = factory.createMediaSource(mediaItem(audioUrl, audioMimeType))
            player.setMediaSource(MergingMediaSource(videoSource, audioSource))
        }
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

    companion object {
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 Chrome/128.0 Mobile Safari/537.36 iOKoro-KoroTV"
    }
}
