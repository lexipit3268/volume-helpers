package com.lexipit3268.volumehelpers

import android.content.Context
import android.content.SharedPreferences

object VolumePrefs {
    private const val PREF_NAME = "volume_helper_prefs"

    const val KEY_ENABLED = "service_enabled"
    const val KEY_BG_COLOR = "bg_color"
    const val KEY_ICON_COLOR = "icon_color"
    const val KEY_OPACITY = "opacity"
    const val KEY_SIZE_DP = "size_dp"
    const val KEY_AUTO_DIM = "auto_dim"
    const val KEY_SNAP_EDGE = "snap_edge"
    const val KEY_AUTO_BOOT = "auto_boot"
    const val KEY_POS_X = "pos_x"
    const val KEY_POS_Y = "pos_y"

    fun get(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
}