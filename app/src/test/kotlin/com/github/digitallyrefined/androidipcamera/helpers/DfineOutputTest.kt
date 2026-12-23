package com.github.digitallyrefined.androidipcamera.helpers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DfineOutputTest {

    private fun decode(vararg rows: Triple<Int, Float, List<Float>>): List<String> {
        val scores = FloatArray(rows.size * DfineOutput.CLASS_COUNT)
        val boxes = FloatArray(rows.size * 4)
        rows.forEachIndexed { i, (cls, score, box) ->
            scores[i * DfineOutput.CLASS_COUNT + cls] = score
            box.forEachIndexed { j, v -> boxes[i * 4 + j] = v }
        }
        return DfineOutput.decode(scores, boxes).map { it.label }
    }

    private val sofa = listOf(0.3f, 0.5f, 0.2f, 0.4f)
    private val kitchen = listOf(0.7f, 0.4f, 0.1f, 0.4f)

    @Test
    fun `the 80 contiguous classes map to coco labels`() {
        assertEquals(80, DfineOutput.CLASS_COUNT)
        assertEquals(listOf("person"), decode(Triple(0, 0.9f, sofa)))
        assertEquals(listOf("cat"), decode(Triple(15, 0.9f, sofa)))
        assertEquals(listOf("dog"), decode(Triple(16, 0.9f, sofa)))
        assertEquals(listOf("toothbrush"), decode(Triple(79, 0.9f, sofa)))
    }

    @Test
    fun `a person in the same place as a pet is the pet`() {
        assertEquals(listOf("dog"), decode(Triple(0, 0.68f, sofa), Triple(16, 0.45f, sofa)))
    }

    @Test
    fun `a person elsewhere stays`() {
        assertEquals(listOf("person", "dog"), decode(Triple(0, 0.8f, kitchen), Triple(16, 0.8f, sofa)))
    }

    @Test
    fun `a very unsure pet does not hide a person`() {
        assertEquals(listOf("person", "dog"), decode(Triple(0, 0.8f, sofa), Triple(16, 0.25f, sofa)))
    }

    @Test
    fun `model choice only accepts known names`() {
        assertEquals("dfine", ObjectModelChoice.parse("dfine"))
        assertEquals("lite0", ObjectModelChoice.parse("lite0"))
        assertNull(ObjectModelChoice.parse("other"))
        assertNull(ObjectModelChoice.parse(null))
    }

    @Test
    fun `a crash on the first run goes back to the standard model`() {
        assertEquals("lite0", ObjectModelChoice.afterRestart("dfine", true))
        assertEquals("dfine", ObjectModelChoice.afterRestart("dfine", false))
    }

    @Test
    fun `timing restarts when the model changes`() {
        ObjectInferenceStats.record("a", 100)
        ObjectInferenceStats.record("a", 300)
        assertEquals(200, ObjectInferenceStats.snapshot().averageMs)
        ObjectInferenceStats.record("b", 50)
        assertEquals(ObjectInferenceStats.Snapshot("b", 50, 50, 1), ObjectInferenceStats.snapshot())
    }
}
