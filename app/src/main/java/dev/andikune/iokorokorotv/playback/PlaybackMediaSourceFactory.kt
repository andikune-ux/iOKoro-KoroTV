package dev.andikune.iokorokorotv.playback

import android.content.Context
import android.net.Uri
import com.google.android.exoplayer2.MediaItem
import com.google.android.exoplayer2.source.MediaSource
import com.google.android.exoplayer2.source.MergingMediaSource
import com.google.android.exoplayer2.source.DefaultMediaSourceFactory
import com.google.android.exoplayer2.source.dash.DashMediaSource
import com.google.android.exoplayer2.source.dash.DefaultDashChunkSource
import com.google.android.exoplayer2.source.dash.manifest.DashManifestParser
import com.google.android.exoplayer2.upstream.DataSource
import dev.andikune.iokorokorotv.youtube.ResolvedKaraokeStream
import java.io.ByteArrayInputStream

/** Builds the same cached media source for foreground playback and background prefetch. */
internal object PlaybackMediaSourceFactory {
    fun create(
        context: Context,
        dataSourceFactory: DataSource.Factory,
        stream: ResolvedKaraokeStream
    ): MediaSource {
        fun item(url: String, mimeType: String?): MediaItem {
            val builder = MediaItem.Builder().setUri(url)
            if (!mimeType.isNullOrBlank()) builder.setMimeType(mimeType)
            return builder.build()
        }

        fun source(url: String, mimeType: String?, manifest: String?): MediaSource {
            if (!manifest.isNullOrBlank()) {
                val parsed = DashManifestParser().parse(
                    Uri.parse(url),
                    ByteArrayInputStream(manifest.toByteArray(Charsets.UTF_8))
                )
                return DashMediaSource.Factory(
                    DefaultDashChunkSource.Factory(dataSourceFactory),
                    dataSourceFactory
                ).createMediaSource(parsed, item(url, "application/dash+xml"))
            }
            return DefaultMediaSourceFactory(dataSourceFactory)
                .createMediaSource(item(url, mimeType))
        }

        val video = source(stream.streamUrl, stream.videoMimeType, stream.videoDashManifest)
        val audioUrl = stream.audioStreamUrl
        if (audioUrl.isNullOrBlank()) return video
        return MergingMediaSource(
            video,
            source(audioUrl, stream.audioMimeType, stream.audioDashManifest)
        )
    }
}
