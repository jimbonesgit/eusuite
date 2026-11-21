package com.eumeter.euhome

import com.eumeter.eulock.LockService
import com.eumeter.eulock.NotifService
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import com.eumeter.look.EuFamily
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSection
import com.eumeter.look.EuTopBar
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.ui.unit.dp
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build

/** One screen: is the switch on, and the way to Android's switch. */
class MainActivity : ComponentActivity() {
    private var on by mutableStateOf(false)
    private var notifsOn by mutableStateOf(false)

    /**
     * ONE BACK = ONE STEP (2026-11-18, the fix eufiles found first). Android
     * hands Back to the window as a key; Compose reads an unconsumed Back key
     * as "move focus out" (Key.Back -> FocusDirection.Exit), so while anything
     * on screen held keyboard focus (a text field after its keyboard closed, a
     * focusable list) the first Back only dropped that focus. Back goes
     * straight to the back handlers here. A showing soft keyboard still takes
     * Back first: the IME sees the key before the window does.
     */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.keyCode == android.view.KeyEvent.KEYCODE_BACK) {
            if (event.action == android.view.KeyEvent.ACTION_UP && !event.isCanceled) onBackPressedDispatcher.onBackPressed()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        askFrom(intent)
        // this app's own "Tones follow the day and seasons" (eu-seam TonesPref; eumeter may set it for all)
        com.eumeter.look.EuTones.save = com.eumeter.seam.TonesPref.bind(this) { com.eumeter.look.EuTide.enabled = it }
        setContent {
            // The family's theme (docs/FAMILY_UI.md), from eu-look — following the
            // phone's light or dark as the rest of the family does (it was always dark).
            val dark = androidx.compose.foundation.isSystemInDarkTheme()
            androidx.compose.runtime.LaunchedEffect(dark) {
                val style = androidx.activity.SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            EuFamily(dark = dark) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { Screen() }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        on = LockService.enabled(this)
        notifsOn = NotifService.enabled(this)
        NotifService.refreshNow(this)
        notifCount = NotifService.packages(this).size
        notifBound = NotifService.connected
        usageOn = UsageProvider.hasAccess(this)
        bluetoothOn = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        dndOn = (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).isNotificationPolicyAccessGranted
        settingsOn = Settings.System.canWrite(this)
        // eumeter's bell in use: its one notification's channel exists, so
        // Android can ask here (once) whether euhome may post it
        val bell = Bell.settings(this)
        bellInUse = bell.keep != com.eumeter.common.NotifBell.KEEP_OFF || Bell.onlyInBell(this) || bell.always
        if (bellInUse) Bell.prepareChannel(this)
        canTell = Bell.canTell(this)
        held = runCatching { Hosted.held(this) }.getOrDefault(emptyList())
        blockOn = BlockService.enabled(this)
        blocks = runCatching { Blocks.pending(this) }.getOrDefault(emptyList())
        // blocking in use: its notification's channel exists, so Android can ask here (once) whether euhome may post it
        if (blockOn || blocks.isNotEmpty()) Blocks.prepareChannel(this)
        contactsOn = People.allowed(this)
        screenOn = CallGate.held(this)
        if (contactsOn) People.forget()
        runCatching { Quiet.settle(this) }
    }
    /** Let through during a block (People, CallGate, Quiet): its grants. */
    private var contactsOn by mutableStateOf(false)
    private var screenOn by mutableStateOf(false)
    /** App blocking (Blocks): its switch, and what runs now. */
    private var blockOn by mutableStateOf(false)
    private var blocks by mutableStateOf<List<com.eumeter.common.AppBlocks.Block>>(emptyList())
    /** The widgets euhome holds for eumeter's home (Hosted.held), read on each return. */
    private var held by mutableStateOf<List<Hosted.Held>>(emptyList())
    private var releasing by mutableStateOf<Hosted.Held?>(null)
    private var bellInUse by mutableStateOf(false)
    private var canTell by mutableStateOf(true)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        askFrom(intent)
    }

    /** eumeter sent the person here for ONE grant (a quick-settings tile
     *  that needs it): go straight to that switch. */
    private fun askFrom(intent: Intent?) {
        when (intent?.getStringExtra(EXTRA_ASK)) {
            "bluetooth" -> askBluetooth()
            "dnd" -> runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
            "settings" -> askWriteSettings()
            "service" -> runCatching { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            // eumeter's bell, when euhome hears nothing
            "notifs" -> runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
            // eumeter's first Block apps step (docs/ROUTINES.md §8): the page
            // shows its section, and Android's switch is one tap on
            "block" -> Blocks.prepareChannel(this)
            // a Block apps step's "let through" was turned on: the page shows its section,
            // each grant explained, each asked only by its own button
            "through" -> Blocks.prepareChannel(this)
        }
    }

    /**
     * Contacts, for let through. Asked once with Android's question; after a
     * no it is never asked again — the button then opens euhome's own page in
     * Android's settings, where the person may allow it themselves.
     */
    private fun askContacts() {
        val p = getSharedPreferences("asks", Context.MODE_PRIVATE)
        if (p.getBoolean("contactsAsked", false)) runCatching {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        } else {
            p.edit().putBoolean("contactsAsked", true).apply()
            requestPermissions(arrayOf(android.Manifest.permission.READ_CONTACTS), 8)
        }
    }

    /** The call-screening role, the same way: Android's question once, then the phone's default-apps page. */
    private fun askScreening() {
        val p = getSharedPreferences("asks", Context.MODE_PRIVATE)
        val ask = CallGate.ask(this)
        if (ask != null && !p.getBoolean("screenAsked", false)) {
            p.edit().putBoolean("screenAsked", true).apply()
            @Suppress("DEPRECATION")
            runCatching { startActivityForResult(ask, 9) }
        } else runCatching { startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }
    }

    private fun askBluetooth() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        // Android stops showing its question after it was refused twice; a press then did nothing at all.
        // Asked before and refused for good: euhome's own page in Android's settings, where Nearby devices is.
        val p = getSharedPreferences("asks", Context.MODE_PRIVATE)
        val refusedForGood = p.getBoolean("bluetoothAsked", false) &&
            !shouldShowRequestPermissionRationale(android.Manifest.permission.BLUETOOTH_CONNECT)
        if (refusedForGood) runCatching {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        } else {
            p.edit().putBoolean("bluetoothAsked", true).apply()
            requestPermissions(arrayOf(android.Manifest.permission.BLUETOOTH_CONNECT), 7)
        }
    }
    private fun askWriteSettings() {
        runCatching { startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName"))) }
            .onFailure { runCatching { startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS)) } }
    }
    private var bluetoothOn by mutableStateOf(false)
    private var dndOn by mutableStateOf(false)
    private var settingsOn by mutableStateOf(false)

    companion object {
        /** Extra naming the one grant to go to: "bluetooth" | "dnd" | "settings" | "service" | "notifs" | "block" | "through". */
        const val EXTRA_ASK = "com.eumeter.euhome.ASK"
    }
    private var notifCount by mutableStateOf(0)
    private var notifBound by mutableStateOf(false)
    private var usageOn by mutableStateOf(false)

    @Composable
    private fun Screen() {
        // THE FAMILY'S PAGE (docs/FAMILY_UI.md): the bar, then one scrolling
        // column in the 16 dp gutter, a section per access. Clear of the
        // status bar and the bottom buttons: Android draws apps edge to edge
        // now, and the last rows hid under the navigation bar.
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            EuTopBar("euhome", onBack = null)
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 16.dp)) {
                Text(
                    "The home-screen accesses eumeter never holds itself, in one small app you can read in a minute. " +
                        "Each is off until you switch it on here.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(24.dp))
                EuSection(
                    "Screen lock, power menu, notification shade",
                    "Lets eumeter lock the screen, open the power menu and pull down notifications from its home screen. " +
                        "It reads nothing on screen and does nothing else.",
                )
                Spacer(Modifier.height(12.dp))
                State(on, "Switched on.", "Switched off — turn on “euhome” under Accessibility.")
                Spacer(Modifier.height(8.dp))
                Open(on, "Accessibility settings", "Turn on…") {
                    runCatching { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                }
                if (on) {
                    Row {
                        TextButton(onClick = { LockService.lock() }, contentPadding = PaddingValues(0.dp)) { EuLabel("Lock now") }
                        Spacer(Modifier.width(24.dp))
                        TextButton(onClick = { LockService.power() }, contentPadding = PaddingValues(0.dp)) { EuLabel("Power menu") }
                    }
                }
                // NOTIFICATION DOTS (presence only) AND EUMETER'S BELL (Bell.kt):
                // what the bell keeps is read only once it is turned on in eumeter.
                Spacer(Modifier.height(24.dp))
                EuSection(
                    "Notification dots and eumeter's bell",
                    "Lets eumeter show a quiet dot on an app's tile while that app has a notification. " +
                        "Only which apps have one is kept — unless you turn eumeter's bell on (eumeter › Settings › Notifications): " +
                        "then euhome also keeps what it says, two weeks at most, on this phone only, and takes notifications down while they show only in the bell.",
                )
                Spacer(Modifier.height(12.dp))
                State(notifsOn, "Switched on.", "Switched off — allow “euhome” under Notification access.")
                // WHAT IT SEES, so a missing dot can be placed: the listener
                // bound or not, and how many apps it counts right now.
                if (notifsOn) Text(
                    (if (notifBound) "Listening. " else "Allowed, but Android has not connected the listener yet — switching it off and on under Notification access usually does it. ") +
                        (if (notifCount == 1) "1 app has a notification right now." else "$notifCount apps have a notification right now."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Open(notifsOn, "Notification access settings", "Allow…") {
                    runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
                }
                // the one notification euhome posts: what came while notifications showed only in the bell
                if (bellInUse && !canTell) {
                    Spacer(Modifier.height(8.dp))
                    Grant("Saying what came while notifications were only in the bell", "its notifications", false) {
                        runCatching {
                            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
                        }
                    }
                }
                // PHONE USE: Android's own log of screen time and app use,
                // handed to eumeter as data when its Phone use switch is on.
                Spacer(Modifier.height(24.dp))
                EuSection(
                    "Phone use",
                    "Lets eumeter record what Android already logs — every screen-on stretch, every unlock, " +
                        "every stretch an app was open — as entries in your own record. euhome reads the log and keeps nothing.",
                )
                Spacer(Modifier.height(12.dp))
                State(usageOn, "Switched on.", "Switched off — allow “euhome” under Usage access.")
                Spacer(Modifier.height(8.dp))
                Open(usageOn, "Usage access settings", "Allow…") {
                    runCatching { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
                }
                // APP BLOCKING (docs/ROUTINES.md §8): eumeter's routines' Block
                // apps steps, kept here; a separate switch from the lock's.
                Spacer(Modifier.height(24.dp))
                EuSection(
                    "App blocking",
                    "Lets a routine in eumeter keep chosen apps closed for a while — everything but the essentials, or a list you choose. " +
                        "euhome is told only which app comes to the front, and acts only while a block runs. " +
                        "Calls, emergency calls, texts, alarms, eumeter, euclock, the home screen and Android's Settings always open — " +
                        "so you can always switch this off there, even during a firm block.",
                )
                Spacer(Modifier.height(12.dp))
                State(blockOn, "Switched on.", "Switched off — turn on “euhome · App blocking” under Accessibility.")
                Spacer(Modifier.height(8.dp))
                Open(blockOn, "Accessibility settings", "Turn on…") {
                    runCatching { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                }
                for (b in blocks) {
                    val until = Blocks.hhmm(b.endAt)
                    Text(
                        com.eumeter.common.AppBlocks.line(b, until) + " · " + b.routineName + if (b.firm) " · firm" else " · gentle",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                // LET THROUGH (docs/ROUTINES.md §8.6): only for a block whose step
                // says so; each grant here, explained, asked by its own button.
                Spacer(Modifier.height(24.dp))
                EuSection(
                    "Let people through a block",
                    "When a routine's block lets chosen people through, their calls ring and their messages sound as usual, " +
                        "and everyone else's wait quietly until the block ends — then one notification says what came, and eumeter's bell has them. " +
                        "Alarms always ring. A second call from the same number within 15 minutes rings too. " +
                        "Nothing here is used unless a block asks for it.",
                )
                Spacer(Modifier.height(12.dp))
                Grant("Knowing who calls or writes, and your groups", "Contacts", contactsOn) { askContacts() }
                Text(
                    "Read on this phone only. eumeter gets the names of your groups and people to choose from — never a number.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    Grant("Silencing calls from everyone else", "Caller ID & spam (call screening)", screenOn) { askScreening() }
                    Text(
                        "A call that isn't let through still shows on screen to answer, and is in missed calls; it just doesn't ring. " +
                            "If another app screens your calls now, this takes its place.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    Grant("Keeping the phone quiet meanwhile", "Do not disturb access", dndOn) {
                        runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
                    }
                    Spacer(Modifier.height(8.dp))
                    State(notifsOn, "Messages — notification access allowed (above).", "Messages — allow notification access above.")
                } else Text(
                    "Letting people through a block needs Android 10 or newer.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // QUICK-SETTINGS SWITCHES (Jim, 2026-11-07): the few Android
                // lets any app flip, each behind its own grant.
                Spacer(Modifier.height(24.dp))
                EuSection(
                    "Quick-settings switches",
                    "Lets a tap on eumeter's quick-settings tiles switch the few things Android lets an app switch. " +
                        "Wi-Fi, mobile data, airplane mode, location, hotspot, battery saver and NFC have no such switch for any app; " +
                        "eumeter opens the phone's own sheet for those.",
                )
                Spacer(Modifier.height(12.dp))
                Grant("Brightness slider", "Modify system settings", settingsOn) { askWriteSettings() }
                Spacer(Modifier.height(8.dp))
                Grant("Do not disturb", "Do not disturb access", dndOn) {
                    runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    Spacer(Modifier.height(8.dp))
                    Grant(
                        "Bluetooth", "Nearby devices",
                        bluetoothOn,
                    ) { askBluetooth() }
                }
                // OTHER APPS' WIDGETS (WidgetProvider): nothing to switch on, but a person
                // looking for "where do widgets come from" finds the answer here
                Spacer(Modifier.height(24.dp))
                EuSection(
                    "Other apps' widgets",
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
                        "Widgets from other apps (music playing, a calendar) on eumeter's home are held here, so eumeter itself holds no widget access. " +
                            "Add one on eumeter's home, among its new widgets; Android asks once per app whether euhome may show its widgets. Nothing to switch on here."
                    else "Widgets from other apps on eumeter's home need Android 11 or newer.",
                )
                // WHAT IT HOLDS, each with Release: one a removed tile left behind stays bound
                // otherwise. Releasing is what eumeter asks when a tile goes; a tile still
                // there shows that its widget is gone.
                if (held.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    for (w in held) Row(Modifier.padding(vertical = 2.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(if (w.widget.isBlank()) w.app else "${w.app} · ${w.widget}", style = MaterialTheme.typography.bodyMedium)
                            if (w.onShow) Text("On eumeter's home now", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = { releasing = w }) { EuLabel("Release") }
                    }
                }
                releasing?.let { w ->
                    com.eumeter.look.EuConfirm(
                        title = "Release ${w.app}'s widget?",
                        confirm = "Release",
                        text = "euhome lets go of it. If a tile on eumeter's home still shows it, the tile says the widget is gone; " +
                            "remove the tile, or add the widget again from eumeter's home.",
                        onConfirm = { Hosted.release(this@MainActivity, w.id); releasing = null; held = Hosted.held(this@MainActivity) },
                        onDismiss = { releasing = null },
                    )
                }
                // EUMETER'S ROOMS: a room's "notifications only in the bell" is carried
                // out here (Bell.kt) — no switch: the room's own is the consent.
                Spacer(Modifier.height(24.dp))
                EuSection("Appearance")
                com.eumeter.look.EuTonesRow()
            }
        }
    }

    /** Where an access stands: in the accent while it is on, plain text while it is not. */
    @Composable
    private fun State(granted: Boolean, onText: String, offText: String) {
        Text(
            if (granted) onText else offText,
            style = MaterialTheme.typography.bodyMedium,
            color = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
    }

    /** The way to Android's own switch: the page's main button while the
     *  access is still to give, a plain text action once it stands. */
    @Composable
    private fun Open(granted: Boolean, settingsLabel: String, askLabel: String, ask: () -> Unit) {
        if (granted) TextButton(onClick = ask, contentPadding = PaddingValues(0.dp)) { EuLabel(settingsLabel) }
        else FilledTonalButton(onClick = ask) { EuLabel(askLabel) }
    }

    @Composable
    private fun Grant(title: String, grant: String, granted: Boolean, ask: () -> Unit) {
        State(granted, "$title — allowed.", "$title — allow “euhome” under $grant.")
        Spacer(Modifier.height(4.dp))
        Open(granted, "Settings", "Allow…", ask)
    }
}
