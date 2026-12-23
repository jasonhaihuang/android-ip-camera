package com.github.digitallyrefined.androidipcamera.helpers

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.os.SystemClock
import android.util.Log
import org.tensorflow.lite.Interpreter
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min

/** Which object model runs. D-FINE-N is a trial and never the default. */
object ObjectModelChoice {
    const val PREF = "ml_model"
    const val LITE0 = "lite0"
    const val DFINE = "dfine"

    fun parse(value: String?): String? = value?.takeIf { it == LITE0 || it == DFINE }

    fun read(prefs: SharedPreferences): String = parse(prefs.getString(PREF, null)) ?: LITE0

    /** Set while D-FINE makes its first run; still set after a restart means that run crashed. */
    const val PREF_STARTING = "ml_model_starting"

    /** The model to use after a restart: back to the standard one if D-FINE took the app down. */
    fun afterRestart(chosen: String, wasStarting: Boolean): String = if (wasStarting) LITE0 else chosen
}

/** Timing of recent object inferences, for /info.json. */
object ObjectInferenceStats {
    data class Snapshot(val model: String, val lastMs: Long, val averageMs: Long, val count: Long)

    private var model = ""
    private var lastMs = 0L
    private var average = 0.0
    private var count = 0L

    /** Average weighted towards the last ~20 runs, restarted when the model changes. */
    @Synchronized
    fun record(name: String, elapsedMs: Long) {
        if (name != model) {
            model = name
            count = 0
            average = 0.0
        }
        count++
        lastMs = elapsedMs
        average += (elapsedMs - average) / min(count, 20L)
    }

    @Synchronized
    fun snapshot() = Snapshot(model, lastMs, Math.round(average), count)
}

/** Decodes D-FINE outputs: class scores [queries x 80] and centre/size boxes in 0..1. */
object DfineOutput {
    /** The 80 contiguous COCO classes as used by [DetectionClassPolicy]. */
    private val LABELS: List<String> = (0..89).mapNotNull(CocoLabels::labelFor)
    val CLASS_COUNT = LABELS.size

    private const val MIN_SCORE = 0.2f
    private const val PET_SCORE = 0.3f
    private const val SAME_PLACE_IOU = 0.5f
    private val PETS = setOf("cat", "dog")

    data class Found(val label: String, val score: Float, val box: FloatArray)

    fun decode(scores: FloatArray, boxes: FloatArray): List<DetectionClassPolicy.Detection> {
        val found = ArrayList<Found>()
        for (query in 0 until min(scores.size / CLASS_COUNT, boxes.size / 4)) {
            for (cls in 0 until CLASS_COUNT) {
                val score = scores[query * CLASS_COUNT + cls]
                if (score < MIN_SCORE) continue
                val b = query * 4
                val halfW = boxes[b + 2] / 2
                val halfH = boxes[b + 3] / 2
                found += Found(
                    LABELS[cls],
                    score,
                    floatArrayOf(boxes[b] - halfW, boxes[b + 1] - halfH, boxes[b] + halfW, boxes[b + 1] + halfH),
                )
            }
        }
        return withoutPetLookalikes(found).map { DetectionClassPolicy.Detection(it.label, it.score) }
    }

    /**
     * A poodle half hidden behind a sofa scores as "person" too. When a pet is seen in the same
     * place, the person is dropped; a person elsewhere in the picture stays.
     */
    fun withoutPetLookalikes(found: List<Found>): List<Found> {
        val pets = found.filter { it.label in PETS && it.score >= PET_SCORE }
        return found.filterNot { f ->
            f.label == "person" && pets.any { iou(it.box, f.box) > SAME_PLACE_IOU }
        }
    }

