package com.lexipit3268.volumehelpers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == "android.intent.action.QUICKBOOT_POWERON") {
            val prefs = VolumePrefs.get(context)
            val autoBoot = prefs.getBoolean(VolumePrefs.KEY_AUTO_BOOT, true)
            if (autoBoot && Settings.canDrawOverlays(context)) {
                prefs.edit().putBoolean(VolumePrefs.KEY_ENABLED, true).apply()
                val serviceIntent = Intent(context, FloatingVolumeService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(serviceIntent)
                } else {
                    context.startService(serviceIntent)
                }
            }
        }
    }
}