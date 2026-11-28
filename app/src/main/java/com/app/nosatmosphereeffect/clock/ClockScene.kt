package com.app.nosatmosphereeffect.clock

import android.graphics.Bitmap
import android.graphics.Color
import com.app.nosatmosphereeffect.subject.SubjectMaskCoordinator
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * What is behind the clock: the wallpaper image's shape and, once
 * segmentation has run, a small copy of the subject mask. The Adaptive face
 * reads it to decide how far each digit may run before it would touch the
 * subject.
 *
 * The grid is in the wallpaper *image's* coordinates (0..1 across the
 * bitmap the renderer draws), not the screen's. The image is wider than the
 * screen when the home screen scrolls, and the clock is fixed to the screen,
 * so [ClockSceneViewport] maps one onto the other every time the face is
 * measured.
 *
 * Immutable: built off the render thread and swapped in whole.
 */
class ClockScene internal constructor(
    /** The image's width/height. */
    val sourceAspect: Float,
    /** 0..255 per cell; null until segmentation has answered. */
    private val subject: ByteArray?,
    private val subjectWidth: Int,
    private val subjectHeight: Int,
    private val light: ByteArray? = null,
    private val lightWidth: Int = 0,
    private val lightHeight: Int = 0,
    /**
     * Faces found in the photo, in image fractions, already widened for hair
     * and ears: never to be covered; see [faceAt].
     */
    val faces: List<ClockBoxRect> = emptyList()
) {
    /** True once segmentation has answered, whether or not it found anyone. */
    val subjectKnown: Boolean
        get() = subject != null

    internal fun withSubject(grid: ByteArray, width: Int, height: Int): ClockScene =
        ClockScene(sourceAspect, grid, width, height, light, lightWidth, lightHeight, faces)

    /**
     * The same scene with [found] faces. Without a subject mask yet (no model,
     * or segmentation still running) the faces stand in for one, so the clock
     * still fits itself around people.
     */
    internal fun withFaces(found: List<ClockBoxRect>): ClockScene {
        val widened = found.map { face ->
            val w = face.right - face.left
            val h = face.bottom - face.top
            ClockBoxRect(
                (face.left - w * 0.18f).coerceAtLeast(0f),
                (face.top - h * 0.45f).coerceAtLeast(0f),
                (face.right + w * 0.18f).coerceAtMost(1f),
                (face.bottom + h * 0.1f).coerceAtMost(1f)
            )
        }
        if (subject != null || widened.isEmpty()) {
            return ClockScene(sourceAspect, subject, subjectWidth, subjectHeight, light, lightWidth, lightHeight, widened)
        }
        return ClockScene(sourceAspect, ByteArray(1), 1, 1, light, lightWidth, lightHeight, widened)
    }

    /** 1 inside a face, else 0. */
    fun faceAt(u: Float, v: Float): Float =
        if (faces.isNotEmpty() && faces.any { it.contains(u, v) }) 1f else 0f

    /**
     * A small, resolution-independent signature of the photo (a 6x6 grid of
     * brightness levels, 0..15), so per-image choices can find the same photo
     * again in the wallpaper and the editor; see [ClockLayoutMemory]. Null
     * without a light grid.
     */
    val fingerprint: ByteArray? by lazy {
        val grid = light ?: return@lazy null
        if (lightWidth <= 0 || lightHeight <= 0) return@lazy null
        val cells = FINGERPRINT_CELLS
        val sums = IntArray(cells * cells)
        val counts = IntArray(cells * cells)
        for (y in 0 until lightHeight) for (x in 0 until lightWidth) {
            val cell = (y * cells / lightHeight) * cells + (x * cells / lightWidth)
            sums[cell] += grid[y * lightWidth + x].toInt() and 0xFF
            counts[cell]++
        }
        ByteArray(cells * cells) { i ->
            (if (counts[i] == 0) 0 else (sums[i] / counts[i]) shr 4).toByte()
        }
    }

    internal val hasLight: Boolean get() = light != null

    /** Bilinear sampling keeps line detection smooth as the wallpaper pans. */
    internal fun lightAt(u: Float, v: Float): Float {
        val grid = light ?: return 0.5f
        val x = (u * lightWidth - 0.5f).coerceIn(0f, (lightWidth - 1).toFloat())
        val y = (v * lightHeight - 0.5f).coerceIn(0f, (lightHeight - 1).toFloat())
        val x0 = x.toInt()
        val y0 = y.toInt()
        val x1 = (x0 + 1).coerceAtMost(lightWidth - 1)
        val y1 = (y0 + 1).coerceAtMost(lightHeight - 1)
        fun at(ix: Int, iy: Int): Int = grid[iy * lightWidth + ix].toInt() and 0xff
        val dx = x - x0
        val dy = y - y0
        val above = at(x0, y0) * (1f - dx) + at(x1, y0) * dx
        val below = at(x0, y1) * (1f - dx) + at(x1, y1) * dx
        return (above * (1f - dy) + below * dy) / 255f
    }

    /** Subject coverage at image coordinates (u, v), 0..1. */
    fun subjectAt(u: Float, v: Float): Float {
        if (faces.isNotEmpty() && faceAt(u, v) > 0f) return 1f
        val grid = subject ?: return 0f
        if (subjectWidth <= 0 || subjectHeight <= 0) return 0f
        if (u < 0f || u > 1f || v < 0f || v > 1f) return 0f
        val x = (u * subjectWidth).toInt().coerceIn(0, subjectWidth - 1)
        val y = (v * subjectHeight).toInt().coerceIn(0, subjectHeight - 1)
        return (grid[y * subjectWidth + x].toInt() and 0xFF) / 255f
    }

    companion object {
        /** Subject grid resolution along the image's longer side. */
        private const val SUBJECT_CELLS = 192
        private const val LIGHT_CELLS = 128

        /** Retain a tiny lightness map; the full wallpaper bitmap stays with its owner. */
        fun fromWallpaper(bitmap: Bitmap): ClockScene? {
            if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return null
            val (width, height) = gridSize(bitmap.width, bitmap.height, LIGHT_CELLS)
            val pixels = sample(bitmap, width, height)
            val light = pixels?.let { values ->
                ByteArray(values.size) { i ->
                    val pixel = values[i]
                    ((54 * Color.red(pixel) + 183 * Color.green(pixel) +
                        19 * Color.blue(pixel)) shr 8).toByte()
                }
            }
            return ClockScene(
                sourceAspect = bitmap.width.toFloat() / bitmap.height.toFloat(),
                subject = null,
                subjectWidth = 0,
                subjectHeight = 0,
                light = light,
                lightWidth = width,
                lightHeight = height
            )
        }

        /**
         * The subject grid for a mask, or an empty one when segmentation found
         * no subject. [mask] stays owned by the caller.
         */
        fun subjectGrid(mask: Bitmap?): Triple<ByteArray, Int, Int> {
            if (mask == null || mask.isRecycled || mask.width <= 0 || mask.height <= 0) {
                return Triple(ByteArray(1), 1, 1)
            }
            val (width, height) = gridSize(mask.width, mask.height, SUBJECT_CELLS)
            val pixels = sample(mask, width, height) ?: return Triple(ByteArray(1), 1, 1)
            val readAlpha = mask.config == Bitmap.Config.ALPHA_8
            val grid = ByteArray(width * height) { index ->
                val pixel = pixels[index]
                val value = if (readAlpha) Color.alpha(pixel) else Color.red(pixel)
                value.toByte()
            }
            return Triple(grid, width, height)
        }

        /**
         * A made-up portrait for the style gallery: someone standing under the
         * middle of a clock in its default place, so the thumbnail shows the
         * digits running long at the sides and stopping short over the head.
         */
        fun demo(screenAspect: Float): ClockScene {
            val aspect = if (screenAspect.isFinite() && screenAspect > 0f) screenAspect else 0.46f
            val width = 48
            val height = (width / aspect).roundToInt().coerceIn(2, 256)
            val grid = ByteArray(width * height)
            for (y in 0 until height) {
                val v = (y + 0.5f) / height
                for (x in 0 until width) {
                    val u = (x + 0.5f) / width
                    // A head, and shoulders below it.
                    val headX = (u - 0.56f) / 0.085f
                    val headY = (v - 0.335f) / 0.055f
                    val head = headX * headX + headY * headY <= 1f
                    val shoulders = v > 0.39f && kotlin.math.abs(u - 0.56f) < 0.08f + (v - 0.39f) * 2.2f
                    if (head || shoulders) grid[y * width + x] = 0xFF.toByte()
                }
            }
            return ClockScene(
                sourceAspect = aspect,
                subject = grid,
                subjectWidth = width,
                subjectHeight = height
            )
        }

        const val FINGERPRINT_CELLS = 6

        private fun gridSize(sourceWidth: Int, sourceHeight: Int, cells: Int): Pair<Int, Int> {
            val longer = max(sourceWidth, sourceHeight).toFloat()
            val width = (sourceWidth / longer * cells).roundToInt().coerceAtLeast(2)
            val height = (sourceHeight / longer * cells).roundToInt().coerceAtLeast(2)
            return width to height
        }

        private fun sample(bitmap: Bitmap, width: Int, height: Int): IntArray? {
            return try {
                val scaled = Bitmap.createScaledBitmap(bitmap, width, height, true)
                val pixels = IntArray(width * height)
                scaled.getPixels(pixels, 0, width, 0, 0, width, height)
                if (scaled !== bitmap) scaled.recycle()
                pixels
            } catch (_: RuntimeException) {
                null
            } catch (_: OutOfMemoryError) {
                null
            }
        }

    }
}

