package com.app.nosatmosphereeffect.clock

import android.content.Context
import android.util.Log
import com.app.nosatmosphereeffect.clock.ClockFramePump
import com.app.nosatmosphereeffect.clock.ClockOverlayState
import com.app.nosatmosphereeffect.clock.ClockPalette
import com.app.nosatmosphereeffect.renderer.atmosphere.AtmosphereRenderController
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * The two pieces of clock machinery that live above the renderer rather than
 * inside it: the frame pump that makes a static wallpaper tick, and the
 * background resolution of the wallpaper-derived "auto" colour.
 *
 * Both were written inline in AtmosphereRenderController first. Repeating them
 * in five more controllers would have repeated their two non-obvious rules as
 * well:
 *
 * - The pump is per-engine, never per-service. A live wallpaper service hosts
 *   several engines over its lifetime — the settings preview and the real
 *   wallpaper can be alive at once — and anything service-wide gets torn down
 *   by whichever engine dies first, silently leaving the survivor without a
 *   clock that advances.
 * - Colour extraction decodes an image and runs Palette, so it cannot happen
 *   on the render or main thread, and its result has to be folded back in
 *   without clobbering whatever else changed meanwhile.
 */
class ClockRuntime(
    context: Context,
    workerName: String,
    /**
     * Called when the displayed time should advance. Implementations push the
     * change into their renderers and ask for a frame.
     */
    private val onTick: () -> Unit,
    /**
     * Called on a worker thread once a wallpaper-derived colour is available
     * and the user is actually asking for "auto". Implementations re-apply
     * their state with the new colour and ask for a frame.
     */
    private val onColorResolved: (Int) -> Unit,
    /** Asks for one frame without touching the time; used by tilt parallax. */
    private val onFrameRequested: () -> Unit = {}
) {
    private val appContext = context.applicationContext
    private val pump = ClockFramePump(appContext) { onTick() }
    // Started the first time a wallpaper colour is needed: an engine whose
    // clock is off, or set to a fixed colour, never runs a thread for it.
    private val colorWorker by lazy {
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, workerName).apply { isDaemon = true }
        }
    }
    @Volatile private var colorWorkerStarted = false


    @Volatile private var requestedColor: Int = ClockPalette.AUTO
    @Volatile private var resolvedAutoColor: Int? = null
    private val wallpaperGeneration = AtomicLong()
    @Volatile private var closed = false
    /** Whether the clock is on; a colour for a clock that is off is never worked out. */
    @Volatile private var clockEnabled = false

    /**
     * Folds the resolved colour into [state], starts or idles the frame pump
     * to match, and kicks off colour extraction when it is needed. Returns the
     * state the renderers should actually be given.
     */
    fun configure(state: ClockOverlayState): ClockOverlayState {
        requestedColor = state.requestedColor
        clockEnabled = state.enabled
        val resolved = state.copy(
            color = ClockPalette.resolve(state.requestedColor, resolvedAutoColor)
        ).sanitized()
        pump.configure(resolved.enabled)
        if (resolved.enabled && ClockPalette.followsWallpaper(requestedColor)) {
            refreshAutoColor()
        }
        if (resolved.enabled) prewarmGlyphs(resolved)
        parallaxWanted = resolved.enabled && resolved.parallax
        syncParallax()
        return resolved
    }

    @Volatile private var prewarmedAtlas: ClockGlyphAtlas? = null

    /**
     * Builds the digit fields on the worker before the face needs them. Each
     * one is a 15-25 ms distance transform on a mid-range phone, and built
     * lazily on the render thread the first wake stalled ~100 ms (four or
     * five at once) and every digit seen for the first time cost a stall at
     * its minute. The Adaptive faces draw from strokes and need none.
     */
    private fun prewarmGlyphs(state: ClockOverlayState) {
        if (closed || state.style.adaptsToSubject) return
        val atlas = ClockGlyphAtlas.of(state.style, state.font)
        if (atlas === prewarmedAtlas) return
        prewarmedAtlas = atlas
        runCatching {
            colorWorkerStarted = true
            colorWorker.execute {
                for (character in PREWARM_CHARACTERS) {
                    if (closed || prewarmedAtlas !== atlas) return@execute
                    atlas.glyph(character)
                }
            }
        }
    }

    /** Re-applies the cached colour to a state built elsewhere. */
    fun withResolvedColor(state: ClockOverlayState): ClockOverlayState {
        return state.copy(
            color = ClockPalette.resolve(state.requestedColor, resolvedAutoColor)
        ).sanitized()
    }

    fun setEngineVisible(visible: Boolean) {
        pump.setVisible(visible)
        engineVisible = visible
        syncParallax()
    }

    @Volatile private var parallaxWanted = false
    @Volatile private var engineVisible = false

    private fun syncParallax() {
        if (closed) return
        ClockParallax.update(this, appContext, parallaxWanted, engineVisible, onFrameRequested)
    }

    /**
     * Call when the wallpaper image is replaced: any tint derived from the
     * previous photo is stale.
     */
    fun invalidateWallpaperColor() {
        wallpaperGeneration.incrementAndGet()
        resolvedAutoColor = null
        ClockPalette.invalidateAutoColor()
        // Decoding the photo for a colour costs real work on every new image
        // and playlist rotation, so only a clock that is showing asks for it.
        if (clockEnabled && ClockPalette.followsWallpaper(requestedColor)) refreshAutoColor()
    }

    fun close() {
        closed = true
        ClockParallax.remove(this)
        pump.close()
        if (colorWorkerStarted) colorWorker.shutdownNow()
    }

    private fun refreshAutoColor() {
        // Never starts the thread for an engine that has already shut down.
        if (closed) return
        val generation = wallpaperGeneration.get()
        val submitted = runCatching {
            colorWorkerStarted = true
            colorWorker.execute {
                if (closed) return@execute
                val derived = ClockPalette.autoColorFor(appContext) ?: return@execute
                if (generation != wallpaperGeneration.get()) return@execute
                if (derived == resolvedAutoColor) return@execute
                resolvedAutoColor = derived
                // The user may have picked a fixed colour while this was in
                // flight; the cached value is still worth keeping for later.
                if (!ClockPalette.followsWallpaper(requestedColor) || closed) return@execute
                onColorResolved(derived)
            }
        }
        if (submitted.isFailure) {
            Log.w(TAG, "Could not schedule clock colour extraction")
        }
    }

    private companion object {
        const val TAG = "ClockRuntime"
        const val PREWARM_CHARACTERS = "0123456789:"
    }
}
