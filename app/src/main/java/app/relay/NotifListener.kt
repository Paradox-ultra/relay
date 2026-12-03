package app.relay

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.telephony.SmsManager
import androidx.core.app.NotificationManagerCompat
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * Reads remote commands from messaging-app notifications. This catches Chat/RCS messages,
 * which never arrive as SMS broadcasts, and SMS on phones where the broadcast is blocked.
 * Only text that parses as a RELAY command is acted on; everything else is ignored.
 */
class NotifListener : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName !in MESSAGING_APPS) return
        val p = Prefs(this)
        if (!p.remoteEnabled && p.ctlNumber.isBlank()) return

        val extras = sbn.notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val senders = mutableListOf<String>()
        var text: String? = null

        // MessagingStyle: use the newest message and its sender.
        @Suppress("DEPRECATION")
        val messages = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
        val last = messages?.lastOrNull() as? Bundle
        if (last != null) {
            text = last.getCharSequence("text")?.toString()
            @Suppress("DEPRECATION")
            val person = last.getParcelable<android.app.Person>("sender_person")
            person?.uri?.let { senders += it.removePrefix("tel:") }
            person?.name?.toString()?.let { senders += it }
            last.getCharSequence("sender")?.toString()?.let { senders += it }
        }
        if (text.isNullOrBlank()) {
            text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
                ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString()
        }
        if (text.isNullOrBlank()) return
        senders += title

        if (!text.contains("relay", ignoreCase = true)) return
        if (senders.any { Remote.captureReply(this, it, text) }) return
        val now = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))
        p.lastSmsSeen = "From ${title.ifBlank { "unknown" }} (notification) · $now"
        Remote.handle(this, senders.distinct(), text, getSystemService(SmsManager::class.java))
    }

    companion object {
        val MESSAGING_APPS = setOf(
            "com.samsung.android.messaging",
            "com.google.android.apps.messaging",
            "com.android.mms",
            "com.android.messaging",
            "com.oneplus.mms",
            "com.coloros.mms",
            "com.miui.mms",
        )

        fun isAllowed(ctx: Context) =
            NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)

        fun openSettings(ctx: Context) {
            val detail = android.content.Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(
                    Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                    ComponentName(ctx, NotifListener::class.java).flattenToString(),
                )
            try {
                ctx.startActivity(detail)
            } catch (e: Exception) {
                ctx.startActivity(android.content.Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
        }
    }
}
