package dev.andikune.iokorokorotv.youtube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KaraokeQueryTest {
    @Test fun buildsFourPrioritizedQueries() {
        val queries = KaraokeQuery.build("Hati yang Tertinggal")
        assertEquals(4, queries.size)
        assertEquals("Hati yang Tertinggal karaoke", queries[0])
        assertTrue(queries[3].endsWith("backing track"))
    }

    @Test fun classifiesSupportedKaraokeTypes() {
        assertEquals(MatchType.KARAOKE, KaraokeQuery.classify("Lagu Karaoke HD"))
        assertEquals(MatchType.INSTRUMENTAL, KaraokeQuery.classify("Piano Instrumental"))
        assertEquals(MatchType.MINUS_ONE, KaraokeQuery.classify("Minus One Version"))
        assertEquals(MatchType.BACKING_TRACK, KaraokeQuery.classify("Backing Track"))
    }
}
