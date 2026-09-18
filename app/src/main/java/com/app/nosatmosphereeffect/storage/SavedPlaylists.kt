package com.app.nosatmosphereeffect.storage

import android.content.Context
import android.content.Intent
import com.app.nosatmosphereeffect.helper.PlaylistModeManager
import java.io.File

internal object SavedPlaylists {
    const val EXTRA_ID = "SAVED_PLAYLIST_ID"
    fun store(context: Context) = SavedPlaylistStore(File(context.filesDir, "saved_playlists"))

    // Call inside WallpaperStorageCoordinator, before any destructive replacement.
    // Failure aborts the apply operation, preserving the user's only copy.
    fun preserveCurrent(context: Context, name: String? = null): SavedPlaylist? {
        if (!PlaylistModeManager.isPlaylistMode(context)) return null
        return store(context).save(context.filesDir, PlaylistModeManager.getMode(context),
            context.getSharedPreferences("wallpaper_prefs", Context.MODE_PRIVATE)
                .getLong("rotation_interval_minutes", 0L), name)
    }

    fun sourceRoot(context: Context, intent: Intent): File =
        intent.getStringExtra(EXTRA_ID)?.let { store(context).directory(it) } ?: context.filesDir

    fun rotation(context: Context, intent: Intent): Long? =
        intent.getStringExtra(EXTRA_ID)?.let { store(context).read(it).rotationMinutes }
}
