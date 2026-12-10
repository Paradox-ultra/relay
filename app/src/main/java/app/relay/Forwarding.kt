package app.relay

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager

data class Status(val title: String, val detail: String, val live: Boolean)

object Forwarding {

    fun clean(n: String) = n.filter { it.isDigit() || it == '+' }

    /**
     * Number as carriers expect it inside a forwarding code. Indian numbers go as 10 digits:
     * "+91 87624 44891", "918762444891" and "08762444891" all become "8762444891"
     * (Jio rejects **21*918762444891# as an invalid number).
     */
    fun codeNumber(n: String): String {
        val c = clean(n)
        val d = c.filter(Char::isDigit)
        return when {
            c.startsWith("+91") && d.length == 12 -> d.takeLast(10)
            d.length == 12 && d.startsWith("91") -> d.takeLast(10)
            d.length == 11 && d.startsWith("0") -> d.takeLast(10)
            else -> c
        }
    }

    fun sameNumber(a: String, b: String): Boolean {
        val x = a.filter(Char::isDigit).takeLast(10)
        val y = b.filter(Char::isDigit).takeLast(10)
        return x.isNotEmpty() && x == y
    }

    fun isCharging(ctx: Context): Boolean {
        val i = ctx.applicationContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: return false
        return i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
    }

    fun isLive(s: Snap, charging: Boolean) =
        s.enabled && clean(s.number).length >= 6 && (!s.chargingOnly || charging)

    fun smsLive(ctx: Context, sim: String = currentSim(ctx)): Boolean {
        val s = Prefs(ctx, sim).snapshot()
        return s.forwardSms && isLive(s, isCharging(ctx))
    }

    fun status(s: Snap, charging: Boolean): Status {
        val what = listOfNotNull(
            "calls".takeIf { s.forwardCalls },
            "messages".takeIf { s.forwardSms },
        ).joinToString(" & ").replaceFirstChar { it.uppercase() }.ifEmpty { "Nothing selected" }
        return when {
            !s.enabled && s.callState == "offfailed" ->
                Status("Off", "Your carrier may still be forwarding calls.", false)
            !s.enabled -> Status("Off", "Everything rings here.", false)
            clean(s.number).length < 6 -> Status("No number", "Choose who to forward to.", false)
            isLive(s, charging) && s.forwardCalls && s.callState == "failed" ->
                Status("Not confirmed", "Your carrier didn't confirm call forwarding.", false)
            isLive(s, charging) && s.forwardCalls && s.callState == "pending" ->
                Status("Setting up", "Waiting for your carrier to confirm…", false)
            isLive(s, charging) -> Status("Forwarding", "$what → ${s.label}", true)
            else -> Status("Standing by", "Starts when this phone is charging.", false)
        }
    }

    /** The SIM shown in the app (per-SIM actions default to it). */
    fun currentSim(ctx: Context): String = Prefs(ctx).simId

    /** SIMs whose forwarding state Relay looks after: every active SIM, or the stored one if none are visible. */
    fun allSims(ctx: Context): List<String> =
        Sims.list(ctx).map { it.id }.ifEmpty { listOf(currentSim(ctx)) }

    fun anyEnabled(ctx: Context): Boolean = allSims(ctx).any { Prefs(ctx, it).enabled }

    fun turnOn(ctx: Context, source: String = "", sim: String = currentSim(ctx)) {
        val p = Prefs(ctx, sim)
        p.enabled = true
        p.log((if (source.isEmpty()) "Turned on" else "Turned on $source") + simTag(ctx, sim))
        // Apply right away; the service may not be allowed to start from the background.
        reconcileSim(ctx, sim)
        runCatching { RelayService.start(ctx) }
    }

    fun turnOff(ctx: Context, source: String = "", sim: String = currentSim(ctx)) {
        val p = Prefs(ctx, sim)
        p.enabled = false
        reconcileSim(ctx, sim)
        if (!p.appliedCalls) p.log((if (source.isEmpty()) "Turned off" else "Turned off $source") + simTag(ctx, sim))
        if (anyEnabled(ctx)) RelayService.refreshIfRunning(ctx) else RelayService.stop(ctx)
    }

    /** Turns forwarding off on every SIM (notification tap). */
    fun turnOffAll(ctx: Context, source: String = "") {
        allSims(ctx).filter { Prefs(ctx, it).enabled || Prefs(ctx, it).appliedCalls }
            .forEach { turnOff(ctx, source, it) }
        RelayService.stop(ctx)
    }

    private fun simTag(ctx: Context, sim: String): String {
        val sims = Sims.list(ctx)
        if (sims.size < 2) return ""
        return sims.firstOrNull { it.id == sim }?.let { " (${Sims.shortName(it)})" } ?: ""
    }

