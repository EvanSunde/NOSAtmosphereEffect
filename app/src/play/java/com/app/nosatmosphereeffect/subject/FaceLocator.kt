package com.app.nosatmosphereeffect.subject

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.app.nosatmosphereeffect.clock.ClockBoxRect
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import java.io.Closeable

/**
 * Finds faces in a wallpaper with ML Kit (Google Play build), so the clock
 * never covers one and can sit just above a head.
 *
 * Runs once per new photo, in ML Kit's fast mode, on a small copy. It only
 * runs when Play services already has the face model: like the subject model,
 * it is downloaded only by the explicit button in Fine Tuning, never on its
 * own (see [SubjectModelManager]).
 */
class FaceLocator(context: Context) : Closeable {
    private val appContext = context.applicationContext
    private val detectorHolder = lazy { createDetector() }
    @Volatile private var closed = false

    /**
     * Looks for faces in [bitmap], which this takes ownership of and recycles.
     * [onResult] gets them as image fractions, on the main thread; it is not
     * called when the model is missing or detection fails.
     */
    fun locate(bitmap: Bitmap, onResult: (List<ClockBoxRect>) -> Unit) {
        if (closed || bitmap.isRecycled) {
            bitmap.recycle()
            return
        }
        val detector = runCatching { detectorHolder.value }.getOrElse {
            bitmap.recycle()
            return
        }
        val width = bitmap.width.toFloat()
        val height = bitmap.height.toFloat()
        runCatching {
            ModuleInstall.getClient(appContext).areModulesAvailable(detector)
                .addOnSuccessListener { response ->
                    if (closed || !response.areModulesAvailable()) {
                        bitmap.recycle()
                        return@addOnSuccessListener
                    }
                    runCatching {
                        detector.process(InputImage.fromBitmap(bitmap, 0))
                            .addOnSuccessListener { faces ->
                                if (closed) return@addOnSuccessListener
                                onResult(faces.map { face ->
                                    val box = face.boundingBox
                                    ClockBoxRect(
                                        (box.left / width).coerceIn(0f, 1f),
                                        (box.top / height).coerceIn(0f, 1f),
                                        (box.right / width).coerceIn(0f, 1f),
                                        (box.bottom / height).coerceIn(0f, 1f)
                                    )
                                })
                            }
                            .addOnFailureListener { Log.w(TAG, "Face detection failed", it) }
                            .addOnCompleteListener { bitmap.recycle() }
                    }.onFailure {
                        Log.w(TAG, "Face detection could not start", it)
                        bitmap.recycle()
                    }
                }
                .addOnFailureListener { bitmap.recycle() }
        }.onFailure { bitmap.recycle() }
    }

    override fun close() {
        closed = true
        if (detectorHolder.isInitialized()) runCatching { detectorHolder.value.close() }
    }

    companion object {
        private const val TAG = "FaceLocator"

        /** The detector, also handed to the explicit model download. */
        fun createDetector(): FaceDetector = FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setMinFaceSize(0.08f)
                .build()
        )
    }
}
