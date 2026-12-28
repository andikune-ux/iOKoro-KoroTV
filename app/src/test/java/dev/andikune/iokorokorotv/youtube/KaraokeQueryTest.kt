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

    @Test fun trimsSearchQueryAndRejectsBlankInput() {
        assertEquals(emptyList<String>(), KaraokeQuery.build("   "))
        assertEquals("Hati karaoke", KaraokeQuery.build(" Hati ")[0])
    }

    @Test fun classifiesSupportedKaraokeTypes() {
        assertEquals(MatchType.KARAOKE, KaraokeQuery.classify("Lagu Karaoke HD"))
        assertEquals(MatchType.INSTRUMENTAL, KaraokeQuery.classify("Piano Instrumental"))
        assertEquals(MatchType.MINUS_ONE, KaraokeQuery.classify("Minus One Version"))
        assertEquals(MatchType.BACKING_TRACK, KaraokeQuery.classify("Backing Track"))
        assertEquals(MatchType.MINUS_ONE, KaraokeQuery.classify("Minus-One Version"))
        assertEquals(MatchType.KARAOKE, KaraokeQuery.classify("Lagu Tanpa Vokal"))
        assertEquals(MatchType.INSTRUMENTAL, KaraokeQuery.classify("Piano Only"))
    }

    @Test fun normalizesPunctuationAndUnicodeTitles() {
        assertEquals(MatchType.MINUS_ONE, KaraokeQuery.classify("Lagu — MINUS-ONE (Official)"))
        assertEquals(MatchType.BACKING_TRACK, KaraokeQuery.classify("Backing.Track • HD"))
        assertEquals(MatchType.KARAOKE, KaraokeQuery.classify("Lagu tanpa-vokal"))
        assertEquals(MatchType.INSTRUMENTAL, KaraokeQuery.classify("Piano—Only"))
    }

    @Test fun rejectsUnrelatedTitles() {
        assertEquals(MatchType.OTHER, KaraokeQuery.classify("Official Music Video"))
        assertEquals(MatchType.OTHER, KaraokeQuery.classify("Live Concert"))
    }
}