    /**
     * Interrogates unconditional forwarding (*#21#). If the carrier's answer mentions the
     * destination number, forwarding is on. Otherwise it's marked as not confirmed.
     */
    private fun verify(ctx: Context, number: String, sim: String) {
        val p = Prefs(ctx, sim)
        val tail = number.filter(Char::isDigit).takeLast(7)
        val asked = dial(ctx, "*#21#", sim) { ok, msg ->
            if (p.callState != "pending") return@dial // settled meanwhile: keep it
            val digits = msg.filter(Char::isDigit)
            val confirmed = ok && tail.isNotEmpty() && digits.contains(tail)
            // Refused stays refused until you tap Try again; it is not re-sent by itself.
            p.callState = if (confirmed) "ok" else "failed"
            if (confirmed) p.log("Carrier confirms calls go to $number" + simTag(ctx, sim))
            RelayService.refreshIfRunning(ctx)
        }
        if (!asked && p.callState == "pending") {
            p.callState = "failed"
            RelayService.refreshIfRunning(ctx)
        }
    }

    /** Re-sends the forwarding code even if Relay thinks it's already applied. */
    fun retry(ctx: Context, sim: String = currentSim(ctx)) {
        Prefs(ctx, sim).appliedCalls = false
        reconcileSim(ctx, sim)
    }

    /** User set forwarding themselves (dialer fallback): record it as applied and confirmed. */
    fun markConfirmed(ctx: Context, on: Boolean, sim: String = currentSim(ctx)) {
        val p = Prefs(ctx, sim)
        if (on) {
            p.appliedCalls = true
            p.appliedNumber = clean(p.number)
            p.appliedOn = onCode(ctx, sim)
            p.appliedSim = sim
            p.appliedOff = p.offTemplate
            p.callState = "ok"
            p.log("Calls forwarding to ${clean(p.number)} (set in dialer)" + simTag(ctx, sim))
        } else {
            p.appliedCalls = false
            p.appliedNumber = ""
            p.callState = ""
            p.log("Call forwarding cleared (in dialer)" + simTag(ctx, sim))
        }
        RelayService.refreshIfRunning(ctx)
    }

    /** The code that would turn forwarding on, for the dialer fallback. */
    fun onCode(ctx: Context, sim: String = currentSim(ctx)): String {
        val p = Prefs(ctx, sim)
        return p.onTemplate.replace("{n}", codeNumber(p.number))
    }

    /** Asks the carrier for the current forwarding state (*#21#). Result lands in the activity log. */
    fun askCarrier(ctx: Context, sim: String = currentSim(ctx)) {
        val p = Prefs(ctx, sim)
        dial(ctx, "*#21#", sim) { ok, msg ->
            p.log(if (ok) "Carrier says: ${msg.ifBlank { "no details" }.take(90)}" else "Carrier didn't answer the status check")
        }
    }

    /** Brings carrier call forwarding in line with the settings, for every SIM. */
    fun reconcile(ctx: Context) {
        allSims(ctx).forEach { reconcileSim(ctx, it) }
    }

    /** Brings one SIM's call forwarding in line with its settings. */
    @Synchronized
    fun reconcileSim(ctx: Context, sim: String) {
        val p = Prefs(ctx, sim)
        val s = p.snapshot()
        val number = clean(s.number)
        val want = s.forwardCalls && isLive(s, isCharging(ctx))

        if (!want) {
            if (p.appliedCalls) clear(ctx, p, sim)
            return
        }
        val code = p.onTemplate.replace("{n}", codeNumber(number))
        // Already sent for this number (confirmed, pending or refused): never re-send on our own.
        // Only a new number, turning off and on, or Try again sends the code again.
        if (p.appliedCalls && p.appliedNumber == number) return
        run {
            val service = code.startsWith("*") || code.startsWith("#")
            if (service) p.callState = "pending"
            val sent = dial(ctx, code, sim) { ok, _ ->
                if (p.callState != "pending") return@dial // already settled (e.g. Done, it's set)
                if (ok) {
                    p.callState = "ok"
                    RelayService.refreshIfRunning(ctx)
                } else {
                    // Some carriers (Jio over VoLTE) apply the code but report failure.
                    // Ask the carrier directly before believing it.
                    verify(ctx, number, sim)
                }
            }
            if (sent) {
                p.appliedCalls = true
                p.appliedNumber = number
                p.appliedOn = code
                p.appliedSim = sim
                p.appliedOff = p.offTemplate
                if (!service) p.callState = "ok"
                p.log("Calls forwarding to $number" + simTag(ctx, sim))
            } else {
                p.callState = "failed"
            }
        }
    }

