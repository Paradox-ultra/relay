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

enum class ThemeMode(val label: String) { AUTO("Auto"), LIGHT("Light"), DARK("Dark"), BLACK("Black") }

data class Saved(val name: String, val number: String) {
    val title: String get() = name.ifBlank { number }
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
    val saved: List<Saved>,
    val theme: ThemeMode,
    val remoteEnabled: Boolean,
    val hasPin: Boolean,
    val lastSmsSeen: String,
    val lastRemote: String,
    val remoteLockedUntil: Long,
    val ctlNumber: String,
    val ctlName: String,
    val ctlHasPin: Boolean,
    val ctlLastReply: String,
    val callState: String,
) {
    /** Name of the selected destination if it's saved with one, otherwise the number. */
    val label: String
        get() = saved.firstOrNull { Forwarding.sameNumber(it.number, number) }?.name?.ifBlank { null }
            ?: Forwarding.clean(number)
}

/**
 * Settings. Forwarding state is kept per SIM: [sim] picks the SIM (default: the one
 * currently shown in the app, [simId]). Keys for a SIM are stored as "key@simId".
 */
class Prefs(context: Context, private val sim: String? = null) {
    val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("relay", Context.MODE_PRIVATE)

    init { migratePerSim() }

    /** SIM this instance reads and writes per-SIM values for. */
    val scope: String get() = sim ?: (sp.getString("simId", "") ?: "")

    private fun k(key: String): String = if (scope.isBlank()) key else "$key@$scope"

    /** One time: move the old single-SIM state onto the SIM that was in use. */
    private fun migratePerSim() {
        if (sp.getBoolean("perSimMigrated", false)) return
        val current = sp.getString("simId", "") ?: ""
        if (current.isBlank()) return // no SIM known yet; try again later
        val applied = (sp.getString("appliedSim", "") ?: "").ifBlank { current }
        val e = sp.edit()
        e.putBoolean("enabled@$current", sp.getBoolean("enabled", false))
        e.putString("number@$current", sp.getString("number", "") ?: "")
        for (key in listOf("appliedNumber", "appliedOn", "appliedOff", "callState")) {
            e.putString("$key@$applied", sp.getString(key, "") ?: "")
        }
        e.putBoolean("appliedCalls@$applied", sp.getBoolean("appliedCalls", false))
        e.putBoolean("perSimMigrated", true)
        e.apply()
    }

    var enabled: Boolean
        get() = sp.getBoolean(k("enabled"), false)
        set(v) { sp.edit().putBoolean(k("enabled"), v).apply() }

    var number: String
        get() = sp.getString(k("number"), "") ?: ""
        set(v) { sp.edit().putString(k("number"), v).apply() }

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
    var remoteEnabled: Boolean
        get() = sp.getBoolean("remoteEnabled", false)
        set(v) { sp.edit().putBoolean("remoteEnabled", v).apply() }

    var pinHash: String
        get() = sp.getString("pinHash", "") ?: ""
        set(v) { sp.edit().putString("pinHash", v).apply() }

    var pinSalt: String
        get() = sp.getString("pinSalt", "") ?: ""
        set(v) { sp.edit().putString("pinSalt", v).apply() }

    /** Diagnostics: last SMS Relay saw, and last remote-control event. */
    var lastSmsSeen: String
        get() = sp.getString("lastSmsSeen", "") ?: ""
        set(v) { sp.edit().putString("lastSmsSeen", v).apply() }

    var lastRemote: String
        get() = sp.getString("lastRemote", "") ?: ""
        set(v) { sp.edit().putString("lastRemote", v).apply() }

    fun remoteLog(message: String) {
        lastRemote = "$message · ${LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))}"
        log("Remote: $message")
    }

    var lastCmdKey: String
        get() = sp.getString("lastCmdKey", "") ?: ""
        set(v) { sp.edit().putString("lastCmdKey", v).apply() }

    var lastCmdAt: Long
        get() = sp.getLong("lastCmdAt", 0)
        set(v) { sp.edit().putLong("lastCmdAt", v).apply() }

    // Controlling another phone that runs Relay. Its PIN is kept in this app's private storage
    // because it has to be included in each command text.
    var ctlNumber: String
        get() = sp.getString("ctlNumber", "") ?: ""
        set(v) { sp.edit().putString("ctlNumber", v).apply() }

    var ctlName: String
        get() = sp.getString("ctlName", "") ?: ""
        set(v) { sp.edit().putString("ctlName", v).apply() }

    var ctlPin: String
        get() = sp.getString("ctlPin", "") ?: ""
        set(v) { sp.edit().putString("ctlPin", v).apply() }

    var ctlLastReply: String
        get() = sp.getString("ctlLastReply", "") ?: ""
        set(v) { sp.edit().putString("ctlLastReply", v).apply() }

    var remoteFails: Int
        get() = sp.getInt("remoteFails", 0)
        set(v) { sp.edit().putInt("remoteFails", v).apply() }

    var remoteLockedUntil: Long
        get() = sp.getLong("remoteLockedUntil", 0)
        set(v) { sp.edit().putLong("remoteLockedUntil", v).apply() }

    var theme: ThemeMode
        get() = runCatching { ThemeMode.valueOf(sp.getString("theme", null) ?: "AUTO") }.getOrDefault(ThemeMode.AUTO)
        set(v) { sp.edit().putString("theme", v.name).apply() }

    /** Saved destinations, one per line as "name|number". */
    var saved: List<Saved>
        get() = (sp.getString("saved", "") ?: "").lines().filter { it.isNotBlank() }.map {
            val i = it.indexOf('|')
            if (i < 0) Saved("", it) else Saved(it.substring(0, i), it.substring(i + 1))
        }
        set(v) {
            val text = v.joinToString("\n") { it.name.replace('|', ' ').replace('\n', ' ') + "|" + it.number }
            sp.edit().putString("saved", text).apply()
        }

    /** Carrier's answer to the last "on" code: "", "pending", "ok" or "failed". */
    var callState: String
        get() = sp.getString(k("callState"), "") ?: ""
        set(v) { sp.edit().putString(k("callState"), v).apply() }

    var appliedCalls: Boolean
        get() = sp.getBoolean(k("appliedCalls"), false)
        set(v) { sp.edit().putBoolean(k("appliedCalls"), v).apply() }

    var appliedNumber: String
        get() = sp.getString(k("appliedNumber"), "") ?: ""
        set(v) { sp.edit().putString(k("appliedNumber"), v).apply() }

    var appliedSim: String
        get() = sp.getString(k("appliedSim"), "") ?: ""
        set(v) { sp.edit().putString(k("appliedSim"), v).apply() }

    var appliedOn: String
        get() = sp.getString(k("appliedOn"), "") ?: ""
        set(v) { sp.edit().putString(k("appliedOn"), v).apply() }

    var appliedOff: String
        get() = sp.getString(k("appliedOff"), "") ?: ""
        set(v) { sp.edit().putString(k("appliedOff"), v).apply() }

    var lastEvent: String
        get() = sp.getString("lastEvent", "") ?: ""
        set(v) { sp.edit().putString("lastEvent", v).apply() }

    fun log(message: String) {
        lastEvent = "$message · ${LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))}"
    }

    fun snapshot() = Snap(
        enabled, number, chargingOnly, forwardCalls, forwardSms,
        simId, codeStyle, customOn, customOff, lastEvent, saved, theme,
        remoteEnabled, pinHash.isNotBlank(), lastSmsSeen, lastRemote, remoteLockedUntil,
        ctlNumber, ctlName, ctlPin.isNotBlank(), ctlLastReply, callState,
    )
}
