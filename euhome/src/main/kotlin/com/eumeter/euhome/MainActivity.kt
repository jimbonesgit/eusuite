package com.eumeter.euhome

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.eumeter.common.AppBlocks
import com.eumeter.common.EuApps
import com.eumeter.euhome.BlockWords.Mark
import com.eumeter.euhome.BlockWords.Service
import com.eumeter.eulock.LockService
import com.eumeter.eulock.NotifService
import com.eumeter.look.EuChipHost
import com.eumeter.look.EuChips
import com.eumeter.look.EuFamily
import com.eumeter.look.EuIcons
import com.eumeter.look.EuLabel
import com.eumeter.look.EuSection
import kotlinx.coroutines.delay

/**
 * EUHOME'S ONE PAGE (docs/USABILITY_2026-11-21.md U44–U48, U107, U109).
 * From the top: what runs now (a block, with its time left and its End),
 * where each thing euhome does for eumeter stands (on / needs attention /
 * off, a tap jumps to it), then a section per access: its state in words
 * that are true, the one button, what Android will show, and the long
 * explanation folded under "What it does, and what it reads".
 *
 * "On" means WORKING here (BlockWords): a service switched on in Android's
 * settings but not running is said to be exactly that. Nothing a person
 * presses does nothing: a page Android won't open is said, with the way by hand.
 */
class MainActivity : ComponentActivity() {
    // ── Where each thing stands, read on every return and every second while the page shows ──
    private var lock by mutableStateOf(Service.OFF)
    private var block by mutableStateOf(Service.OFF)
    /** Hide the clock in other apps (ClockCoverService, ClockHiding): the access, whether a cover is up now, and what this phone has named. */
    private var clock by mutableStateOf(Service.OFF)
    private var clockActive by mutableStateOf(false)
    private var clockLooked by mutableStateOf(false)
    private var clockFoundBar by mutableStateOf(false)
    private var clockFoundLock by mutableStateOf(false)
    private var clockHand by mutableStateOf(ClockCover.ByHand())
    private var notifsOn by mutableStateOf(false)
    private var notifBound by mutableStateOf(false)
    private var notifCount by mutableStateOf(0)
    private var usageOn by mutableStateOf(false)
    private var bluetoothOn by mutableStateOf(false)
    private var dndOn by mutableStateOf(false)
    private var settingsOn by mutableStateOf(false)
    /** Let through during a block (People, CallGate, Quiet): its grants. */
    private var contactsOn by mutableStateOf(false)
    private var screenOn by mutableStateOf(false)
    /** App blocking (Blocks): what runs now. */
    private var blocks by mutableStateOf<List<AppBlocks.Block>>(emptyList())
    /** The widgets euhome holds for eumeter's home (Hosted.held), read on each return. */
    private var held by mutableStateOf<List<Hosted.Held>>(emptyList())
    private var bellInUse by mutableStateOf(false)
    private var canTell by mutableStateOf(true)
    /** Is eumeter on this phone? euhome does nothing without it, and says so. */
    private var eumeterHere by mutableStateOf(true)
    private var now by mutableStateOf(System.currentTimeMillis())

    // ── What the person is in the middle of (kept through turning the phone: onSaveInstanceState) ──
    /** The widget whose Release is being asked about. */
    private var releasingId by mutableStateOf(0)
    /** The gentle block whose End is being asked about, and when its pause began (EndGentleAsk). */
    private var endingId by mutableStateOf<String?>(null)
    private var endingFrom by mutableStateOf(0L)

    // ── The test of blocking (BlockTrial), the battery row, "Turn everything off" (OffPlan) ──
    /** Android leaves euhome alone in the background (PowerManager.isIgnoringBatteryOptimizations: readable with no permission). */
    private var batteryFree by mutableStateOf(true)
    /** The apps a test can run on and the sample (Blocks.trialApps), looked up once the App blocking section needs them. */
    private var trialApps by mutableStateOf<List<Blocks.TrialApp>?>(null)
    private var trialSample by mutableStateOf<Blocks.TrialApp?>(null)
    /** The app the person chose for the test instead of the sample (its package; "" = the sample). */
    private var trialChosen by mutableStateOf("")
    /** The test last run: its block's id and the app's name, so its result is still said after it ended. */
    private var trialId by mutableStateOf<String?>(null)
    private var trialName by mutableStateOf("")
    private var trialAsk by mutableStateOf(false)
    private var trialPick by mutableStateOf(false)
    private var offAsk by mutableStateOf(false)

    /** The section a link or a status row asked for: scrolled to and lit for a moment (U45). */
    private var focus by mutableStateOf<String?>(null)
    private var focusNonce by mutableStateOf(0)
    /** What didn't happen, said where the person is looking (F1). */
    private val chips = EuChips()

