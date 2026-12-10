package app.relay

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.provider.ContactsContract
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val prefs = remember { Prefs(this) }
            var theme by remember { mutableStateOf(prefs.theme) }
            DisposableEffect(prefs) {
                val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                    if (key == "theme") theme = prefs.theme
                }
                prefs.sp.registerOnSharedPreferenceChangeListener(listener)
                onDispose { prefs.sp.unregisterOnSharedPreferenceChangeListener(listener) }
            }
            val dark = isDark(theme)
            LaunchedEffect(dark) {
                val bars = if (dark) SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                else SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
            }
            RelayTheme(theme) { RelayScreen() }
        }
    }
}

@Composable
fun RelayScreen() {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val prefs = remember { Prefs(ctx) }

    // Re-read settings whenever they change (from UI, service or SMS receiver).
    var tick by remember { mutableIntStateOf(0) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> tick++ }
        prefs.sp.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.sp.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val p = remember(tick) { prefs.snapshot() }

    var charging by remember { mutableStateOf(Forwarding.isCharging(ctx)) }
    DisposableEffect(Unit) {
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                charging = i.action == Intent.ACTION_POWER_CONNECTED
            }
        }
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        ContextCompat.registerReceiver(ctx, r, f, ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { ctx.unregisterReceiver(r) }
    }

    var missing by remember { mutableStateOf(Perms.missing(ctx)) }
    var sims by remember { mutableStateOf(Sims.list(ctx)) }
    var batteryOk by remember { mutableStateOf(SystemSettings.batteryUnrestricted(ctx)) }
    var notifOk by remember { mutableStateOf(NotifListener.isAllowed(ctx)) }
    var hint by remember { mutableStateOf<String?>(null) }
    LifecycleResumeEffect(Unit) {
        missing = Perms.missing(ctx)
        if (missing.isEmpty() && hint?.startsWith("Phone and SMS") == true) hint = null
        sims = Sims.list(ctx)
        batteryOk = SystemSettings.batteryUnrestricted(ctx)
        notifOk = NotifListener.isAllowed(ctx)
        charging = Forwarding.isCharging(ctx)
        onPauseOrDispose { }
    }
    LaunchedEffect(sims) {
        if (sims.isNotEmpty() && sims.none { it.id == prefs.simId }) prefs.simId = sims.first().id
    }

    // First run after update: keep the existing number as a saved entry.
    LaunchedEffect(Unit) {
        if (prefs.saved.isEmpty() && prefs.number.isNotBlank()) prefs.saved = listOf(Saved("", prefs.number))
    }
    var adding by remember { mutableStateOf(false) }
    var editingPin by remember { mutableStateOf(false) }
    var page by rememberSaveable { mutableStateOf<Page?>(null) }
    var ctlEditing by remember { mutableStateOf(false) }
    var ctlNumberDraft by remember { mutableStateOf("") }
    var ctlNameDraft by remember { mutableStateOf("") }
    var ctlPinDraft by remember { mutableStateOf("") }
    var pickForCtl by remember { mutableStateOf(false) }
    var pinDraft by remember { mutableStateOf("") }
    var newName by remember { mutableStateOf("") }
    var newNumber by remember { mutableStateOf("") }
    var customOn by remember { mutableStateOf(prefs.customOn) }
    var customOff by remember { mutableStateOf(prefs.customOff) }
    var pendingOn by remember { mutableStateOf(false) }
    // "on" = choose a SIM, then turn on; "switch" = just change SIM. null = closed.
    var simDialog by remember { mutableStateOf<String?>(null) }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        missing = Perms.missing(ctx)
        sims = Sims.list(ctx)
        if (missing.isNotEmpty()) {
            hint = "Phone and SMS access are needed. Tap here to open App info, then Permissions."
        } else if (pendingOn) {
            hint = null
            Forwarding.turnOn(ctx)
        }
        pendingOn = false
    }

    // System contact picker: returns one phone entry and grants read access to just that row.
    val contactPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val uri = res.data?.data ?: return@rememberLauncherForActivityResult
        try {
            ctx.contentResolver.query(
                uri,
                arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
                null, null, null,
            )?.use { c ->
                if (c.moveToFirst()) {
                    val name = (c.getString(0) ?: "").trim().take(24)
                    val num = Forwarding.clean(c.getString(1) ?: "")
                    if (pickForCtl) {
                        pickForCtl = false
                        if (num.length >= 6) { ctlNumberDraft = num; ctlNameDraft = name }
                        return@use
                    }
                    if (num.length >= 6) {
                        prefs.saved = prefs.saved.filterNot { Forwarding.sameNumber(it.number, num) } + Saved(name, num)
                        prefs.number = num
                        adding = false; newName = ""; newNumber = ""; hint = null
                    } else {
                        hint = "That contact has no usable number."
                    }
                }
            }
        } catch (e: Exception) {
            hint = "Couldn't read that contact."
        }
    }

    fun setOn(on: Boolean) {
        if (!on) { hint = null; Forwarding.turnOff(ctx); return }
        if (Forwarding.clean(p.number).length < 6) { hint = "Add a number and pick it first."; return }
        if (p.codeStyle == CodeStyle.CUSTOM && (!customOn.contains("{n}") || customOff.isBlank())) {
            hint = "Set both custom codes. The on code needs {n}."; return
        }
        if (Perms.missing(ctx).isNotEmpty()) {
            pendingOn = true
            permLauncher.launch(Perms.toRequest(ctx))
            return
        }
        hint = null
        Forwarding.turnOn(ctx)
    }

    fun changed() { if (prefs.enabled) RelayService.start(ctx) }

    val status = Forwarding.status(p, charging)
    val locked = p.enabled

    simDialog?.let { mode ->
        SimChooser(
            sims = sims,
            current = p.simId,
            confirmLabel = if (mode == "on") "Turn on" else "Use this SIM",
            onDismiss = { simDialog = null },
        ) { id ->
            simDialog = null
            prefs.simId = id
            // Switching while on: reconcile clears the old SIM and sets the new one.
            if (mode == "on") Forwarding.turnOn(ctx) else changed()
        }
    }

    BackHandler(enabled = page != null) { page = null }

    AnimatedContent(
        targetState = page,
        transitionSpec = {
            if (targetState != null) {
                (slideInHorizontally { it / 6 } + fadeIn()) togetherWith fadeOut()
            } else {
                fadeIn() togetherWith (slideOutHorizontally { it / 6 } + fadeOut())
            }
        },
        label = "page",
    ) { pg ->
    Column(
        Modifier
            .fillMaxSize()
            .background(cs.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        if (pg == null) {
            // Dual-SIM hardware but no Phone permission yet: the SIM list is hidden from apps,
            // so show the pill anyway and ask for access when tapped.
            val dualSlots = remember {
                runCatching { ctx.getSystemService(android.telephony.TelephonyManager::class.java).activeModemCount }
                    .getOrDefault(1) > 1
            }
            if (sims.size <= 1 && dualSlots && android.Manifest.permission.READ_PHONE_STATE in missing) {
                Box(Modifier.fillMaxWidth().padding(top = 6.dp), contentAlignment = Alignment.Center) {
                    SimIsland(label = "Choose SIM", live = false) {
                        pendingOn = false
                        permLauncher.launch(Perms.toRequest(ctx))
                    }
                }
            }
            if (sims.size > 1) {
                // SIM switch: left = first SIM, right = second. Switching while on moves
                // forwarding to the other SIM (old one is cleared, new one set).
                Box(Modifier.fillMaxWidth().padding(top = 6.dp), contentAlignment = Alignment.Center) {
                    SimToggle(
                        names = sims.map { simName(it) },
                        selected = sims.indexOfFirst { it.id == p.simId }.coerceAtLeast(0),
                    ) { i ->
                        if (sims[i].id != prefs.simId) {
                            prefs.simId = sims[i].id
                            changed()
                        }
                    }
                }
            }
            Text(
                "Relay",
                color = cs.onBackground,
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.3).sp,
                modifier = Modifier.padding(start = 4.dp, top = 16.dp),
            )

            // Power
            Column(
                Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                PowerButton(on = p.enabled, live = status.live) { setOn(!p.enabled) }
                Spacer(Modifier.height(20.dp))
                Text(
                    status.title,
                    color = cs.onSurface,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.3).sp,
                )
                Spacer(Modifier.height(4.dp))
                Text(status.detail, color = cs.onSurfaceVariant, fontSize = 14.sp)
            }

            hint?.let {
                Text(
                    it,
                    color = cs.onPrimaryContainer,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(cs.primaryContainer)
                        .clickable { if (it.startsWith("Phone and SMS")) SystemSettings.openAppInfo(ctx); hint = null }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }

            // Only shown when something needs the user's attention.
            val needsNotif = p.remoteEnabled && !notifOk
            if (missing.isNotEmpty() || !batteryOk || needsNotif) {
                Section("Finish setup") {
                    var first = true
                    if (missing.isNotEmpty()) {
                        first = false
                        ActionRow("Allow phone & SMS", "Needed to forward calls and texts.") {
                            permLauncher.launch(Perms.toRequest(ctx))
                        }
                    }
                    if (!batteryOk) {
                        if (!first) Line()
                        first = false
                        ActionRow("Keep running", "Stops the system from pausing Relay.") {
                            SystemSettings.requestBattery(ctx)
                        }
                    }
                    if (needsNotif) {
                        if (!first) Line()
                        ActionRow("Read message notifications", "Lets remote control work with chat messages too.") {
                            NotifListener.openSettings(ctx)
                        }
                    }
                }
            }


            // Carrier said no (or never answered): offer a retry and the phone's own dialer.
            val onFailed = p.enabled && p.forwardCalls && p.callState == "failed"
            val offFailed = !p.enabled && p.callState == "offfailed"
            if (onFailed || offFailed) {
                Section {
                    Text(
                        if (onFailed) "Your carrier didn't confirm call forwarding" else "Your carrier didn't confirm forwarding is off",
                        color = cs.onSurface,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "It may still be on: check Advanced → Call settings → Always forward. If it shows your number, tap Done. " +
                            "If not, tap Use dialer, press call, then come back and tap Done.",
                        color = cs.onSurfaceVariant,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                    )
                    Spacer(Modifier.height(12.dp))
                    val code = if (onFailed) Forwarding.onCode(ctx) else prefs.offTemplate
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Chip("Try again", filled = false, modifier = Modifier.weight(1f)) {
                            if (onFailed) Forwarding.retry(ctx) else Forwarding.turnOff(ctx)
                        }
                        Chip("Use dialer", filled = true, modifier = Modifier.weight(1f)) {
                            if (!SystemSettings.dialCode(ctx, code)) hint = "Couldn't open the dialer. Dial $code yourself."
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Chip("Done, it's set", filled = false, modifier = Modifier.fillMaxWidth()) {
                        Forwarding.markConfirmed(ctx, on = onFailed)
                    }
                }
            }

            val selected = p.saved.firstOrNull { Forwarding.sameNumber(it.number, p.number) }
            Section {
                ListRow("Forward to", selected?.title ?: Forwarding.clean(p.number).ifBlank { "Not set" }) { page = Page.FORWARD_TO }
                Line()
                ListRow(
                    "What",
                    listOfNotNull("Calls".takeIf { p.forwardCalls }, "Texts".takeIf { p.forwardSms })
                        .joinToString(", ").ifEmpty { "Nothing" },
                ) { page = Page.WHAT }
                Line()
                ListRow("When", if (p.chargingOnly) "While charging" else "Always") { page = Page.WHEN }
            }
            Section {
                ListRow("Remote control", if (p.remoteEnabled) "On" else "Off") { page = Page.REMOTE }
                Line()
                ListRow("Other phone", p.ctlName.ifBlank { p.ctlNumber }.ifBlank { "Not set" }) { page = Page.OTHER }
            }
            Section {
                ListRow("Appearance", p.theme.label) { page = Page.APPEARANCE }
                Line()
                ListRow("Advanced", "") { page = Page.ADVANCED }
            }
        } else {
            PageHeader(pg.title) { page = null }
            when (pg) {
                Page.FORWARD_TO -> {
                    Section {
                        p.saved.forEachIndexed { i, entry ->
                            if (i > 0) Line()
                            SavedRow(
                                entry = entry,
                                selected = Forwarding.sameNumber(entry.number, p.number),
                                enabled = !locked,
                                onSelect = { prefs.number = entry.number; hint = null },
                                onDelete = {
                                    val rest = prefs.saved.filterIndexed { j, _ -> j != i }
                                    prefs.saved = rest
                                    if (Forwarding.sameNumber(entry.number, prefs.number)) prefs.number = rest.firstOrNull()?.number ?: ""
                                },
                            )
                        }
                        if (!locked) {
                            if (p.saved.isNotEmpty()) Line()
                            if (adding) {
                                Spacer(Modifier.height(6.dp))
                                InputField(newName, "Name (optional)", KeyboardType.Text) { newName = it.take(24) }
                                Spacer(Modifier.height(8.dp))
                                InputField(newNumber, "+91 98765 43210", KeyboardType.Phone) {
                                    newNumber = it.filter { c -> c.isDigit() || c == '+' || c == ' ' }.take(20)
                                }
                                Spacer(Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Chip("Cancel", filled = false, modifier = Modifier.weight(1f)) {
                                        adding = false; newName = ""; newNumber = ""
                                    }
                                    Chip("Save", filled = true, modifier = Modifier.weight(1f)) {
                                        val num = Forwarding.clean(newNumber)
                                        if (num.length >= 6) {
                                            prefs.saved = prefs.saved.filterNot { Forwarding.sameNumber(it.number, num) } +
                                                Saved(newName.trim(), num)
                                            prefs.number = num
                                            adding = false; newName = ""; newNumber = ""; hint = null
                                        }
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                            } else {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Row(
                                        Modifier
                                            .weight(1f)
                                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { adding = true }
                                            .padding(vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text("+", color = cs.primary, fontSize = 20.sp, modifier = Modifier.width(34.dp))
                                        Text("Add number", color = cs.primary, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                                    }
                                    Text(
                                        "From contacts",
                                        color = cs.onPrimaryContainer,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(cs.primaryContainer)
                                            .clickable {
                                                try {
                                                    contactPicker.launch(
                                                        Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)
                                                    )
                                                } catch (e: Exception) {
                                                    hint = "No contacts app found."
                                                }
                                            }
                                            .padding(horizontal = 14.dp, vertical = 9.dp),
                                    )
                                }
                            }
                        } else {
                            Spacer(Modifier.height(6.dp))
                            Text("Turn off to change.", color = cs.onSurfaceVariant, fontSize = 12.sp)
                        }
                    }


                }
                Page.WHAT -> {
                    Section {
                        SettingRow("Calls", "Handled by your carrier.", p.forwardCalls) { prefs.forwardCalls = it; changed() }
                        Line()
                        SettingRow("Texts", "Each text is resent with the sender.", p.forwardSms) { prefs.forwardSms = it; changed() }
                    }
                }
                Page.WHEN -> {
                    Section {
                        SettingRow(
                            "Only while charging",
                            if (charging) "Charging now" else "Starts when you plug in",
                            p.chargingOnly,
                        ) { prefs.chargingOnly = it; changed() }
                    }
                    Note("Turn this on to forward only while this phone is on the charger, and stop when you unplug it.")
                }
                Page.REMOTE -> {
                    Section {
                        SettingRow(
                            "Control by SMS",
                            "Turn Relay on or off from a saved number.",
                            p.remoteEnabled,
                        ) { on ->
                            if (on && !p.hasPin) editingPin = true else prefs.remoteEnabled = on
                        }
                        if (editingPin) {
                            Line()
                            Spacer(Modifier.height(8.dp))
                            InputField(pinDraft, "New PIN (4–8 digits)", KeyboardType.NumberPassword, secret = true) {
                                pinDraft = it.filter(Char::isDigit).take(8)
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Chip("Cancel", filled = false, modifier = Modifier.weight(1f)) {
                                    editingPin = false; pinDraft = ""
                                }
                                Chip("Save PIN", filled = true, modifier = Modifier.weight(1f)) {
                                    if (pinDraft.length >= 4) {
                                        Remote.setPin(prefs, pinDraft)
                                        prefs.remoteEnabled = true
                                        editingPin = false; pinDraft = ""
                                    }
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                        } else if (p.remoteEnabled) {
                            Line()
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("RELAY ON · OFF · STATUS + PIN", color = cs.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                    Text("Send as a text from a saved number.", color = cs.onSurfaceVariant, fontSize = 13.sp)
                                }
                                Text(
                                    "Change PIN",
                                    color = cs.primary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { editingPin = true }.padding(6.dp),
                                )
                            }
                            if (p.remoteLockedUntil > java.lang.System.currentTimeMillis()) {
                                Chip("Locked after wrong PINs · Unlock", filled = false, modifier = Modifier.fillMaxWidth()) {
                                    Remote.unlock(prefs)
                                }
                                Spacer(Modifier.height(6.dp))
                            }
                        }
                    }

                    Note("Text RELAY ON, RELAY OFF or RELAY STATUS with your PIN from a number in Forward to, or from the phone set up under Other phone. Other senders and wrong PINs are ignored, and three wrong PINs lock it for an hour.")
                }
                Page.OTHER -> {
                    Section {
                        val configured = p.ctlNumber.isNotBlank() && p.ctlHasPin
                        if (!configured || ctlEditing) {
                            Text(
                                "Switch Relay on your other phone from here. It needs Relay with SMS control on, " +
                                    "and this phone's number saved in its Forward to list.",
                                color = cs.onSurfaceVariant,
                                fontSize = 13.sp,
                                lineHeight = 18.sp,
                            )
                            Spacer(Modifier.height(12.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f)) {
                                    InputField(ctlNumberDraft, "Other phone's number", KeyboardType.Phone) {
                                        ctlNumberDraft = it.filter { c -> c.isDigit() || c == '+' || c == ' ' }.take(20)
                                    }
                                }
                                Spacer(Modifier.width(8.dp))
                                Chip("Contacts", filled = false, modifier = Modifier.width(96.dp)) {
                                    pickForCtl = true
                                    try {
                                        contactPicker.launch(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI))
                                    } catch (e: Exception) {
                                        pickForCtl = false; hint = "No contacts app found."
                                    }
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            InputField(ctlNameDraft, "Name (optional)", KeyboardType.Text) { ctlNameDraft = it.take(24) }
                            Spacer(Modifier.height(8.dp))
                            InputField(ctlPinDraft, "Its Relay PIN", KeyboardType.NumberPassword, secret = true) {
                                ctlPinDraft = it.filter(Char::isDigit).take(8)
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (configured) {
                                    Chip("Cancel", filled = false, modifier = Modifier.weight(1f)) { ctlEditing = false }
                                }
                                Chip("Save", filled = true, modifier = Modifier.weight(1f)) {
                                    val num = Forwarding.clean(ctlNumberDraft)
                                    if (num.length >= 6 && ctlPinDraft.length >= 4) {
                                        prefs.ctlNumber = num
                                        prefs.ctlName = ctlNameDraft.trim()
                                        prefs.ctlPin = ctlPinDraft
                                        prefs.ctlLastReply = ""
                                        ctlEditing = false; ctlPinDraft = ""
                                    } else {
                                        hint = "Add the other phone's number and its 4–8 digit PIN."
                                    }
                                }
                            }
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(p.ctlName.ifBlank { p.ctlNumber }, color = cs.onSurface, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                                    if (p.ctlName.isNotBlank()) Text(p.ctlNumber, color = cs.onSurfaceVariant, fontSize = 13.sp)
                                }
                                Text(
                                    "Edit",
                                    color = cs.primary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                                        ctlNumberDraft = p.ctlNumber; ctlNameDraft = p.ctlName; ctlPinDraft = ""; ctlEditing = true
                                    }.padding(6.dp),
                                )
                            }
                            Spacer(Modifier.height(14.dp))
                            fun send(cmd: String) {
                                if (android.Manifest.permission.SEND_SMS in missing) {
                                    permLauncher.launch(Perms.toRequest(ctx)); return
                                }
                                if (!Remote.sendTo(ctx, cmd)) hint = "Couldn't send the text. Check your SIM and SMS balance."
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Chip("Turn on", filled = true, modifier = Modifier.weight(1f)) { send("ON") }
                                Chip("Turn off", filled = false, modifier = Modifier.weight(1f)) { send("OFF") }
                                Chip("Status", filled = false, modifier = Modifier.weight(1f)) { send("STATUS") }
                            }
                            if (p.ctlLastReply.isNotBlank()) {
                                Spacer(Modifier.height(12.dp))
                                Text(p.ctlLastReply, color = cs.onSurfaceVariant, fontSize = 13.sp, lineHeight = 18.sp)
                            }
                        }
                    }

                }
                Page.APPEARANCE -> {
                    Section {
                        Segmented(
                            options = ThemeMode.entries.map { it.label },
                            selected = p.theme.ordinal,
                            enabled = true,
                        ) { prefs.theme = ThemeMode.entries[it] }
                    }
                }
                Page.ADVANCED -> {
                Section("Carrier code") {
                    Segmented(
                        options = CodeStyle.entries.map { it.label },
                        selected = p.codeStyle.ordinal,
                        enabled = !locked,
                    ) { prefs.codeStyle = CodeStyle.entries[it] }
                    Spacer(Modifier.height(14.dp))
                    if (p.codeStyle == CodeStyle.CUSTOM) {
                        CodeField("On", customOn, !locked) { customOn = it; prefs.customOn = it }
                        Spacer(Modifier.height(10.dp))
                        CodeField("Off", customOff, !locked) { customOff = it; prefs.customOff = it }
                        Spacer(Modifier.height(8.dp))
                        Text("Use {n} where the number goes.", color = cs.onSurfaceVariant, fontSize = 12.sp)
                    } else {
                        Text(
                            "on  ${p.codeStyle.on}     off  ${p.codeStyle.off}",
                            color = cs.onSurfaceVariant,
                            fontSize = 13.sp,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }

                Section("Shortcuts") {
                    ActionRow("Wi-Fi calling", "Open the phone's Wi-Fi calling settings.") {
                        if (!SystemSettings.openWifiCalling(ctx)) hint = "This phone has no Wi-Fi calling screen."
                    }
                    Line()
                    ActionRow("Phone info", "Hidden network screen (*#*#4636#*#*).") {
                        if (!SystemSettings.openPhoneInfo(ctx)) hint = "This phone blocks the Phone info screen."
                    }
                    Line()
                    ActionRow("Ask carrier for status", "Checks forwarding with *#21#. Answer shows in Troubleshooting.") {
                        Forwarding.askCarrier(ctx)
                    }
                    Line()
                    ActionRow("Call settings", "See forwarding the way your phone shows it.") {
                        if (!SystemSettings.openCallSettings(ctx)) hint = "Couldn't open call settings."
                    }
                }

                Section("Troubleshooting") {
                    fun state(perm: String) = if (perm in missing) "Missing" else "Allowed"
                    DiagLine("Receive SMS", state(android.Manifest.permission.RECEIVE_SMS))
                    DiagLine("Send SMS", state(android.Manifest.permission.SEND_SMS))
                    DiagLine("Phone", state(android.Manifest.permission.CALL_PHONE))
                    DiagLine("Notifications", if (notifOk) "Allowed" else "Off")
                    DiagLine("Battery", if (batteryOk) "Unrestricted" else "Restricted")
                    DiagLine(
                        "SIMs found",
                        if (sims.isEmpty()) "None (Phone permission?)"
                        else "${sims.size}: " + sims.joinToString(", ") { "SIM ${it.slot} ${it.label}" },
                    )
                    DiagLine("Last activity", p.lastEvent.ifBlank { "None yet" })
                    DiagLine("Last SMS seen", p.lastSmsSeen.ifBlank { "None yet" })
                    DiagLine("Last command", p.lastRemote.ifBlank { "None yet" })
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Call forwarding is stored by your carrier. If you uninstall Relay while it's on, dial ##21# to clear it.",
                        color = cs.onSurfaceVariant,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                    )
                }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
    }
}

enum class Page(val title: String) {
    FORWARD_TO("Forward to"),
    WHAT("What to forward"),
    WHEN("When"),
    REMOTE("Remote control"),
    OTHER("Other phone"),
    APPEARANCE("Appearance"),
    ADVANCED("Advanced"),
}

@Composable
private fun PageHeader(title: String, onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .clickable(onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            Text("‹", color = cs.onSurface, fontSize = 30.sp, modifier = Modifier.offset(y = (-2).dp))
        }
        Spacer(Modifier.width(6.dp))
        Text(title, color = cs.onBackground, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp)
    }
}

@Composable
private fun ListRow(title: String, value: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = cs.onSurface, fontSize = 16.sp, modifier = Modifier.weight(1f))
        Text(value, color = cs.onSurfaceVariant, fontSize = 15.sp, maxLines = 1, modifier = Modifier.padding(start = 12.dp))
        Text("›", color = cs.onSurfaceVariant, fontSize = 20.sp, modifier = Modifier.padding(start = 10.dp))
    }
}

@Composable
private fun Note(text: String) {
    Text(
        text,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 13.sp,
        lineHeight = 19.sp,
        modifier = Modifier.padding(horizontal = 6.dp),
    )
}

/** Short carrier name for the SIM switch: "Jio True5G | Jio" → "Jio", "BSNL MOBILE" → "BSNL". */
private fun simName(sim: Sim): String {
    val noise = setOf("MOBILE", "TRUE5G", "5G", "4G", "LTE", "VOLTE", "TELECOM", "CELLULAR")
    val part = sim.label.split('|').map { it.trim() }.lastOrNull { it.isNotEmpty() } ?: ""
    val words = part.split(' ').filter { it.isNotBlank() && it.uppercase() !in noise }
    return words.firstOrNull() ?: "SIM ${sim.slot}"
}

@Composable
private fun SimToggle(names: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val segW = 104.dp
    val x by animateDpAsState(segW * selected, label = "simx")
    Box(
        Modifier
            .clip(CircleShape)
            .background(cs.surface)
            .border(1.dp, cs.outlineVariant, CircleShape)
            .padding(4.dp),
    ) {
        Box(
            Modifier
                .offset(x = x)
                .size(width = segW, height = 38.dp)
                .clip(CircleShape)
                .background(cs.primary)
        )
        Row {
            names.forEachIndexed { i, name ->
                val color by animateColorAsState(if (i == selected) cs.onPrimary else cs.onSurfaceVariant, label = "simtxt")
                Box(
                    Modifier
                        .size(width = segW, height = 38.dp)
                        .clip(CircleShape)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onSelect(i) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(name, color = color, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun SimIsland(label: String, live: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val dot by animateColorAsState(if (live) cs.primary else cs.onSurfaceVariant.copy(alpha = 0.5f), label = "simdot")
    Row(
        Modifier
            .clip(CircleShape)
            .background(cs.surface)
            .border(1.dp, cs.outlineVariant, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(dot))
        Spacer(Modifier.width(9.dp))
        Text(label, color = cs.onSurface, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        Spacer(Modifier.width(7.dp))
        Text("⌄", color = cs.onSurfaceVariant, fontSize = 14.sp, modifier = Modifier.offset(y = (-3).dp))
    }
}

@Composable
private fun SimChooser(
    sims: List<Sim>,
    current: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var pick by remember { mutableStateOf(sims.firstOrNull { it.id == current }?.id ?: sims.firstOrNull()?.id ?: "") }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(cs.surface)
                .padding(horizontal = 22.dp, vertical = 22.dp),
        ) {
            Text("Forward from which SIM?", color = cs.onSurface, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text("Calls to this SIM's number go to your other phone.", color = cs.onSurfaceVariant, fontSize = 13.sp)
            Spacer(Modifier.height(10.dp))
            sims.forEachIndexed { i, sim ->
                val sel = sim.id == pick
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { pick = sim.id }
                        .padding(vertical = 12.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val ring by animateColorAsState(if (sel) cs.primary else cs.outlineVariant, label = "simring")
                    Box(
                        Modifier.size(22.dp).clip(CircleShape).border(2.dp, ring, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (sel) Box(Modifier.size(10.dp).clip(CircleShape).background(cs.primary))
                    }
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text("SIM ${sim.slot.takeIf { it > 0 } ?: (i + 1)}", color = cs.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                        Text(sim.label, color = cs.onSurfaceVariant, fontSize = 13.sp)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Chip("Cancel", filled = false, modifier = Modifier.weight(1f)) { onDismiss() }
                Chip(confirmLabel, filled = true, modifier = Modifier.weight(1f)) { if (pick.isNotBlank()) onPick(pick) }
            }
        }
    }
}

@Composable
private fun PowerButton(on: Boolean, live: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val fill by animateColorAsState(if (on) cs.primary else cs.surface, label = "fill")
    val glyph by animateColorAsState(if (on) cs.onPrimary else cs.onSurfaceVariant, label = "glyph")
    val ring by animateColorAsState(if (on && live) cs.primary.copy(alpha = 0.18f) else Color.Transparent, label = "ring")
    Box(
        Modifier
            .size(156.dp)
            .clip(CircleShape)
            .background(ring)
            .padding(12.dp)
            .clip(CircleShape)
            .background(fill)
            .border(1.dp, if (on) Color.Transparent else cs.outlineVariant, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(44.dp)) {
            val w = size.width
            val stroke = w * 0.09f
            drawArc(
                color = glyph,
                startAngle = -60f,
                sweepAngle = 300f,
                useCenter = false,
                topLeft = Offset(stroke, stroke),
                size = Size(w - 2 * stroke, w - 2 * stroke),
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            drawLine(
                color = glyph,
                start = Offset(w / 2, stroke * 0.6f),
                end = Offset(w / 2, w * 0.45f),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }
    }
}

@Composable
private fun DiagLine(label: String, value: String) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, color = cs.onSurfaceVariant, fontSize = 12.sp, modifier = Modifier.width(130.dp))
        Text(value, color = cs.onSurface, fontSize = 12.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun SavedRow(entry: Saved, selected: Boolean, enabled: Boolean, onSelect: () -> Unit, onDelete: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .alpha(if (enabled || selected) 1f else 0.5f)
            .clickable(enabled = enabled, interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onSelect)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val ring by animateColorAsState(if (selected) cs.primary else cs.outlineVariant, label = "ring")
        Box(
            Modifier.size(22.dp).clip(CircleShape).border(2.dp, ring, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Box(Modifier.size(10.dp).clip(CircleShape).background(cs.primary))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(entry.title, color = cs.onSurface, fontSize = 17.sp, fontWeight = FontWeight.Medium)
            if (entry.name.isNotBlank()) Text(entry.number, color = cs.onSurfaceVariant, fontSize = 13.sp)
        }
        if (enabled) {
            Text(
                "×",
                color = cs.onSurfaceVariant,
                fontSize = 22.sp,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(onClick = onDelete)
                    .padding(horizontal = 10.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun InputField(
    value: String,
    placeholder: String,
    type: KeyboardType,
    secret: Boolean = false,
    onChange: (String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        textStyle = TextStyle(fontSize = 16.sp, color = cs.onSurface),
        cursorBrush = SolidColor(cs.primary),
        keyboardOptions = KeyboardOptions(keyboardType = type),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(cs.background)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        decorationBox = { inner ->
            Box {
                if (value.isEmpty()) Text(placeholder, fontSize = 16.sp, color = cs.onSurfaceVariant.copy(alpha = 0.6f))
                inner()
            }
        },
    )
}

@Composable
private fun Chip(label: String, filled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (filled) cs.primary else Color.Transparent)
            .border(1.dp, if (filled) Color.Transparent else cs.outlineVariant, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (filled) cs.onPrimary else cs.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 22.dp, vertical = 22.dp),
        content = content,
    )
}

@Composable
private fun Section(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column {
        if (title != null) {
            Text(
                title,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
                modifier = Modifier.padding(start = 6.dp, bottom = 8.dp),
            )
        }
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            content = content,
        )
    }
}

@Composable
private fun Line() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .height(1.dp)
            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
    )
}

@Composable
private fun SettingRow(title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(
                value = checked,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Switch,
                onValueChange = onChange,
            )
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = cs.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text(sub, color = cs.onSurfaceVariant, fontSize = 13.sp)
        }
        Spacer(Modifier.width(12.dp))
        PillToggle(checked = checked, onChange = null, width = 48.dp, height = 28.dp)
    }
}

@Composable
private fun ActionRow(title: String, sub: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = cs.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text(sub, color = cs.onSurfaceVariant, fontSize = 13.sp)
        }
        Text("→", color = cs.primary, fontSize = 18.sp)
    }
}

@Composable
private fun PillToggle(checked: Boolean, onChange: ((Boolean) -> Unit)?, width: Dp, height: Dp) {
    val cs = MaterialTheme.colorScheme
    val track by animateColorAsState(if (checked) cs.primary else cs.outlineVariant, label = "track")
    val thumbColor by animateColorAsState(if (checked) cs.onPrimary else cs.onSurfaceVariant, label = "thumb")
    val x by animateDpAsState(if (checked) width - height else 0.dp, label = "x")
    val base = Modifier
        .size(width = width, height = height)
        .clip(CircleShape)
        .background(track)
    val mod = if (onChange != null) {
        base.toggleable(
            value = checked,
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            role = Role.Switch,
            onValueChange = onChange,
        )
    } else base
    Box(mod.padding(4.dp)) {
        Box(
            Modifier
                .offset(x = x)
                .size(height - 8.dp)
                .clip(CircleShape)
                .background(thumbColor)
        )
    }
}

@Composable
private fun Segmented(options: List<String>, selected: Int, enabled: Boolean, onSelect: (Int) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.6f)
            .clip(RoundedCornerShape(16.dp))
            .background(cs.background)
            .padding(4.dp),
    ) {
        options.forEachIndexed { i, label ->
            val sel = i == selected
            val bg by animateColorAsState(if (sel) cs.primaryContainer else Color.Transparent, label = "seg")
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(bg)
                    .clickable(
                        enabled = enabled,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { onSelect(i) }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    fontSize = 14.sp,
                    maxLines = 1,
                    fontWeight = if (sel) FontWeight.Medium else FontWeight.Normal,
                    color = if (sel) cs.onPrimaryContainer else cs.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun CodeField(label: String, value: String, enabled: Boolean, onChange: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = cs.onSurfaceVariant, fontSize = 13.sp, modifier = Modifier.width(40.dp))
        BasicTextField(
            value = value,
            onValueChange = { v -> onChange(v.filter { it.isDigit() || it in "*#+{}n" }.take(30)) },
            enabled = enabled,
            singleLine = true,
            textStyle = TextStyle(fontSize = 16.sp, color = cs.onSurface, fontFamily = FontFamily.Monospace),
            cursorBrush = SolidColor(cs.primary),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(cs.background)
                .padding(horizontal = 14.dp, vertical = 12.dp),
        )
    }
}
