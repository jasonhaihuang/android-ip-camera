package com.github.digitallyrefined.androidipcamera.helpers

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

class ChromaInterleaveTest {

    /** U and V plane views over one interleaved block, as an NV12 (uFirst) or NV21 image hands out. */
    private fun planes(block: ByteBuffer, uFirst: Boolean): Pair<ByteBuffer, ByteBuffer> {
        fun view(offset: Int): ByteBuffer {
            val d = block.duplicate()
            d.position(offset)
            // Like Image.Plane: the view ends on its own last sample, one byte before the block end.
            d.limit(block.capacity() - 1 + offset)
            return d.slice()
        }
        return if (uFirst) view(0) to view(1) else view(1) to view(0)
    }

    @Test
    fun `detects aliased NV12 planes and leaves the bytes unchanged`() {
        val block = ByteBuffer.allocateDirect(16)
        for (i in 0 until 16) block.put(i, i.toByte())
        val (u, v) = planes(block, uFirst = true)
        assertTrue(ChromaInterleave.isNv12(u, v))
        for (i in 0 until 16) assertEquals(i.toByte(), block.get(i))
    }

    @Test
    fun `separate or NV21 planes are not NV12`() {
        assertFalse(ChromaInterleave.isNv12(ByteBuffer.allocate(8), ByteBuffer.allocate(8)))
        val (u, v) = planes(ByteBuffer.allocateDirect(16), uFirst = false)
        assertFalse(ChromaInterleave.isNv12(u, v))
    }

    @Test
    fun `copies NV21 camera chroma into NV12 with row padding`() {
        val w = 3
        val h = 2
        val srcRow = 8   // interleaved source rows with padding
        val dstRow = 10
        // Source: NV21 block, V then U per pixel. U(c,r) = 10*r+c, V(c,r) = 100+10*r+c.
        val src = ByteBuffer.allocateDirect(srcRow * h)
        for (r in 0 until h) for (c in 0 until w) {
            src.put(r * srcRow + 2 * c, (100 + 10 * r + c).toByte())
            src.put(r * srcRow + 2 * c + 1, (10 * r + c).toByte())
        }
        val (srcU, srcV) = planes(src, uFirst = false)
        val dst = ByteBuffer.allocateDirect(dstRow * (h - 1) + 2 * w)
        val (dstU, dstV) = planes(dst, uFirst = true)

        val ok = ChromaInterleave.copyToNv12(
            srcU, srcRow, srcV, srcRow, 2, dstU, dstV, dstRow, w, h, ChromaInterleave.Scratch(),
        )

        assertTrue(ok)
        for (r in 0 until h) {
            val row = ByteArray(2 * w)
            for (i in 0 until 2 * w) row[i] = dst.get(r * dstRow + i)
            val expected = ByteArray(2 * w)
            for (c in 0 until w) {
                expected[2 * c] = (10 * r + c).toByte()
                expected[2 * c + 1] = (100 + 10 * r + c).toByte()
            }
            assertArrayEquals("row $r", expected, row)
        }
    }

    @Test
    fun `planar source with pixel stride 1 also works`() {
        val w = 2
        val h = 2
        val srcU = ByteBuffer.wrap(byteArrayOf(1, 2, 3, 4))
        val srcV = ByteBuffer.wrap(byteArrayOf(5, 6, 7, 8))
        val dst = ByteBuffer.allocateDirect(2 * w * h)
        val (dstU, dstV) = planes(dst, uFirst = true)
        assertTrue(ChromaInterleave.copyToNv12(srcU, 2, srcV, 2, 1, dstU, dstV, 4, w, h, ChromaInterleave.Scratch()))
        val all = ByteArray(8) { dst.get(it) }
        assertArrayEquals(byteArrayOf(1, 5, 2, 6, 3, 7, 4, 8), all)
    }

    @Test
    fun `short source buffer reports failure`() {
        val srcU = ByteBuffer.allocate(3)
        val srcV = ByteBuffer.allocate(3)
        val dst = ByteBuffer.allocateDirect(16)
        val (dstU, dstV) = planes(dst, uFirst = true)
        assertFalse(ChromaInterleave.copyToNv12(srcU, 4, srcV, 4, 2, dstU, dstV, 8, 2, 2, ChromaInterleave.Scratch()))
    }
}
