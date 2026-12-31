package dev.andikune.iokorokorotv.youtube

import android.os.Build
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import okhttp3.OkHttpClient
import okhttp3.Request as OkHttpRequest
import okhttp3.RequestBody
import java.util.concurrent.TimeUnit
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
import java.util.concurrent.atomic.AtomicInteger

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
 * Playback is owned by MainActivity's PersistentPlayerPanel and PlaybackManager.
 */
class NewPipeKaraokeSearchProvider(private val appContext: Context? = null) : KaraokeSearchProvider {
    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
    private val searchCoordinator: ExecutorService = Executors.newCachedThreadPool()
    private val searchExecutor: ExecutorService = Executors.newFixedThreadPool(3)
    private val searchGeneration = AtomicInteger(0)
    private val searchTasks = java.util.Collections.synchronizedList(mutableListOf<Future<*>>())
    private val recommendationExecutor: ExecutorService = Executors.newFixedThreadPool(3)
    private val recommendationGeneration = AtomicInteger(0)
    private val recommendationTasks = java.util.Collections.synchronizedList(mutableListOf<Future<*>>())
    @Volatile private var initialized = false
    private val searchCache = LinkedHashMap<String, Pair<Long, List<KaraokeSearchResult>>>()
    private val streamCache = LinkedHashMap<String, Pair<Long, ResolvedKaraokeStream>>()
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()
    @Volatile private var searchTask: Future<*>? = null
    private val resolveGeneration = AtomicInteger(0)
    @Volatile private var resolveTask: Future<*>? = null

    @Synchronized
    private fun initializeExtractor() {
        if (initialized) return
        // Same downloader pattern as NSiO/iOMus: OkHttp preserves request headers,
        // redirects and POST bodies required by newer YouTube extractor clients.
        val downloader = object : Downloader() {
            override fun execute(request: ExtractorRequest): Response {
                val body = request.dataToSend()?.let { RequestBody.create(null, it) }
                val builder = OkHttpRequest.Builder()
                    .url(request.url())
                    .method(request.httpMethod(), body)
                    .header("User-Agent", USER_AGENT)
                request.headers().forEach { (name, values) ->
                    builder.removeHeader(name)
                    values.forEach { value -> builder.addHeader(name, value) }
                }
                httpClient.newCall(builder.build()).execute().use { response ->
                    return Response(
                        response.code(),
                        response.message(),
                        response.headers().toMultimap(),
                        response.body()?.string().orEmpty(),
                        response.request().url().toString()
                    )
                }
            }
        }
        NewPipe.init(downloader)
        initialized = true
    }

