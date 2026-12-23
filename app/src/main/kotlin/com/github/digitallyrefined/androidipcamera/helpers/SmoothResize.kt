package com.github.digitallyrefined.androidipcamera.helpers

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Shrinks a picture with a triangle filter that covers every source pixel, as the tools the models
 * were trained with do. Android's own bitmap scaling skips pixels, which cost D-FINE-N a third of
 * its pet detections.
 */
class SmoothResize(srcWidth: Int, srcHeight: Int, private val size: Int) {
    val width = srcWidth
    val height = srcHeight
    private val across = Weights(srcWidth, size)
    private val down = Weights(srcHeight, size)
    private val rows = FloatArray(3 * size * srcHeight)

    /** For each output position: the first source position and the weights from there on. */
    private class Weights(source: Int, target: Int) {
        val taps: Int
        val first = IntArray(target)
        val count = IntArray(target)
        val values: FloatArray

        init {
            val scale = source.toDouble() / target
            val reach = max(1.0, scale)
            taps = ceil(reach).toInt() * 2 + 1
            values = FloatArray(target * taps)
            for (i in 0 until target) {
                val centre = (i + 0.5) * scale
                val from = max(0, floor(centre - reach + 0.5).toInt())
                val to = min(source, floor(centre + reach + 0.5).toInt())
                first[i] = from
                count[i] = to - from
                val raw = DoubleArray(to - from) { max(0.0, 1 - abs((from + it + 0.5 - centre) / reach)) }
                val sum = raw.sum()
                for (j in raw.indices) values[i * taps + j] = (raw[j] / sum).toFloat()
            }
        }
    }

    /** Writes red, green and blue planes in 0..1 from packed ARGB [pixels]. */
    fun planes(pixels: IntArray, out: FloatArray) {
        for (y in 0 until height) {
            val line = y * width
            for (x in 0 until size) {
                var r = 0f
                var g = 0f
                var b = 0f
                val from = line + across.first[x]
                val w = x * across.taps
                for (j in 0 until across.count[x]) {
                    val p = pixels[from + j]
                    val k = across.values[w + j]
                    r += k * ((p shr 16) and 0xFF)
                    g += k * ((p shr 8) and 0xFF)
                    b += k * (p and 0xFF)
                }
                val o = (y * size + x) * 3
                rows[o] = r
                rows[o + 1] = g
                rows[o + 2] = b
            }
        }
        val area = size * size
        val rowLength = size * 3
        val sum = FloatArray(rowLength)
        for (y in 0 until size) {
            sum.fill(0f)
            for (j in 0 until down.count[y]) {
                val k = down.values[y * down.taps + j] / 255f
                val from = (down.first[y] + j) * rowLength
                for (i in 0 until rowLength) sum[i] += k * rows[from + i]
            }
            for (x in 0 until size) {
                val o = y * size + x
                out[o] = sum[x * 3]
                out[area + o] = sum[x * 3 + 1]
                out[2 * area + o] = sum[x * 3 + 2]
            }
        }
    }
}