    fun iou(a: FloatArray, b: FloatArray): Float {
        val w = max(0f, min(a[2], b[2]) - max(a[0], b[0]))
        val h = max(0f, min(a[3], b[3]) - max(a[1], b[1]))
        val shared = w * h
        val total = (a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - shared
        return if (total <= 0f) 0f else shared / total
    }
}

/** D-FINE-N on LiteRT. Same contract as [ObjectDetectionEngine]: any failure is Unavailable. */
class DfineDetectionEngine(
    private val context: Context,
    /** Off only for emulators on Apple M4, where XNNPACK crashes. */
    private val useXnnpack: Boolean = true,
) {
    private var interpreter: Interpreter? = null
    private var failed = false
    private val input = ByteBuffer.allocateDirect(3 * SIZE * SIZE * 4).order(ByteOrder.nativeOrder())
    private var pixels = IntArray(0)
    private var resize: SmoothResize? = null
    private val planes = FloatArray(3 * SIZE * SIZE)

    /** Caller-owned single worker thread only. */
    fun classify(frame: AnalysisFrame): ObjectDetectionEngine.Classification {
        val session = session() ?: return ObjectDetectionEngine.Classification.Unavailable
        return try {
            fill(frame)
            val scores = floats(QUERIES * DfineOutput.CLASS_COUNT)
            val boxes = floats(QUERIES * 4)
            // Find the outputs by size: the converter does not promise their order.
            val scoresFirst = session.getOutputTensor(0).shape().last() == DfineOutput.CLASS_COUNT
            session.runForMultipleInputsOutputs(
                arrayOf<Any>(input),
                mapOf(0 to if (scoresFirst) scores else boxes, 1 to if (scoresFirst) boxes else scores),
            )
            ObjectDetectionEngine.Classification.Success(DfineOutput.decode(read(scores), read(boxes)))
        } catch (e: Exception) {
            Log.w(TAG, "D-FINE inference failed", e)
            ObjectDetectionEngine.Classification.Unavailable
        }
    }

    fun close() {
        interpreter?.close()
        interpreter = null
    }

    private fun session(): Interpreter? {
        interpreter?.let { return it }
        if (failed) return null
        return try {
            Interpreter(modelFile(), Interpreter.Options().setNumThreads(THREADS).setUseXNNPACK(useXnnpack)).also {
                it.allocateTensors()
                interpreter = it
                Log.i(TAG, "D-FINE-N ready")
            }
        } catch (e: Throwable) {
            failed = true
            Log.w(TAG, "D-FINE-N unavailable", e)
            null
        }
    }

    /** LiteRT maps the model from a real file, so the asset is copied out once per app version. */
    private fun modelFile(): File {
        val target = File(File(context.noBackupFilesDir, "models").apply { mkdirs() }, "dfine_n_640.tflite")
        val updated = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        if (!target.isFile || target.lastModified() < updated) {
            val part = File(target.path + ".part")
            context.assets.open(ASSET).use { from -> part.outputStream().use(from::copyTo) }
            if (!part.renameTo(target)) throw IOException("cannot store the model")
        }
        return target
    }

    /** Full-size frame stretched to the square input, RGB 0..1, one colour plane after another. */
    private fun fill(frame: AnalysisFrame) {
        val source = decode(frame)
        try {
            val width = source.width
            val height = source.height
            if (pixels.size != width * height) pixels = IntArray(width * height)
            source.getPixels(pixels, 0, width, 0, 0, width, height)
            val scaler = resize?.takeIf { it.width == width && it.height == height }
                ?: SmoothResize(width, height, SIZE).also { resize = it }
            scaler.planes(pixels, planes)
        } finally {
            source.recycle()
        }
        input.rewind()
        input.asFloatBuffer().put(planes)
    }

    private fun decode(frame: AnalysisFrame): Bitmap {
        val bytes = frame.jpeg ?: ByteArrayOutputStream().also {
            YuvImage(frame.nv21 ?: throw IOException("empty frame"), ImageFormat.NV21, frame.width, frame.height, null)
                .compressToJpeg(Rect(0, 0, frame.width, frame.height), 90, it)
        }.toByteArray()
        val options = BitmapFactory.Options().apply {
            inSampleSize = 1
            // Huge stills only: never go below the model input.
            while (min(frame.width, frame.height) / (inSampleSize * 2) >= SIZE) inSampleSize *= 2
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            ?: throw IOException("cannot decode the frame")
    }

    private fun floats(count: Int): ByteBuffer = ByteBuffer.allocateDirect(count * 4).order(ByteOrder.nativeOrder())

    private fun read(buffer: ByteBuffer): FloatArray {
        buffer.rewind()
        return FloatArray(buffer.capacity() / 4).also { buffer.asFloatBuffer().get(it) }
    }

    companion object {
        private const val TAG = "DfineDetection"
        private const val ASSET = "models/dfine_n_640.tflite"
        private const val SIZE = 640
        private const val QUERIES = 300
        private const val THREADS = 2

        fun bundled(context: Context): Boolean = try {
            context.assets.open(ASSET).close()
            true
        } catch (_: IOException) {
            false
        }

        fun now(): Long = SystemClock.elapsedRealtime()
    }
}