    private fun clear(ctx: Context, p: Prefs, sim: String) {
        val off = p.appliedOff.ifBlank { p.offTemplate }
        val sent = dial(ctx, off, sim) { ok, _ ->
            if (!ok) p.callState = "offfailed"
            RelayService.refreshIfRunning(ctx)
        }
        if (sent) {
            p.appliedCalls = false
            p.appliedNumber = ""
            p.callState = ""
            p.log("Call forwarding cleared" + simTag(ctx, sim))
        } else {
            p.callState = "offfailed"
        }
    }

    /**
     * Sends a carrier code on the chosen SIM.
     * Codes like **21*n# go through TelephonyManager.sendUssdRequest, which the phone's
     * telephony stack parses as a supplementary-service request (the same path Call settings use).
     * Placing them as a call from a third-party app only opens the dialer.
     */
    @SuppressLint("MissingPermission")
    private fun dial(
        ctx: Context,
        code: String,
        simId: String,
        onResult: ((ok: Boolean, message: String) -> Unit)? = null,
    ): Boolean {
        val p = Prefs(ctx)
        if (code.isBlank()) { p.log("No carrier code set"); return false }
        if (ctx.checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            p.log("Phone permission missing"); return false
        }
        val handle = Sims.handle(ctx, simId)
        val isServiceCode = (code.startsWith("*") || code.startsWith("#")) && code.endsWith("#")
        return try {
            if (isServiceCode) {
                var tm = ctx.getSystemService(TelephonyManager::class.java)
                val subId = Sims.subId(ctx, simId).takeIf { it >= 0 }
                    ?: handle?.let { runCatching { tm.getSubscriptionId(it) }.getOrNull() }
                    ?: SubscriptionManager.INVALID_SUBSCRIPTION_ID
                if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) tm = tm.createForSubscriptionId(subId)
                tm.sendUssdRequest(code, object : TelephonyManager.UssdResponseCallback() {
                    override fun onReceiveUssdResponse(t: TelephonyManager, request: String, response: CharSequence) {
                        val msg = response.toString().trim()
                        if (msg.isNotBlank()) p.log("Carrier: ${msg.take(80)}")
                        onResult?.invoke(true, msg)
                    }
                    override fun onReceiveUssdResponseFailed(t: TelephonyManager, request: String, failureCode: Int) {
                        p.log("Carrier didn't accept the code ($failureCode)")
                        onResult?.invoke(false, "")
                    }
                }, Handler(Looper.getMainLooper()))
            } else {
                val extras = Bundle()
                handle?.let { extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, it) }
                ctx.getSystemService(TelecomManager::class.java).placeCall(Uri.fromParts("tel", code, null), extras)
            }
            true
        } catch (e: Exception) {
            p.log("Couldn't send carrier code")
            false
        }
    }
}

data class Sim(val id: String, val label: String, val subId: Int = -1, val slot: Int = 0)

object Sims {
    /**
     * Active SIMs, one per slot. Reads the active subscription list (reliable on Samsung,
     * where the "can make calls" list can leave a SIM out) and matches each SIM to its
     * calling account when there is one.
     */
    @SuppressLint("MissingPermission")
    fun list(ctx: Context): List<Sim> {
        val handles = try {
            ctx.getSystemService(TelecomManager::class.java).callCapablePhoneAccounts
        } catch (e: SecurityException) {
            emptyList()
        }
        val tm = ctx.getSystemService(TelephonyManager::class.java)
        val subs = try {
            ctx.getSystemService(SubscriptionManager::class.java).activeSubscriptionInfoList.orEmpty()
        } catch (e: SecurityException) {
            emptyList()
        }
        if (subs.isNotEmpty()) {
            return subs.sortedBy { it.simSlotIndex }.map { info ->
                val h = handles.firstOrNull { runCatching { tm.getSubscriptionId(it) }.getOrNull() == info.subscriptionId }
                val label = (info.carrierName?.toString()?.takeIf { it.isNotBlank() }
                    ?: info.displayName?.toString()?.takeIf { it.isNotBlank() }
                    ?: "SIM ${info.simSlotIndex + 1}")
                Sim(h?.id ?: "sub:${info.subscriptionId}", label, info.subscriptionId, info.simSlotIndex + 1)
            }
        }
        return try {
            val telecom = ctx.getSystemService(TelecomManager::class.java)
            handles.mapIndexed { i, h ->
                val label = telecom.getPhoneAccount(h)?.label?.toString()?.takeIf { it.isNotBlank() }
                Sim(h.id, label ?: "SIM ${i + 1}", runCatching { tm.getSubscriptionId(h) }.getOrDefault(-1), i + 1)
            }
        } catch (e: SecurityException) {
            emptyList()
        }
    }