/**
 * Screen (0..1, y-down) to image (0..1) coordinates, as an axis-aligned
 * scale and offset: `u = uOffset + x * uScale`, and likewise for v.
 */
data class ClockSceneViewport(
    val uOffset: Float,
    val uScale: Float,
    val vOffset: Float,
    val vScale: Float
) {
    fun u(screenX: Float): Float = uOffset + screenX * uScale
    fun v(screenY: Float): Float = vOffset + screenY * vScale

    companion object {
        /**
         * The live wallpaper's mapping. The renderers fit the image to cover
         * the screen's height and pan a screen-wide window across its width
         * (see the vertex shaders), so the window follows from the two aspect
         * ratios and [scrollOffsetX] says where it is.
         */
        fun forScroll(scrollOffsetX: Float, screenAspect: Float, imageAspect: Float): ClockSceneViewport {
            val window = if (imageAspect > 0f && screenAspect > 0f) {
                (screenAspect / imageAspect).coerceIn(0.01f, 1f)
            } else {
                1f
            }
            val offset = scrollOffsetX.coerceIn(0f, 1f)
            return ClockSceneViewport(
                uOffset = offset * (1f - window),
                uScale = window,
                vOffset = 0f,
                vScale = 1f
            )
        }

        /**
         * The same pan as [forScroll], but with the visible share of the
         * image's width given rather than worked out from the two aspect
         * ratios: exactly the numbers the wallpaper's shaders are given. The
         * derived window is only right when the image fills the screen's
         * height at exactly the aspect the clock believes the screen has, and
         * any disagreement turns into a slice of the photo that follows the
         * launcher's page — the clock fits itself to the left of the photo
         * while the whole photo is on screen.
         */
        fun forWindow(scrollOffsetX: Float, windowX: Float): ClockSceneViewport {
            val window = windowX.coerceIn(0.01f, 1f)
            val offset = scrollOffsetX.coerceIn(0f, 1f)
            return ClockSceneViewport(
                uOffset = offset * (1f - window),
                uScale = window,
                vOffset = 0f,
                vScale = 1f
            )
        }

        /** An image centre-cropped into a view, as the calibration screen draws it. */
        fun forCenterCrop(viewAspect: Float, imageAspect: Float): ClockSceneViewport {
            if (viewAspect <= 0f || imageAspect <= 0f) return ClockSceneViewport(0f, 1f, 0f, 1f)
            return if (imageAspect > viewAspect) {
                val scale = viewAspect / imageAspect
                ClockSceneViewport((1f - scale) / 2f, scale, 0f, 1f)
            } else {
                val scale = imageAspect / viewAspect
                ClockSceneViewport(0f, 1f, (1f - scale) / 2f, scale)
            }
        }
    }
}

