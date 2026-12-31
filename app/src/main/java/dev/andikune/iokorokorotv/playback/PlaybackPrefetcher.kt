package dev.andikune.iokorokorotv.playback

import android.content.Context
import android.net.ConnectivityManager
import android.os.Handler
import android.os.Looper
import com.google.android.exoplayer2.ExoPlayer
import com.google.android.exoplayer2.Player
import com.google.android.exoplayer2.SimpleExoPlayer
import com.google.android.exoplayer2.DefaultLoadControl
import com.google.android.exoplayer2.upstream.DefaultDataSource
import com.google.android.exoplayer2.upstream.DefaultHttpDataSource
import dev.andikune.iokorokorotv.youtube.ResolvedKaraokeStream
import java.util.ArrayDeque

/**
 * Warms at most two upcoming streams into the shared media cache. A single
 * lightweight preloader is used sequentially to avoid competing with playback.
 */
internal class PlaybackPrefetcher(
    context: Context,
    private val canUseNetwork: () -> Boolean,
    private val foregroundHasBuffer: () -> Boolean
) {
    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val pending = ArrayDeque<ResolvedKaraokeStream>()
    private var preloader: ExoPlayer? = null
    private var generation = 0
    private var waitingForPlayback = false

    private val upstream = DefaultDataSource.Factory(
        appContext,
        DefaultHttpDataSource.Factory()
            .setUserAgent(USER_AGENT)
            .setConnectTimeoutMs(20_000)
            .setReadTimeoutMs(35_000)
            .setAllowCrossProtocolRedirects(true)
    )
    private val cachedDataSource = PlaybackMediaCache.dataSourceFactory(appContext, upstream)

    fun replaceQueue(streams: List<ResolvedKaraokeStream>) {
        cancel()
        pending.addAll(streams.take(MAX_PREFETCH_ITEMS))
        startNext()
    }

    fun cancel() {
        generation++
        waitingForPlayback = false
        handler.removeCallbacksAndMessages(null)
        pending.clear()
        releasePreloader()
    }

    fun release() = cancel()

    private fun startNext() {
        if (preloader != null || pending.isEmpty()) return
        if (!canUseNetwork()) {
            scheduleRetry()
            return
        }
        if (!foregroundHasBuffer()) {
            if (!waitingForPlayback) {
                waitingForPlayback = true
                scheduleRetry()
            }
            return
        }
        waitingForPlayback = false
        val stream = pending.removeFirst()
        val taskGeneration = generation
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(1_000, 5_000, 500, 1_000)
            .setTargetBufferBytes(4 * 1024 * 1024)
            .build()
        val player = SimpleExoPlayer.Builder(appContext)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(
                com.google.android.exoplayer2.source.DefaultMediaSourceFactory(cachedDataSource)
            )
            .build()
        preloader = player
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (taskGeneration != generation) return
                if (playbackState == Player.STATE_READY || playbackState == Player.STATE_ENDED) {
                    releasePreloader()
                    handler.postDelayed({ if (taskGeneration == generation) startNext() }, 250L)
                }
            }

            override fun onPlayerError(error: com.google.android.exoplayer2.PlaybackException) {
                if (taskGeneration != generation) return
                releasePreloader()
                handler.postDelayed({ if (taskGeneration == generation) startNext() }, 500L)
            }
        })
        try {
            player.setMediaSource(PlaybackMediaSourceFactory.create(appContext, cachedDataSource, stream))
            player.prepare()
            player.playWhenReady = false
        } catch (_: Exception) {
            releasePreloader()
            handler.postDelayed({ if (taskGeneration == generation) startNext() }, 500L)
        }
    }

    private fun scheduleRetry() {
        val taskGeneration = generation
        handler.postDelayed({
            if (taskGeneration == generation) startNext()
        }, RETRY_DELAY_MS)
    }

    private fun releasePreloader() {
        val old = preloader
        preloader = null
        try { old?.stop() } catch (_: Exception) { }
        try { old?.release() } catch (_: Exception) { }
    }

    private fun hasConnectedNetwork(): Boolean {
        val manager = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        return try { manager.activeNetworkInfo?.isConnected == true } catch (_: SecurityException) { false }
    }

    companion object {
        private const val MAX_PREFETCH_ITEMS = 2
        private const val RETRY_DELAY_MS = 2_000L
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 Chrome/128.0 Mobile Safari/537.36 iOKoro-KoroTV"
    }
}
