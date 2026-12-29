package com.kimia.recorder.core

import com.kimia.recorder.core.model.CaptureSizing
import org.junit.Assert.assertEquals
import org.junit.Test

class CaptureSizingTest {

    @Test
    fun landscape720pCeilingKeepsDisplayAspect() {
        // POCO X3 Pro landscape panel 2400x1080 (20:9), 720p ceiling 1280x720.
        // Long edge limits: 1280/2400 = 0.5333 -> 1280x576.
        val (w, h) = CaptureSizing.computeCaptureSize(2400, 1080, 1280, 720)
        assertEquals(1280, w)
        assertEquals(576, h)
    }

    @Test
    fun portrait1080pCeilingCapsLongEdge() {
        // Portrait 1080x2400 with 1080p ceiling -> 864x1920 (long edge 1920).
        val (w, h) = CaptureSizing.computeCaptureSize(1080, 2400, 1920, 1080)
        assertEquals(864, w)
        assertEquals(1920, h)
    }

    @Test
    fun deviceCeilingUsesFullDisplayEvenDimensions() {
        val (w, h) = CaptureSizing.computeCaptureSize(1080, 2400, 0, 0)
        assertEquals(1080, w)
        assertEquals(2400, h)
    }

    @Test
    fun smallerDisplayIsNeverUpscaled() {
        // 720p display with a 1080p ceiling stays at display size.
        val (w, h) = CaptureSizing.computeCaptureSize(1280, 720, 1920, 1080)
        assertEquals(1280, w)
        assertEquals(720, h)
    }

    @Test
    fun scaleLadderReducesBothDimensions() {
        val full = CaptureSizing.computeCaptureSize(2400, 1080, 1920, 1080, scale = 1.0)
        val step = CaptureSizing.computeCaptureSize(2400, 1080, 1920, 1080, scale = 0.75)
        assertEquals(1920, full.first)
        assertEquals(864, full.second)
        assertEquals(1440, step.first)
        assertEquals(648, step.second)
    }

    @Test
    fun oddDisplayDimensionsBecomeEven() {
        val (w, h) = CaptureSizing.computeCaptureSize(1081, 2399, 0, 0)
        assertEquals(0, w % 2)
        assertEquals(0, h % 2)
    }
}
