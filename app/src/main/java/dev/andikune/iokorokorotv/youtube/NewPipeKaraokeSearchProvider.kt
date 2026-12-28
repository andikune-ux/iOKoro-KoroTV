package dev.andikune.iokorokorotv.youtube

import okhttp3.OkHttpClient
import okhttp3.Request
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request as ExtractorRequest
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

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
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    @Volatile private var initialized = false

    @Synchronized
    private fun initializeExtractor() {
        if (initialized) return
        val downloader = object : Downloader() {
            override fun execute(request: ExtractorRequest): Response {
                val body = request.dataToSend()?.let {
                    okhttp3.RequestBody.create(null, it)
                }
                val builder = Request.Builder()
                    .url(request.url())
                    .method(request.httpMethod(), body)
                    .header("User-Agent", USER_AGENT)
                request.headers().forEach { (name, values) ->
                    builder.removeHeader(name)
                    values.forEach { builder.addHeader(name, it) }
                }
                client.newCall(builder.build()).execute().use { response ->
                    return Response(
                        response.code,
                        response.message,
                        response.headers.toMultimap(),
                        response.body?.string().orEmpty(),
                        response.request.url.toString()
                    )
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