    override fun search(query: String, callback: (Result<List<KaraokeSearchResult>>) -> Unit) {
        cancelSearch()
        val generation = searchGeneration.incrementAndGet()
        val cacheKey = query.trim().toLowerCase(Locale.ROOT)
        val terms = KaraokeQuery.build(query)
        if (terms.isEmpty()) {
            callback(Result.success(emptyList()))
            return
        }

        // Cache memory is checked first, then persistent cache. Cached results are
        // emitted immediately while a fresh network search continues in background.
        val memoryCached = synchronized(searchCache) { searchCache[cacheKey] }
            ?.takeIf { System.currentTimeMillis() - it.first < SEARCH_CACHE_TTL_MS }?.second
        val cached = memoryCached ?: readPersistentSearchCache(cacheKey)
        var hasEmittedResults = cached != null
        if (cached != null) callback(Result.success(cached))

        searchTask = searchCoordinator.submit {
            val merged = LinkedHashMap<String, Pair<Int, KaraokeSearchResult>>()
            val failures = java.util.Collections.synchronizedList(mutableListOf<Throwable>())
            var successfulTerms = 0

            fun snapshot(): List<KaraokeSearchResult> = synchronized(merged) {
                merged.values
                    .sortedWith(compareBy<Pair<Int, KaraokeSearchResult>>(
                        { it.second.matchType.ordinal },
                        { it.first }
                    ))
                    .map { it.second }
            }

            fun emitIfCurrent(items: List<KaraokeSearchResult>) {
                if (searchGeneration.get() != generation || Thread.currentThread().isInterrupted) return
                if (items.isNotEmpty()) {
                    callback(Result.success(items))
                    hasEmittedResults = true
                }
            }

            try {
                initializeExtractor()
                check(searchGeneration.get() == generation && !Thread.currentThread().isInterrupted) {
                    "Pencarian dibatalkan."
                }

                // Prioritaskan satu query utama agar hasil pertama tidak menunggu
                // tiga variasi pencarian tambahan.
                val primaryResult = runCatching { fetchSearchTerm(terms.first()) }
                primaryResult.fold(
                    onSuccess = { items ->
                        successfulTerms++
                        synchronized(merged) {
                            items.forEach { item -> merged[item.videoId] = 0 to item }
                        }
                        emitIfCurrent(snapshot())
                    },
                    onFailure = { error -> failures.add(error) }
                )

                check(searchGeneration.get() == generation && !Thread.currentThread().isInterrupted) {
                    "Pencarian dibatalkan."
                }

                // Variasi tambahan baru dijalankan setelah query utama selesai.
                // Hasilnya digabung segera saat masing-masing permintaan selesai.
                val extraTerms = terms.drop(1)
                if (extraTerms.isNotEmpty()) {
                    val completion = java.util.concurrent.ExecutorCompletionService<
                        Pair<Int, Result<List<KaraokeSearchResult>>>
                    >(searchExecutor)
                    val submitted = mutableListOf<Future<Pair<Int, Result<List<KaraokeSearchResult>>>>>() 
                    extraTerms.forEachIndexed { index, term ->
                        check(searchGeneration.get() == generation && !Thread.currentThread().isInterrupted) {
                            "Pencarian dibatalkan."
                        }
                        val task = completion.submit {
                            (index + 1) to runCatching { fetchSearchTerm(term) }
                        }
                        submitted.add(task)
                        synchronized(searchTasks) {
                            if (searchGeneration.get() == generation) searchTasks.add(task)
                            else task.cancel(true)
                        }
                    }

                    repeat(submitted.size) {
                        check(searchGeneration.get() == generation && !Thread.currentThread().isInterrupted) {
                            "Pencarian dibatalkan."
                        }
                        val (termIndex, termResult) = completion.take().get()
                        termResult.fold(
                            onSuccess = { items ->
                                successfulTerms++
                                synchronized(merged) {
                                    items.forEach { item ->
                                        val existing = merged[item.videoId]
                                        if (existing == null || item.matchType.ordinal < existing.second.matchType.ordinal) {
                                            merged[item.videoId] = termIndex to item
                                        }
                                    }
                                }
                                emitIfCurrent(snapshot())
                            },
                            onFailure = { error -> failures.add(error) }
                        )
                    }
                    synchronized(searchTasks) { searchTasks.removeAll(submitted.toSet()) }
                }

                check(searchGeneration.get() == generation && !Thread.currentThread().isInterrupted) {
                    "Pencarian dibatalkan."
                }
                val finalItems = snapshot()
                if (successfulTerms == 0) {
                    throw failures.firstOrNull()
                        ?: IllegalStateException("YouTube tidak mengembalikan hasil pencarian.")
                }

                if (finalItems.isNotEmpty()) {
                    synchronized(searchCache) {
                        if (!searchCache.containsKey(cacheKey) && searchCache.size >= MAX_CACHED_QUERIES) {
                            val oldestKey = searchCache.entries.minByOrNull { it.value.first }?.key
                            if (oldestKey != null) searchCache.remove(oldestKey)
                        }
                        searchCache[cacheKey] = System.currentTimeMillis() to finalItems
                    }
                    writePersistentSearchCache(cacheKey, finalItems)
                    emitIfCurrent(finalItems)
                } else if (!hasEmittedResults) {
                    callback(Result.success(emptyList()))
                }
            } catch (error: Throwable) {
                if (error !is InterruptedException &&
                    searchGeneration.get() == generation &&
                    !Thread.currentThread().isInterrupted &&
                    !hasEmittedResults
                ) {
                    callback(Result.failure(error))
                }
            } finally {
                synchronized(searchTasks) { searchTasks.removeAll { it.isDone || it.isCancelled } }
            }
        }
    }

    private fun fetchSearchTerm(term: String): List<KaraokeSearchResult> {
        val service = NewPipe.getService("YouTube")
        val handler = service.searchQHFactory.fromQuery(term, emptyList(), "")
        val extractor = service.getSearchExtractor(handler)
        extractor.fetchPage()
        return extractor.initialPage.items.asSequence()
            .filter { it.infoType.name == "STREAM" }
            .map { item ->
                KaraokeSearchResult(
                    videoId = item.url,
                    title = item.name,
                    channelName = (item as? org.schabi.newpipe.extractor.stream.StreamInfoItem)
                        ?.uploaderName.orEmpty(),
                    thumbnailUrl = item.thumbnails.firstOrNull()?.url,
                    durationSeconds = (item as? org.schabi.newpipe.extractor.stream.StreamInfoItem)
                        ?.duration ?: 0L,
                    matchType = KaraokeQuery.classify(item.name)
                )
            }
            .distinctBy { it.videoId }
            .toList()
    }