    private val ticker = android.os.Handler(android.os.Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() { live(); ticker.postDelayed(this, 1_000L) }
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.keyCode == android.view.KeyEvent.KEYCODE_BACK) {
            if (event.action == android.view.KeyEvent.ACTION_UP && !event.isCanceled) onBackPressedDispatcher.onBackPressed()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // edge to edge with the family's bars before anything is drawn (eu-look EuBars)
        com.eumeter.look.euBarsAtStart(this)
        // a link is followed once: not again when the phone is turned and this page is rebuilt
        if (savedInstanceState == null) askFrom(intent)
        else {
            releasingId = savedInstanceState.getInt("releasingId")
            endingId = savedInstanceState.getString("endingId")
            endingFrom = savedInstanceState.getLong("endingFrom")
            trialId = savedInstanceState.getString("trialId")
            trialName = savedInstanceState.getString("trialName").orEmpty()
            trialChosen = savedInstanceState.getString("trialChosen").orEmpty()
        }
        // this app's own "Tones follow the day and seasons" (eu-seam TonesPref; eumeter may set it for all)
        com.eumeter.look.EuTones.save = com.eumeter.seam.TonesPref.bind(this) { com.eumeter.look.EuTide.enabled = it }
        // this app's theme: dark unless the person chose light or the phone's (eu-look EuTheme, eu-seam ThemePref)
        com.eumeter.look.EuTheme.keptIn(com.eumeter.seam.ThemePref.get(this)) { com.eumeter.seam.ThemePref.set(this, it) }
        setContent {
            // The family's theme (docs/FAMILY_UI.md), from eu-look — dark by default (§19).
            val dark = com.eumeter.look.euDark()
            // the bars' icons follow the app's own dark or light from the first frame (eu-look EuBars)
            com.eumeter.look.EuBars(this@MainActivity, dark)
            EuFamily(dark = dark) {
                // the family's own status bar while the clock is hidden (eu-look/android EuClockBar)
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { com.eumeter.look.EuClockBar(window) { Screen() } }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("releasingId", releasingId)
        outState.putString("endingId", endingId)
        outState.putLong("endingFrom", endingFrom)
        outState.putString("trialId", trialId)
        outState.putString("trialName", trialName)
        outState.putString("trialChosen", trialChosen)
    }

    override fun onResume() {
        super.onResume()
        notifsOn = NotifService.enabled(this)
        NotifService.refreshNow(this)
        usageOn = UsageProvider.hasAccess(this)
        bluetoothOn = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        dndOn = (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).isNotificationPolicyAccessGranted
        settingsOn = Settings.System.canWrite(this)
        eumeterHere = runCatching { packageManager.getLaunchIntentForPackage(EuApps.EUMETER.androidPackage!!) }.getOrNull() != null
        // eumeter's bell in use: its one notification's channel exists, so
        // Android can ask here (once) whether euhome may post it
        val bell = Bell.settings(this)
        bellInUse = bell.keep != com.eumeter.common.NotifBell.KEEP_OFF || Bell.onlyInBell(this) || bell.always
        if (bellInUse) Bell.prepareChannel(this)
        canTell = Bell.canTell(this)
        held = runCatching { Hosted.held(this) }.getOrDefault(emptyList())
        contactsOn = People.allowed(this)
        screenOn = CallGate.held(this)
        if (contactsOn) People.forget()
        batteryFree = runCatching { getSystemService(android.os.PowerManager::class.java)?.isIgnoringBatteryOptimizations(packageName) }.getOrNull() != false
        live()
        // blocking in use: its notification's channel exists, so Android can ask here (once) whether euhome may post it
        if (block != Service.OFF || blocks.isNotEmpty()) Blocks.prepareChannel(this)
        if (clock != Service.OFF) ClockHiding.prepareChannel(this)
        // a running block's notification, in the words that are true now (App blocking switched on or off meanwhile)
        if (blocks.isNotEmpty()) Blocks.serviceChanged(this)
        runCatching { Quiet.settle(this) }
        ticker.removeCallbacks(tick); ticker.postDelayed(tick, 1_000L)
    }

    override fun onPause() {
        super.onPause()
        ticker.removeCallbacks(tick)
    }

    /**
     * What can change while the page is looked at, read again each second:
     * whether each service RUNS (not only whether its switch is on), and the
     * blocks with their time left.
     */
    private fun live() {
        now = System.currentTimeMillis()
        lock = LockService.state(this)
        block = BlockService.state(this)
        val clockWas = clock
        clock = ClockCoverService.state(this)
        // switched on or off meanwhile: its notification says what is true now
        if (clock != clockWas) runCatching { ClockHiding.notify(this) }
        clockActive = ClockHiding.active(this, now)
        clockLooked = ClockHiding.looked(this)
        clockFoundBar = ClockHiding.foundBar(this)
        clockFoundLock = ClockHiding.foundLock(this)
        clockHand = ClockHiding.hand(this)
        notifBound = NotifService.connected
        notifCount = NotifService.packages(this).size
        blocks = runCatching { Blocks.pending(this) }.getOrDefault(blocks)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        askFrom(intent)
    }

    /**
     * eumeter (or euhome's own notification) sent the person here for ONE
     * thing: the page scrolls to its section and lights it (U45). It used to
     * land at the top for "block" and "through", and throw the person
     * straight into Android's settings with no word for "service" and
     * "notifs". Android's settings are now one press away in the lit
     * section, under a line saying what will show and what to tap. Only
     * Android's own in-place question (Bluetooth) still comes up at once.
     */
    private fun askFrom(intent: Intent?) {
        val ask = intent?.getStringExtra(EXTRA_ASK)
        val key = when (ask) {
            "bluetooth", "dnd", "settings" -> "quick"
            "service" -> "lock"
            "notifs" -> "notifs"
            // eumeter's first Block apps step (docs/ROUTINES.md §8)
            "block" -> "block"
            // a Block apps step's "let through" was turned on: each grant explained, each asked only by its own button
            "through" -> "through"
            // a running block's notification (U107): the blocks at the top
            "blocks" -> "blocks"
            // "Turn everything off"
            "off" -> "off"
            // "…and in other apps (euhome)" turned on under eumeter's Hide the clock, or euhome's own notification
            "clock" -> "clock"
            else -> return
        }
        if (ask == "clock") ClockHiding.prepareChannel(this)
        if (ask == "block" || ask == "through") Blocks.prepareChannel(this)
        focusOn(key)
        if (ask == "bluetooth" && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !bluetoothRefusedForGood() &&
            checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) askBluetooth()
        // the notification's "End…"
        intent.getStringExtra(EXTRA_END)?.let { id -> Blocks.get(this, id)?.let(::askEnd) ?: chips.say("That block has already ended.") }
    }

    private fun focusOn(key: String) { focus = key; focusNonce++ }

    /**
     * End, from the page or the notification — by the block screen's rules
     * (U107): a gentle block asks first and takes the pause (EndGentleAsk); a
     * firm one goes to the block screen, where its emergency end waits.
     */
    private fun askEnd(b: AppBlocks.Block) {
        if (b.finished || b.endAt <= System.currentTimeMillis()) { chips.say("“${b.routineName}” has already ended."); return }
        if (!b.firm) { endingId = b.id; endingFrom = System.currentTimeMillis(); return }
        val ok = runCatching {
            startActivity(
                Intent(this, BlockedActivity::class.java).putExtra(BlockedActivity.EXTRA_ID, b.id)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
            )
        }.isSuccess
        if (!ok) chips.say("The block's screen didn't open. Open an app it blocks: its emergency end is on the screen that comes up.")
    }

    // ── The ways into Android's settings ──────────────────────────────────
    //
    // U46: each goes to EUHOME'S OWN ROW where this Android has such a page,
    // and only then to the general list. A press never does nothing: when
    // Android opens neither, the way by hand is said.

    private fun open(byHand: String, vararg ways: Intent) {
        for (i in ways) if (runCatching { startActivity(i) }.isSuccess) return
        chips.say("Android didn't open that page on this phone. By hand: $byHand.")
    }

    /** euhome's own page in Android's settings: its permissions, and ⋮ › Allow restricted settings. */
    private fun appInfo() = open(
        "Settings › Apps › euhome",
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")),
    )

    /** One of euhome's accessibility services: its own switch (Android 10+, where the phone's Settings has that page), else the list lit on its row. */
    private fun accessibility(service: Class<*>, entry: String) {
        val name = ComponentName(this, service).flattenToString()
        open(
            "Settings › Accessibility › $entry",
            Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS").putExtra(Intent.EXTRA_COMPONENT_NAME, name),
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                .putExtra(":settings:fragment_args_key", name)
                .putExtra(":settings:show_fragment_args", Bundle().apply { putString(":settings:fragment_args_key", name) }),
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
        )
    }

    private fun notifAccess() {
        val ways = ArrayList<Intent>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) ways += Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(this, NotifService::class.java).flattenToString())
        ways += Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        open("Settings › Notifications › Notification access › euhome", *ways.toTypedArray())
    }

