package com.example.streamtv

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService

// Android grants active media session access to enabled listeners. No notification data is used.
class VlcAccess : NotificationListenerService() {
    companion object {
        fun granted(context: Context) = if (android.os.Build.VERSION.SDK_INT < 27)
            context.packageName in androidx.core.app.NotificationManagerCompat.getEnabledListenerPackages(context)
        else context.getSystemService(NotificationManager::class.java)
            .isNotificationListenerAccessGranted(ComponentName(context, VlcAccess::class.java))
    }
}
