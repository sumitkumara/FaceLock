package com.facelock

import android.graphics.*
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.math.sqrt

class FaceAnalyzer {

    private val detector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setMinFaceSize(0.2f)
            .build()
    )

    suspend fun getFaceVector(bitmap: Bitmap): FloatArray? = suspendCancellableCoroutine { cont ->
        detector.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { faces ->
                if (faces.isEmpty()) { cont.resume(null); return@addOnSuccessListener }
                val box = faces.maxByOrNull { it.boundingBox.width() }!!.boundingBox
                val pad = (box.width() * 0.2).toInt()
                val expanded = Rect(
                    maxOf(0, box.left - pad), maxOf(0, box.top - pad),
                    minOf(bitmap.width, box.right + pad), minOf(bitmap.height, box.bottom + pad)
                )
                try {
                    val crop = Bitmap.createBitmap(bitmap, expanded.left, expanded.top, expanded.width(), expanded.height())
                    cont.resume(bitmapToVector(crop))
                } catch (e: Exception) { cont.resume(null) }
            }
            .addOnFailureListener { cont.resume(null) }
    }

    private fun bitmapToVector(bitmap: Bitmap): FloatArray {
        val resized = Bitmap.createScaledBitmap(bitmap, 96, 96, true)
        val gray = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        Canvas(gray).drawBitmap(resized, 0f, 0f, Paint().apply {
            colorFilter = ColorMatrixColorFilter(ColorMatrix().also { it.setSaturation(0f) })
        })
        val pixels = IntArray(96 * 96).also { gray.getPixels(it, 0, 96, 0, 0, 96, 96) }
        val v = FloatArray(pixels.size) { i -> (pixels[i] and 0xFF).toFloat() }
        val mean = v.average().toFloat()
        val std = sqrt(v.map { (it - mean) * (it - mean) }.average().toFloat()).coerceAtLeast(1f)
        return FloatArray(v.size) { i -> (v[i] - mean) / std }
    }

    fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        var dot = 0f; var mA = 0f; var mB = 0f
        for (i in a.indices) { dot += a[i] * b[i]; mA += a[i] * a[i]; mB += b[i] * b[i] }
        return dot / (sqrt(mA) * sqrt(mB)).coerceAtLeast(1e-6f)
    }
}
