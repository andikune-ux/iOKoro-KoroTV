package dev.andikune.iokorokorotv.playback

import android.content.Context
import com.google.android.exoplayer2.upstream.DataSource
import com.google.android.exoplayer2.upstream.cache.Cache
import com.google.android.exoplayer2.upstream.cache.CacheDataSource
import com.google.android.exoplayer2.upstream.cache.LeastRecentlyUsedCacheEvictor
import com.google.android.exoplayer2.upstream.cache.SimpleCache
import java.io.File

/** One process-wide 250 MiB media cache shared by playback and prefetch players. */
internal object PlaybackMediaCache {
    private const val MAX_CACHE_BYTES = 250L * 1024L * 1024L
    @Volatile private var instance: Cache? = null

    @Synchronized
    fun get(context: Context): Cache {
        val existing = instance
        if (existing != null) return existing
        val directory = File(context.applicationContext.cacheDir, "iokoro_playback_media")
        if (!directory.exists()) directory.mkdirs()
        return SimpleCache(directory, LeastRecentlyUsedCacheEvictor(MAX_CACHE_BYTES)).also {
            instance = it
        }
    }

    fun dataSourceFactory(
        context: Context,
        upstreamFactory: DataSource.Factory
    ): DataSource.Factory {
        return CacheDataSource.Factory()
            .setCache(get(context))
            .setUpstreamDataSourceFactory(upstreamFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }
}
