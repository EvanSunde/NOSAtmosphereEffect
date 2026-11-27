package com.app.nosatmosphereeffect.playlist

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import com.app.nosatmosphereeffect.image.WallpaperFitHelper
import com.app.nosatmosphereeffect.storage.FileTransactions
import com.app.nosatmosphereeffect.storage.ActiveFolderWatch
import com.app.nosatmosphereeffect.storage.PlaylistImageRef
import com.app.nosatmosphereeffect.storage.UriFiles
import com.app.nosatmosphereeffect.storage.WallpaperStorageCoordinator
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors

/** A single rotation pipeline used by every effect service. */
object PlaylistRotationController {
    private const val TAG = "PlaylistRotation"
    private const val MAX_ATTEMPTS = 3
    /** The shuffle queue's leftovers and shown images, beside each playlist's last-image key. */
    private const val QUEUE_SUFFIX = "_shuffle_queue"
    private const val PLAYED_SUFFIX = "_shuffle_played"
    /** File names never contain a line break. */
    private const val NAME_SEPARATOR = "\n"
    private val rotationExecutor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "wallpaper-playlist-rotation")
    }

    fun rotateAsync(
        context: Context,
        isThemeChange: Boolean,
        currentNightMode: Boolean,
        manualChange: Boolean = false,
        queueTransition: (Bitmap) -> Unit,
        requestRender: () -> Unit,
        notifyColorsChanged: () -> Unit
    ) {
        val appContext = context.applicationContext
        try {
            rotationExecutor.execute {
                try {
                    WallpaperStorageCoordinator.runExclusive {
                        rotate(
                            context = appContext,
                            isThemeChange = isThemeChange,
                            currentNightMode = currentNightMode,
                            manualChange = manualChange,
                            queueTransition = queueTransition,
                            requestRender = requestRender,
                            notifyColorsChanged = notifyColorsChanged
                        )
                    }
                } catch (error: Exception) {
                    Log.e(TAG, "Playlist rotation failed", error)
                }
            }
        } catch (error: RuntimeException) {
            Log.e(TAG, "Could not schedule playlist rotation", error)
        }
    }

    private fun rotate(
        context: Context,
        isThemeChange: Boolean,
        currentNightMode: Boolean,
        manualChange: Boolean,
        queueTransition: (Bitmap) -> Unit,
        requestRender: () -> Unit,
        notifyColorsChanged: () -> Unit
    ) {
        val mode = PlaylistModeManager.getMode(context)
        if (mode == PlaylistModeManager.MODE_SINGLE) return
        if (isThemeChange && mode != PlaylistModeManager.MODE_THEME) return

        val directWatch = if (mode == PlaylistModeManager.MODE_STANDARD && !isThemeChange) {
            ActiveFolderWatch.read(context).takeIf { it.direct && !it.isEmpty }
        } else null
        if (directWatch != null) {
            rotateDirectFolder(context, directWatch, manualChange, queueTransition,
                requestRender, notifyColorsChanged)
            return
        }

        // Folder playlists follow their folders even while the app is closed.
        if (!isThemeChange && mode == PlaylistModeManager.MODE_STANDARD) {
            try {
                FolderPlaylistSource.syncActivePlaylist(context)
            } catch (error: Exception) {
                Log.w(TAG, "Could not sync the followed folders", error)
            }
        }
        val forceRotate = mode == PlaylistModeManager.MODE_STANDARD &&
            FolderPlaylistSource.isRotationForced(context)

        val prefs = context.getSharedPreferences("wallpaper_prefs", Context.MODE_PRIVATE)
        val isNightMode = if (isThemeChange) currentNightMode
            else PlaylistModeManager.currentNightMode(context)

        val playlistDir = PlaylistModeManager.activePlaylistDir(context, isNightMode)
        val playlistFiles = PlaylistModeManager.imageFiles(playlistDir)
        val nowMillis = System.currentTimeMillis()
        val decision = PlaylistRotationPolicy.decide(
            mode = mode,
            isThemeChange = isThemeChange,
            isNightMode = isNightMode,
            activeThemeState = prefs.getInt(PlaylistModeManager.KEY_ACTIVE_THEME, -1),
            playlistSize = playlistFiles.size,
            intervalMinutes = prefs.getLong("rotation_interval_minutes", 0L),
            lastRotationMillis = prefs.getLong("last_rotation_timestamp", 0L),
            nowMillis = nowMillis,
            forceRotate = forceRotate || (manualChange && playlistFiles.size > 1)
        )
        if (!decision.shouldRotate) return

        val lastKey = PlaylistModeManager.lastImagePreferenceKey(mode, isNightMode)
        val lastUsedName = prefs.getString(lastKey, null)
        val queueKey = lastKey + QUEUE_SUFFIX
        val playedKey = lastKey + PLAYED_SUFFIX
        val shuffle = PlaylistRotationPolicy.shuffleQueue(
            queue = prefs.readNames(queueKey),
            played = prefs.readNames(playedKey),
            available = playlistFiles.map(File::getName),
            lastUsedName = lastUsedName
        )
        val filesByName = playlistFiles.associateBy(File::getName)
        // A folder image may be unreadable right now (storage removed, access
        // lost, a cloud file offline): then try the next few, and the ones
        // that failed wait at the end of the round for another try.
        val attempted = mutableListOf<String>()
        val selected = shuffle.queue.take(MAX_ATTEMPTS).firstNotNullOfOrNull { name ->
            attempted += name
            filesByName[name]?.takeIf { stageAndPromote(context, it, isNightMode, queueTransition) }
        } ?: return
        val failed = attempted - selected.name
        val queue = shuffle.queue.drop(attempted.size) + failed

        val editor = prefs.edit()
            .putString(lastKey, selected.name)
            .putString(queueKey, queue.joinToString(NAME_SEPARATOR))
            .putString(playedKey, (shuffle.played + selected.name).joinToString(NAME_SEPARATOR))
            .putLong("last_rotation_timestamp", nowMillis)
        if (mode == PlaylistModeManager.MODE_THEME) {
            editor.putInt(PlaylistModeManager.KEY_ACTIVE_THEME, if (isNightMode) 1 else 0)
        }
        if (!editor.commit()) {
            Log.w(TAG, "Rotated wallpaper, but could not persist the playlist position")
        }
        if (forceRotate) FolderPlaylistSource.clearForcedRotation(context)
        requestRender()
        notifyColorsChanged()
    }

    private fun rotateDirectFolder(
        context: Context,
        watch: com.app.nosatmosphereeffect.storage.FolderWatchState,
        manualChange: Boolean,
        queueTransition: (Bitmap) -> Unit,
        requestRender: () -> Unit,
        notifyColorsChanged: () -> Unit
    ) {
        val images = FolderPlaylistSource.imagesIn(context, watch.folders.map { it.id })
            ?.filter { it.id !in watch.excludedMediaIds }
            .orEmpty()
        if (images.isEmpty()) return
        val prefs = context.getSharedPreferences("wallpaper_prefs", Context.MODE_PRIVATE)
        val key = PlaylistModeManager.lastImagePreferenceKey(PlaylistModeManager.MODE_STANDARD, false)
        val previous = prefs.getString(key, null)
        val previousPresent = images.any { it.id.toString() == previous }
        val now = System.currentTimeMillis()
        val decision = PlaylistRotationPolicy.decide(
            mode = PlaylistModeManager.MODE_STANDARD,
            isThemeChange = false,
            isNightMode = false,
            activeThemeState = -1,
            playlistSize = images.size,
            intervalMinutes = prefs.getLong("rotation_interval_minutes", 0L),
            lastRotationMillis = prefs.getLong("last_rotation_timestamp", 0L),
            nowMillis = now,
            forceRotate = !previousPresent || (manualChange && images.size > 1)
        )
        if (!decision.shouldRotate) return
        val queueKey = key + QUEUE_SUFFIX
        val playedKey = key + PLAYED_SUFFIX
        val shuffle = PlaylistRotationPolicy.shuffleQueue(
            prefs.readNames(queueKey), prefs.readNames(playedKey),
            images.map { it.id.toString() }, previous
        )
        val byId = images.associateBy { it.id.toString() }
        val attempted = mutableListOf<String>()
        val selected = shuffle.queue.take(MAX_ATTEMPTS).firstOrNull { id ->
            attempted += id
            byId[id]?.let { stageDirectImage(context, it, queueTransition) } == true
        } ?: return
        prefs.edit()
            .putString(key, selected)
            .putString(queueKey, (shuffle.queue.drop(attempted.size) + attempted.filter { it != selected })
                .joinToString(NAME_SEPARATOR))
            .putString(playedKey, (shuffle.played + selected).joinToString(NAME_SEPARATOR))
            .putLong("last_rotation_timestamp", now)
            .commit()
        requestRender()
        notifyColorsChanged()
    }

    private fun stageDirectImage(
        context: Context,
        image: MediaImage,
        queueTransition: (Bitmap) -> Unit
    ): Boolean {
        val next = File(context.filesDir, WallpaperFitHelper.NEXT_WALLPAPER_FILE)
        var decoded: Bitmap? = null
        return try {
            val bounds = context.resources.displayMetrics
            PlaylistImageRef.materialize(
                context,
                PlaylistImageRef.Ref(image.uri, bounds.widthPixels, bounds.heightPixels),
                next,
                source = null,
                quality = 90
            )
            WallpaperFitHelper.setNextModes(context, WallpaperFitHelper.MODE_FILL,
                WallpaperFitHelper.FILL_BLACK)
            val bitmap = WallpaperFitHelper.decodeNextForDisplay(context) ?: return false
            decoded = bitmap
            FileTransactions.replaceFiles(listOf(
                next to File(context.filesDir, WallpaperFitHelper.ACTIVE_WALLPAPER_FILE)
            ))
            File(context.filesDir, WallpaperFitHelper.ACTIVE_SOURCE_FILE).delete()
            File(context.filesDir, WallpaperFitHelper.NEXT_SOURCE_FILE).delete()
            WallpaperFitHelper.promoteNextMode(context)
            queueTransition(bitmap)
            decoded = null
            true
        } catch (error: Exception) {
            decoded?.takeUnless(Bitmap::isRecycled)?.recycle()
            Log.w(TAG, "Could not display folder image ${image.uri}", error)
            false
        }
    }

    /**
     * Keeps the shuffle following its images when their files are renamed
     * ([transform] maps its names to the new ones): its queue and the images
     * already shown are kept by file name, beside [lastKey].
     */
    fun followRenames(
        prefs: android.content.SharedPreferences,
        editor: android.content.SharedPreferences.Editor,
        lastKey: String,
        transform: (List<String>) -> List<String>
    ) {
        for (key in listOf(lastKey + QUEUE_SUFFIX, lastKey + PLAYED_SUFFIX)) {
            editor.putString(key, transform(prefs.readNames(key)).joinToString(NAME_SEPARATOR))
        }
    }

    private fun stageAndPromote(
        context: Context,
        selected: File,
        isNightMode: Boolean,
        queueTransition: (Bitmap) -> Unit
    ): Boolean {
        var decodedBitmap: Bitmap? = null
        return try {
            val nextFile = File(context.filesDir, WallpaperFitHelper.NEXT_WALLPAPER_FILE)
            val hasSource = if (PlaylistImageRef.isRef(selected)) {
                val ref = PlaylistImageRef.read(selected)
                    ?: throw IOException("${selected.name} is not a readable folder image pointer")
                PlaylistImageRef.materialize(
                    context,
                    ref,
                    nextFile,
                    File(context.filesDir, WallpaperFitHelper.NEXT_SOURCE_FILE)
                )
                true
            } else {
                UriFiles.copyAtomically(context, Uri.fromFile(selected), nextFile)
                WallpaperFitHelper.stageNextSource(
                    filesDir = context.filesDir,
                    playlistFileName = selected.name,
                    originalsDirectoryName = PlaylistModeManager.activeOriginalsDirName(
                        context,
                        isNightMode
                    )
                )
            }
            WallpaperFitHelper.setNextModes(
                context,
                WallpaperFitHelper.MODE_FILL,
                WallpaperFitHelper.FILL_BLACK
            )

            val bitmap = WallpaperFitHelper.decodeNextForDisplay(context) ?: return false
            decodedBitmap = bitmap
            val activeFile = File(context.filesDir, WallpaperFitHelper.ACTIVE_WALLPAPER_FILE)
            val nextSource = File(context.filesDir, WallpaperFitHelper.NEXT_SOURCE_FILE)
            val activeSource = File(context.filesDir, WallpaperFitHelper.ACTIVE_SOURCE_FILE)
            if (hasSource) {
                FileTransactions.replaceFiles(
                    listOf(
                        nextFile to activeFile,
                        nextSource to activeSource
                    )
                )
            } else {
                FileTransactions.deleteRecursively(activeSource)
                FileTransactions.moveReplacing(nextFile, activeFile)
            }
            WallpaperFitHelper.promoteNextMode(context)
            queueTransition(bitmap)
            decodedBitmap = null
            true
        } catch (error: IOException) {
            decodedBitmap?.takeUnless(Bitmap::isRecycled)?.recycle()
            Log.e(TAG, "Could not rotate to ${selected.name}", error)
            false
        } catch (error: SecurityException) {
            decodedBitmap?.takeUnless(Bitmap::isRecycled)?.recycle()
            Log.e(TAG, "Storage access was denied while rotating to ${selected.name}", error)
            false
        } catch (error: RuntimeException) {
            decodedBitmap?.takeUnless(Bitmap::isRecycled)?.recycle()
            Log.e(TAG, "Could not prepare ${selected.name} for rendering", error)
            false
        }
    }

    private fun android.content.SharedPreferences.readNames(key: String): List<String> =
        runCatching { getString(key, null) }.getOrNull()
            ?.split(NAME_SEPARATOR)
            ?.filter(String::isNotEmpty)
            .orEmpty()
}
