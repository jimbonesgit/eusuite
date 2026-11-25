package com.eumeter.app.ui.screens.settings

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.eumeter.app.EumeterBackupAgent
import com.eumeter.app.data.launcher.Euhome
import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.family.CaptureActivity
import com.eumeter.app.family.TrayBellModel
import com.eumeter.common.EuApps
import com.eumeter.common.HouseRules
import com.eumeter.common.NotifBell
import com.eumeter.seam.EuSeam
import com.eumeter.seam.EuSwitches
import com.eumeter.ui.tracked.TrackedControl
import com.eumeter.ui.tracked.TrackedGroup
import com.eumeter.ui.tracked.TrackedPage
import com.eumeter.ui.tracked.TrackedRow
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import javax.inject.Inject

/**
 * "WHAT IS RECORDED" ON THE PHONE (docs/TRACKED.md): the rows of the shared
 * page (ui-core `TrackedPage`), each read from, and wired to, the setting
 * that already governs it. Nothing here is a setting of its own.
 *
 *  - eumeter's own switches are turned through the very calls Settings uses.
 *  - Another app's switch is turned through the family door when that app
 *    offers its switches (eu-seam `EuSwitches`); until it does, the row says
 *    how it stands when that can be read (the app's `hello` lists `use` only
 *    while "Let eumeter record these" is on; Android's own lists say which
 *    accesses are granted) and opens the app.
 *  - A row for an app that isn't installed isn't there.
 */
