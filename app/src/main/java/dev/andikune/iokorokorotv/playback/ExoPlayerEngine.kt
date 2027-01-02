package dev.andikune.iokorokorotv.playback

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Network
import android.os.Handler
import android.os.Looper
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
        { networkPrefetchLimit() },
        {
            player.playbackState == Player.STATE_READY &&
                player.bufferedPosition - player.currentPosition >= PREFETCH_BUFFER_GUARD_MS
        }
    )
    private val mainHandler = Handler(Looper.getMainLooper())
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    // NetworkCallback is API 21+, and registration is deliberately guarded by SDK_INT >= 24.
    @SuppressLint("NewApi")
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        private fun notifyPrefetcher() {
            mainHandler.post { prefetcher.onNetworkChanged() }
        }

        override fun onAvailable(network: Network) = notifyPrefetcher()
        override fun onLost(network: Network) = notifyPrefetcher()
        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) =
            notifyPrefetcher()
    }
    private var networkCallbackRegistered = false

    init {
        if (android.os.Build.VERSION.SDK_INT >= 24 && connectivityManager != null) {
            try {
                connectivityManager.registerDefaultNetworkCallback(networkCallback)
                networkCallbackRegistered = true
            } catch (_: RuntimeException) {
                networkCallbackRegistered = false
            }
        }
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

    /**
     * Estimate safe background-prefetch capacity from the active transport's
     * advertised downstream bandwidth. Wi-Fi and cellular are both supported;
     * slow or unavailable links reserve all bandwidth for the foreground player.
     */
    private fun networkPrefetchLimit(): Int {
        val manager = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return 0
        return try {
            if (android.os.Build.VERSION.SDK_INT >= 23) {
                val network = manager.activeNetwork ?: return 0
                val capabilities = manager.getNetworkCapabilities(network) ?: return 0
                val connected = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                if (!connected) return 0
                val wifi = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                val cellular = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
                if (!wifi && !cellular) return 0
                val downstreamKbps = capabilities.linkDownstreamBandwidthKbps
                when {
                    downstreamKbps >= FAST_NETWORK_KBPS -> 2
                    downstreamKbps >= NORMAL_NETWORK_KBPS -> 1
                    else -> 0
                }
            } else {
                @Suppress("DEPRECATION")
                if (manager.activeNetworkInfo?.isConnected == true) 1 else 0
            }
        } catch (_: SecurityException) {
            0
        } catch (_: RuntimeException) {
            0
        }
    }

    override fun pause() { player.playWhenReady = false }
    override fun resume() { player.playWhenReady = true }
    override fun stop() {
        prefetcher.cancel()
        player.stop()
        player.clearMediaItems()
    }
    @SuppressLint("NewApi")
    override fun release() {
        if (networkCallbackRegistered) {
            try {
                connectivityManager?.unregisterNetworkCallback(networkCallback)
            } catch (_: RuntimeException) {
                // The system may already have removed the callback.
            }
            networkCallbackRegistered = false
        }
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
        private const val NORMAL_NETWORK_KBPS = 2_000
        private const val FAST_NETWORK_KBPS = 8_000
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 Chrome/128.0 Mobile Safari/537.36 iOKoro-KoroTV"
    }
}
