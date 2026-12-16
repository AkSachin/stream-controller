package com.example.streamtv

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED || !isEnabled(context)) return
        try {
            context.startForegroundService(Intent(context, ReceiverService::class.java))
        } catch (e: IllegalStateException) {
            Log.w("BootReceiver", "TV prevented receiver startup", e)
        } catch (e: SecurityException) {
            Log.w("BootReceiver", "TV denied receiver startup", e)
        }
    }

    companion object {
        // Android persists the component state across reboots and app updates.
        fun isEnabled(context: Context): Boolean =
            context.packageManager.getComponentEnabledSetting(
                ComponentName(context, BootReceiver::class.java)
            ) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED

        fun setEnabled(context: Context, enabled: Boolean) {
            context.packageManager.setComponentEnabledSetting(
                ComponentName(context, BootReceiver::class.java),
                if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP
            )
        }
    }
}
