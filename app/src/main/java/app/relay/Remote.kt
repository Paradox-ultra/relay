package app.relay

import android.content.Context
import android.telephony.SmsManager
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * SMS remote control: "RELAY ON|OFF|STATUS <PIN>" from a saved number.
 * Unknown senders and wrong PINs are ignored silently; 3 wrong PINs lock it for an hour.
 */
object Remote {
    private val COMMAND = Regex("""^\s*relay\s+(on|off|status)\s+(\d{4,8})\s*$""", RegexOption.IGNORE_CASE)
    private val LOOKS_LIKE_COMMAND = Regex("""^\s*relay\s+(on|off|status)\b""", RegexOption.IGNORE_CASE)
    private const val MAX_FAILS = 3
    private const val LOCK_MS = 60 * 60 * 1000L

    fun setPin(p: Prefs, pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }.toHex()
        p.pinSalt = salt
        p.pinHash = hash(salt, pin)
        p.remoteFails = 0
        p.remoteLockedUntil = 0
    }

    /** Returns true if the message was a remote command (handled or rejected) and must not be forwarded. */
    fun handle(ctx: Context, from: String, body: String, sms: SmsManager): Boolean {
        val p = Prefs(ctx)
        if (!p.remoteEnabled || p.pinHash.isBlank()) return false
        if (!LOOKS_LIKE_COMMAND.containsMatchIn(body)) return false

        if (p.saved.none { Forwarding.sameNumber(it.number, from) }) {
            p.log("Ignored a remote command from an unknown number")
            return true
        }
        val now = System.currentTimeMillis()
        if (now < p.remoteLockedUntil) {
            p.log("Remote command ignored: locked after wrong PINs")
            return true
        }
        val match = COMMAND.matchEntire(body.trim())
        if (match == null || !MessageDigest.isEqual(
                hash(p.pinSalt, match.groupValues[2]).toByteArray(), p.pinHash.toByteArray()
            )
        ) {
            p.remoteFails = p.remoteFails + 1
            if (p.remoteFails >= MAX_FAILS) {
                p.remoteLockedUntil = now + LOCK_MS
                p.remoteFails = 0
                p.log("Remote control locked for 1 hour (wrong PINs)")
            } else {
                p.log("Wrong PIN in a remote command")
            }
            return true
        }
        p.remoteFails = 0

        when (match.groupValues[1].lowercase()) {
            "on" -> Forwarding.turnOn(ctx, "by SMS")
            "off" -> Forwarding.turnOff(ctx, "by SMS")
        }
        val s = Forwarding.status(p.snapshot(), Forwarding.isCharging(ctx))
        val reply = if (s.title == "Off") "Relay: off. Calls and messages stay on the main phone."
        else "Relay: ${s.title.lowercase()}. ${s.detail}"
        runCatching { sms.sendTextMessage(from, null, reply, null, null) }
        return true
    }

    private fun hash(salt: String, pin: String): String =
        MessageDigest.getInstance("SHA-256").digest("$salt:$pin".toByteArray()).toHex()

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
}
