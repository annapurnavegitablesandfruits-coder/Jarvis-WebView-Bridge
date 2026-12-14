package com.jarvis.ai

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.content.Intent

/**
 * Receives notifications only after the user explicitly grants Notification Access.
 * Sends a package-scoped event to the running JARVIS activity; it does not dismiss,
 * reply to, or otherwise alter notifications.
 */
class JarvisNotificationListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        val extras = sbn.notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            ?.takeIf { it.isNotBlank() }
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        if (title.isBlank() && text.isBlank()) return

        sendBroadcast(
            Intent(ACTION_NOTIFICATION)
                .setPackage(packageName)
                .putExtra(EXTRA_PACKAGE, sbn.packageName)
                .putExtra(EXTRA_TITLE, title.take(300))
                .putExtra(EXTRA_TEXT, text.take(2000))
                .putExtra(EXTRA_POST_TIME, sbn.postTime)
        )
    }

    companion object {
        const val ACTION_NOTIFICATION = "com.jarvis.ai.NOTIFICATION_RECEIVED"
        const val EXTRA_PACKAGE = "notification_package"
        const val EXTRA_TITLE = "notification_title"
        const val EXTRA_TEXT = "notification_text"
        const val EXTRA_POST_TIME = "notification_post_time"
    }
}
