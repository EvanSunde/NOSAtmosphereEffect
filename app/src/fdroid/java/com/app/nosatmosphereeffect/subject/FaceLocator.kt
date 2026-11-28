package com.app.nosatmosphereeffect.subject

import android.content.Context
import android.graphics.Bitmap
import com.app.nosatmosphereeffect.clock.ClockBoxRect
import java.io.Closeable

/**
 * F-Droid build: no face model ships here, so this finds nothing and the
 * clock relies on the bundled subject model alone.
 */
class FaceLocator(@Suppress("UNUSED_PARAMETER") context: Context) : Closeable {
    fun locate(bitmap: Bitmap, @Suppress("UNUSED_PARAMETER") onResult: (List<ClockBoxRect>) -> Unit) {
        bitmap.recycle()
    }

    override fun close() = Unit
}
