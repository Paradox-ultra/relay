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
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** Resends each incoming SMS to the destination number while forwarding is live. */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        if (messages.isEmpty()) return
        val prefs = Prefs(ctx)
        val now = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))
        prefs.lastSmsSeen = "From ${messages[0].originatingAddress ?: "unknown"} · $now"
        if (ctx.checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            prefs.log("SMS permission missing: can't reply or forward")
            return
        }
        // Keep the process alive while codes and replies go out.
        val pending = goAsync()

        val subId = intent.getIntExtra(
            SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX,
            SubscriptionManager.INVALID_SUBSCRIPTION_ID,
        )
        val base = ctx.getSystemService(SmsManager::class.java)
        val sms = if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) base.createForSubscriptionId(subId) else base

        try {
        messages.groupBy { it.originatingAddress ?: "Unknown" }.forEach { (from, parts) ->
            val body = parts.joinToString("") { it.messageBody ?: "" }
            if (Remote.captureReply(ctx, from, body)) return@forEach // the other phone's status reply
            if (Remote.handle(ctx, from, body, sms)) return@forEach // commands are never forwarded

            // Forward using the settings of the SIM this text arrived on.
            val sim = Sims.forSub(ctx, subId) ?: Forwarding.currentSim(ctx)
            if (!Forwarding.smsLive(ctx, sim)) return@forEach
            val target = Forwarding.clean(Prefs(ctx, sim).number)
            if (Forwarding.sameNumber(from, target)) return@forEach // never bounce back
            try {
                sms.sendMultipartTextMessage(target, null, sms.divideMessage("$from:\n$body"), null, null)
                prefs.log("Message from $from relayed")
            } catch (e: Exception) {
                prefs.log("Couldn't relay a message")
            }
        }
        } catch (e: Exception) {
            prefs.log("Error handling an SMS")
        } finally {
            Handler(Looper.getMainLooper()).postDelayed({ pending.finish() }, 5000)
        }
    }
}

/** Restores the service after a reboot or an app update. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED ->
                if (Forwarding.anyEnabled(ctx)) runCatching { RelayService.start(ctx) }
        }
    }
}

/** Notification tap: turns forwarding off without opening the app. */
class StopReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != ACTION_STOP) return
        val pending = goAsync()
        Forwarding.turnOffAll(ctx)
        // Stay alive briefly so the carrier's reply can be logged.
        Handler(Looper.getMainLooper()).postDelayed({ pending.finish() }, 6000)
    }

    companion object {
        const val ACTION_STOP = "app.relay.action.STOP"
    }
}
