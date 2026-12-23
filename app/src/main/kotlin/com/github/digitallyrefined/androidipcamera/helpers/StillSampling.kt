package com.github.digitallyrefined.androidipcamera.helpers

import kotlin.math.max
import kotlin.math.min

/**
 * Picks how far a full-resolution still may be shrunk while decoding when the snapshot is going to
 * be scaled down to the stream's size anyway. Rotating a 40 MP bitmap before shrinking it took
 * around 9 seconds on a Mate 20 Pro; decoding at a quarter of the size first avoids that.
 */
object StillSampling {
    /**
     * Largest power of two (what BitmapFactory's inSampleSize supports) that keeps the decoded
     * still at least as large as [targetWidth] x [targetHeight], so the final step only ever
     * scales down. The target is the frame before any crop, in its rotated orientation:
     * [rotationDegrees] says how the still is turned to get there. For angles that are not a
     * multiple of 90 either side may end up on either axis, so both must cover the longer one.
     */
    fun sampleSize(
        imageWidth: Int,
        imageHeight: Int,
        targetWidth: Int,
        targetHeight: Int,
        rotationDegrees: Int,
    ): Int {
        if (imageWidth <= 0 || imageHeight <= 0 || targetWidth <= 0 || targetHeight <= 0) return 1
        val longSide = max(targetWidth, targetHeight)
        val (needWidth, needHeight) = when (((rotationDegrees % 360) + 360) % 360) {
            0, 180 -> targetWidth to targetHeight
            90, 270 -> targetHeight to targetWidth
            else -> longSide to longSide
        }
        val limit = min(imageWidth / needWidth, imageHeight / needHeight)
        var sample = 1
        while (sample * 2 <= limit) sample *= 2
        return sample
    }
}
