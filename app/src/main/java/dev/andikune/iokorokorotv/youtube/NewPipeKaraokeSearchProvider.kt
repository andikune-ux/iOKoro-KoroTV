package dev.andikune.iokorokorotv.youtube

import java.net.HttpURLConnection
import android.os.Build
import java.net.URL
import java.io.ByteArrayOutputStream
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.VideoStream
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.Stream
import org.schabi.newpipe.extractor.services.youtube.dashmanifestcreators.YoutubeOtfDashManifestCreator
import org.schabi.newpipe.extractor.services.youtube.dashmanifestcreators.YoutubeProgressiveDashManifestCreator
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request as ExtractorRequest
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.util.concurrent.Executors
import java.util.concurrent.ExecutorService
import java.util.concurrent.Future
import java.util.Locale

data class ResolvedKaraokeStream(
    val streamUrl: String,
    val audioStreamUrl: String? = null,
    val videoMimeType: String? = null,
    val audioMimeType: String? = null,
    val videoDashManifest: String? = null,
    val audioDashManifest: String? = null,
    val title: String,
    val channelName: String,
    val durationSeconds: Long
)

/**
 * Search/stream resolution adapter following iOMus NewPipeExtractor flow.
 * Playback remains owned by iOKoro-KoroTV's PlayerActivity and PlaybackManager.
 */
class NewPipeKaraokeSearchProvider : KaraokeSearchProvider {
    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
    @Volatile private var initialized = false
    private val searchCache = LinkedHashMap<String, Pair<Long, List<KaraokeSearchResult>>>()
    @Volatile private var searchTask: Future<*>? = null

    @Synchronized
    private fun initializeExtractor() {
        if (initialized) return
        val downloader = object : Downloader() {
            override fun execute(request: ExtractorRequest): Response {
                val connection = (URL(request.url()).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20_000
                    readTimeout = 35_000
                    instanceFollowRedirects = true
                    requestMethod = request.httpMethod()
                    setRequestProperty("User-Agent", USER_AGENT)
                    request.headers().forEach { (name, values) ->
                        values.forEach { value -> addRequestProperty(name, value) }
                    }
                }
                try {
                    val body = request.dataToSend()
                    if (body != null) {
                        connection.doOutput = true
                        connection.outputStream.use { it.write(body) }
                    }
                    val status = connection.responseCode
                    val stream = if (status >= 400) connection.errorStream else connection.inputStream
                    val responseBody = stream?.use { input ->
                        val output = ByteArrayOutputStream()
                        input.copyTo(output)
                        output.toString("UTF-8")
                    }.orEmpty()
                    val responseHeaders = LinkedHashMap<String, List<String>>()
                    connection.headerFields.forEach { (name, values) ->
                        if (name != null && values != null) responseHeaders[name] = values
                    }
                    return Response(
                        status,
                        connection.responseMessage.orEmpty(),
                        responseHeaders,
                        responseBody,
                        connection.url.toString()
                    )
                } finally {
                    connection.disconnect()
                }
            }
        }
        NewPipe.init(downloader)
        initialized = true
    }

    override fun search(query: String, callback: (Result<List<KaraokeSearchResult>>) -> Unit) {
        cancelSearch()
        val cacheKey = query.trim().toLowerCase(Locale.ROOT)
        val cached = synchronized(searchCache) { searchCache[cacheKey] }
        if (cached != null && System.currentTimeMillis() - cached.first < SEARCH_CACHE_TTL_MS) {
            callback(Result.success(cached.second))
            return
        }
        val terms = KaraokeQuery.build(query)
        if (terms.isEmpty()) {
            callback(Result.success(emptyList()))
            return
        }
        searchTask = executor.submit {
            val result = runCatching {
                initializeExtractor()
                val service = NewPipe.getService("YouTube")
                val found = LinkedHashMap<String, KaraokeSearchResult>()
                terms.forEach { term ->
                    check(!Thread.currentThread().isInterrupted) { "Pencarian dibatalkan." }
                    val handler = service.searchQHFactory.fromQuery(
                        term,
                        emptyList(),
                        ""
                    )
                    val extractor = service.getSearchExtractor(handler)
                    extractor.fetchPage()
                    var page = extractor.initialPage
                    var pageNumber = 1
                    while (pageNumber < MAX_PAGES_PER_QUERY) {
                        check(!Thread.currentThread().isInterrupted) { "Pencarian dibatalkan." }
                        page.items.forEach { item ->
                            val type = KaraokeQuery.classify(item.name)
                            if (item.infoType.name == "STREAM" && type != MatchType.OTHER) {
                                found.putIfAbsent(
                                    item.url,
                                    KaraokeSearchResult(
                                        videoId = item.url,
                                        title = item.name,
                                        channelName = (item as? org.schabi.newpipe.extractor.stream.StreamInfoItem)
                                            ?.uploaderName.orEmpty(),
                                        thumbnailUrl = item.thumbnails.firstOrNull()?.url,
                                        durationSeconds = (item as? org.schabi.newpipe.extractor.stream.StreamInfoItem)
                                            ?.duration ?: 0L,
                                        matchType = type
                                    )
                                )
                            }
                        }
                        if (!page.hasNextPage()) break
                        val nextPage = page.nextPage ?: break
                        page = runCatching { extractor.getPage(nextPage) }.getOrNull() ?: break
                        pageNumber++
                    }
                }
                found.values.toList()
            }
            if (Thread.currentThread().isInterrupted) return@submit
            if (result.isSuccess) {
                synchronized(searchCache) {
                    if (!searchCache.containsKey(cacheKey) && searchCache.size >= MAX_CACHED_QUERIES) {
                        val oldestKey = searchCache.entries.minByOrNull { it.value.first }?.key
                        if (oldestKey != null) searchCache.remove(oldestKey)
                    }
                    searchCache[cacheKey] = System.currentTimeMillis() to result.getOrThrow()
                }
            }
            callback(result)
        }
    }