    private fun readPersistentSearchCache(key: String): List<KaraokeSearchResult>? {
        val prefs = appContext?.getSharedPreferences(SEARCH_PREFS, Context.MODE_PRIVATE) ?: return null
        val savedAt = prefs.getLong("${key}_time", 0L)
        if (savedAt <= 0L || System.currentTimeMillis() - savedAt > PERSISTENT_SEARCH_CACHE_TTL_MS) return null
        val raw = prefs.getString("${key}_items", null) ?: return null
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val id = item.optString("id")
                val title = item.optString("title")
                if (id.isBlank() || title.isBlank()) return@mapNotNull null
                KaraokeSearchResult(
                    videoId = id,
                    title = title,
                    channelName = item.optString("channel"),
                    thumbnailUrl = item.optString("thumbnail").takeIf { it.isNotBlank() },
                    durationSeconds = item.optLong("duration").takeIf { it > 0L },
                    matchType = runCatching { MatchType.valueOf(item.optString("matchType")) }
                        .getOrDefault(MatchType.OTHER)
                )
            }.take(MAX_CACHED_SEARCH_RESULTS).takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    private fun writePersistentSearchCache(key: String, items: List<KaraokeSearchResult>) {
        val prefs = appContext?.getSharedPreferences(SEARCH_PREFS, Context.MODE_PRIVATE) ?: return
        val array = JSONArray()
        items.take(MAX_CACHED_SEARCH_RESULTS).forEach { item ->
            array.put(JSONObject().apply {
                put("id", item.videoId)
                put("title", item.title)
                put("channel", item.channelName)
                put("thumbnail", item.thumbnailUrl ?: "")
                put("duration", item.durationSeconds ?: 0L)
                put("matchType", item.matchType.name)
            })
        }
        val index = runCatching {
            val saved = JSONArray(prefs.getString(SEARCH_CACHE_INDEX, null) ?: "[]")
            (0 until saved.length()).mapNotNull { saved.optString(it).takeIf { value -> value.isNotBlank() } }
                .toMutableList()
        }.getOrDefault(mutableListOf())
        index.remove(key)
        index.add(key)
        val editor = prefs.edit()
        while (index.size > MAX_CACHED_QUERIES) {
            val expiredKey = index.removeAt(0)
            editor.remove("${expiredKey}_items")
            editor.remove("${expiredKey}_time")
        }
        editor.putString(SEARCH_CACHE_INDEX, JSONArray(index).toString())
            .putString("${key}_items", array.toString())
            .putLong("${key}_time", System.currentTimeMillis())
            .apply()
    }

    /**
     * Recommendation search is intentionally separate from playback/search resolution.
     * It emits partial snapshots as bounded first-page queries complete, then a final snapshot.
     */
    fun searchRecommendations(
        query: String,
        callback: (Result<List<KaraokeSearchResult>>, Boolean) -> Unit
    ) = searchRecommendations(listOf(query), callback)

