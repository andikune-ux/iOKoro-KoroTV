package dev.andikune.iokorokorotv.playback

import android.view.SurfaceView
import dev.andikune.iokorokorotv.youtube.ResolvedKaraokeStream

interface PlaybackEngine {
    fun attachSurface(surface: SurfaceView)
    fun playUrl(url: String)
    fun prefetchUpcoming(streams: List<ResolvedKaraokeStream>) {}
    fun cancelPrefetch() {}
    fun playUrls(videoUrl: String, audioUrl: String?, videoMimeType: String? = null, audioMimeType: String? = null, videoDashManifest: String? = null, audioDashManifest: String? = null) { playUrl(videoUrl) }
    fun pause()
    fun resume()
    fun stop()
    fun release()
    fun isPlaying(): Boolean
    fun durationMs(): Long
    fun positionMs(): Long
    fun seekTo(positionMs: Long)
    fun setOnCompletionListener(listener: (() -> Unit)?)
    fun setOnErrorListener(listener: ((String) -> Unit)?)
    fun setOnStatusListener(listener: ((String?) -> Unit)?)
}
