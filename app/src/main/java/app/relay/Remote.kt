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
    private const val MAX_FAILS = 3
    private const val LOCK_MS = 60 * 60 * 1000L

    fun setPin(p: Prefs, pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }.toHex()
        p.pinSalt = salt
        p.pinHash = hash(salt, pin)
        p.remoteFails = 0
        p.remoteLockedUntil = 0
    }

    /**
     * Parses forgivingly: case, punctuation and extra words are ignored, e.g.
     * "relay on 1234", "Relay ON 1234.", "RELAY: off, 1234" all work.
     */
    private fun parse(body: String): Pair<String, String?>? {
        val words = body.uppercase().split(Regex("[^A-Z0-9]+")).filter { it.isNotEmpty() }
        val i = words.indexOf("RELAY")
        if (i < 0 || i > 1) return null // must start the message (allow one leading word)
        // A command is short and always carries a PIN; replies like "Relay: off. Calls and…" never do.
        if (words.size > i + 4) return null
        val cmd = words.drop(i + 1).firstOrNull { it == "ON" || it == "OFF" || it == "STATUS" } ?: return null
        val pin = words.drop(i + 1).firstOrNull { w -> w.length in 4..8 && w.all { it.isDigit() } } ?: return null
        return cmd to pin
    }

    /** Returns true if the message was a remote command (handled or rejected) and must not be forwarded. */
    fun handle(ctx: Context, from: String, body: String, sms: SmsManager): Boolean =
        handle(ctx, listOf(from), body, sms)

    /**
     * [senders] are the ways the sender may be identified: a number from an SMS, or the
     * name/number shown in a messaging-app notification (which also covers Chat/RCS).
     */
    @Synchronized
    fun handle(ctx: Context, senders: List<String>, body: String, sms: SmsManager): Boolean {
        val p = Prefs(ctx)
        val parsed = parse(body) ?: return false
        val who = senders.firstOrNull { it.isNotBlank() } ?: "unknown"
        if (!p.remoteEnabled || p.pinHash.isBlank()) {
            p.remoteLog("Command received, but remote control is off")
            return false
        }
        // Trusted: every number in Forward to, plus the phone set up under "Other phone"
        // (if this phone controls it, it may control this phone back).
        val trusted = p.saved + listOfNotNull(
            Saved(p.ctlName, Forwarding.clean(p.ctlNumber)).takeIf { p.ctlNumber.isNotBlank() }
        )
        val entry = trusted.firstOrNull { e ->
            senders.any { s ->
                Forwarding.sameNumber(e.number, s) ||
                    (e.name.isNotBlank() && e.name.trim().equals(s.trim(), ignoreCase = true))
            }
        }
        if (entry == null) {
            p.remoteLog("Ignored: $who isn't a trusted number (add it to Forward to or Other phone)")
            return true
        }
        val now = System.currentTimeMillis()
        // The same text can arrive both as an SMS and as a notification: act once.
        val key = "${entry.number}|${body.trim().uppercase()}"
        if (key == p.lastCmdKey && now - p.lastCmdAt < 90_000) return true
        p.lastCmdKey = key
        p.lastCmdAt = now
        if (now < p.remoteLockedUntil) {
            p.remoteLog("Ignored: locked after wrong PINs")
            return true
        }
        val (cmd, pin) = parsed
        val ok = pin != null && MessageDigest.isEqual(
            hash(p.pinSalt, pin).toByteArray(), p.pinHash.toByteArray()
        )
        if (!ok) {
            p.remoteFails = p.remoteFails + 1
            if (p.remoteFails >= MAX_FAILS) {
                p.remoteLockedUntil = now + LOCK_MS
                p.remoteFails = 0
                p.remoteLog("Locked for 1 hour after 3 wrong PINs")
            } else {
                p.remoteLog(if (pin == null) "No PIN in the command" else "Wrong PIN")
            }
            return true
        }
        p.remoteFails = 0

        when (cmd) {
            "ON" -> Forwarding.turnOn(ctx, "by SMS")
            "OFF" -> Forwarding.turnOff(ctx, "by SMS")
        }
        p.remoteLog("${cmd.lowercase().replaceFirstChar { it.uppercase() }} command from ${entry.title} done")
        val s = Forwarding.status(p.snapshot(), Forwarding.isCharging(ctx))
        val reply = if (!p.enabled) "Relay: off. Calls and messages stay on the main phone."
        else "Relay: ${s.title.lowercase()}. ${s.detail}"
        try {
            sms.sendTextMessage(entry.number, null, reply, null, null)
        } catch (e: Exception) {
            p.remoteLog("Done, but the reply SMS failed")
        }
        return true
    }

    /** Sends RELAY <cmd> <PIN> to the other phone. Returns false if not set up or sending failed. */
    fun sendTo(ctx: Context, cmd: String): Boolean {
        val p = Prefs(ctx)
        val number = Forwarding.clean(p.ctlNumber)
        if (number.length < 6 || p.ctlPin.length < 4) return false
        return try {
            ctx.getSystemService(SmsManager::class.java)
                .sendTextMessage(number, null, "RELAY $cmd ${p.ctlPin}", null, null)
            p.ctlLastReply = "Sent ${cmd.lowercase()} · ${stamp()} · waiting for reply…"
            true
        } catch (e: Exception) {
            p.ctlLastReply = "Couldn't send the text · ${stamp()}"
            false
        }
    }

    /** Captures the other phone's "Relay: …" reply. Returns true if it was one. */
    fun captureReply(ctx: Context, from: String, body: String): Boolean {
        val p = Prefs(ctx)
        if (p.ctlNumber.isBlank() || !Forwarding.sameNumber(from, p.ctlNumber)) return false
        val t = body.trimStart()
        if (!t.startsWith("Relay", ignoreCase = true) || parse(t) != null) return false
        p.ctlLastReply = "${t.trim().replaceFirst(Regex("^relay\\W*", RegexOption.IGNORE_CASE), "").replaceFirstChar { it.uppercase() }} · ${stamp()}"
        return true
    }

    private fun stamp() = java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))

    fun unlock(p: Prefs) {
        p.remoteLockedUntil = 0
        p.remoteFails = 0
        p.remoteLog("Unlocked")
    }

    private fun hash(salt: String, pin: String): String =
        MessageDigest.getInstance("SHA-256").digest("$salt:$pin".toByteArray()).toHex()

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
}
