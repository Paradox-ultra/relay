package app.relay

import android.content.Context
import android.content.SharedPreferences
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** Carrier codes. {n} is replaced with the destination number. */
enum class CodeStyle(val label: String, val on: String, val off: String) {
    STANDARD("Standard", "**21*{n}#", "##21#"),
    CUSTOM("Custom", "", ""),
}

data class Snap(
    val enabled: Boolean,
    val number: String,
    val chargingOnly: Boolean,
    val forwardCalls: Boolean,
    val forwardSms: Boolean,
    val simId: String,
    val codeStyle: CodeStyle,
    val customOn: String,
    val customOff: String,
    val lastEvent: String,
)

class Prefs(context: Context) {
    val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("relay", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = sp.getBoolean("enabled", false)
        set(v) { sp.edit().putBoolean("enabled", v).apply() }

    var number: String
        get() = sp.getString("number", "") ?: ""
        set(v) { sp.edit().putString("number", v).apply() }

    var chargingOnly: Boolean
        get() = sp.getBoolean("chargingOnly", false)
        set(v) { sp.edit().putBoolean("chargingOnly", v).apply() }

    var forwardCalls: Boolean
        get() = sp.getBoolean("forwardCalls", true)
        set(v) { sp.edit().putBoolean("forwardCalls", v).apply() }

    var forwardSms: Boolean
        get() = sp.getBoolean("forwardSms", true)
        set(v) { sp.edit().putBoolean("forwardSms", v).apply() }

    /** PhoneAccountHandle id of the SIM whose calls get forwarded. */
    var simId: String
        get() = sp.getString("simId", "") ?: ""
        set(v) { sp.edit().putString("simId", v).apply() }

    var codeStyle: CodeStyle
        get() = runCatching { CodeStyle.valueOf(sp.getString("codeStyle", null) ?: "STANDARD") }
            .getOrDefault(CodeStyle.STANDARD)
        set(v) { sp.edit().putString("codeStyle", v.name).apply() }

    var customOn: String
        get() = sp.getString("customOn", "") ?: ""
        set(v) { sp.edit().putString("customOn", v).apply() }

    var customOff: String
        get() = sp.getString("customOff", "") ?: ""
        set(v) { sp.edit().putString("customOff", v).apply() }

    val onTemplate: String get() = if (codeStyle == CodeStyle.CUSTOM) customOn else codeStyle.on
    val offTemplate: String get() = if (codeStyle == CodeStyle.CUSTOM) customOff else codeStyle.off

    // What we last told the carrier, so codes are only sent when something changes.
    var appliedCalls: Boolean
        get() = sp.getBoolean("appliedCalls", false)
        set(v) { sp.edit().putBoolean("appliedCalls", v).apply() }

    var appliedNumber: String
        get() = sp.getString("appliedNumber", "") ?: ""
        set(v) { sp.edit().putString("appliedNumber", v).apply() }

    var appliedSim: String
        get() = sp.getString("appliedSim", "") ?: ""
        set(v) { sp.edit().putString("appliedSim", v).apply() }

    var appliedOn: String
        get() = sp.getString("appliedOn", "") ?: ""
        set(v) { sp.edit().putString("appliedOn", v).apply() }

    var appliedOff: String
        get() = sp.getString("appliedOff", "") ?: ""
        set(v) { sp.edit().putString("appliedOff", v).apply() }

    var lastEvent: String
        get() = sp.getString("lastEvent", "") ?: ""
        set(v) { sp.edit().putString("lastEvent", v).apply() }

    fun log(message: String) {
        lastEvent = "$message · ${LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))}"
    }

    fun snapshot() = Snap(
        enabled, number, chargingOnly, forwardCalls, forwardSms,
        simId, codeStyle, customOn, customOff, lastEvent,
    )
}
