package com.normans.financetracker.notification

import android.content.Context
import androidx.core.app.NotificationManagerCompat

/** Whether the person has granted this app notification access in system settings. */
fun interface NotificationAccess {
    fun isGranted(): Boolean
}

class SystemNotificationAccess(private val context: Context) : NotificationAccess {
    override fun isGranted(): Boolean =
        context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)
}
