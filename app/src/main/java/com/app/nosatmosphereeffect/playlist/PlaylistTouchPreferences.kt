package com.app.nosatmosphereeffect.playlist

import android.content.Context

object PlaylistTouchPreferences {
    private const val KEY_DOUBLE_TAP = "playlist_double_tap_change_image"

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences("wallpaper_prefs", Context.MODE_PRIVATE)
            .getBoolean(KEY_DOUBLE_TAP, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences("wallpaper_prefs", Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_DOUBLE_TAP, enabled).apply()
    }
}
