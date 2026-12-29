package dev.andikune.iokorokorotv.youtube

import java.net.HttpURLConnection
import android.os.Build
import java.net.URL
import java.io.ByteArrayOutputStream
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.VideoStream
import org.schabi.newpipe.extractor.stream.AudioStream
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
                fun supportedDelivery(method: DeliveryMethod): Boolean {
                    if (method == DeliveryMethod.PROGRESSIVE_HTTP) return true
                    if (Build.VERSION.SDK_INT < 16) return false
                    return method.name == "HLS" || method.name == "DASH"
                }
                fun validStream(url: String, isUrl: Boolean, method: DeliveryMethod): Boolean =
                    isUrl && url.startsWith("https://", true) && supportedDelivery(method)
                fun mimeFor(method: DeliveryMethod): String? = when (method.name) {
                    "HLS" -> "application/x-mpegURL"
                    "DASH" -> "application/dash+xml"
                    else -> null
                }
                fun heightScore(height: Int): Int = when {
                    height <= 0 -> Int.MAX_VALUE
                    height <= maxPreferredHeight -> maxPreferredHeight - height
                    else -> 1000 + height - maxPreferredHeight
                }

                val muxedStream = info.videoStreams
                    .filter { validStream(it.content, it.isUrl, it.deliveryMethod) && !it.isVideoOnly() }
                    .minByOrNull { heightScore(it.height) }

                // API 16+ supports adaptive HLS/DASH and progressive tracks. Pair audio only
                // when both tracks use the same delivery protocol to avoid incompatible timelines.
                // NewPipe keeps video-only formats in a dedicated collection.
                // They are not part of info.videoStreams.
                val separateVideo = if (Build.VERSION.SDK_INT >= 16) {
                    info.videoOnlyStreams
                        .filter { validStream(it.content, it.isUrl, it.deliveryMethod) }
                        .minByOrNull { heightScore(it.height) }
                } else null
                val separateAudio = if (separateVideo != null) {
                    info.audioStreams
                        .filter {
                            validStream(it.content, it.isUrl, it.deliveryMethod) &&
                                it.deliveryMethod == separateVideo.deliveryMethod
                        }
                        .maxByOrNull { it.averageBitrate }
                } else null

                val useSeparateTracks = separateVideo != null && separateAudio != null
                val adaptiveManifest = if (Build.VERSION.SDK_INT >= 16) {
                    when {
                        info.hlsUrl.startsWith("https://", true) ->
                            info.hlsUrl to "application/x-mpegURL"
                        info.dashMpdUrl.startsWith("https://", true) ->
                            info.dashMpdUrl to "application/dash+xml"
                        else -> null
                    }
                } else null

                val selectedVideo = if (useSeparateTracks) separateVideo else muxedStream
                when {
                    selectedVideo != null -> ResolvedKaraokeStream(
                        streamUrl = selectedVideo.content,
                        audioStreamUrl = if (useSeparateTracks) separateAudio?.content else null,
                        videoMimeType = mimeFor(selectedVideo.deliveryMethod),
                        audioMimeType = if (useSeparateTracks) separateAudio?.let { mimeFor(it.deliveryMethod) } else null,
                        title = info.name,
                        channelName = info.uploaderName,
                        durationSeconds = info.duration.coerceAtLeast(0L)
                    )
                    adaptiveManifest != null -> ResolvedKaraokeStream(
                        streamUrl = adaptiveManifest.first,
                        videoMimeType = adaptiveManifest.second,
                        title = info.name,
                        channelName = info.uploaderName,
                        durationSeconds = info.duration.coerceAtLeast(0L)
                    )
                    Build.VERSION.SDK_INT < 16 -> throw IllegalStateException(
                        "Perangkat Android 14–15 memerlukan stream progressive dengan audio gabungan. Video ini hanya menyediakan format adaptif."
                    )
                    else -> throw IllegalStateException(
                        "NewPipe tidak mengembalikan URL stream yang dapat diputar. Video mungkin memerlukan token atau metode ekstraksi YouTube yang lebih baru."
                    )
                }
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
