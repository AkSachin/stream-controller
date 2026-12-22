package com.example.streamtv

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        try {
            context.startForegroundService(Intent(context, ReceiverService::class.java))
        } catch (e: IllegalStateException) {
            Log.w("BootReceiver", "TV prevented receiver startup", e)
        } catch (e: SecurityException) {
            Log.w("BootReceiver", "TV denied receiver startup", e)
        }
    }

    companion object {
        // Clear the old in-app toggle override once. The manifest now enables boot startup.
        fun restoreManifestDefault(context: Context) {
            val component = ComponentName(context, BootReceiver::class.java)
            val manager = context.packageManager
            if (manager.getComponentEnabledSetting(component) == PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                manager.setComponentEnabledSetting(component, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                    PackageManager.DONT_KILL_APP)
            }
        }
    }
}
