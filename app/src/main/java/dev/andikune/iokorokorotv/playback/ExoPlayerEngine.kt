package dev.andikune.iokorokorotv.playback

import android.content.Context
import android.net.ConnectivityManager
import android.view.SurfaceView
import com.google.android.exoplayer2.C
import com.google.android.exoplayer2.DefaultLoadControl
import com.google.android.exoplayer2.ExoPlayer
import com.google.android.exoplayer2.Player
import com.google.android.exoplayer2.PlaybackException
import com.google.android.exoplayer2.SimpleExoPlayer
import com.google.android.exoplayer2.upstream.DefaultDataSource
import com.google.android.exoplayer2.upstream.DefaultHttpDataSource
import dev.andikune.iokorokorotv.youtube.ResolvedKaraokeStream

/** ExoPlayer 2.19.1 engine with bounded disk cache and network-aware prefetch. */
class ExoPlayerEngine(context: Context) : PlaybackEngine {
    private val appContext = context.applicationContext
    private var completionListener: (() -> Unit)? = null
    private var errorListener: ((String) -> Unit)? = null
    private var statusListener: ((String?) -> Unit)? = null

    private val upstreamDataSourceFactory = DefaultDataSource.Factory(
        appContext,
        DefaultHttpDataSource.Factory()
            .setUserAgent(USER_AGENT)
            .setConnectTimeoutMs(20_000)
            .setReadTimeoutMs(35_000)
            .setAllowCrossProtocolRedirects(true)
    )
    private val cachedDataSourceFactory =
        PlaybackMediaCache.dataSourceFactory(appContext, upstreamDataSourceFactory)

    private val player: ExoPlayer = SimpleExoPlayer.Builder(appContext)
        .setLoadControl(
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(15_000, 50_000, 1_500, 3_000)
                .setTargetBufferBytes(24 * 1024 * 1024)
                .build()
        )
        .setMediaSourceFactory(
            com.google.android.exoplayer2.source.DefaultMediaSourceFactory(cachedDataSourceFactory)
        )
        .build()

    private val prefetcher = PlaybackPrefetcher(
        appContext,
        { networkAvailable() },
        {
            player.playbackState == Player.STATE_READY &&
                player.bufferedPosition - player.currentPosition >= PREFETCH_BUFFER_GUARD_MS
        }
    )

    init {
        player.addListener(object : Player.Listener {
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

    override fun playUrl(url: String) {
        playUrls(url, null)
    }

    override fun playUrls(
        videoUrl: String,
        audioUrl: String?,
        videoMimeType: String?,
        audioMimeType: String?,
        videoDashManifest: String?,
        audioDashManifest: String?
    ) {
        prefetcher.cancel()
        val stream = ResolvedKaraokeStream(
            streamUrl = videoUrl,
            audioStreamUrl = audioUrl,
            videoMimeType = videoMimeType,
            audioMimeType = audioMimeType,
            videoDashManifest = videoDashManifest,
            audioDashManifest = audioDashManifest,
            title = "",
            channelName = "",
            durationSeconds = 0L
        )
        player.setMediaSource(PlaybackMediaSourceFactory.create(appContext, cachedDataSourceFactory, stream))
        player.prepare()
        player.playWhenReady = true
    }

    override fun prefetchUpcoming(streams: List<ResolvedKaraokeStream>) {
        prefetcher.replaceQueue(streams)
    }

    override fun cancelPrefetch() {
        prefetcher.cancel()
    }

    private fun networkAvailable(): Boolean {
        val manager = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        return try { manager.activeNetworkInfo?.isConnected == true } catch (_: SecurityException) { false }
    }

    override fun pause() { player.playWhenReady = false }
    override fun resume() { player.playWhenReady = true }
    override fun stop() {
        prefetcher.cancel()
        player.stop()
        player.clearMediaItems()
    }
    override fun release() {
        prefetcher.release()
        player.release()
    }
    override fun isPlaying(): Boolean = player.isPlaying
    override fun durationMs(): Long =
        player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
    override fun positionMs(): Long = player.currentPosition.coerceAtLeast(0L)
    override fun setOnCompletionListener(listener: (() -> Unit)?) { completionListener = listener }
    override fun setOnErrorListener(listener: ((String) -> Unit)?) { errorListener = listener }
    override fun setOnStatusListener(listener: ((String?) -> Unit)?) { statusListener = listener }
    override fun seekTo(positionMs: Long) {
        val duration = durationMs()
        player.seekTo(if (duration > 0L) positionMs.coerceIn(0L, duration) else positionMs.coerceAtLeast(0L))
    }

    companion object {
        private const val PREFETCH_BUFFER_GUARD_MS = 8_000L
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 Chrome/128.0 Mobile Safari/537.36 iOKoro-KoroTV"
    }
}