    fun searchRecommendations(
        queries: List<String>,
        callback: (Result<List<KaraokeSearchResult>>, Boolean) -> Unit
    ) {
        cancelRecommendationSearch()
        val generation = recommendationGeneration.incrementAndGet()
        val terms = queries.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            .take(MAX_RECOMMENDATION_QUERIES)
        if (terms.isEmpty()) {
            callback(Result.success(emptyList()), true)
            return
        }

        val cacheKey = terms.joinToString("|").lowercase(Locale.ROOT)
        val cached = readRecommendationCache(cacheKey)
        val found = LinkedHashMap<String, KaraokeSearchResult>()
        cached.forEach { found[it.videoId] = it }
        if (cached.isNotEmpty()) callback(Result.success(cached), false)

        val remaining = AtomicInteger(terms.size)
        val failures = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)
        terms.forEach { term ->
            val task = recommendationExecutor.submit {
                val result = runCatching { fetchRecommendationTerm(term) }
                if (recommendationGeneration.get() != generation) return@submit
                synchronized(found) {
                    result.onSuccess { items ->
                        items.forEach { found.putIfAbsent(it.videoId, it) }
                    }.onFailure { error ->
                        failures.compareAndSet(null, error)
                    }
                    val snapshot = found.values.take(MAX_RECOMMENDATIONS).toList()
                    val isFinal = remaining.decrementAndGet() == 0
                    // Keep callback posting in the same lock so the final update cannot be
                    // overtaken by a slower partial callback from another worker.
                    if (isFinal) {
                        if (snapshot.isNotEmpty()) {
                            writeRecommendationCache(snapshot, cacheKey)
                            callback(Result.success(snapshot), true)
                        } else {
                            callback(Result.failure(
                                failures.get() ?: IllegalStateException("YouTube tidak mengembalikan rekomendasi.")
                            ), true)
                        }
                    } else if (result.isSuccess && snapshot.isNotEmpty()) {
                        callback(Result.success(snapshot), false)
                    }
                }
            }
            recommendationTasks.add(task)
        }
    }

    private fun fetchRecommendationTerm(term: String): List<KaraokeSearchResult> {
        initializeExtractor()
        val service = NewPipe.getService("YouTube")
        val handler = service.searchQHFactory.fromQuery(term, emptyList(), "")
        val extractor = service.getSearchExtractor(handler)
        extractor.fetchPage()
        // Only the first page is needed for a fast initial recommendation set.
        return extractor.initialPage.items.asSequence()
            .filter { it.infoType.name == "STREAM" }
            .map { item ->
                KaraokeSearchResult(
                    videoId = item.url,
                    title = item.name,
                    channelName = (item as? org.schabi.newpipe.extractor.stream.StreamInfoItem)
                        ?.uploaderName.orEmpty(),
                    thumbnailUrl = item.thumbnails.firstOrNull()?.url,
                    durationSeconds = (item as? org.schabi.newpipe.extractor.stream.StreamInfoItem)
                        ?.duration ?: 0L,
                    matchType = KaraokeQuery.classify(item.name)
                )
            }
            .distinctBy { it.videoId }
            .take(12)
            .toList()
    }

    private fun readRecommendationCache(queryKey: String): List<KaraokeSearchResult> {
        val prefs = appContext?.getSharedPreferences(RECOMMENDATION_PREFS, Context.MODE_PRIVATE)
            ?: return emptyList()
        if (prefs.getString(KEY_RECOMMENDATION_QUERY, null) != queryKey) return emptyList()
        val savedAt = prefs.getLong(KEY_RECOMMENDATION_SAVED_AT, 0L)
        if (System.currentTimeMillis() - savedAt > RECOMMENDATION_CACHE_TTL_MS) return emptyList()
        val raw = prefs.getString(KEY_RECOMMENDATION_ITEMS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val id = item.optString("id")
                val title = item.optString("title")
                if (id.isBlank() || title.isBlank()) return@mapNotNull null
                KaraokeSearchResult(
                    videoId = id,
                    title = title,
                    channelName = item.optString("channel"),
                    thumbnailUrl = item.optString("thumbnail").takeIf { it.isNotBlank() },
                    durationSeconds = item.optLong("duration").takeIf { it > 0L },
                    matchType = runCatching {
                        MatchType.valueOf(item.optString("matchType"))
                    }.getOrDefault(MatchType.OTHER)
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun writeRecommendationCache(items: List<KaraokeSearchResult>, queryKey: String) {
        val prefs = appContext?.getSharedPreferences(RECOMMENDATION_PREFS, Context.MODE_PRIVATE)
            ?: return
        val array = JSONArray()
        items.take(MAX_RECOMMENDATIONS).forEach { item ->
            array.put(JSONObject().apply {
                put("id", item.videoId)
                put("title", item.title)
                put("channel", item.channelName)
                put("thumbnail", item.thumbnailUrl ?: "")
                put("duration", item.durationSeconds ?: 0L)
                put("matchType", item.matchType.name)
            })
        }
        prefs.edit()
            .putString(KEY_RECOMMENDATION_ITEMS, array.toString())
            .putString(KEY_RECOMMENDATION_QUERY, queryKey)
            .putLong(KEY_RECOMMENDATION_SAVED_AT, System.currentTimeMillis())
            .apply()
    }

    private fun cancelRecommendationSearch() {
        recommendationGeneration.incrementAndGet()
        synchronized(recommendationTasks) {
            recommendationTasks.forEach { it.cancel(true) }
            recommendationTasks.clear()
        }
    }

    @Synchronized
    override fun invalidate(sourceUrl: String) {
        streamCache.remove(sourceUrl)
    }

    @Synchronized
    fun resolve(sourceUrl: String, callback: (Result<ResolvedKaraokeStream>) -> Unit) {
        resolveTask?.cancel(true)
        val generation = resolveGeneration.incrementAndGet()
        resolveTask = executor.submit {
            val cached = synchronized(this) {
                streamCache[sourceUrl]?.takeIf { System.currentTimeMillis() - it.first < STREAM_CACHE_TTL_MS }?.second
            }
            if (cached != null) {
                if (resolveGeneration.get() == generation && !Thread.currentThread().isInterrupted) {
                    callback(Result.success(cached))
                }
                return@submit
            }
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
                        .filter { supportedStream(it) && it.deliveryMethod == separateVideo.deliveryMethod }
                        .maxByOrNull { it.averageBitrate }
                } else null

                val useSeparateTracks = separateVideo != null && separateAudio != null
                val selectedVideo: Stream? = if (useSeparateTracks) separateVideo else muxedStream
                val selectedAudio: Stream? = if (useSeparateTracks) separateAudio else null
                // Prefer a source-level adaptive manifest when available. Selecting a
                // single fixed-height track first would prevent ExoPlayer from adapting
                // quality even when YouTube exposes a multi-representation DASH/HLS source.
                val resolved = if (Build.VERSION.SDK_INT >= 16 &&
                    info.dashMpdUrl.startsWith("https://", true)) {
                    ResolvedKaraokeStream(
                        streamUrl = info.dashMpdUrl,
                        videoMimeType = "application/dash+xml",
                        title = info.name,
                        channelName = info.uploaderName,
                        durationSeconds = info.duration.coerceAtLeast(0L)
                    )
                } else if (Build.VERSION.SDK_INT >= 16 &&
                    info.hlsUrl.startsWith("https://", true)) {
                    ResolvedKaraokeStream(
                        streamUrl = info.hlsUrl,
                        videoMimeType = "application/x-mpegURL",
                        title = info.name,
                        channelName = info.uploaderName,
                        durationSeconds = info.duration.coerceAtLeast(0L)
                    )
                } else if (selectedVideo != null) {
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
                } else {
                    val extractionDetails = info.errors.take(3).joinToString(" | ") {
                        "${it.javaClass.simpleName}: ${it.message.orEmpty()}".take(180)
                    }
                    throw IllegalStateException(
                        buildString {
                            append(
                                if (Build.VERSION.SDK_INT < 16)
                                    "Perangkat Android 14–15 memerlukan stream progressive dengan audio gabungan."
                                else
                                    "NewPipe tidak menemukan stream video, audio, DASH, atau HLS yang dapat diputar."
                            )
                            if (extractionDetails.isNotBlank()) append(" Detail ekstraksi: ").append(extractionDetails)
                        }
                    )
                }
                synchronized(this) {
                    streamCache[sourceUrl] = System.currentTimeMillis() to resolved
                    if (streamCache.size > MAX_CACHED_STREAMS) {
                        streamCache.remove(streamCache.entries.minByOrNull { it.value.first }?.key)
                    }
                }
                resolved
            }
            if (resolveGeneration.get() == generation && !Thread.currentThread().isInterrupted) {
                callback(result)
            }
        }
    }

    fun cancelSearch() {
        searchGeneration.incrementAndGet()
        searchTask?.cancel(true)
        searchTask = null
        synchronized(searchTasks) {
            searchTasks.forEach { it.cancel(true) }
            searchTasks.clear()
        }
    }

    fun shutdown() {
        resolveGeneration.incrementAndGet()
        resolveTask?.cancel(true)
        resolveTask = null
        cancelSearch()
        cancelRecommendationSearch()
        searchCoordinator.shutdownNow()
        searchExecutor.shutdownNow()
        executor.shutdownNow()
        recommendationExecutor.shutdownNow()
    }

    companion object {
        private const val SEARCH_CACHE_TTL_MS = 5 * 60 * 1000L
        private const val PERSISTENT_SEARCH_CACHE_TTL_MS = 6L * 60L * 60L * 1000L
        private const val MAX_CACHED_SEARCH_RESULTS = 60
        private const val SEARCH_PREFS = "iokoro_search_cache"
        private const val SEARCH_CACHE_INDEX = "query_index"
        private const val STREAM_CACHE_TTL_MS = 150 * 1000L
        private const val MAX_CACHED_QUERIES = 30
        private const val MAX_CACHED_STREAMS = 24
        private const val MAX_RECOMMENDATIONS = 60
        private const val RECOMMENDATION_PREFS = "iokoro_recommendation_cache"
        private const val KEY_RECOMMENDATION_ITEMS = "items"
        private const val KEY_RECOMMENDATION_SAVED_AT = "saved_at"
        private const val KEY_RECOMMENDATION_QUERY = "query_key"
        private const val MAX_RECOMMENDATION_QUERIES = 5
        private const val RECOMMENDATION_CACHE_TTL_MS = 7L * 24L * 60L * 60L * 1000L
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 Chrome/128.0 Mobile Safari/537.36 iOKoro-KoroTV"
    }
}