    fun resolve(sourceUrl: String, callback: (Result<ResolvedKaraokeStream>) -> Unit) {
        executor.execute {
            val result = runCatching {
                initializeExtractor()
                val info = StreamInfo.getInfo(sourceUrl)
                val maxPreferredHeight = if (Build.VERSION.SDK_INT < 16) 480 else 1080
                fun supportedStream(stream: Stream): Boolean {
                    val method = stream.deliveryMethod
                    val content = stream.content
                    if (method == DeliveryMethod.TORRENT) return false
                    if (Build.VERSION.SDK_INT < 16) {
                        return method == DeliveryMethod.PROGRESSIVE_HTTP &&
                            stream.isUrl && content.startsWith("https://", true)
                    }
                    return when (method) {
                        DeliveryMethod.PROGRESSIVE_HTTP, DeliveryMethod.HLS ->
                            stream.isUrl && content.startsWith("https://", true)
                        DeliveryMethod.DASH ->
                            content.startsWith("https://", true) &&
                                (stream.isUrl || stream.itagItem != null)
                        else -> false
                    }
                }
                fun dashManifestFor(stream: Stream): String? {
                    if (Build.VERSION.SDK_INT < 16) return null
                    val itag = stream.itagItem ?: return null
                    return when (stream.deliveryMethod) {
                        DeliveryMethod.PROGRESSIVE_HTTP -> {
                            if (stream is AudioStream ||
                                (stream is VideoStream && stream.isVideoOnly())) {
                                YoutubeProgressiveDashManifestCreator.fromProgressiveStreamingUrl(
                                    stream.content, itag, info.duration
                                )
                            } else null
                        }
                        DeliveryMethod.DASH -> {
                            if (!stream.isUrl) {
                                YoutubeOtfDashManifestCreator.fromOtfStreamingUrl(
                                    stream.content, itag, info.duration
                                )
                            } else null
                        }
                        else -> null
                    }
                }
                fun mimeFor(stream: Stream, dashManifest: String?): String? = when {
                    dashManifest != null -> "application/dash+xml"
                    stream.deliveryMethod == DeliveryMethod.HLS -> "application/x-mpegURL"
                    stream.deliveryMethod == DeliveryMethod.DASH -> "application/dash+xml"
                    else -> null
                }
                fun heightScore(height: Int): Int = when {
                    height <= 0 -> Int.MAX_VALUE
                    height <= maxPreferredHeight -> maxPreferredHeight - height
                    else -> 1000 + height - maxPreferredHeight
                }

                // Follow NewPipe's resolver model: normal and video-only tracks are separate lists.
                // YouTube progressive audio/video-only and OTF DASH tracks need generated MPD
                // manifests; their content is not always a directly playable manifest URL.
                val muxedStream = info.videoStreams
                    .filter { supportedStream(it) && !it.isVideoOnly() }
                    .minByOrNull { heightScore(it.height) }

                val separateVideo = if (Build.VERSION.SDK_INT >= 16) {
                    info.videoOnlyStreams
                        .filter { supportedStream(it) }
                        .minByOrNull { heightScore(it.height) }
                } else null

                val separateAudio = if (separateVideo != null) {
                    info.audioStreams
                        .filter { supportedStream(it) }
                        .maxByOrNull { it.averageBitrate }
                } else null

                val useSeparateTracks = separateVideo != null && separateAudio != null
                val selectedVideo: Stream = (if (useSeparateTracks) separateVideo else muxedStream)
                    ?: throw IllegalStateException(
                        if (Build.VERSION.SDK_INT < 16)
                            "Perangkat Android 14–15 memerlukan stream progressive dengan audio gabungan."
                        else
                            "NewPipe tidak menyediakan track video yang dapat diputar untuk video ini."
                    )
                val selectedAudio: Stream? = if (useSeparateTracks) separateAudio else null
                val videoManifest = dashManifestFor(selectedVideo)
                val audioManifest = selectedAudio?.let { dashManifestFor(it) }

                ResolvedKaraokeStream(
                    streamUrl = selectedVideo.content,
                    audioStreamUrl = selectedAudio?.content,
                    videoMimeType = mimeFor(selectedVideo, videoManifest),
                    audioMimeType = selectedAudio?.let { mimeFor(it, audioManifest) },
                    videoDashManifest = videoManifest,
                    audioDashManifest = audioManifest,
                    title = info.name,
                    channelName = info.uploaderName,
                    durationSeconds = info.duration.coerceAtLeast(0L)
                )
            }
            callback(result)
        }
    }

    fun cancelSearch() {
        searchTask?.cancel(true)
        searchTask = null
    }

    fun shutdown() {
        cancelSearch()
        executor.shutdownNow()
    }

    companion object {
        private const val SEARCH_CACHE_TTL_MS = 5 * 60 * 1000L
        private const val MAX_CACHED_QUERIES = 30
        private const val MAX_PAGES_PER_QUERY = 2
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 Chrome/128.0 Mobile Safari/537.36 iOKoro-KoroTV"
    }
}
