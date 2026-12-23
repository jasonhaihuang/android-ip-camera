package com.github.digitallyrefined.androidipcamera.helpers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DogSoundCounterTest {
    private fun scores(vararg values: Pair<String, Float>) =
        FloatArray(YamnetLabels.CLASS_COUNT).also { out ->
            values.forEach { (label, score) -> out[YamnetLabels.indexOf(label)] = score }
        }

    @Test
    fun `every dog label exists in the model classes`() {
        DogSoundCounter.LABELS.forEach { assertTrue(it, YamnetLabels.indexOf(it) >= 0) }
    }

    @Test
    fun `a bark counts even when another sound scores higher`() {
        val counter = DogSoundCounter()
        counter.onScores(scores("Speech" to 0.9f, "Bark" to 0.6f), 40, 1_000)
        assertEquals(1, counter.snapshot.count)
        assertEquals("Bark", counter.snapshot.lastLabel)
        assertEquals(60, counter.snapshot.lastScorePercent)
        assertEquals(1_000L, counter.snapshot.lastAtMs)
    }

    @Test
    fun `other sounds and weak scores only move the listening time`() {
        val counter = DogSoundCounter()
        counter.onScores(scores("Speech" to 0.9f, "Dog" to 0.39f), 40, 1_000)
        counter.onScores(scores("Cat" to 0.9f), 0, 2_000)
        assertEquals(0, counter.snapshot.count)
        assertNull(counter.snapshot.lastLabel)
        assertEquals(2_000L, counter.snapshot.lastWindowAtMs)
    }

    @Test
    fun `continuous barking counts once every ten seconds`() {
        val counter = DogSoundCounter()
        for (second in 0..29) counter.onScores(scores("Dog" to 0.8f), 40, second * 1_000L)
        assertEquals(3, counter.snapshot.count)
        assertEquals(29_000L, counter.snapshot.lastAtMs)
    }

    @Test
    fun `a clock set back does not stop counting`() {
        val counter = DogSoundCounter()
        counter.onScores(scores("Dog" to 0.8f), 40, 100_000)
        counter.onScores(scores("Dog" to 0.8f), 40, 5_000)
        assertEquals(2, counter.snapshot.count)
    }
}
