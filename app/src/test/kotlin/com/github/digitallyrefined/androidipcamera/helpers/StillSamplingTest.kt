package com.github.digitallyrefined.androidipcamera.helpers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StillSamplingTest {

    @Test
    fun `40 MP still turned a quarter is decoded at a quarter of its size`() {
        assertEquals(4, StillSampling.sampleSize(7296, 5472, 720, 1280, 270))
        assertEquals(4, StillSampling.sampleSize(7296, 5472, 720, 1280, 90))
        assertEquals(4, StillSampling.sampleSize(5472, 7296, 1280, 720, 0))
    }

    @Test
    fun `quarter turn swaps the sides that must be covered`() {
        // 2600x1500 covers 1280x720 at half size, but not 720x1280 unrotated.
        assertEquals(2, StillSampling.sampleSize(2600, 1500, 1280, 720, 180))
        assertEquals(2, StillSampling.sampleSize(2600, 1500, 720, 1280, 90))
        assertEquals(1, StillSampling.sampleSize(2600, 1500, 720, 1280, 0))
    }

    @Test
    fun `negative and full turns are normalised`() {
        assertEquals(2, StillSampling.sampleSize(2600, 1500, 720, 1280, -90))
        assertEquals(2, StillSampling.sampleSize(2600, 1500, 1280, 720, 360))
    }

    @Test
    fun `free angles cover the longer side on both axes`() {
        assertEquals(1, StillSampling.sampleSize(2600, 1500, 1280, 720, 45))
        assertEquals(4, StillSampling.sampleSize(7296, 5472, 1280, 720, 45))
    }

    @Test
    fun `decoded still is never smaller than the target`() {
        for (angle in listOf(0, 90, 180, 270, 30)) {
            for ((w, h) in listOf(7296 to 5472, 4000 to 3000, 1920 to 1080, 1280 to 720, 640 to 480)) {
                val s = StillSampling.sampleSize(w, h, 1280, 720, angle)
                if (s > 1) {
                    val (outW, outH) = if (angle % 180 == 90) h / s to w / s else w / s to h / s
                    assertTrue("$w x $h @ $angle / $s", outW >= 1280 && outH >= 720)
                }
            }
        }
    }

    @Test
    fun `small or unknown sizes are decoded as they are`() {
        assertEquals(1, StillSampling.sampleSize(640, 480, 1280, 720, 0))
        assertEquals(1, StillSampling.sampleSize(0, 0, 1280, 720, 0))
        assertEquals(1, StillSampling.sampleSize(7296, 5472, 0, 0, 90))
    }
}