    private fun usageAccess() = open(
        "Settings › Apps › Special app access › Usage access › euhome",
        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:$packageName")),
        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS),
    )

    private fun dndAccess() = open(
        "Settings › Apps › Special app access › Do not disturb access › euhome",
        Intent("android.settings.NOTIFICATION_POLICY_ACCESS_DETAIL_SETTINGS", Uri.parse("package:$packageName")),
        Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS),
    )

    /** Android's own lock-screen settings, where the always-on display is switched (it cannot be covered). */
    private fun lockScreenSettings() = open(
        "Settings › Display › Lock screen › “Always show time and info” (on some phones: Always On Display)",
        Intent("android.settings.LOCK_SCREEN_SETTINGS"),
        Intent(Settings.ACTION_DISPLAY_SETTINGS),
    )

    private fun ownNotifications() = open(
        "Settings › Apps › euhome › Notifications",
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
    )

    /**
     * Contacts, for let through. Asked once with Android's question; after a
     * no it is never asked again — the button then opens euhome's own page in
     * Android's settings, where the person may allow it themselves.
     */
    private fun askContacts() {
        val p = getSharedPreferences("asks", Context.MODE_PRIVATE)
        if (p.getBoolean("contactsAsked", false)) appInfo()
        else {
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
            if (runCatching { startActivityForResult(ask, 9) }.isSuccess) return
        }
        open("Settings › Apps › Default apps › Caller ID & spam app › euhome", Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
    }

    /** Android stops showing its Bluetooth question after it was refused twice. */
    private fun bluetoothRefusedForGood(): Boolean =
        getSharedPreferences("asks", Context.MODE_PRIVATE).getBoolean("bluetoothAsked", false) &&
            !shouldShowRequestPermissionRationale(android.Manifest.permission.BLUETOOTH_CONNECT)

    private fun askBluetooth() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        // Android stops showing its question after it was refused twice; a press then did nothing at all.
        // Asked before and refused for good: euhome's own page in Android's settings, where Nearby devices is.
        if (bluetoothRefusedForGood()) appInfo()
        else {
            getSharedPreferences("asks", Context.MODE_PRIVATE).edit().putBoolean("bluetoothAsked", true).apply()
            requestPermissions(arrayOf(android.Manifest.permission.BLUETOOTH_CONNECT), 7)
        }
    }

    private fun askWriteSettings() = open(
        "Settings › Apps › Special app access › Modify system settings › euhome",
        Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")),
        Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS),
    )

    /**
     * Android's battery optimisation list (U: "battery-optimisation guidance"). Opening the LIST needs no
     * permission; euhome never asks Android to exempt it (that request needs one, and it holds none for this).
     */
    private fun batterySettings() = open(
        "Settings › Apps › euhome › Battery (on some phones: Settings › Battery › Battery optimisation)",
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")),
    )

    /**
     * THE TEST (BlockTrial): a real block on [app] for a few seconds, through the book, the service and the
     * block screen, and [app] opened at once so the answer shows by itself. Its result is read from the
     * block's own count of stopped opens ([live] each second, and on every return).
     */
    private fun startTrial(app: Blocks.TrialApp) {
        val a = runCatching { Blocks.start(this, BlockTrial.block(app.pkg, System.currentTimeMillis())) }.getOrNull()
        val b = a?.block
        if (a?.ok != true || b == null) { chips.say("The test didn't start. Nothing was blocked."); return }
        trialId = b.id; trialName = app.name
        live()
        val launch = runCatching { packageManager.getLaunchIntentForPackage(app.pkg) }.getOrNull()
        if (launch == null || runCatching { startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isFailure)
            chips.say("${app.name} didn't open from here. Open it yourself within ${BlockTrial.SECONDS} seconds: euhome's block screen should come up instead.")
    }

    /** What "Turn everything off" would do now (OffPlan), from where each thing stands. */
    private fun offPlan(): OffPlan.Plan = OffPlan.of(block, clock, lock, notifsOn, usageOn, screenOn, contactsOn, dndOn)

    /** The act: euhome's own services switch themselves off; for the rest Android's first page opens, and the section lists what is left. */
    private fun turnEverythingOff() {
        val plan = offPlan()
        val off = ArrayList<OffPlan.Part>(); val failed = ArrayList<OffPlan.Part>()
        for (part in plan.own) {
            val ok = when (part) {
                OffPlan.Part.BLOCK -> BlockService.switchOff()
                OffPlan.Part.CLOCK -> ClockCoverService.switchOff()
                OffPlan.Part.LOCK -> LockService.switchOff()
                else -> false
            }
            (if (ok) off else failed) += part
        }
        live()
        chips.say(OffPlan.said(off, failed, plan.android))
        focusOn("off")
        (failed + plan.android).firstOrNull()?.let(::openOff)
    }

    /** Android's page where [part] is switched off. */
    private fun openOff(part: OffPlan.Part) = when (part) {
        OffPlan.Part.BLOCK -> accessibility(BlockService::class.java, "euhome · App blocking")
        OffPlan.Part.CLOCK -> accessibility(ClockCoverService::class.java, "euhome · Hide the clock")
        OffPlan.Part.LOCK -> accessibility(LockService::class.java, "euhome")
        OffPlan.Part.NOTIFS -> notifAccess()
        OffPlan.Part.USAGE -> usageAccess()
        OffPlan.Part.SCREENING -> open("Settings › Apps › Default apps › Caller ID & spam app: choose another app, or None", Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
        OffPlan.Part.CONTACTS -> appInfo()
        OffPlan.Part.DND -> dndAccess()
    }

    private fun openEumeter() {
        val launch = runCatching { packageManager.getLaunchIntentForPackage(EuApps.EUMETER.androidPackage!!) }.getOrNull()
        if (launch == null || runCatching { startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isFailure)
            chips.say("eumeter didn't open: it isn't on this phone.")
    }

    companion object {
        /** Extra naming the one thing to show: "bluetooth" | "dnd" | "settings" | "service" | "notifs" | "block" | "through" | "blocks" | "clock". */
        const val EXTRA_ASK = "com.eumeter.euhome.ASK"
        /** With "blocks": the id of the block whose End was pressed on its notification. */
        const val EXTRA_END = "com.eumeter.euhome.END"
    }

    @Composable
    private fun Screen() {
        // THE FAMILY'S ORGANISED PAGE (F4; eu-look EuSettings, HomePages): the
        // first page says what runs and where each thing stands, then a few
        // groups under one search, each its own page with the sections that
        // stood in the single column. Clear of the status bar and the bottom
        // buttons: Android draws apps edge to edge now.
        val pages = com.eumeter.look.rememberEuSettingsState()
        // HOME AND SETTINGS, as in every family app (Jim, 2026-12-20: "euhome no setting and top bar like other
        // apps"): home says what is on and what needs the person; the gear leads to the settings. A row of home
        // opens its place in the settings, and Back from there is home again, not the settings' front page.
        var settings by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
        val atHome = !settings && pages.open == null
        androidx.activity.compose.BackHandler(enabled = !atHome) { if (!pages.back()) settings = false }
        // A LINK OR A STATUS ROW ASKED FOR ONE SECTION (U45): its group's page opens at it, and it is lit for a moment
        LaunchedEffect(focusNonce) {
            val key = focus ?: return@LaunchedEffect
            focus = null
            val (group, label) = HomePages.place(key)
            if (group == null) { while (pages.back()) Unit; settings = false } else pages.go(group, label)
        }
        val through = BlockWords.throughMissing(contactsOn, screenOn, dndOn, notifsOn)
        val notifs = BlockWords.service(notifsOn, notifBound, BlockService.processAgeMs())
        val canThrough = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
        val running: @Composable () -> Unit = {
                    // RUNNING NOW (U107): it was one line far down the page, with no End
                    if (blocks.isNotEmpty()) Sect("blocks") {
                        EuSection(if (blocks.size == 1) "Running now" else "Running now (${blocks.size})")
                        for (b in blocks) { Gap(8); BlockCard(b, through) }
                    }
        }
        val content: Map<String, @Composable () -> Unit> = mapOf(
            HomePages.HOME to {
                    Sect("lock") {
                        EuSection("Screen lock, power menu, notification shade")
                        Gap(8)
                        Stand(BlockWords.mark(lock), BlockWords.stateLine(lock, "euhome"))
                        Gap(8)
                        Open(lock != Service.OFF, "Accessibility settings", "Turn on…") { accessibility(LockService::class.java, "euhome") }
                        if (lock == Service.OFF) {
                            Hint(
                                "Android opens euhome's own switch, or its Accessibility list. In the list pick “euhome” (not “euhome · App blocking”, " +
                                    "the separate switch for blocks), switch it on, and confirm Android's warning.",
                            )
                            Restricted()
                        }
                        if (lock == Service.RUNNING) Row {
                            // tried and refused is said: the buttons used to do nothing when the service had stopped
                            TextButton(onClick = { if (!LockService.lock()) chips.say("The screen didn't lock: euhome's service isn't answering. Switch “euhome” off and on under Accessibility.") }, contentPadding = PaddingValues(0.dp)) { EuLabel("Lock now") }
                            Spacer(Modifier.width(24.dp))
                            TextButton(onClick = { if (!LockService.power()) chips.say("The power menu didn't open: euhome's service isn't answering. Switch “euhome” off and on under Accessibility.") }, contentPadding = PaddingValues(0.dp)) { EuLabel("Power menu") }
                        }
                        About(
                            "Lets eumeter lock the screen, open the power menu and pull down notifications from its home screen. " +
                                "It reads nothing on screen and does nothing else.",
                        )
                    }
                    // QUICK-SETTINGS SWITCHES (Jim, 2026-11-07): the few Android
                    // lets any app flip, each behind its own grant.
                    Sect("quick") {
                        EuSection("Quick-settings switches")
                        Gap(8)
                        Grant(
                            "Brightness slider", "Modify system settings", settingsOn,
                            "Android opens “Modify system settings” for euhome: switch “Allow modifying system settings” on.",
                        ) { askWriteSettings() }
                        Gap(8)
                        Grant(
                            "Do not disturb", "Do not disturb access", dndOn,
                            "Android opens euhome's row under Do not disturb access, or the list: pick “euhome” and switch it on.",
                        ) { dndAccess() }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            Gap(8)
                            Grant(
                                "Bluetooth", "Nearby devices", bluetoothOn,
                                "Android asks for “Nearby devices”: choose Allow. After two refusals it stops asking; the button then opens euhome's App info, where it is Permissions › Nearby devices.",
                            ) { askBluetooth() }
                        }
                        InEumeter("The switches themselves are tiles on eumeter's home: add one there, under Quick settings among its new widgets.")
                        About(
                            "Lets a tap on eumeter's quick-settings tiles switch the few things Android lets an app switch. " +
                                "Wi-Fi, mobile data, airplane mode, location, hotspot, battery saver and NFC have no such switch for any app; " +
                                "eumeter opens the phone's own sheet for those.",
                        )
                    }
                    // OTHER APPS' WIDGETS (WidgetProvider): nothing to switch on, but a person
                    // looking for "where do widgets come from" finds the answer here
                    Sect("widgets") {
                        EuSection("Other apps' widgets")
                        Gap(8)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            Stand(Mark.OFF, if (held.isEmpty()) "Nothing to switch on. None held yet." else "Nothing to switch on. Held for eumeter's home:")
                            // WHAT IT HOLDS, each with Release: one a removed tile left behind stays bound
                            // otherwise. Releasing is what eumeter asks when a tile goes; a tile still
                            // there shows that its widget is gone.
                            for (w in held) Row(Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(if (w.widget.isBlank()) w.app else "${w.app} · ${w.widget}", style = MaterialTheme.typography.bodyMedium)
                                    if (w.onShow) Text("On eumeter's home now", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                TextButton(onClick = { releasingId = w.id }) { EuLabel("Release") }
                            }
                            InEumeter("A widget is added on eumeter's home, among its new widgets; Android asks once per app whether euhome may show its widgets.")
                            About("Widgets from other apps (music playing, a calendar) on eumeter's home are held here, so eumeter itself holds no widget access.")
                        } else Stand(Mark.OFF, "Widgets from other apps on eumeter's home need Android 11 or newer.")
                    }
                    Gap(56)
            },
            HomePages.NOTIFS to {
                    // NOTIFICATION DOTS (presence only) AND EUMETER'S BELL (Bell.kt):
                    // what the bell keeps is read only once it is turned on in eumeter.
                    Sect("notifs") {
                        EuSection("Notification dots and eumeter's bell")
                        Gap(8)
                        // WHAT IT SEES, so a missing dot can be placed: the listener
                        // bound or not, and how many apps it counts right now.
                        Stand(
                            BlockWords.mark(notifs),
                            when (notifs) {
                                Service.RUNNING -> "On and listening. " + if (notifCount == 1) "1 app has a notification right now." else "$notifCount apps have a notification right now."
                                Service.STARTING -> "On. Android is still connecting the listener…"
                                Service.STALLED -> "Allowed, but Android has not connected the listener, so no dot or bell entry is being made. " +
                                    "Switch “euhome” off and on under Notification access."
                                Service.OFF -> "Off. Allow “euhome” under Notification access."
                            },
                        )
                        Gap(8)
                        Open(notifsOn, "Notification access settings", "Allow…") { notifAccess() }
                        if (!notifsOn) {
                            Hint("Android opens euhome's row under Notification access, or the list: pick “euhome”. Switch “Allow notification access” on and confirm.")
                            Restricted()
                        }
                        // the one notification euhome posts: what came while notifications showed only in the bell
                        if (bellInUse && !canTell) {
                            Gap(8)
                            Grant(
                                "Saying what came while notifications were held in the bell", "its notifications", false,
                                "Android opens euhome's own notification settings: switch “All euhome notifications” on.",
                            ) { ownNotifications() }
                        }
                        // U109: every switch of the bell is eumeter's; say where
                        InEumeter("The bell is switched on, and set up, in eumeter › Settings › Notifications.")
                        About(
                            "Lets eumeter show a quiet dot on an app's tile while that app has a notification. " +
                                "Only which apps have one is kept — unless you turn eumeter's bell on (eumeter › Settings › Notifications): " +
                                "then euhome also keeps what it says, two weeks at most, on this phone only, and takes notifications down while they are held in the bell.",
                        )
                    }
                    // PHONE USE: Android's own log of screen time and app use,
                    // handed to eumeter as data when its Phone use switch is on.
                    Sect("usage") {
                        EuSection("Phone use")
                        Gap(8)
                        Stand(if (usageOn) Mark.ON else Mark.OFF, if (usageOn) "On." else "Off. Allow “euhome” under Usage access.")
                        Gap(8)
                        Open(usageOn, "Usage access settings", "Allow…") { usageAccess() }
                        if (!usageOn) {
                            Hint("Android opens euhome's row under Usage access, or the list: pick “euhome”. Switch “Permit usage access” on.")
                            if (Build.VERSION.SDK_INT >= 35) Restricted()
                        }
                        About(
                            "Lets eumeter record what Android already logs — every screen-on stretch, every unlock, " +
                                "every stretch an app was open — as entries in your own record. euhome reads the log and keeps nothing.",
                        )
                    }
                    Gap(56)
            },
            HomePages.BLOCKING to {
                    // what runs is at the top of this page too: the App blocking section says so
                    running()
                    // APP BLOCKING (docs/ROUTINES.md §8): eumeter's routines' Block
                    // apps steps, kept here; a separate switch from the lock's.
                    Sect("block") {
                        EuSection("App blocking")
                        Gap(8)
                        Stand(BlockWords.mark(block), BlockWords.stateLine(block, "euhome · App blocking"))
                        Gap(8)
                        Open(block != Service.OFF, "Accessibility settings", "Turn on…") { accessibility(BlockService::class.java, "euhome · App blocking") }
                        if (block == Service.OFF) {
                            Hint(
                                "Android opens the switch for “euhome · App blocking”, or its Accessibility list. In the list pick “euhome · App blocking” " +
                                    "(not plain “euhome”, which is the lock), switch it on, and confirm Android's warning.",
                            )
                            Restricted()
                        }
                        // a block's notification is where it shows outside this page; refused, that is said here
                        if ((block != Service.OFF || blocks.isNotEmpty()) && !canTell) {
                            Gap(8)
                            Grant(
                                "Showing a running block in the shade", "its notifications", false,
                                "Android opens euhome's own notification settings: switch “All euhome notifications” on.",
                            ) { ownNotifications() }
                        }
                        // IS IT STILL THERE LATER: Android's battery optimisation, said as it stands, and the way to its list
                        Gap(12)
                        Stand(if (batteryFree) Mark.ON else Mark.OFF, BatteryWords.line(batteryFree))
                        TextButton(onClick = { batterySettings() }, contentPadding = PaddingValues(0.dp)) { EuLabel("Battery optimisation settings") }
                        if (!batteryFree) Hint(BatteryWords.HINT)
                        // DOES IT WORK: a short real block on one app (BlockTrial); only once blocking is switched on
                        if (block != Service.OFF) {
                            LaunchedEffect(Unit) {
                                if (trialApps == null) {
                                    val (apps, sample) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                                        runCatching { Blocks.trialApps(applicationContext) }.getOrDefault(emptyList<Blocks.TrialApp>() to null)
                                    }
                                    trialSample = sample; trialApps = apps
                                }
                            }
                            val app = trialApps?.firstOrNull { it.pkg == trialChosen } ?: trialSample
                            val trial = trialId?.let { id -> remember(id, now) { Blocks.get(this@MainActivity, id) } }
                            val running = trial != null && !trial.finished && now < trial.endAt
                            Gap(12)
                            if (app != null) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    FilledTonalButton(enabled = !running, onClick = { trialAsk = true }) { EuLabel("Test blocking…") }
                                    Spacer(Modifier.width(12.dp))
                                    TextButton(enabled = !running, onClick = { trialPick = true }) { EuLabel("On ${app.name}") }
                                }
                                Hint("Blocks ${app.name} for ${BlockTrial.SECONDS} seconds and opens it, so you see whether euhome's block screen comes up. It ends by itself. Tap the app's name to test on another.")
                            } else if (trialApps != null) Hint("No app on this phone can be blocked for a test: only essentials and the family's own apps are installed.")
                            if (trial != null) SelectionContainer {
                                val outcome = BlockTrial.outcome(trial.attempts, trial.endAt, now)
                                Text(
                                    BlockTrial.line(trialName, trial.attempts, trial.endAt, now, block),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = when (outcome) {
                                        BlockTrial.Outcome.WORKED -> MaterialTheme.colorScheme.primary
                                        BlockTrial.Outcome.WAITING -> MaterialTheme.colorScheme.onSurface
                                        BlockTrial.Outcome.FAILED -> MaterialTheme.colorScheme.error
                                    },
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                            }
                            if (trialAsk && app != null) com.eumeter.look.EuConfirm(
                                title = "Test blocking on ${app.name}?",
                                confirm = "Test",
                                text = "euhome blocks ${app.name} for ${BlockTrial.SECONDS} seconds and opens it. If blocking works, euhome's block screen comes up instead of ${app.name}; " +
                                    "“Back to euhome” on it brings you here, where the result is said. If ${app.name} simply opens, come back here to read why. " +
                                    "The test ends by itself, blocks nothing else, and isn't written to eumeter's record.",
                                onConfirm = { trialAsk = false; startTrial(app) },
                                onDismiss = { trialAsk = false },
                            )
                            if (trialPick) TrialPick(trialApps.orEmpty(), app?.pkg, onPick = { trialChosen = it.pkg; trialPick = false }, onDismiss = { trialPick = false })
                        }
                        // U109: nothing here makes a block; say where one is made
                        InEumeter("Blocks are made in eumeter › Settings › Routines: add a “Block apps” step to a routine. What runs shows at the top of this page.", button = true)
                        About(
                            "Lets a routine in eumeter keep chosen apps closed for a while — everything but the essentials, or a list you choose. " +
                                "euhome is told only which app comes to the front, and acts only while a block runs. " +
                                "Calls, emergency calls, texts, alarms, eumeter, eutime, the home screen and Android's Settings always open — " +
                                "so you can always switch this off there, even during a firm block.",
                        )
                    }
                    // LET THROUGH (docs/ROUTINES.md §8.6): only for a block whose step
                    // says so; each grant here, explained, asked by its own button.
                    Sect("through") {
                        EuSection("Let people through a block")
                        Gap(8)
                        if (canThrough) {
                            Grant(
                                "Knowing who calls or writes, and your groups", "Contacts", contactsOn,
                                "Android asks in its own words: choose Allow. After a no it doesn't ask again; the button then opens euhome's App info, where it is Permissions › Contacts.",
                            ) { askContacts() }
                            Text(
                                "Read on this phone only. eumeter gets the names of your groups and people to choose from — never a number.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Gap(8)
                            Grant(
                                "Silencing calls from everyone else", "Caller ID & spam (call screening)", screenOn,
                                "Android asks whether euhome should screen calls: choose euhome. If it doesn't ask, Default apps opens: Caller ID & spam app › euhome.",
                            ) { askScreening() }
                            Text(
                                "A call that isn't let through still shows on screen to answer, and is in missed calls; it just doesn't ring. " +
                                    "If another app screens your calls now, this takes its place.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Gap(8)
                            Grant(
                                "Keeping the phone quiet meanwhile", "Do not disturb access", dndOn,
                                "Android opens euhome's row under Do not disturb access, or the list: pick “euhome” and switch it on.",
                            ) { dndAccess() }
                            Gap(8)
                            State(notifsOn, "Messages — notification access allowed (under Notifications and phone use).", "Messages — allow notification access under Notifications and phone use.")
                            if (!notifsOn) TextButton(onClick = { focusOn("notifs") }, contentPadding = PaddingValues(0.dp)) { EuLabel("Show notification access") }
                        } else Text(
                            "Letting people through a block needs Android 10 or newer.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        InEumeter("Who gets through is chosen on the routine's “Block apps” step in eumeter (Calls and messages).")
                        About(
                            "When a routine's block lets chosen people through, their calls ring and their messages sound as usual, " +
                                "and everyone else's wait quietly until the block ends — then one notification says what came, and eumeter's bell has them. " +
                                "Alarms always ring. A second call from the same number within 15 minutes rings too. " +
                                "Nothing here is used unless a block asks for it.",
                        )
                    }
                    Gap(56)
            },
            HomePages.CLOCK to {
                    // HIDE THE CLOCK IN OTHER APPS (docs/ROUTINES.md §11.4; Jim, 2026-11-22):
                    // a third, separate switch, asked for only when eumeter's "…and in other
                    // apps (euhome)" is turned on. Said plainly: what the access is, and what
                    // euhome does with it.
                    Sect("clock") {
                        EuSection("Hide the clock in other apps")
                        Gap(8)
                        Stand(BlockWords.mark(clock), BlockWords.stateLine(clock, "euhome · Hide the clock"))
                        if (clock == Service.OFF) {
                            Gap(4)
                            Text(
                                "For one thing only: while a routine or room in eumeter hides the clock “and in other apps”, euhome covers the clock in Android's status bar, with the notification icons beside it, and the clock on the lock screen. " +
                                    "Battery and signal stay. Android's warning will say this access can see what is on screen; that is true of the access. " +
                                    "euhome uses it only to ask Android's own system bar where its clock is, reads no text and no app's content, and does nothing while no clock is hidden. " +
                                    "Everything else in euhome and eumeter works without it; without it the clock is hidden on eumeter's own screens only.",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        Gap(8)
                        Open(clock != Service.OFF, "Accessibility settings", "Turn on…") { accessibility(ClockCoverService::class.java, "euhome · Hide the clock") }
                        if (clock == Service.OFF) {
                            Hint(
                                "Android opens the switch for “euhome · Hide the clock”, or its Accessibility list. In the list pick “euhome · Hide the clock” " +
                                    "(not plain “euhome”, the lock, nor “euhome · App blocking”), switch it on, and confirm Android's warning.",
                            )
                            Restricted()
                        } else Hint("To switch it off again: Accessibility settings, “euhome · Hide the clock”, off. The clock then stays hidden on eumeter's own screens only.")
                        if (clockActive && BlockWords.working(clock)) {
                            Gap(8)
                            Text("The clock is covered now.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                            TextButton(onClick = { ClockHiding.showAgain(this@MainActivity); live() }, contentPadding = PaddingValues(0.dp)) { EuLabel("Show the clock") }
                        }
                        if (clock != Service.OFF) ClockCover.foundLine(clockLooked, clockFoundBar, clockFoundLock)?.let { Hint(it) }
                        // BY HAND, only on a phone whose system bar has not named its status-bar clock
                        if (clock != Service.OFF && clockLooked && !clockFoundBar) {
                            Gap(4)
                            Text("Where the status bar's clock is on this phone", style = MaterialTheme.typography.bodyMedium)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                for (side in ClockCover.Side.entries) {
                                    if (side == clockHand.side) FilledTonalButton(onClick = { }) { EuLabel(side.word) }
                                    else TextButton(onClick = { ClockHiding.setHand(this@MainActivity, clockHand.copy(side = side)); live() }) { EuLabel(side.word) }
                                    Spacer(Modifier.width(4.dp))
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(onClick = { ClockHiding.setHand(this@MainActivity, clockHand.narrower()); live() }, contentPadding = PaddingValues(0.dp)) { EuLabel("Narrower") }
                                Spacer(Modifier.width(24.dp))
                                TextButton(onClick = { ClockHiding.setHand(this@MainActivity, clockHand.wider()); live() }, contentPadding = PaddingValues(0.dp)) { EuLabel("Wider") }
                            }
                            Row(Modifier.fillMaxWidth().clickable { ClockHiding.setHand(this@MainActivity, clockHand.copy(icons = !clockHand.icons)); live() }, verticalAlignment = Alignment.CenterVertically) {
                                Text("\u2026and the icons beside it", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                com.eumeter.look.EuSwitch(checked = clockHand.icons, onCheckedChange = { ClockHiding.setHand(this@MainActivity, clockHand.copy(icons = it)); live() })
                            }
                            Hint("The cover moves at once while a clock is hidden: set it with another app open, until it sits over the clock and clear of battery and signal.")
                        }
                        Gap(8)
                        Text(
                            "The always-on display (the time on a dark, sleeping screen) can't be covered by any app. To keep the time off it, switch it off in Android's settings.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(onClick = { lockScreenSettings() }, contentPadding = PaddingValues(0.dp)) { EuLabel("Lock screen settings") }
                        if (clock != Service.OFF && !canTell) {
                            Gap(8)
                            Grant(
                                "“Show the clock” in the shade while a cover is up", "its notifications", false,
                                "Android opens euhome's own notification settings: switch “All euhome notifications” on.",
                            ) { ownNotifications() }
                        }
                        InEumeter("Switched on per routine or room in eumeter: “Hide the clock”, then “…and in other apps (euhome)”. To bring the clock back early: “Show the clock” here, on euhome's notification, or in the gear on eumeter's home.")
                        About(
                            "While eumeter hides the clock “and in other apps”, euhome draws a plain patch over the clock in Android's status bar and the notification icons beside it, " +
                                "in the header of the pulled-down shade and on the lock screen, wherever this phone says where that clock is. Touches go through it.\n\n" +
                                "The access: Android only lets an accessibility service draw over its status bar, and such a service is able to look at what is on screen; Android's warning says so. " +
                                "What euhome does with it: while a clock is hidden it is told that the windows on screen changed or the shade scrolled, never what is in them, " +
                                "and looks only in Android's own system bar, never an app, for the views named as its clock, a notification's time, its notification icons and its status icons (the last so the patch stays off them); it reads their names and places, not what they show. " +
                                "While no clock is hidden it asks Android for nothing. It keeps nothing, and euhome has no internet access.\n\n" +
                                "What it can't cover: the always-on display; a notification's time where this phone gives it no name (eumeter's “Hold notifications in the bell” takes those down instead); " +
                                "a clock an app draws itself, such as a clock widget; and the blink between the screen changing and the patch following. " +
                                "The patch is black or white with the phone's dark mode: it can't take the bar's exact colour without reading the screen, which euhome does not do.",
                        )
                    }
                    Gap(56)
            },
            HomePages.OFF to {
                    // ONE ACT FOR EVERYTHING THAT WATCHES OR BLOCKS (OffPlan). It asks first and names each part;
                    // what only Android's settings can switch off is listed as that, each with its own way there.
                    Sect("off") {
                        EuSection("Turn everything off")
                        Gap(8)
                        val plan = offPlan()
                        when {
                            plan.nothingOn -> Stand(Mark.OFF, "Nothing is on: euhome watches nothing and blocks nothing.")
                            blocks.isNotEmpty() -> Stand(Mark.OFF, OffPlan.BLOCK_RUNNING)
                            else -> {
                                Text("Switches off, in one act, everything euhome does that watches or blocks. It asks first, and names each thing.", style = MaterialTheme.typography.bodyMedium)
                                Gap(8)
                                FilledTonalButton(onClick = { offAsk = true }) { EuLabel("Turn everything off…") }
                            }
                        }
                        // WHAT ONLY ANDROID CAN SWITCH OFF, while any of it is on: said as that, each one press from its page
                        if (plan.android.isNotEmpty()) {
                            Gap(8)
                            Text("Still on, and only Android's settings can switch these off:", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            for (part in plan.android) Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                SelectionContainer(Modifier.weight(1f)) {
                                    Column {
                                        Text(part.label, style = MaterialTheme.typography.bodyMedium)
                                        Text(part.where, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                TextButton(onClick = { openOff(part) }) { EuLabel("Open") }
                            }
                        }
                    }
                    Gap(56)
            },
            HomePages.LOOK to {
                    // EUMETER'S ROOMS: a room's "notifications only in the bell" is carried
                    // out here (Bell.kt) — no switch: the room's own is the consent.
                    Sect("look") {
                        EuSection("Appearance")
                        com.eumeter.look.EuThemeRow(device = "phone")
                        com.eumeter.look.EuTonesRow()
                    }
                    Gap(56)
            },
        )
        val groups = HomePages.groups.map { g ->
            com.eumeter.look.EuSettingsGroup(g.id, g.title, g.about, groupIcon(g.id), g.items, content = content.getValue(g.id))
        }
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (atHome) Column(Modifier.fillMaxSize()) {
                    com.eumeter.look.EuTopBar("euhome", onBack = null) {
                        com.eumeter.look.EuGearMenu(onOpenSettings = { settings = true }) {
                            Choice("Theme", com.eumeter.look.EuThemeChoice.entries.map { it.label("phone") },
                                com.eumeter.look.EuThemeChoice.entries.indexOf(com.eumeter.look.EuTheme.choice)) { com.eumeter.look.EuTheme.set(com.eumeter.look.EuThemeChoice.entries[it]) }
                            Divider()
                            Action("Turn everything off\u2026") { focusOn("off") }
                        }
                    }
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp)) {
                        running()
                    // WHERE EACH THING STANDS (U47): the first screen answers "what is on, what needs me"
                    Sect("status") {
                        Text(
                            if (eumeterHere) "What euhome does for eumeter, and where each stands. Everything is off until you switch it on; " +
                                "eumeter asks for each the first time you use what needs it, so nothing has to be set up beforehand."
                            else "eumeter isn't on this phone. euhome is a helper for eumeter, the family's home screen and tracker: " +
                                "it holds the Android accesses eumeter's home uses, so eumeter itself holds none. Without eumeter nothing here does anything, and there is nothing to set up.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Gap(8)
                        StatusRow("Lock, power menu, shade", BlockWords.mark(lock), key = "lock")
                        StatusRow("Notification dots and bell", BlockWords.mark(notifs), key = "notifs")
                        StatusRow("Phone use", if (usageOn) Mark.ON else Mark.OFF, key = "usage")
                        StatusRow(
                            "App blocking",
                            // a block that nothing enforces needs the person, whether the switch is off or stalled
                            if (blocks.isNotEmpty() && !BlockWords.working(block)) Mark.ATTENTION else BlockWords.mark(block),
                            key = "block",
                        )
                        StatusRow(
                            "Letting people through a block",
                            when {
                                !canThrough -> Mark.OFF
                                through.isEmpty() -> Mark.ON
                                blocks.any { it.through != null } -> Mark.ATTENTION
                                else -> Mark.OFF
                            },
                            key = "through",
                            word = when {
                                !canThrough -> "Needs Android 10"
                                through.isEmpty() || through.size == 4 || blocks.any { it.through != null } -> null
                                else -> "${4 - through.size} of 4 allowed"
                            },
                        )
                        StatusRow(
                            "Hiding the clock in other apps",
                            BlockWords.mark(clock),
                            key = "clock",
                            word = if (clockActive && BlockWords.working(clock)) "Covering now" else null,
                        )
                        val quick = listOfNotNull(settingsOn, dndOn, bluetoothOn.takeIf { Build.VERSION.SDK_INT >= Build.VERSION_CODES.S })
                        StatusRow(
                            "Quick-settings switches",
                            if (quick.all { it }) Mark.ON else Mark.OFF,
                            key = "quick",
                            word = if (quick.all { it } || quick.none { it }) null else "${quick.count { it }} of ${quick.size} allowed",
                        )
                        StatusRow(
                            "Other apps' widgets",
                            if (held.isNotEmpty()) Mark.ON else Mark.OFF,
                            key = "widgets",
                            word = when {
                                Build.VERSION.SDK_INT < Build.VERSION_CODES.R -> "Needs Android 11"
                                held.isEmpty() -> "Nothing to switch on"
                                else -> "${held.size} held"
                            },
                        )
                        About(
                            "eumeter keeps working and nothing in your record is lost. What stops: locking the screen, the power menu and the shade from eumeter's home; " +
                                "notification dots and the bell (what the bell kept on this phone goes with euhome); phone-use entries; " +
                                "app blocks — a running block ends at once, and finished blocks eumeter has not collected yet are lost; " +
                                "the cover over the clock in other apps; " +
                                "letting people through a block; the quick-settings switches; other apps' widgets on eumeter's home. " +
                                "Android takes back every access euhome was given.",
                            title = "If you uninstall euhome",
                        )
                    }
                        // room for the words at the foot (EuChipHost) over the last row
                        Gap(56)
                    }
                } else com.eumeter.look.EuSettingsPages(
                    groups, pages, onBack = { while (pages.back()) Unit; settings = false },
                    foot = { Gap(56) },
                )
                // WHAT DIDN'T HAPPEN (F1), where the person is looking; long enough to read a sentence
                EuChipHost(chips, Modifier.align(Alignment.BottomCenter).padding(16.dp), lifeMs = 12_000)
            }
        }
        held.firstOrNull { it.id == releasingId }?.let { w ->
            com.eumeter.look.EuConfirm(
                title = "Release ${w.app}'s widget?",
                confirm = "Release",
                text = "euhome lets go of it. If a tile on eumeter's home still shows it, the tile says the widget is gone; " +
                    "remove the tile, or add the widget again from eumeter's home.",
                onConfirm = {
                    runCatching { Hosted.release(this@MainActivity, w.id) }
                    releasingId = 0
                    held = runCatching { Hosted.held(this@MainActivity) }.getOrDefault(emptyList())
                    // still listed after the ask: it was not let go, and that is said
                    if (held.any { it.id == w.id }) chips.say("${w.app}'s widget wasn't released: Android still holds it for euhome.")
                },
                onDismiss = { releasingId = 0 },
            )
        }
        if (offAsk) com.eumeter.look.EuConfirm(
            title = "Turn everything off?",
            confirm = "Turn off",
            text = OffPlan.ask(offPlan()),
            onConfirm = { offAsk = false; turnEverythingOff() },
            onDismiss = { offAsk = false },
        )
        blocks.firstOrNull { it.id == endingId }?.let { b ->
            EndGentleAsk(
                b, pauseFrom = endingFrom,
                onEnd = {
                    endingId = null
                    val a = runCatching { Blocks.stop(this@MainActivity, b.id) }.getOrNull()
                    live()
                    chips.say(if (a?.ok == true) "“${b.routineName}” ended." else "That didn't end “${b.routineName}”. It still runs until ${Blocks.endWord(this@MainActivity, b.endAt)}.")
                },
                onDismiss = { endingId = null },
            )
        }
    }

    // ── The page's parts ──────────────────────────────────────────────────

    /**
     * One section: a place a link, a status row or the search lands on (eu-look EuSettingAnchor, named by the
     * section's own words: HomePages), scrolled to and lit for a moment when one arrives (U45).
     */
    @Composable
    private fun Sect(key: String, content: @Composable ColumnScope.() -> Unit) {
        com.eumeter.look.EuSettingAnchor(HomePages.label(key)) {
            Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), content = content)
        }
    }

    /** A group's icon on the first page: Material's core set, and two drawn here (euhome carries no icon library). */
    private fun groupIcon(id: String): androidx.compose.ui.graphics.vector.ImageVector = when (id) {
        HomePages.HOME -> Icons.Outlined.Home
        HomePages.NOTIFS -> Icons.Outlined.Notifications
        HomePages.BLOCKING -> Icons.Outlined.Lock
        HomePages.CLOCK -> PageGlyphs.Clock
        HomePages.OFF -> Icons.Outlined.Close
        else -> PageGlyphs.Look
    }

    private object PageGlyphs {
        private fun glyph(name: String, path: String) = androidx.compose.ui.graphics.vector.ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
            androidx.compose.ui.graphics.vector.addPathNodes(path),
            fill = androidx.compose.ui.graphics.SolidColor(Color.Black),
            pathFillType = androidx.compose.ui.graphics.PathFillType.EvenOdd,
        ).build()
        /** A clock face: a ring and two hands. */
        val Clock by lazy { glyph("Clock", "M12,2a10,10 0,1 0,0 20a10,10 0,1 0,0 -20zM12,4a8,8 0,1 1,0 16a8,8 0,1 1,0 -16zM11,7h2v4.6l3.2,1.9l-1,1.7l-4.2,-2.5z") }
        /** Look: a disc, half light and half dark (as euview's settings draw it). */
        val Look by lazy { glyph("Look", "M12,2a10,10 0,1 0,0 20a10,10 0,1 0,0 -20zM12,4a8,8 0,0 1,0 16z") }
    }

    @Composable
    private fun Gap(dp: Int) = Spacer(Modifier.height(dp.dp))

    /**
     * The app a test of blocking runs on: the apps that can be blocked, as the phone lists them, narrowed by
     * typing. The list scrolls inside the dialog; the one in use is in the accent.
     */
    @Composable
    private fun TrialPick(apps: List<Blocks.TrialApp>, current: String?, onPick: (Blocks.TrialApp) -> Unit, onDismiss: () -> Unit) {
        var find by rememberSaveable { mutableStateOf("") }
        val shown = remember(apps, find) { if (find.isBlank()) apps else apps.filter { it.name.contains(find.trim(), ignoreCase = true) } }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Test blocking on") },
            text = {
                Column {
                    com.eumeter.look.EuOutlinedTextField(value = find, onValueChange = { find = it }, singleLine = true, placeholder = { Text("Find an app") }, modifier = Modifier.fillMaxWidth())
                    Gap(8)
                    androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().height(280.dp)) {
                        items(shown.size, key = { shown[it].pkg }) { i ->
                            val a = shown[i]
                            Text(
                                a.name, style = MaterialTheme.typography.bodyLarge,
                                color = if (a.pkg == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.fillMaxWidth().clickable { onPick(a) }.padding(vertical = 10.dp),
                            )
                        }
                    }
                    if (shown.isEmpty()) Text("No app by that name can be blocked for a test.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
        )
    }

    /** A capability and where it stands; a tap goes to its section. */
    @Composable
    private fun StatusRow(label: String, mark: Mark, key: String, word: String? = null) {
        Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = "Show $label") { focusOn(key) }.padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            Text(
                word ?: mark.word,
                style = MaterialTheme.typography.labelLarge,
                color = when (mark) {
                    Mark.ON -> MaterialTheme.colorScheme.primary
                    Mark.ATTENTION -> MaterialTheme.colorScheme.error
                    Mark.OFF -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1, softWrap = false,
            )
            Icon(EuIcons.Into, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    /**
     * A RUNNING BLOCK (U107): what it does and until when, the time left,
     * whether it is really being kept (U44) and really letting people
     * through, what it has done so far, and its End — by the block screen's
     * rules ([askEnd]).
     */
    @Composable
    private fun BlockCard(b: AppBlocks.Block, throughMissing: List<String>) {
        val until = Blocks.endWord(this@MainActivity, b.endAt)
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Text(AppBlocks.line(b, until), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                Text(
                    b.routineName + (if (b.firm) " · firm · " else " · gentle · ") +
                        if (now < b.startAt) (if (Blocks.clockHidden(this@MainActivity)) "not started yet" else "starts at ${Blocks.hhmm(b.startAt)}") else BlockWords.left(b.endAt - now),
                    style = MaterialTheme.typography.bodyMedium,
                )
                BlockWords.doneSoFar(b)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                BlockWords.unenforced(block, b.routineName, until)?.let { (title, _) ->
                    Gap(6)
                    Text(
                        "$title. Nothing keeps its apps closed until it is " + (if (block == Service.OFF) "switched on." else "switched off and on again."),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
                    )
                    TextButton(onClick = { focusOn("block") }, contentPadding = PaddingValues(0.dp)) { EuLabel("Show App blocking") }
                }
                if (b.through != null) BlockWords.throughLine(throughMissing)?.let { line ->
                    Gap(6)
                    Text(line, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = { focusOn("through") }, contentPadding = PaddingValues(0.dp)) { EuLabel("Show what to allow") }
                }
                Gap(4)
                if (b.firm) {
                    Text(
                        "Firm: it ends ${Blocks.atEnd(until)}. Only an emergency end stops it sooner, after a wait of " +
                            (if (b.emergencyWaitS >= 60) "${b.emergencyWaitS / 60} min" else "${b.emergencyWaitS} s") + ".",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = { askEnd(b) }, contentPadding = PaddingValues(0.dp)) { EuLabel("Emergency end…", color = MaterialTheme.colorScheme.error) }
                } else TextButton(onClick = { askEnd(b) }, contentPadding = PaddingValues(0.dp)) { EuLabel("End this block…") }
            }
        }
    }

    /** Where a thing stands, in the colour of its mark: the accent while it works, the error colour when it needs the person, plain while off. */
    @Composable
    private fun Stand(mark: Mark, text: String) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = when (mark) {
                Mark.ON -> MaterialTheme.colorScheme.primary
                Mark.ATTENTION -> MaterialTheme.colorScheme.error
                Mark.OFF -> MaterialTheme.colorScheme.onSurface
            },
        )
    }

    /** Where an access stands: in the accent while it is on, plain text while it is not. */
    @Composable
    private fun State(granted: Boolean, onText: String, offText: String) = Stand(if (granted) Mark.ON else Mark.OFF, if (granted) onText else offText)

    /** The way to Android's own switch: the page's main button while the
     *  access is still to give, a plain text action once it stands. */
    @Composable
    private fun Open(granted: Boolean, settingsLabel: String, askLabel: String, ask: () -> Unit) {
        if (granted) TextButton(onClick = ask, contentPadding = PaddingValues(0.dp)) { EuLabel(settingsLabel) }
        else FilledTonalButton(onClick = ask) { EuLabel(askLabel) }
    }

    /** One sentence before leaving for Android's settings: what will show, and what to tap (U45, U46). */
    @Composable
    private fun Hint(text: String) {
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
    }

    @Composable
    private fun Grant(title: String, grant: String, granted: Boolean, hint: String, ask: () -> Unit) {
        State(granted, "$title — allowed.", "$title — allow “euhome” under $grant.")
        Spacer(Modifier.height(4.dp))
        Open(granted, "Settings", "Allow…", ask)
        if (!granted) Hint(hint)
    }

    /**
     * A fold: its title and a labelled arrow; a tap opens the words under
     * it. The long explanations live here (U47: the page opened on a wall of
     * prose), one tap away and never gone. Stays as it was left when the phone is turned.
     */
    @Composable
    private fun About(text: String, title: String = "What it does, and what it reads", extra: @Composable () -> Unit = {}) {
        var open by rememberSaveable { mutableStateOf(false) }
        Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = if (open) "Close" else "Read") { open = !open }.padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title, style = MaterialTheme.typography.labelLarge,
                color = if (open) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Icon(
                if (open) EuIcons.Previous else EuIcons.Next, contentDescription = if (open) "Collapse" else "Expand",
                tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp),
            )
        }
        if (open) {
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            extra()
        }
    }

    /**
     * ANDROID 13+ HOLDS THESE SWITCHES BACK for an app that didn't come from
     * an app store ("Restricted setting"), and says little about how to pass
     * it (U46). Folded: only someone who met the grey switch needs it.
     */
    @Composable
    private fun Restricted() {
        if (Build.VERSION.SDK_INT < 33) return
        About(
            "Android 13 and newer hold this switch back for an app that didn't come from an app store. " +
                "After Android has shown you “Restricted setting” once: open euhome's App info, tap ⋮ at the top right, then “Allow restricted settings”, " +
                "and confirm with your screen lock. Come back here and press the button again; the switch now works.",
            title = "Greyed out, or “Restricted setting”?",
        ) {
            TextButton(onClick = { appInfo() }, contentPadding = PaddingValues(0.dp)) { EuLabel("Open euhome's App info") }
        }
    }

    /** U109: what is only done in eumeter, said where the person would look for it here — with the way over, when eumeter is on this phone. */
    @Composable
    private fun InEumeter(text: String, button: Boolean = false) {
        Text(
            if (eumeterHere) text else "$text (eumeter isn't on this phone.)",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
        if (button && eumeterHere) TextButton(onClick = { openEumeter() }, contentPadding = PaddingValues(0.dp)) { EuLabel("Open eumeter") }
    }
}
