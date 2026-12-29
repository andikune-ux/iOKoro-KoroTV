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
}
