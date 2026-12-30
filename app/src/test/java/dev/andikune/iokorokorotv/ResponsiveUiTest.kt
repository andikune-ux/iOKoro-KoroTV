package dev.andikune.iokorokorotv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ResponsiveUiTest {
    @Test fun defaultScaleUsesTheSameTvBaseline() {
        assertEquals(1.0f, ResponsiveUi.normalizeScale(ResponsiveUi.DEFAULT_SCALE), 0.001f)
        assertEquals(1.0f, ResponsiveUi.calculateScale(360, 800, false), 0.001f)
        assertEquals(1.0f, ResponsiveUi.calculateScale(1280, 720, true), 0.001f)
    }

    @Test fun tvCanvasUsesOneFixedSixteenByNineBaseline() {
        assertEquals(960, ResponsiveUi.TV_CANVAS_WIDTH_DP)
        assertEquals(540, ResponsiveUi.TV_CANVAS_HEIGHT_DP)
        assertEquals(16f / 9f,
            ResponsiveUi.TV_CANVAS_WIDTH_DP.toFloat() / ResponsiveUi.TV_CANVAS_HEIGHT_DP,
            0.001f)
    }

    @Test fun fitScaleKeepsTheEntireCanvasInsideTheViewport() {
        val scale = ResponsiveUi.calculateFitScale(820, 360, 1920, 1080)
        assertEquals(1f / 3f, scale, 0.001f)
        assertTrue(1920f * scale <= 820f)
        assertTrue(1080f * scale <= 360f)
    }

    @Test fun fitScaleUsesTheNarrowerViewportDimension() {
        assertEquals(0.5f, ResponsiveUi.calculateFitScale(960, 540, 1920, 1080), 0.001f)
        assertEquals(0.25f, ResponsiveUi.calculateFitScale(480, 540, 1920, 1080), 0.001f)
    }

    @Test fun developerZoomIsClampedToSupportedRange() {
        assertEquals(ResponsiveUi.MIN_SCALE, ResponsiveUi.normalizeScale(0.2f), 0.001f)
        assertEquals(ResponsiveUi.MAX_SCALE, ResponsiveUi.normalizeScale(2.0f), 0.001f)
    }

    @Test fun developerZoomPreservesRequestedScaleInsideRange() {
        assertEquals(0.85f, ResponsiveUi.normalizeScale(0.85f), 0.001f)
        assertEquals(1.25f, ResponsiveUi.normalizeScale(1.25f), 0.001f)
    }

    @Test fun nonFiniteZoomFallsBackToTvBaseline() {
        assertEquals(ResponsiveUi.DEFAULT_SCALE, ResponsiveUi.normalizeScale(Float.NaN), 0.001f)
    }

    @Test fun tvColumnProportionsAreSharedAcrossDevices() {
        assertEquals(1.0f, ResponsiveUi.TV_PLAYER_WEIGHT + ResponsiveUi.TV_CONTENT_WEIGHT, 0.001f)
        assertTrue(ResponsiveUi.TV_PLAYER_WEIGHT < ResponsiveUi.TV_CONTENT_WEIGHT)
    }
}