/**
 * Receives the images a renderer hands to segmentation, so the clock can
 * build its [ClockScene] from exactly the pixels on screen.
 *
 * Called by [SubjectMaskCoordinator] from whichever thread requested the mask
 * and whichever thread delivered it. Neither bitmap may be kept: both are
 * recycled by their owners as soon as the call returns.
 */
interface ClockSceneSink {
    fun onSceneImage(generation: Long, image: Bitmap)
    /** [mask] is null when segmentation ran and found no subject. */
    fun onSceneMask(generation: Long, mask: Bitmap?)
}

/**
 * The scene for one face: built as images and masks arrive, read by the face
 * on its render thread. Thread-safe by being a single volatile reference to
 * an immutable scene.
 */
class ClockSceneSource : ClockSceneSink {
    /**
     * The scene the face measures against. While a new image's subject is
     * still being segmented this keeps returning the previous image's scene
     * (see [onSceneImage]); a pending scene that has waited longer than
     * [PENDING_TIMEOUT_MS] is promoted on read so it can never stick.
     */
    val scene: ClockScene?
        get() {
            if (pending != null) promoteStalePending()
            return published
        }

    @Volatile private var published: ClockScene? = null

    /** Bumped whenever [scene] changes, so the face knows to re-measure. */
    @Volatile var revision: Int = 0
        private set

