package com.normans.financetracker.notification

import android.app.Notification
import android.content.pm.PackageManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.normans.financetracker.FinanceTrackerApp
import com.normans.financetracker.core.log.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * Reads payment-app notifications on this phone (PRD §8.2). It acts only for packages the person
 * selected while capture is on; [CaptureProcessor] enforces both. Nothing posted while it was not
 * running is read back, and nothing here touches the network or logs notification content.
 */
class PaymentNotificationListener : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val container get() = (applicationContext as FinanceTrackerApp).container

    override fun onListenerConnected() {
        AppLog.event("listener_connected")
        // The app has no background scheduler, so the 30-day review purge runs whenever we connect.
        scope.launch { container.reviews.purgeExpired() }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val notification = sbn.notification ?: return
        val extras = notification.extras
        val incoming = IncomingNotification(
            packageName = sbn.packageName,
            appLabel = labelOf(sbn.packageName),
            key = sbn.key,
            createdAtMillis = notification.`when`,
            postedAt = Instant.ofEpochMilli(sbn.postTime),
            title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString(),
        )
        scope.launch {
            val result = container.capture.process(incoming)
            AppLog.event(
                when (result) {
                    CaptureResult.Ignored -> "capture_ignored"
                    CaptureResult.Inserted -> "capture_inserted"
                    CaptureResult.Updated -> "capture_updated"
                    CaptureResult.Reviewed -> "capture_reviewed"
                    is CaptureResult.Failed -> "capture_failed"
                },
            )
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun labelOf(packageName: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString()
    } catch (e: PackageManager.NameNotFoundException) {
        packageName
    }
}
