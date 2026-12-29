package dev.andikune.iokorokorotv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ResponsiveUiTest {
    @Test fun landscapePhoneScaleStaysWithinPhoneBounds() {
        val scale = ResponsiveUi.calculateScale(800, 360, false)
        assertTrue(scale in 0.78f..0.96f)
    }

    @Test fun shortPhoneScreenReducesScaleWithoutShrinkingTouchTargets() {
        val normal = ResponsiveUi.calculateScale(800, 440, false)
        val short = ResponsiveUi.calculateScale(800, 340, false)
        assertTrue(short < normal)
    }

    @Test fun televisionScaleIsCappedForLargeDisplays() {
        assertEquals(1.18f, ResponsiveUi.calculateScale(1920, 1080, true), 0.001f)
    }

    @Test fun televisionScaleNeverFallsBelowUsableMinimum() {
        assertEquals(0.90f, ResponsiveUi.calculateScale(640, 360, true), 0.001f)
    }

    @Test fun compactPlayerDockAlwaysFitsItsControls() {
        val narrowPhoneVideo = ResponsiveUi.calculateCompactPlayerVideoHeight(273)
        val narrowPhoneDock = ResponsiveUi.calculateCompactPlayerDockHeight(narrowPhoneVideo)
        assertTrue(narrowPhoneDock >= 88)
        assertTrue(narrowPhoneDock >= narrowPhoneVideo + 8)
    }

    @Test fun compactPlayerVideoGrowsWithAvailableWidth() {
        val narrow = ResponsiveUi.calculateCompactPlayerVideoHeight(320)
        val wide = ResponsiveUi.calculateCompactPlayerVideoHeight(412)
        assertTrue(wide > narrow)
        assertTrue(ResponsiveUi.calculateCompactPlayerDockHeight(wide) >= wide + 8)
    }
}