    @Volatile private var generation: Long = Long.MIN_VALUE

    /** The new image's scene, held back until its subject is known. */
    @Volatile private var pending: ClockScene? = null
    private var pendingSinceMs: Long = 0L

    /**
     * Finds faces in each new photo so the clock keeps them clear; set by the
     * face that owns this source. Null finds none.
     */
    @Volatile var faceLocator: com.app.nosatmosphereeffect.subject.FaceLocator? = null

    override fun onSceneImage(generation: Long, image: Bitmap) {
        val built = ClockScene.fromWallpaper(image) ?: return
        // A small copy while the caller still holds the image; the locator
        // owns and recycles it.
        faceLocator?.let { locator ->
            runCatching {
                val longer = max(image.width, image.height).toFloat()
                val scale = (FACE_INPUT_SIDE / longer).coerceAtMost(1f)
                Bitmap.createScaledBitmap(
                    image,
                    (image.width * scale).roundToInt().coerceAtLeast(1),
                    (image.height * scale).roundToInt().coerceAtLeast(1),
                    true
                ).let { copy -> if (copy === image) image.copy(image.config ?: Bitmap.Config.ARGB_8888, false) else copy }
            }.getOrNull()?.let { copy ->
                locator.locate(copy) { faces -> onSceneFaces(generation, faces) }
            }
        }
        synchronized(this) {
            this.generation = generation
            if (published?.subjectKnown == true) {
                // Publishing the bare image here made the clock lay itself out
                // as if nobody were in the photo for the ~100-300 ms until the
                // mask arrived (default spot, shortest digits), then jump
                // again. Keep the last fitted layout until the subject is in.
                pending = built
                pendingSinceMs = android.os.SystemClock.uptimeMillis()
            } else {
                pending = null
                published = built
                revision++
            }
        }
    }

    override fun onSceneMask(generation: Long, mask: Bitmap?) {
        if (synchronized(this) { pending ?: published } == null) return
        if (generation != this.generation) return
        val (grid, width, height) = ClockScene.subjectGrid(mask)
        synchronized(this) {
            // The image may have moved on while the grid was being built.
            if (generation != this.generation) return
            // Applied to whatever this photo's scene is now: faces may have
            // arrived meanwhile, and they must survive the mask.
            val current = pending ?: published ?: return
            pending = null
            published = current.withSubject(grid, width, height)
            revision++
        }
    }

    /** Faces for photo [generation]; see [faceLocator]. */
    fun onSceneFaces(generation: Long, faces: List<ClockBoxRect>) {
        if (faces.isEmpty()) return
        synchronized(this) {
            if (generation != this.generation) return
            val waiting = pending
            if (waiting != null) {
                pending = waiting.withFaces(faces)
            } else {
                published = (published ?: return).withFaces(faces)
                revision++
            }
        }
    }

    /** For the calibration screen, which owns its own image and mask. */
    fun set(scene: ClockScene?) {
        synchronized(this) {
            generation = Long.MIN_VALUE
            pending = null
            published = scene
            revision++
        }
    }

    private fun promoteStalePending() {
        synchronized(this) {
            val waiting = pending ?: return
            if (android.os.SystemClock.uptimeMillis() - pendingSinceMs < PENDING_TIMEOUT_MS) return
            pending = null
            published = waiting
            revision++
        }
    }

    private companion object {
        /** Longest a new image waits for its mask before it is shown bare. */
        const val PENDING_TIMEOUT_MS = 2_000L
        /** Faces are found on a copy this long on its longer side. */
        const val FACE_INPUT_SIDE = 480f
    }
}
