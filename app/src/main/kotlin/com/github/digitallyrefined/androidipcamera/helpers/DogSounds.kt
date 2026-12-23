package com.github.digitallyrefined.androidipcamera.helpers

/**
 * Counts dog sounds from YAMNet scores, independently of the loudness trigger: the label on a sound
 * event comes from the window before the loud one, so it often misses the bark that fired it.
 * Only the numbers below are kept; no audio is stored.
 */
class DogSoundCounter {
    data class Snapshot(
        /** Dog sounds since the app started; a long bark counts once per [COUNT_INTERVAL_MS]. */
        val count: Int = 0,
        val lastAtMs: Long = 0L,
        val lastLabel: String? = null,
        val lastScorePercent: Int = 0,
        /** When the model last classified a window, so a reader can tell quiet from not listening. */
        val lastWindowAtMs: Long = 0L,
    )

    @Volatile var snapshot = Snapshot()
        private set
    private var lastCountedAtMs: Long? = null

    @Synchronized
    fun onScores(scores: FloatArray, minScorePercent: Int, nowMs: Long) {
        var next = snapshot.copy(lastWindowAtMs = nowMs)
        val best = CLASS_INDICES.filter { it < scores.size }.maxByOrNull { scores[it] }
        val score = if (best == null) 0f else scores[best] * 100f
        if (best != null && score > 0f && score >= minScorePercent) {
            val counted = lastCountedAtMs
            if (counted == null || nowMs < counted || nowMs - counted >= COUNT_INTERVAL_MS) {
                lastCountedAtMs = nowMs
                next = next.copy(count = next.count + 1)
            }
            next = next.copy(
                lastAtMs = nowMs,
                lastLabel = YamnetLabels.labelFor(best),
                lastScorePercent = score.toInt(),
            )
        }
        snapshot = next
    }

    companion object {
        const val COUNT_INTERVAL_MS = 10_000L
        val LABELS = listOf("Dog", "Bark", "Yip", "Howl", "Bow-wow", "Growling", "Whimper (dog)")
        private val CLASS_INDICES = LABELS.map { YamnetLabels.indexOf(it) }.filter { it >= 0 }
    }
}

/** Process-wide counter read by /info.json. */
val dogSoundCounter = DogSoundCounter()
