package app.relay

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.provider.Telephony
import android.telephony.SmsManager
import android.telephony.SubscriptionManager

/** Resends each incoming SMS to the destination number while forwarding is live. */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        if (ctx.checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) return
        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        if (messages.isEmpty()) return

        val subId = intent.getIntExtra(
            SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX,
            SubscriptionManager.INVALID_SUBSCRIPTION_ID,
        )
        val base = ctx.getSystemService(SmsManager::class.java)
        val sms = if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) base.createForSubscriptionId(subId) else base
        val prefs = Prefs(ctx)

        messages.groupBy { it.originatingAddress ?: "Unknown" }.forEach { (from, parts) ->
            val body = parts.joinToString("") { it.messageBody ?: "" }
            if (Remote.handle(ctx, from, body, sms)) return@forEach // commands are never forwarded

            if (!Forwarding.smsLive(ctx)) return@forEach
            val target = Forwarding.clean(prefs.number)
            if (Forwarding.sameNumber(from, target)) return@forEach // never bounce back
            try {
                sms.sendMultipartTextMessage(target, null, sms.divideMessage("$from:\n$body"), null, null)
                prefs.log("Message from $from relayed")
            } catch (e: Exception) {
                prefs.log("Couldn't relay a message")
            }
        }
    }
}

/** Restores the service after a reboot or an app update. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED ->
                if (Prefs(ctx).enabled) runCatching { RelayService.start(ctx) }
        }
    }
}

/** Notification tap: turns forwarding off without opening the app. */
class StopReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != ACTION_STOP) return
        val pending = goAsync()
        Forwarding.turnOff(ctx)
        // Stay alive briefly so the carrier's reply can be logged.
        Handler(Looper.getMainLooper()).postDelayed({ pending.finish() }, 6000)
    }

    companion object {
        const val ACTION_STOP = "app.relay.action.STOP"
    }
}
