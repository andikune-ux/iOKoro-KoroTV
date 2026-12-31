package dev.andikune.iokorokorotv.playback

import android.content.Context
import android.os.Build
import android.view.SurfaceView
import dev.andikune.iokorokorotv.youtube.ResolvedKaraokeStream

/** Keeps API-specific player classes out of the common UI contract. */
class PlaybackManager(context: Context) {
    private val engine: PlaybackEngine =
        if (Build.VERSION.SDK_INT >= 16) {
            Class.forName("dev.andikune.iokorokorotv.playback.ExoPlayerEngine")
                .getConstructor(Context::class.java).newInstance(context.applicationContext) as PlaybackEngine
        } else {
            LegacyPlayerEngine()
        }

    fun attach(surface: SurfaceView) = engine.attachSurface(surface)
    fun play(url: String) = engine.playUrl(url)
    fun play(videoUrl: String, audioUrl: String?, videoMimeType: String? = null, audioMimeType: String? = null, videoDashManifest: String? = null, audioDashManifest: String? = null) = engine.playUrls(videoUrl, audioUrl, videoMimeType, audioMimeType, videoDashManifest, audioDashManifest)
    fun prefetchUpcoming(streams: List<ResolvedKaraokeStream>) = engine.prefetchUpcoming(streams)
    fun cancelPrefetch() = engine.cancelPrefetch()
    fun pause() = engine.pause()
    fun resume() = engine.resume()
    fun stop() = engine.stop()
    fun release() = engine.release()
    fun isPlaying(): Boolean = engine.isPlaying()
    fun durationMs(): Long = engine.durationMs()
    fun positionMs(): Long = engine.positionMs()
    fun seekTo(positionMs: Long) = engine.seekTo(positionMs)
    fun setOnCompletionListener(listener: (() -> Unit)?) = engine.setOnCompletionListener(listener)
    fun setOnErrorListener(listener: ((String) -> Unit)?) = engine.setOnErrorListener(listener)
    fun setOnStatusListener(listener: ((String?) -> Unit)?) = engine.setOnStatusListener(listener)
}
