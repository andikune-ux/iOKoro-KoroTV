package dev.andikune.iokorokorotv.youtube

/** Search adapter contract; playback and stream resolution stay in the internal player pipeline. */
interface KaraokeSearchProvider {
    fun search(query: String, callback: (Result<List<KaraokeSearchResult>>) -> Unit)
    fun invalidate(sourceUrl: String) {}
}

data class KaraokeSearchResult(
    val videoId: String,
    val title: String,
    val channelName: String,
    val thumbnailUrl: String?,
    val durationSeconds: Long?,
    val matchType: MatchType
)

enum class MatchType { KARAOKE, INSTRUMENTAL, MINUS_ONE, BACKING_TRACK, OTHER }

object KaraokeQuery {
    fun build(query: String): List<String> {
        val clean = query.trim()
        if (clean.isEmpty()) return emptyList()
        return listOf(
            "$clean karaoke",
            "$clean instrumental",
            "$clean minus one",
            "$clean backing track"
        )
    }

    fun classify(title: String): MatchType {
        val normalized = title.toLowerCase(java.util.Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
        return when {
            listOf("karaoke", "no vocal", "no vocals", "without vocal", "sing along", "tanpa vokal", "tanpa vocal")
                .any { normalized.contains(it) } -> MatchType.KARAOKE
            listOf("instrumental", "instrument", "instrumen", "piano only")
                .any { normalized.contains(it) } -> MatchType.INSTRUMENTAL
            listOf("minus one", "minusone", "minus 1", "minus1")
                .any { normalized.contains(it) } -> MatchType.MINUS_ONE
            listOf("backing track", "backingtrack")
                .any { normalized.contains(it) } -> MatchType.BACKING_TRACK
            else -> MatchType.OTHER
        }
    }
}
