package dev.andikune.iokorokorotv.playback

import android.content.Context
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
    private val prefetchLimit: () -> Int,
    private val foregroundHasBuffer: () -> Boolean
) {
    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val pending = ArrayDeque<ResolvedKaraokeStream>()
    private var preloader: ExoPlayer? = null
    private var generation = 0
    private var retryAttempts = 0
    private var completedItems = 0
    private var currentStream: ResolvedKaraokeStream? = null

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
        completedItems = 0
        startNext()
    }

    /**
     * Called when Android reports a connectivity/capability change. An active
     * prefetch is returned to the front of the queue if its network budget is
     * no longer available, while already cached items remain completed.
     */
    fun onNetworkChanged() {
        val allowedItems = prefetchLimit().coerceIn(0, MAX_PREFETCH_ITEMS)
        val pauseActivePrefetch = preloader != null &&
            (allowedItems == 0 || completedItems >= allowedItems)
        if (pauseActivePrefetch) {
            currentStream?.let(pending::addFirst)
            currentStream = null
            releasePreloader()
        }
        // Do not invalidate an active preloader when the network budget still
        // permits it; its listener owns the next queue transition.
        if (preloader == null) {
            generation++
            handler.removeCallbacksAndMessages(null)
            retryAttempts = 0
            startNext()
        }
    }

    fun cancel() {
        generation++
        handler.removeCallbacksAndMessages(null)
        pending.clear()
        retryAttempts = 0
        completedItems = 0
        currentStream = null
        releasePreloader()
    }

    fun release() = cancel()

    private fun startNext() {
        if (preloader != null || pending.isEmpty()) return
        val allowedItems = prefetchLimit().coerceIn(0, MAX_PREFETCH_ITEMS)
        if (allowedItems == 0) {
            scheduleRetry()
            return
        }
        if (completedItems >= allowedItems) return
        if (!foregroundHasBuffer()) {
            scheduleRetry()
            return
        }

        retryAttempts = 0
        val stream = pending.removeFirst()
        currentStream = stream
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
                    currentStream = null
                    completedItems++
                    releasePreloader()
                    handler.postDelayed({ if (taskGeneration == generation) startNext() }, 250L)
                }
            }

            override fun onPlayerError(error: com.google.android.exoplayer2.PlaybackException) {
                if (taskGeneration != generation) return
                currentStream = null
                releasePreloader()
                handler.postDelayed({ if (taskGeneration == generation) startNext() }, 500L)
            }
        })
        try {
            player.setMediaSource(PlaybackMediaSourceFactory.create(appContext, cachedDataSource, stream))
            player.prepare()
            player.playWhenReady = false
        } catch (_: Exception) {
            currentStream = null
            releasePreloader()
            handler.postDelayed({ if (taskGeneration == generation) startNext() }, 500L)
        }
    }

    private fun scheduleRetry() {
        val delayMs = (RETRY_BASE_DELAY_MS * (1L shl retryAttempts.coerceAtMost(3)))
            .coerceAtMost(RETRY_MAX_DELAY_MS)
        retryAttempts = (retryAttempts + 1).coerceAtMost(4)
        val taskGeneration = generation
        handler.postDelayed({
            if (taskGeneration == generation) startNext()
        }, delayMs)
    }

    private fun releasePreloader() {
        val old = preloader
        preloader = null
        try { old?.stop() } catch (_: Exception) { }
        try { old?.release() } catch (_: Exception) { }
    }

    companion object {
        private const val MAX_PREFETCH_ITEMS = 2
        private const val RETRY_BASE_DELAY_MS = 2_000L
        private const val RETRY_MAX_DELAY_MS = 16_000L
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 Chrome/128.0 Mobile Safari/537.36 iOKoro-KoroTV"
    }
}
