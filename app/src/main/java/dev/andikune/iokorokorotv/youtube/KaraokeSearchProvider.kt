package dev.andikune.iokorokorotv.youtube

/** Search adapter boundary. A real YouTube resolver will be added after API/licensing review. */
interface KaraokeSearchProvider {
    fun search(query: String, callback: (Result<List<KaraokeSearchResult>>) -> Unit)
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
        val value = title.toLowerCase(java.util.Locale.ROOT)
        return when {
            listOf("karaoke", "no vocal", "sing along").any { value.contains(it) } -> MatchType.KARAOKE
            listOf("instrumental", "instrumen").any { value.contains(it) } -> MatchType.INSTRUMENTAL
            listOf("minus one", "minusone").any { value.contains(it) } -> MatchType.MINUS_ONE
            listOf("backing track", "backingtrack").any { value.contains(it) } -> MatchType.BACKING_TRACK
            else -> MatchType.OTHER
        }
    }
}