@HiltViewModel
class TrackedViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsDataStore,
    private val phoneUseImport: com.eumeter.app.domain.usecase.PhoneUseImportUseCase,
    private val roomDao: com.eumeter.app.data.local.dao.RoomDao,
) : ViewModel() {

    /** Rooms whose rule was on when the page first read them: their rows stay while the page is open, so a switch turned off can be turned back. */
    private val roomsShown = HashSet<String>()

    /** Set by the screen: eumeter's Settings (the bell's choice lives there). */
    var openSettings: () -> Unit = {}

    /** Every row as it stands now. Blocking (seam calls, the store): called off the main thread by the page. */
    fun load(): List<TrackedRow> = runBlocking { rows() }

    private fun installed(app: EuApps.App) = EuSeam.installed(context, app)

    private fun open(app: EuApps.App) {
        val pkg = app.androidPackage ?: return
        runCatching {
            context.packageManager.getLaunchIntentForPackage(pkg)?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }

    /** Has Android's notification access been granted to [app]? (world-readable setting, as Euhome.notifAccessOn reads it) */
    private fun notifAccess(app: EuApps.App): Boolean = runCatching {
        val list = android.provider.Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: ""
        list.split(':').any { it.startsWith(app.androidPackage + "/", ignoreCase = true) }
    }.getOrDefault(false)

    private fun onOff(on: Boolean?) = when (on) { true -> "On"; false -> "Off"; null -> null }

    private suspend fun rows(): List<TrackedRow> {
        val out = ArrayList<TrackedRow>()
        // one hello and one switches list per installed app, per read
        val hello = HashMap<String, EuSeam.Hello?>()
        val switches = HashMap<String, List<com.eumeter.common.FamilySwitches.State>?>()
        fun offers(app: EuApps.App): List<String>? = hello.getOrPut(app.name) { EuSeam.hello(context, app) }?.offers
        fun statesOf(app: EuApps.App): List<com.eumeter.common.FamilySwitches.State>? = switches.getOrPut(app.name) {
            if (offers(app)?.contains(com.eumeter.common.FamilySwitches.OP_LIST) == true) EuSwitches.states(context, app) else null
        }
        fun switchesOf(app: EuApps.App): Map<String, Boolean>? = statesOf(app)?.associate { it.id to it.on }

        /**
         * A row whose switch is [app]'s own: the real switch when the app
         * offers it over the door ([switchId]), else how it stands ([read],
         * null = can't be read from here) and the way into the app.
         */
        fun theirs(id: String, group: TrackedGroup, app: EuApps.App, name: String, line: String, switchId: String, read: Boolean? = null) {
            out += TrackedRow(
                id, group, name, line,
                com.eumeter.ui.tracked.Tracked.theirs(switchesOf(app)?.get(switchId), read, { on -> EuSwitches.set(context, app, switchId, on) }, "Open ${app.name}") { open(app) },
            )
        }
        fun stated(id: String, group: TrackedGroup, app: EuApps.App, name: String, line: String, state: String?) {
            out += TrackedRow(id, group, name, line, TrackedControl.Elsewhere(state, "Open ${app.name}") { open(app) })
        }

        val euhome = installed(EuApps.EUHOME)
        val eumaps = installed(EuApps.EUMAPS)
        val euweather = installed(EuApps.EUWEATHER)
        val eumessages = installed(EuApps.EUMESSAGES)
        val eutime = installed(EuApps.EUTIME)
        val eusync = installed(EuApps.EUSYNC)
        val rooms = runCatching { roomDao.getAllRoomsForBackup() }.getOrDefault(emptyList()).filter { it.deletedAt == null && !it.isArchived }

        // ── Where you are ────────────────────────────────────────────────
        if (eumaps) {
            theirs("eumaps.record", TrackedGroup.WHERE, EuApps.EUMAPS, "Where you go",
                "eumaps · a line as you move, kept on this phone only. In eumaps: Settings › Where I go.", "location_record")
            theirs("eumaps.places", TrackedGroup.WHERE, EuApps.EUMAPS, "Arriving at and leaving saved places",
                "eumaps tells eumeter · the place's name and the moment, never coordinates, and only for a routine that asks. In eumaps: Settings › Saved places for eumeter's routines.", "routine_places")
        }
        if (euweather) {
            theirs("euweather.here", TrackedGroup.WHERE, EuApps.EUWEATHER, "“Here” follows this phone",
                "euweather · the phone's rough place (about 1 km) while the app is open, for the forecast. In euweather: Places.", "here_follows")
            theirs("euweather.background", TrackedGroup.WHERE, EuApps.EUWEATHER, "Rough place while euweather is closed",
                "euweather · moves “Here” in the background, for weather history. In euweather: Settings › Weather history.", "history_follow")
        }

        // ── Phone and app use ────────────────────────────────────────────
        val phoneUse = settings.phoneUseEnabled.first()
        out += TrackedRow(
            "eumeter.phoneUse", TrackedGroup.USE, "Phone use",
            "eumeter, read through euhome · screen-on stretches, unlocks and each app's time, kept in your record (phone-use/).",
            TrackedControl.Switch(phoneUse) { on -> runBlocking { setPhoneUse(on) } },
            trouble = when {
                !phoneUse -> null
                !euhome -> "Needs euhome, the small separate app that holds this access; it isn't installed."
                !phoneUseImport.hasAccess() -> "Waiting for usage access: allow euhome in Android's “Usage access” list."
                else -> null
            },
        )
        for (room in rooms) {
            val key = "window:" + room.uid
            if (HouseRules.of(room.config).sessionWindow) roomsShown += key
            if (key in roomsShown) out += TrackedRow(
                "room." + key, TrackedGroup.USE, "Phone use shown in ${room.name}'s sessions",
                "eumeter · a session of this room shows what the phone did during it; nothing is written into the room.",
                TrackedControl.Switch(HouseRules.of(room.config).sessionWindow) { on -> runBlocking { setRoomRule(room.uid) { it.copy(sessionWindow = on) } } },
            )
        }
        if (euhome) stated("euhome.blocks", TrackedGroup.USE, EuApps.EUHOME, "App blocks",
            "euhome · one row for each block a routine of yours started, taken into your record. Its access is granted in Android's Accessibility list.",
            onOff(Euhome.blockingOn(context)))

        // ── Messages and notifications ───────────────────────────────────
        if (euhome) {
            val bell = TrayBellModel.settings(context)
            out += TrackedRow(
                "eumeter.bell.hold", TrackedGroup.MESSAGES, "Hold notifications in the bell",
                "eumeter's switch, euhome listens · every notification is held on this phone, two weeks at most.",
                TrackedControl.Switch(bell.always) { on -> TrayBellModel.setSettings(context, TrayBellModel.settings(context).copy(always = on)) },
            )
            out += TrackedRow(
                "eumeter.bell.keep", TrackedGroup.MESSAGES, "A copy of what arrives, kept in the bell",
                "eumeter's choice, euhome listens · kept on this phone, two weeks at most. In Settings › Notifications.",
                TrackedControl.Elsewhere(
                    when (bell.keep) { NotifBell.KEEP_ALL -> "Every notification"; NotifBell.KEEP_MESSAGES -> "Only conversations"; else -> "None" },
                    "Settings",
                ) { openSettings() },
            )
            for (room in rooms) {
                val key = "bell:" + room.uid
                if (HouseRules.of(room.config).onlyInBell) roomsShown += key
                if (key in roomsShown) out += TrackedRow(
                    "room." + key, TrackedGroup.MESSAGES, "Hold notifications during ${room.name}'s sessions",
                    "the room's own rule · held in the bell while a session of it runs on this phone.",
                    TrackedControl.Switch(HouseRules.of(room.config).onlyInBell) { on -> runBlocking { setRoomRule(room.uid) { it.copy(onlyInBell = on) } } },
                )
            }
            stated("euhome.dots", TrackedGroup.MESSAGES, EuApps.EUHOME, "Which apps have a notification",
                "euhome · only which apps, never what they say, for the dots on app tiles. Granted in Android's Notification access list.",
                onOff(Euhome.notifAccessOn(context)))
        }
        if (eumessages) {
            stated("eumessages.inbox", TrackedGroup.MESSAGES, EuApps.EUMESSAGES, "Chats and texts in eumessages",
                "eumessages · read from notifications into its own store on this phone. Granted in Android's Notification access list.",
                onOff(notifAccess(EuApps.EUMESSAGES)))
            theirs("eumessages.use", TrackedGroup.MESSAGES, EuApps.EUMESSAGES, "When messages arrive",
                "eumessages hands eumeter · the time and the app of each arrival, never who or what; kept in your record (messages-use/). In eumessages: Settings › Mirror.",
                "use", read = offers(EuApps.EUMESSAGES)?.contains("use"))
        }

        // ── Weather ──────────────────────────────────────────────────────
        if (euweather) {
            theirs("euweather.keep", TrackedGroup.WEATHER, EuApps.EUWEATHER, "The weather you lived through",
                "euweather · each hour gone by where you were, no coordinates, kept in euweather on this phone. In euweather: Settings › Weather history.", "history_keep")
            theirs("euweather.use", TrackedGroup.WEATHER, EuApps.EUWEATHER, "Weather history in your record",
                "euweather hands eumeter · the same hours as metrics; kept in your record (weather-use/). Needs the history above.",
                "history_offer", read = offers(EuApps.EUWEATHER)?.contains("use"))
        }

        // ── Time ─────────────────────────────────────────────────────────
        if (eutime) theirs("eutime.use", TrackedGroup.TIME, EuApps.EUTIME, "Stopwatch runs, laps and timers",
            "eutime hands eumeter · one row for each, with its name; kept in your record (clock-use/). In eutime: Data.",
            "use", read = offers(EuApps.EUTIME)?.contains("use"))

        // apps the person let add to eumeter without asking: each under the kind of thing it adds
        for (key in CaptureActivity.Consent.allowed(context).keys) {
            val entries = key.endsWith(CaptureActivity.Consent.ENTRIES)
            val app = EuApps.byName(key.removeSuffix(CaptureActivity.Consent.ENTRIES))
            if (app != null && !installed(app)) continue
            out += TrackedRow(
                "capture.$key",
                when (app) { EuApps.EUMESSAGES -> TrackedGroup.MESSAGES; EuApps.EUTIME -> TrackedGroup.TIME; else -> TrackedGroup.USE },
                "${app?.name ?: key} adds ${if (entries) "entries" else "reminders"} without asking",
                "eumeter · you allowed this once. Turned off, eumeter asks again next time.",
                TrackedControl.Switch(true) { on -> if (!on) CaptureActivity.Consent.revoke(context, key) },
            )
        }

        // ── Files ────────────────────────────────────────────────────────
        if (installed(EuApps.EUFILES)) stated("eufiles.inventory", TrackedGroup.FILES, EuApps.EUFILES, "Lists of your linked folders",
            "eufiles · names, sizes and dates, written into your record (eufiles/inventory/) once you connect eumeter's folder there, so your other devices can see them.", null)
        if (installed(EuApps.EUVIEW)) theirs("euview.recents", TrackedGroup.FILES, EuApps.EUVIEW, "Files you opened",
            "euview · kept on this phone only. In euview: Settings › Remember recent files.", "keep_recents")

        // ── Sync and backups ─────────────────────────────────────────────
        val backupPrefs = context.getSharedPreferences(EumeterBackupAgent.PREFS, Context.MODE_PRIVATE)
        out += TrackedRow(
            "eumeter.androidBackup", TrackedGroup.SYNC, "Include in Android backup",
            "eumeter · lets Android copy your record into your Google account's device backup.",
            TrackedControl.Switch(backupPrefs.getBoolean(EumeterBackupAgent.KEY_CLOUD_OK, false)) { on ->
                backupPrefs.edit().putBoolean(EumeterBackupAgent.KEY_CLOUD_OK, on).putBoolean(EumeterBackupAgent.KEY_ASKED, true).apply()
            },
        )
        if (eusync) {
            stated("eusync.record", TrackedGroup.SYNC, EuApps.EUSYNC, "Your record, carried by eusync",
                "eusync · your record's folder and shared rooms, to the Drive or server you chose there.",
                offers(EuApps.EUSYNC)?.let { if ("carrier" in it) "On" else "Off" })
            // only once it answers: an older eusync has no such row
            if (switchesOf(EuApps.EUSYNC)?.containsKey("runs") == true) theirs("eusync.runs", TrackedGroup.SYNC, EuApps.EUSYNC, "eusync runs on its own",
                "eusync · carries what changed by itself. Off, nothing runs on its own; Quick sync and Full check still work. In eusync: Settings › Runs on its own.", "runs")
            if (euweather) theirs("euweather.carry", TrackedGroup.SYNC, EuApps.EUWEATHER, "Saved weather places, carried by eusync",
                "euweather · your saved places (never “Here”), to your other devices. In euweather: Settings › Your other devices.",
                "carry", read = offers(EuApps.EUWEATHER)?.contains("carryList"))
        }
        if (installed(EuApps.EUSAFE)) eusafeRows(out, statesOf(EuApps.EUSAFE), phone = true, { id, on -> EuSwitches.set(context, EuApps.EUSAFE, id, on) }) { open(EuApps.EUSAFE) }

        // ── What leaves this device ──────────────────────────────────────
        out += TrackedRow("eumeter.leaves", TrackedGroup.LEAVES, "From eumeter itself: nothing",
            "eumeter has no internet access. Your record leaves this phone only through eusync, or Android's backup when that is on.",
            TrackedControl.Elsewhere(null))
        if (euweather) stated("euweather.leaves", TrackedGroup.LEAVES, EuApps.EUWEATHER, "Your rough place, to the weather service",
            "euweather · a place's coordinates rounded to about 1 km go to Open-Meteo for each forecast; no account. Map, radar and satellite pictures come from OpenFreeMap, RainViewer and NASA.", null)
        if (eumaps) stated("eumaps.leaves", TrackedGroup.LEAVES, EuApps.EUMAPS, "Map areas and searches, to map servers",
            "eumaps · the area you look at (OpenFreeMap) and what you search for there (OpenStreetMap servers). Routes, transit and place names only go to servers you agreed to in its settings.", null)
        if (eumessages) stated("eumessages.leaves", TrackedGroup.LEAVES, EuApps.EUMESSAGES, "Messages you send and receive",
            "eumessages · through the services themselves once you link them there (Signal, your carrier for texts), and to your computer over Bluetooth if you linked one.", null)
        if (installed(EuApps.EUMAIL)) stated("eumail.leaves", TrackedGroup.LEAVES, EuApps.EUMAIL, "Mail", "eumail · to and from your own mail providers.", null)
        if (installed(EuApps.EUBROWSER)) stated("eubrowser.leaves", TrackedGroup.LEAVES, EuApps.EUBROWSER, "Browsing", "eubrowser · the sites you visit.", null)
        return out
    }

    private fun eusafeRows(out: MutableList<TrackedRow>, states: List<com.eumeter.common.FamilySwitches.State>?, phone: Boolean,
                           set: (String, Boolean) -> Unit, open: () -> Unit) {
        out += com.eumeter.ui.tracked.TrackedShared.eusafe(states?.map { com.eumeter.ui.tracked.Tracked.Named(it.id, it.on, it.name ?: it.id) }, phone, set, open)
    }

    /** Settings › Phone use, the same steps: keep the switch, bring the stretches in, and lead to euhome when its access is missing. */
    private suspend fun setPhoneUse(on: Boolean) {
        settings.setPhoneUseEnabled(on)
        if (on) {
            if (!phoneUseImport.hasAccess()) Euhome.open(context)
            viewModelScope.launch { runCatching { phoneUseImport.run(force = true) } }
        }
    }

    /** One rule of a room, through the room's one update path (as Settings › Routines writes a room's calls). */
    private suspend fun setRoomRule(roomUid: String, change: (HouseRules) -> HouseRules) {
        val room = roomDao.getAllRoomsForBackup().firstOrNull { it.uid == roomUid && it.deletedAt == null } ?: return
        val rules = HouseRules.of(room.config)
        val next = change(rules)
        if (next != rules) roomDao.updateRoom(room.copy(config = HouseRules.into(room.config, next)))
    }
}

/** Settings › What is recorded. */
@Composable
fun TrackedScreen(onBack: () -> Unit, onOpenSettings: () -> Unit, viewModel: TrackedViewModel = hiltViewModel()) {
    viewModel.openSettings = onOpenSettings
    // read again whenever eumeter comes back to the front: a switch may have been turned in another app
    var resumes by remember { mutableIntStateOf(0) }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) resumes++ }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    TrackedPage(
        load = viewModel::load, onPhone = true, onBack = onBack,
        modifier = Modifier.statusBarsPadding().navigationBarsPadding(), refresh = resumes,
    )
}