    @SuppressLint("MissingPermission")
    fun handle(ctx: Context, id: String): PhoneAccountHandle? = try {
        val all = ctx.getSystemService(TelecomManager::class.java).callCapablePhoneAccounts
        all.firstOrNull { it.id == id }
            ?: subId(ctx, id).takeIf { it >= 0 }?.let { sub ->
                val tm = ctx.getSystemService(TelephonyManager::class.java)
                all.firstOrNull { runCatching { tm.getSubscriptionId(it) }.getOrNull() == sub }
            }
            ?: all.singleOrNull()
    } catch (e: SecurityException) {
        null
    }

    /** Short carrier name: "Jio True5G | Jio" → "Jio", "BSNL MOBILE" → "BSNL". */
    fun shortName(sim: Sim): String {
        val noise = setOf("MOBILE", "TRUE5G", "5G", "4G", "LTE", "VOLTE", "TELECOM", "CELLULAR")
        val part = sim.label.split('|').map { it.trim() }.lastOrNull { it.isNotEmpty() } ?: ""
        val words = part.split(' ').filter { it.isNotBlank() && it.uppercase() !in noise }
        return words.firstOrNull() ?: "SIM ${sim.slot}"
    }

    /** The SIM id for a subscription id (e.g. the SIM an SMS arrived on), or null. */
    fun forSub(ctx: Context, subId: Int): String? =
        if (subId < 0) null else list(ctx).firstOrNull { it.subId == subId }?.id

    /** Subscription id for a stored SIM id ("sub:<n>" or a calling-account id), or -1. */
    @SuppressLint("MissingPermission")
    fun subId(ctx: Context, id: String): Int {
        if (id.startsWith("sub:")) return id.removePrefix("sub:").toIntOrNull() ?: -1
        return try {
            val h = ctx.getSystemService(TelecomManager::class.java).callCapablePhoneAccounts.firstOrNull { it.id == id }
                ?: return -1
            ctx.getSystemService(TelephonyManager::class.java).getSubscriptionId(h)
        } catch (e: Exception) {
            -1
        }
    }
}

object Perms {
    val required = listOf(
        Manifest.permission.CALL_PHONE,
        Manifest.permission.READ_PHONE_STATE,
        Manifest.permission.RECEIVE_SMS,
        Manifest.permission.SEND_SMS,
    )

    fun missing(ctx: Context) =
        required.filter { ctx.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

    fun toRequest(ctx: Context): Array<String> =
        (required + Manifest.permission.POST_NOTIFICATIONS)
            .filter { ctx.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
            .toTypedArray()
}

object SystemSettings {
    fun batteryUnrestricted(ctx: Context) =
        ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)

    @SuppressLint("BatteryLife")
    fun requestBattery(ctx: Context) {
        try {
            ctx.startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}"))
            )
        } catch (e: Exception) {
            ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    /** Starts the first intent the phone can handle. Returns false if none worked. */
    private fun openFirst(ctx: Context, intents: List<Intent>): Boolean {
        for (i in intents) {
            try {
                ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return true
            } catch (e: Exception) {
                // try the next one
            }
        }
        return false
    }

    /** Wi-Fi calling settings (switching it on/off directly needs a system permission). */
    fun openWifiCalling(ctx: Context): Boolean = openFirst(
        ctx,
        listOf(
            Intent("android.settings.WIFI_CALLING_SETTINGS"),
            Intent().setClassName("com.android.settings", "com.android.settings.Settings\$WifiCallingSettingsActivity"),
            Intent(TelecomManager.ACTION_SHOW_CALL_SETTINGS),
        ),
    )

    /** Hidden "Phone info" testing screen (*#*#4636#*#*). Android 11+ moved it into the Phone app. */
    fun openPhoneInfo(ctx: Context): Boolean = openFirst(
        ctx,
        listOf(
            Intent().setClassName("com.android.phone", "com.android.phone.settings.RadioInfo"),
            Intent().setClassName("com.android.settings", "com.android.settings.RadioInfo"),
            Intent().setClassName("com.android.settings", "com.android.settings.Settings\$TestingSettingsActivity"),
            Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", "*#*#4636#*#*", null)),
        ),
    )

    /** Opens the phone's own dialer with a code typed in; the user presses call. */
    fun dialCode(ctx: Context, code: String): Boolean = openFirst(
        ctx,
        listOf(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", code, null))),
    )

    fun openCallSettings(ctx: Context): Boolean = openFirst(
        ctx,
        listOf(Intent(TelecomManager.ACTION_SHOW_CALL_SETTINGS)),
    )

    fun openAppInfo(ctx: Context) {
        ctx.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
        )
    }
}
