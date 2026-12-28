package dev.andikune.iokorokorotv.youtube

import java.net.HttpURLConnection
import java.net.URL
import java.io.ByteArrayOutputStream
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request as ExtractorRequest
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import java.util.concurrent.Executors

data class ResolvedKaraokeStream(
    val streamUrl: String,
    val title: String,
    val channelName: String,
    val durationSeconds: Long
)

/**
 * Search/stream resolution adapter following iOMus NewPipeExtractor flow.
 * Playback remains owned by iOKoro-KoroTV's PlayerActivity and PlaybackManager.
 */
class NewPipeKaraokeSearchProvider : KaraokeSearchProvider {
    private val executor = Executors.newSingleThreadExecutor()
    @Volatile private var initialized = false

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
        val terms = KaraokeQuery.build(query)
        if (terms.isEmpty()) {
            callback(Result.success(emptyList()))
            return
        }
        executor.execute {
            val result = runCatching {
                initializeExtractor()
                val service = NewPipe.getService("YouTube")
                val found = LinkedHashMap<String, KaraokeSearchResult>()
                terms.forEach { term ->
                    val handler = service.searchQHFactory.fromQuery(
                        term,
                        listOf(YoutubeSearchQueryHandlerFactory.MUSIC_SONGS),
                        ""
                    )
                    val extractor = service.getSearchExtractor(handler)
                    extractor.fetchPage()
                    extractor.initialPage.items.forEach { item ->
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
                }
                found.values.toList()
            }
            callback(result)
        }
    }

    fun resolve(sourceUrl: String, callback: (Result<ResolvedKaraokeStream>) -> Unit) {
        executor.execute {
            val result = runCatching {
                initializeExtractor()
                val info = StreamInfo.getInfo(sourceUrl)
                val stream = info.videoStreams
                    .filter { it.isUrl && it.content.startsWith("http", true) }
                    .maxByOrNull { it.height }
                    ?: throw IllegalStateException("Tidak ada stream video karaoke yang dapat diputar.")
                ResolvedKaraokeStream(
                    streamUrl = stream.content,
                    title = info.name,
                    channelName = info.uploaderName,
                    durationSeconds = info.duration.coerceAtLeast(0L)
                )
            }
            callback(result)
        }
    }

    companion object {
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 Chrome/128.0 Mobile Safari/537.36 iOKoro-KoroTV"
    }
}
