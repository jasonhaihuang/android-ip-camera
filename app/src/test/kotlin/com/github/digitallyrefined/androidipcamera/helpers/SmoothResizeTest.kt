package com.github.digitallyrefined.androidipcamera.helpers

import org.junit.Assert.assertEquals
import org.junit.Test

class SmoothResizeTest {

    private fun resize(width: Int, height: Int, size: Int, pixel: (Int, Int) -> Int): FloatArray {
        val pixels = IntArray(width * height) { pixel(it % width, it / width) }
        return FloatArray(3 * size * size).also { SmoothResize(width, height, size).planes(pixels, it) }
    }

    @Test
    fun `a flat colour stays the same and goes to its own plane`() {
        val out = resize(12, 7, 5) { _, _ -> 0xFF336699.toInt() }
        for (i in 0 until 25) {
            assertEquals(0x33 / 255f, out[i], 1e-4f)
            assertEquals(0x66 / 255f, out[25 + i], 1e-4f)
            assertEquals(0x99 / 255f, out[50 + i], 1e-4f)
        }
    }

    @Test
    fun `fine stripes blend to grey instead of being skipped`() {
        val out = resize(64, 64, 16) { x, _ -> if (x % 4 == 0) 0xFFFFFFFF.toInt() else 0xFF000000.toInt() }
        for (x in 1 until 15) assertEquals(0.25f, out[8 * 16 + x], 0.02f)
    }

    @Test
    fun `same size keeps the picture`() {
        val out = resize(8, 8, 8) { x, y -> (0xFF shl 24) or ((x * 20 + y) shl 16) }
        assertEquals((3 * 20 + 5) / 255f, out[5 * 8 + 3], 1e-4f)
    }
}
