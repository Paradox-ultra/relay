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

    fun smsLive(ctx: Context): Boolean {
        val s = Prefs(ctx).snapshot()
        return s.forwardSms && isLive(s, isCharging(ctx))
    }

    fun status(s: Snap, charging: Boolean): Status {
        val what = listOfNotNull(
            "calls".takeIf { s.forwardCalls },
            "messages".takeIf { s.forwardSms },
        ).joinToString(" & ").replaceFirstChar { it.uppercase() }.ifEmpty { "Nothing selected" }
        return when {
            !s.enabled -> Status("Off", "Everything rings here.", false)
            clean(s.number).length < 6 -> Status("No number", "Choose who to forward to.", false)
            isLive(s, charging) -> Status("Forwarding", "$what → ${s.label}", true)
            else -> Status("Standing by", "Starts when this phone is charging.", false)
        }
    }

    fun turnOn(ctx: Context, source: String = "") {
        val p = Prefs(ctx)
        p.enabled = true
        p.log(if (source.isEmpty()) "Turned on" else "Turned on $source")
        // Apply right away; the service may not be allowed to start from the background.
        reconcile(ctx)
        runCatching { RelayService.start(ctx) }
    }

    fun turnOff(ctx: Context, source: String = "") {
        val p = Prefs(ctx)
        p.enabled = false
        reconcile(ctx)
        if (!p.appliedCalls) p.log(if (source.isEmpty()) "Turned off" else "Turned off $source")
        RelayService.stop(ctx)
    }

    /** Brings carrier call forwarding in line with what the settings say it should be. */
    @Synchronized
    fun reconcile(ctx: Context) {
        val p = Prefs(ctx)
        val s = p.snapshot()
        val number = clean(s.number)
        val want = s.forwardCalls && isLive(s, isCharging(ctx))

        if (!want) {
            if (p.appliedCalls) clear(ctx, p)
            return
        }
        if (p.appliedCalls && p.appliedSim != s.simId) clear(ctx, p)
        val code = p.onTemplate.replace("{n}", number)
        if (!p.appliedCalls || p.appliedNumber != number || p.appliedOn != code) {
            if (dial(ctx, code, s.simId)) {
                p.appliedCalls = true
                p.appliedNumber = number
                p.appliedOn = code
                p.appliedSim = s.simId
                p.appliedOff = p.offTemplate
                p.log("Calls forwarding to $number")
            }
        }
    }

    private fun clear(ctx: Context, p: Prefs) {
        val off = p.appliedOff.ifBlank { p.offTemplate }
        if (dial(ctx, off, p.appliedSim)) {
            p.appliedCalls = false
            p.appliedNumber = ""
            p.log("Call forwarding cleared")
        }
    }

    /**
     * Sends a carrier code on the chosen SIM.
     * Codes like **21*n# go through TelephonyManager.sendUssdRequest, which the phone's
     * telephony stack parses as a supplementary-service request (the same path Call settings use).
     * Placing them as a call from a third-party app only opens the dialer.
     */
    @SuppressLint("MissingPermission")
    private fun dial(ctx: Context, code: String, simId: String): Boolean {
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
                if (handle != null) {
                    val subId = tm.getSubscriptionId(handle)
                    if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) tm = tm.createForSubscriptionId(subId)
                }
                tm.sendUssdRequest(code, object : TelephonyManager.UssdResponseCallback() {
                    override fun onReceiveUssdResponse(t: TelephonyManager, request: String, response: CharSequence) {
                        if (response.isNotBlank()) p.log("Carrier: ${response.toString().take(60)}")
                    }
                    override fun onReceiveUssdResponseFailed(t: TelephonyManager, request: String, failureCode: Int) {
                        p.log("Carrier didn't confirm the code ($failureCode)")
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

data class Sim(val id: String, val label: String)

object Sims {
    @SuppressLint("MissingPermission")
    fun list(ctx: Context): List<Sim> = try {
        val tm = ctx.getSystemService(TelecomManager::class.java)
        tm.callCapablePhoneAccounts.mapIndexed { i, h ->
            val label = tm.getPhoneAccount(h)?.label?.toString()?.takeIf { it.isNotBlank() }
            Sim(h.id, label ?: "SIM ${i + 1}")
        }
    } catch (e: SecurityException) {
        emptyList()
    }

    @SuppressLint("MissingPermission")
    fun handle(ctx: Context, id: String): PhoneAccountHandle? = try {
        val all = ctx.getSystemService(TelecomManager::class.java).callCapablePhoneAccounts
        all.firstOrNull { it.id == id } ?: all.singleOrNull()
    } catch (e: SecurityException) {
        null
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
