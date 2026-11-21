package com.eumeter.app

import androidx.compose.material.icons.outlined.Edit
import androidx.compose.ui.text.style.TextOverflow
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.eumeter.app.data.local.SettingsDataStore
import com.eumeter.app.data.time.AlarmEngine
import com.eumeter.app.domain.usecase.BackupUseCase
import com.eumeter.app.ui.EntryUndoViewModel
import com.eumeter.app.ui.UndoChip
import com.eumeter.app.ui.components.pulse.PulseOverlay
import com.eumeter.app.ui.navigation.EumeterNavHost
import com.eumeter.app.ui.navigation.Screen
import com.eumeter.app.ui.theme.EumeterTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.roundToInt

@AndroidEntryPoint
open class MainActivity : ComponentActivity() {

    /** True for [WorkTaskActivity] — the Recents-visible task that holds
     *  whatever was opened from the home grid while eumeter is home. */
    protected open val isWorkTask: Boolean get() = false

    @Inject lateinit var settings: SettingsDataStore
    @Inject lateinit var backupRunner: com.eumeter.app.domain.usecase.BackupRunner
    @Inject lateinit var syncCheck: com.eumeter.app.domain.usecase.SyncCheckUseCase
    @Inject lateinit var alarmEngine: AlarmEngine
    @Inject lateinit var reminderEngine: com.eumeter.app.data.time.ReminderEngine
    @Inject lateinit var leaveRoom: com.eumeter.app.domain.usecase.LeaveRoomUseCase
    @Inject lateinit var repairDoors: com.eumeter.app.domain.usecase.RepairMissingDoorsUseCase
    @Inject lateinit var purgeWriter: com.eumeter.app.domain.usecase.PurgeWriterUseCase
    @Inject lateinit var quickPush: com.eumeter.app.domain.usecase.QuickPushUseCase
    @Inject lateinit var eusyncRevival:
        com.eumeter.app.domain.usecase.EusyncRevivalUseCase
    @Inject lateinit var roomDaoForEusync: com.eumeter.app.data.local.dao.RoomDao
    @Inject lateinit var metricDaoForLinks: com.eumeter.app.data.local.dao.MetricDao
    @Inject lateinit var familyDeletes: com.eumeter.app.family.FamilyDeletes

    /** A family app's ask to delete one of eumeter's things, awaiting the person's answer. */
    private val pendingDeleteAsk = MutableStateFlow<com.eumeter.ui.files.core.FamilyDeleteAsk.Ask?>(null)
    @Inject lateinit var familyRecordOps: com.eumeter.app.family.FamilyRecordOps
    /** eufiles' record navigator asked something (rename, move, archive, delete…): eumeter's own confirmation, pending. */
    private val pendingRecordAsk = MutableStateFlow<com.eumeter.app.family.FamilyRecordOps.Plan?>(null)
    @Inject lateinit var sharedRoomSyncForEusync:
        com.eumeter.app.domain.usecase.SharedRoomSyncUseCase

    /**
     * Survey deep link (home-screen widget → questionnaire). The extra arrives
     * either with the launching intent or via onNewIntent (launchMode is
     * singleTop); EumeterRoot observes this flow, navigates to the survey entry
     * screen, and clears it so rotation doesn't re-navigate.
     */
    private val pendingSurveyId = MutableStateFlow<Long?>(null)

    /** A widget's note / to-do cell, and its reminder cell: the same doors
     *  a tap on the home panel opens (Jim, 2026-09-30) — a route to
     *  navigate to once the root is up, consumed the way the survey's is. */
    private val pendingRoute = MutableStateFlow<String?>(null)

    /** eusync asked us to run the move-record flow (it can't touch our
     *  storage setting itself) — land on Settings with the move auto-started
     *  so the transition is one continuous guided path from either app. */
    private val pendingOpenMove = MutableStateFlow(false)

    private fun readSurveyExtra(intent: Intent?) {
        // euhome's "N came while you were in Work": the bell's drop-down opens
        if (intent?.getBooleanExtra(com.eumeter.app.family.TrayBellModel.EXTRA_OPEN_BELL, false) == true) {
            intent.removeExtra(com.eumeter.app.family.TrayBellModel.EXTRA_OPEN_BELL)
            com.eumeter.app.family.TrayBellModel.openRequest.value = true
        }
        intent?.getLongExtra(EXTRA_OPEN_SURVEY_ID, -1L)?.takeIf { it > 0 }?.let {
            pendingSurveyId.value = it
        }
        intent?.getLongExtra(EXTRA_OPEN_NOTE_METRIC_ID, -1L)?.takeIf { it > 0 }?.let {
            intent.removeExtra(EXTRA_OPEN_NOTE_METRIC_ID)
            pendingRoute.value = com.eumeter.app.ui.navigation.Screen.NoteEditor.route(it)
        }
        intent?.getStringExtra(WorkTask.EXTRA_ROUTE)?.takeIf { it.isNotBlank() }?.let {
            intent.removeExtra(WorkTask.EXTRA_ROUTE)
            pendingRoute.value = it
        }
        intent?.getLongExtra(EXTRA_OPEN_REMINDERS_METRIC_ID, -1L)?.takeIf { it > 0 }?.let {
            intent.removeExtra(EXTRA_OPEN_REMINDERS_METRIC_ID)
            pendingRoute.value = com.eumeter.app.ui.navigation.Screen.ReminderManager.route(it)
        }
        // A ROUTINE'S ASK (its notification, or opened directly by the
        // routine engine): straight to the input. Only from eumeter's own
        // intents — this activity is exported.
        intent?.getStringExtra(EXTRA_ROUTINE_ROUTE)?.takeIf { it.isNotBlank() }?.let { route ->
            val notif = intent.getIntExtra(EXTRA_ROUTINE_NOTIFICATION, 0)
            intent.removeExtra(EXTRA_ROUTINE_ROUTE)
            intent.removeExtra(EXTRA_ROUTINE_NOTIFICATION)
            if (OwnIntents.isOwn(this, intent)) {
                if (notif != 0) com.eumeter.app.data.routine.cancelRoutineAsk(this, notif)
                pendingRoute.value = route
            }
        }
        // RESPONSES WRITE TO THE RECORD: honoured only from eumeter's own
        // notifications (OwnIntents) — this activity is exported, and any app
        // could otherwise log an alarm's or a reminder's response.
        if (!OwnIntents.isOwn(this, intent)) {
            intent?.removeExtra(EXTRA_RESPOND_ALARM_METRIC_ID)
            intent?.removeExtra(EXTRA_RESPOND_REMINDER_UID)
            intent?.removeExtra(EXTRA_REMINDER_LINK)
        }
        // Alarm notification tap: the tap IS the response — log it immediately
        // (latency = ring → this moment) and land on home as usual.
        intent?.getLongExtra(EXTRA_RESPOND_ALARM_METRIC_ID, -1L)?.takeIf { it > 0 }?.let { metricId ->
            intent.removeExtra(EXTRA_RESPOND_ALARM_METRIC_ID)
            lifecycleScope.launch(Dispatchers.IO) { alarmEngine.respond(metricId) }
        }
        // Reminder notification tap: same rule — the tap is the response.
        intent?.getStringExtra(EXTRA_RESPOND_REMINDER_UID)?.takeIf { it.isNotBlank() }?.let { uid ->
            intent.removeExtra(EXTRA_RESPOND_REMINDER_UID)
            lifecycleScope.launch(Dispatchers.IO) { reminderEngine.respond(uid) }
            // A reminder that carries a family link ("answer Anna"): the tap opens
            // that too — in the app it names; absent app, nothing more happens.
            intent.getStringExtra(EXTRA_REMINDER_LINK)?.let { com.eumeter.common.EuLink.parse(it) }?.let { link ->
                intent.removeExtra(EXTRA_REMINDER_LINK)
                if (link.app == com.eumeter.common.EuApps.EUMETER.name) intent.setData(android.net.Uri.parse(link.format())).setAction(Intent.ACTION_VIEW)
                else com.eumeter.seam.EuSeam.open(this, link)
            }
        }
        // eusync companion taps (explicit intent, no network anywhere):
        // restore a shared room's door, or leave the room entirely.
        // Honoured ONLY when they came through EusyncEntryActivity (guarded
        // by SYNC_SEAM); this activity is exported as the launcher entry,
        // so anything else naming it with these extras is dropped.
        if (!EusyncEntryActivity.isGenuine(intent)) {
            EusyncEntryActivity.KEYS.forEach { intent?.removeExtra(it) }
        }
        intent?.removeExtra(EusyncEntryActivity.EXTRA_TOKEN)
        intent?.getStringExtra("eusync_add_door_room_uid")?.takeIf { it.isNotBlank() }?.let { uid ->
            intent.removeExtra("eusync_add_door_room_uid")
            lifecycleScope.launch(Dispatchers.IO) {
                roomDaoForEusync.getAllRoomsForBackup()
                    .firstOrNull { it.uid == uid && it.deletedAt == null }
                    ?.let { runCatching { repairDoors(listOf(it.id)) } }
            }
        }
        intent?.getStringExtra("eusync_leave_room_uid")?.takeIf { it.isNotBlank() }?.let { uid ->
            intent.removeExtra("eusync_leave_room_uid")
            lifecycleScope.launch(Dispatchers.IO) { runCatching { leaveRoom.byUid(uid) } }
        }
        // STOP SHARING (not leaving): the room becomes a private room of
        // yours again — the shared mark goes, everything recorded stays.
        // By uid when eusync has a mirror to read it from, else by name.
        intent?.getStringExtra("eusync_unshare_room_uid")?.takeIf { it.isNotBlank() }?.let { uid ->
            intent.removeExtra("eusync_unshare_room_uid")
            lifecycleScope.launch(Dispatchers.IO) { runCatching { unshareRoomByUid(uid) } }
        }
        intent?.getStringExtra("eusync_unshare_room_name")?.takeIf { it.isNotBlank() }?.let { nm ->
            intent.removeExtra("eusync_unshare_room_name")
            lifecycleScope.launch(Dispatchers.IO) {
                runCatching {
                    roomDaoForEusync.getAllRoomsForBackup()
                        .firstOrNull { it.deletedAt == null && it.name.equals(nm, true) }
                        ?.let { unshareRoomByUid(it.uid) }
                }
            }
        }
        // PURGE A WRITER (recovery, not tidying): remove everything one
        // device ever wrote. Tombstones, so the removal travels to every
        // other device the way an ordinary deletion does. eusync confirms
        // before sending this; eumeter simply carries it out.
        intent?.getStringExtra("eusync_purge_writer_id")?.takeIf { it.isNotBlank() }?.let { wid ->
            intent.removeExtra("eusync_purge_writer_id")
            lifecycleScope.launch(Dispatchers.IO) {
                val affected = runCatching { purgeWriter.purge(wid) }.getOrDefault(emptyMap())
                val total = affected.values.sum()
                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(
                        this@MainActivity,
                        if (total == 0) "Nothing from that device was in the record."
                        else "Removed $total ${if (total == 1) "entry" else "entries"} " +
                            "written by that device.",
                        android.widget.Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
        intent?.getStringExtra("eumeter_start_move")?.takeIf { it.isNotBlank() }?.let {
            intent.removeExtra("eumeter_start_move")
            pendingOpenMove.value = true
        }
        // AN ASK TO DELETE one of eumeter's things (eufiles,
        // docs/EUFILES_RECORD_OPS.md): checked BEFORE the open path below, so
        // a do=delete link never just opens. Any app could send this link;
        // eumeter's own confirmation always comes first, and nothing is
        // deleted without the person's yes.
        val familyLink = com.eumeter.common.EuLink.parse(intent?.takeIf { it.action == Intent.ACTION_VIEW }?.dataString)
        // eufiles' RECORD NAVIGATOR (docs/EUFILES_RECORD_OPS.md §5): eu://eumeter/ask/<op>?items=…
        // — never an open; found, worded and confirmed here before anything changes.
        val recordRequest = com.eumeter.ui.files.core.RecordAsk.request(familyLink)
        if (recordRequest != null) {
            intent?.data = null
            lifecycleScope.launch(Dispatchers.IO) {
                val plan = runCatching { familyRecordOps.find(recordRequest) }.getOrNull()
                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    if (plan != null) pendingRecordAsk.value = plan
                    else android.widget.Toast.makeText(
                        this@MainActivity,
                        "eumeter can't do that here \u2014 what was named may already be gone, or be in another record.",
                        android.widget.Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
        val deleteRequest = com.eumeter.ui.files.core.FamilyDeleteAsk.request(familyLink)
        if (deleteRequest != null) {
            intent?.data = null
            lifecycleScope.launch(Dispatchers.IO) {
                val ask = runCatching { familyDeletes.find(deleteRequest) }.getOrNull()
                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    if (ask != null) pendingDeleteAsk.value = ask
                    else android.widget.Toast.makeText(
                        this@MainActivity,
                        "eumeter has no ${deleteRequest.kind.name.lowercase()} like that here \u2014 it may already be gone.",
                        android.widget.Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
        // A FAMILY LINK to something of eumeter's (eu://eumeter/note/<uid>,
        // …/metric/<uid>): from a LINK tile, a note's link, another family
        // app. By uid, so a link made on one device opens on every other.
        familyLink
            ?.takeIf { deleteRequest == null && recordRequest == null }
            ?.takeIf { it.app == com.eumeter.common.EuApps.EUMETER.name && it.id.isNotBlank() }
            ?.let { link ->
                intent?.data = null
                lifecycleScope.launch(Dispatchers.IO) {
                    val m = runCatching { metricDaoForLinks.getAllLiveSuspend() }.getOrDefault(emptyList())
                        .firstOrNull { it.uid == link.id } ?: return@launch
                    val noteLike = m.inputType.equals("NOTE", true) || m.inputType.equals("TODO", true)
                    pendingRoute.value = when {
                        // eumeter's OWN EDITOR for it (euclock's "Edit in eumeter": the quick-alarm
                        // editor, the timer's and the reminder's, with every option eumeter has)
                        link.params["do"] == "edit" && !noteLike -> com.eumeter.app.ui.navigation.Screen.MetricDetail.route(m.id)
                        link.params["do"] == "reminders" && m.inputType.equals("REMINDER", true) ->
                            com.eumeter.app.ui.navigation.Screen.ReminderManager.route(m.id)
                        link.kind == "note" || noteLike -> com.eumeter.app.ui.navigation.Screen.NoteEditor.route(m.id)
                        else -> com.eumeter.app.ui.navigation.Screen.MetricData.route(m.id)
                    }
                }
            }
    }

    /** Drops the shared mark for one of this user's own rooms: the room
     *  folder stops being a shared surface and the room is private again.
     *  Deliberately NOT the inverse of the personal-record opt-in — sharing
     *  revoked it, and putting room content back into personal data is the
     *  user's own explicit choice in room settings, never an automatic
     *  consequence of un-sharing. */
    private suspend fun unshareRoomByUid(uid: String) {
        sharedRoomSyncForEusync.setShared(uid, false)
        roomDaoForEusync.getAllRoomsForBackup()
            .firstOrNull { it.uid == uid && it.deletedAt == null }
            ?.let { room ->
                val cfg = runCatching {
                    org.json.JSONObject(room.config.ifBlank { "{}" })
                }.getOrDefault(org.json.JSONObject())
                cfg.remove("sharedLive")
                roomDaoForEusync.updateRoom(room.copy(config = cfg.toString()))
            }
        backupRunner.start("unshare-room")
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readSurveyExtra(intent)
        // THE HOME KEY while eumeter is the home screen: Android re-delivers
        // the HOME intent to the launcher. Coming BACK to eumeter (from an
        // app opened off the home, or a screen inside eumeter) lands where
        // you were, like Back (Jim, 2026-10-31: "bring you back to general
        // view where you were at before"). Only a press while the home is
        // already in front goes on to the main page, as launchers do.
        if (intent.hasCategory(Intent.CATEGORY_HOME)) {
            val alreadyInFront = lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
            if (alreadyInFront) com.eumeter.app.ui.screens.home.HomeNudge.goHome.value = System.currentTimeMillis()
            // …except while a session runs: then Home is back IN its room,
            // wherever the person had wandered (HomeViewModel.homeToSessionRoom)
            else com.eumeter.app.ui.screens.home.HomeNudge.cameBack.tryEmit(System.currentTimeMillis())
            pendingHome.value = System.currentTimeMillis()
        }
    }

    /** The Home key: EumeterRoot pops back to the home screen on it. */
    private val pendingHome = MutableStateFlow(0L)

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
        if (savedInstanceState == null) readSurveyExtra(intent)
        // Let Compose own all window insets (incl. IME) so imePadding() works
        // correctly with adjustNothing in the manifest.
        WindowCompat.setDecorFitsSystemWindows(window, false)

        // Full-screen alarm intent: surface the app over the lock screen so the
        // ringing panel is right there. Responding stays an explicit act.
        if (intent?.getBooleanExtra(EXTRA_ALARM_RINGING, false) == true) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }

        // Timers and alarms notify on completion — ask once on 13+.
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            registerForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
            ) { }.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }

        // Trigger backup on fresh app opens when the schedule asks for it
        // ("on_open", or "sync" — the multi-device mode, where opening the
        // app should first PULL what other devices wrote).
        // savedInstanceState != null means the activity is being recreated
        // (e.g. rotation) — skip in that case.
        if (savedInstanceState == null) {
            // The RUNNER owns execution (process scope): rotating or leaving
            // the activity must never cancel a backup mid-run.
            lifecycleScope.launch {
                // ALWAYS, no setting. eumeter's job is to write its record
                // promptly and call eusync; WHEN syncing happens is eusync's
                // job through and through (Jim), so there is no schedule
                // here to consult — only the two moments eumeter itself
                // knows about, opening and leaving.
                run {
                    // HAS CARRYING STOPPED ALTOGETHER? Asked here because
                    // this is the one moment eumeter is certainly on screen,
                    // and Android only permits an app to launch another from
                    // the foreground. If the record has gone days written-
                    // but-not-carried, eusync has almost certainly been
                    // force-stopped — in which case broadcasts to it are
                    // being dropped and only LAUNCHING it can bring it back.
                    // It carries, then hands the screen straight back.
                    runCatching { eusyncRevival.reviveIfStalled() }
                    // PULL FIRST, and cheaply: what another device wrote
                    // since you last looked is the thing you are about to
                    // read, so it must not wait behind a full pass. Two
                    // requests against one folder — it lands in seconds.
                    quickPush.requestPull("on-open")
                    // ORDER MATTERS HERE. A full pass REBUILDS data.json
                    // from the local database, so starting it before the
                    // incoming journals have been ingested writes a
                    // snapshot from a stale database — correct in the end
                    // (the merge heals it) but it churns the whole record
                    // for nothing. The pull is a broadcast to another app,
                    // so give it a moment to land rather than racing it.
                    //
                    // And it is now OCCASIONAL: the quick exchange carries
                    // every real change, so the thorough pass is only for
                    // data.json and the readable projections.
                    kotlinx.coroutines.delay(4_000)
                    if (System.currentTimeMillis() - lastOnCloseSync > FULL_PASS_EVERY_MS) {
                        lastOnCloseSync = System.currentTimeMillis()
                        backupRunner.start("on-open")
                    }
                }
            }
        }

        // Foreground ticker (sync mode): while the app is visible, keep the
        // exchange going in BOTH DIRECTIONS every few minutes.
        //
        // The push half was missing, and that was the whole of "it doesn't
        // sync until I open eusync". Every other trigger in the app is a
        // lifecycle or navigation moment — opening, leaving, closing a note,
        // exiting a room — so a capture made while simply sitting on the home
        // grid (tap a counter, log a pulse, slide a value) had nothing to
        // carry it. It stayed in the database until the app was next closed,
        // and eusync's own periodic pass, however faithfully it ran, was
        // carrying a folder those rows had never reached.
        //
        // quickPush.request writes this device's journal and then asks eusync
        // to carry it; it is a journal append plus a couple of requests, has
        // its own 5-second floor, and returns immediately when nothing has
        // been recorded since the last one. On a quiet three minutes it costs
        // a single SQLite max() and stops there.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    kotlinx.coroutines.delay(3 * 60_000L)
                    // OUT first: what you just recorded is the thing another
                    // device is waiting on, and it is the half that was never
                    // happening. The inbound check follows and is near-free
                    // when nothing changed.
                    quickPush.request("foreground")
                    syncCheck.request("foreground")
                }
            }
        }

        // Lock enforcement runs once per process in EumeterApplication.onCreate().

        setContent {
            val isDark by settings.isDarkTheme.collectAsState(initial = true)
            val accentHex by settings.themeColorHex.collectAsState(initial = null)
            // initial=true so an already-onboarded user never sees a flash of
            // the tutorial while DataStore loads.
            val tutorialSeen by settings.tutorialSeen.collectAsState(initial = true)
            EumeterTheme(darkTheme = isDark, accentHex = accentHex) {
                com.eumeter.app.ui.ProvideTimerHost {
                EumeterRoot(
                    pendingSurveyId  = pendingSurveyId,
                    onSurveyConsumed = { pendingSurveyId.value = null },
                    pendingRoute     = pendingRoute,
                    onRouteConsumed  = { pendingRoute.value = null },
                    pendingHome      = pendingHome,
                    pendingOpenMove  = pendingOpenMove,
                    onMoveConsumed   = { pendingOpenMove.value = false },
                    showTutorial     = !tutorialSeen && !isWorkTask,
                    workTask         = isWorkTask,
                    onLeaveWorkTask  = {
                        finishAndRemoveTask()
                        @Suppress("DEPRECATION")
                        overridePendingTransition(0, android.R.anim.fade_out)
                    },
                )
                }
                // eumeter's own confirmation for a family app's delete ask.
                val deleteAsk by pendingDeleteAsk.collectAsState()
                deleteAsk?.let { ask ->
                    com.eumeter.look.EuConfirm(
                        title = ask.title,
                        text = ask.body,
                        confirm = ask.confirm,
                        destructive = true,
                        onConfirm = {
                            pendingDeleteAsk.value = null
                            lifecycleScope.launch(Dispatchers.IO) { runCatching { familyDeletes.carryOut(ask) } }
                        },
                        onDismiss = { pendingDeleteAsk.value = null },
                    )
                }
                // eumeter's own confirmation for the record navigator's ask.
                val recordAsk by pendingRecordAsk.collectAsState()
                recordAsk?.let { plan ->
                    com.eumeter.look.EuConfirm(
                        title = plan.ask.title,
                        text = plan.ask.body,
                        confirm = plan.ask.confirm,
                        destructive = plan.ask.destructive,
                        onConfirm = {
                            pendingRecordAsk.value = null
                            lifecycleScope.launch(Dispatchers.IO) { runCatching { familyRecordOps.carryOut(plan) } }
                        },
                        onDismiss = { pendingRecordAsk.value = null },
                    )
                }
                // FIRST-USE CONSENT for Android's cloud backup (Jim):
                // most people want it included; nobody gets it silently.
                // One ask after the tutorial; changeable in Settings.
                // Tapping outside answers "keep it out" — the safe default.
                val backupPrefs = androidx.compose.runtime.remember {
                    getSharedPreferences(EumeterBackupAgent.PREFS, MODE_PRIVATE)
                }
                val backupAsked = androidx.compose.runtime.remember {
                    androidx.compose.runtime.mutableStateOf(
                        backupPrefs.getBoolean(EumeterBackupAgent.KEY_ASKED, false),
                    )
                }
                fun answerBackupAsk(includeIt: Boolean) {
                    backupPrefs.edit()
                        .putBoolean(EumeterBackupAgent.KEY_CLOUD_OK, includeIt)
                        .putBoolean(EumeterBackupAgent.KEY_ASKED, true)
                        .apply()
                    backupAsked.value = true
                }
                if (tutorialSeen && !backupAsked.value && !isWorkTask) {
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { answerBackupAsk(false) },
                        title = { androidx.compose.material3.Text("Back up with Android?") },
                        text = {
                            // SHORT, and plainly about the ORDINARY device
                            // backup every app takes part in (Jim: the old
                            // wording read like a cloud/Drive feature and
                            // leaned against saying yes).
                            androidx.compose.material3.Text(
                                "Include eumeter in your phone's normal device " +
                                    "backup, like your other apps — used when " +
                                    "you restore or switch phones. Change any " +
                                    "time in Settings.",
                            )
                        },
                        confirmButton = {
                            androidx.compose.material3.TextButton(
                                onClick = { answerBackupAsk(true) },
                            ) { androidx.compose.material3.Text("Include it", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }
                        },
                        dismissButton = {
                            androidx.compose.material3.TextButton(
                                onClick = { answerBackupAsk(false) },
                            ) { androidx.compose.material3.Text("Keep it out", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }
                        },
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        inFront = true
        // A window that still thinks the screen is off draws nothing on
        // return — see DisplayWake (Jim, 2026-11-09: "fully frozen on
        // returning home").
        DisplayWake.onResume(this)
        // The alarm safety net: a ring that was due and has not rung is
        // found the moment the app is next in front (AlarmEngine.auditOnOpen).
        alarmEngine.auditOnOpenAsync()
        // A SOUNDING ALARM KEEPS ITS SCREEN (Jim, 2026-11-17: "don't
        // close the alarm ringing screen until a choice is made"). Leaving
        // it with Home lands here when eumeter is the home app, and opening
        // eumeter mid-ring lands here too: the alarm screen comes straight
        // back. Only while the ring is actually sounding — one that fell
        // silent unanswered is still answered from its tile.
        com.eumeter.app.data.time.AlarmRingService.playingMetricId?.let { id ->
            val f = alarmEngine.pendingFires.value[id]
            if (f != null && (f.snoozedUntil ?: 0L) <= System.currentTimeMillis()) AlarmRingActivity.show(this)
        }
    }

    override fun onPause() {
        super.onPause()
        inFront = false
    }

    override fun onStop() {
        super.onStop()
        // "sync" mode: leaving the app PUSHES what was just captured, so
        // another device isn't waiting on the 15-minute worker. Debounced —
        // app switches are frequent, and although runs are idempotent,
        // provider listings aren't free. The runner's process scope owns
        // execution; backgrounding never cancels a run mid-flight.
        if (!isChangingConfigurations) {
            lifecycleScope.launch {
                // Always — see the on-open note above. A quick push is a
                // journal append plus a couple of requests, cheap enough
                // that app switches do not matter.
                // ALWAYS the cheap one on the way out: whatever you just
                // did should leave now, and a quick push is a journal
                // append plus a couple of requests. Undebounced on purpose
                // — it is cheap enough that app switches do not matter, and
                // debouncing it is what left a just-written note sitting
                // here. FORCED, because the use case's own burst floor was
                // quietly re-debouncing it: capture, then leave within five
                // seconds, and the on-close push was skipped — the newest
                // taps stayed on the phone until the next periodic. Leaving
                // is the last chance this process reliably gets.
                quickPush.request("on-close", force = true)
                // The thorough pass is now RARE. It walks the whole record
                // and can take minutes on a real dataset, so running it
                // every couple of minutes was near-continuous — exactly
                // what the quick path exists to make unnecessary. Every
                // change is already carried by the quick push above; this
                // only rebuilds data.json and the readable projections, and
                // an hour of lag there costs nothing.
                if (System.currentTimeMillis() - lastOnCloseSync > FULL_PASS_EVERY_MS) {
                    lastOnCloseSync = System.currentTimeMillis()
                    backupRunner.start("on-close")
                }
            }
        }
    }

    companion object {
        /** How rarely the thorough pass runs on leaving the app. The quick
         *  push carries every actual change; this is only for data.json and
         *  the readable projections, so it can be infrequent. */
        private const val FULL_PASS_EVERY_MS = 60 * 60_000L

        const val EXTRA_OPEN_SURVEY_ID = "openSurveyId"
        const val EXTRA_OPEN_NOTE_METRIC_ID = "openNoteMetricId"
        const val EXTRA_OPEN_REMINDERS_METRIC_ID = "openRemindersMetricId"
        const val EXTRA_RESPOND_ALARM_METRIC_ID = "respondAlarmMetricId"
        const val EXTRA_RESPOND_REMINDER_UID    = "respondReminderUid"
        const val EXTRA_REMINDER_LINK           = "reminderLink"
        const val EXTRA_ALARM_RINGING = "alarmRinging"
        const val EXTRA_ROUTINE_ROUTE = "routineRoute"
        const val EXTRA_ROUTINE_NOTIFICATION = "routineNotification"
        /** True while this activity is resumed — a routine's Ask then opens its input at once. */
        @Volatile var inFront: Boolean = false
        private var lastOnCloseSync = 0L
    }
}

@Composable
private fun EumeterRoot(
    pendingSurveyId: StateFlow<Long?>,
    onSurveyConsumed: () -> Unit,
    pendingRoute: StateFlow<String?> = MutableStateFlow(null),
    onRouteConsumed: () -> Unit = {},
    pendingHome: StateFlow<Long> = MutableStateFlow(0L),
    pendingOpenMove: StateFlow<Boolean>,
    onMoveConsumed: () -> Unit,
    showTutorial: Boolean = false,
    workTask: Boolean = false,
    onLeaveWorkTask: () -> Unit = {},
) {
    val navController = rememberNavController()

    // First launch: open the tour once. Finishing or skipping marks it seen,
    // which flips showTutorial false — the effect can't re-fire.
    LaunchedEffect(showTutorial) {
        if (showTutorial) navController.navigate(Screen.Tutorial.route)
    }

    // eusync-initiated move: the flow starts right here, over whatever
    // screen is showing — no navigation, the picker just opens.
    val openMove by pendingOpenMove.collectAsStateWithLifecycle()
    LaunchedEffect(openMove) {
        if (openMove) {
            com.eumeter.app.ui.screens.settings.MoveNudge.request.value = true
            onMoveConsumed()
        }
    }

    // Mounted once at the root: the guided record move (picker → eumeter
    // subfolder → copy → eusync handoff). Its dialogs float over any screen.
    com.eumeter.app.ui.screens.settings.RecordMoveFlow()

    // Widget survey deep link: jump straight into the questionnaire.
    val pendingSurvey by pendingSurveyId.collectAsStateWithLifecycle()
    LaunchedEffect(pendingSurvey) {
        pendingSurvey?.let { surveyId ->
            navController.navigate(Screen.SurveyTake.route(surveyId))
            onSurveyConsumed()
        }
    }
    // Widget note / to-do / reminder deep links: the editor or the manager, as
    // a panel tap would open it.
    val routeToOpen by pendingRoute.collectAsStateWithLifecycle()
    LaunchedEffect(routeToOpen) {
        routeToOpen?.let { route ->
            if (workTask) {
                // The work task shows ONE thing: what was last opened from
                // home replaces what it held, and arrives without its own
                // in-app entrance (the window's launch animation is it).
                WorkTask.skipEnterAt = System.currentTimeMillis()
                navController.navigate(route) {
                    popUpTo(Screen.Home.route) { inclusive = false }
                }
            } else {
                navController.navigate(route)
            }
            onRouteConsumed()
        }
    }
    // Backing out of the work task to the home destination ends it: the real
    // home is the task underneath, never a second copy here.
    if (workTask) {
        var leftHome by remember { mutableStateOf(false) }
        val entry by navController.currentBackStackEntryAsState()
        val onHomeNow = entry?.destination?.route == Screen.Home.route
        LaunchedEffect(onHomeNow) {
            if (!onHomeNow && entry != null) leftHome = true
            else if (onHomeNow && leftHome) onLeaveWorkTask()
        }
    }
    // The Home key: whatever screen is open closes, back to home.
    val homeAt by pendingHome.collectAsStateWithLifecycle()
    LaunchedEffect(homeAt) {
        if (homeAt > 0L) navController.popBackStack(Screen.Home.route, inclusive = false)
    }

    val currentRoute by navController.currentBackStackEntryAsState()
    val isOnHome = currentRoute?.destination?.route.let { it == null || it == Screen.Home.route }
    // The tutorial is the one screen that must own the whole window — the
    // capture buttons render above the NavHost and would cover its controls.
    val onTutorial = currentRoute?.destination?.route == Screen.Tutorial.route
    var rawArcAlpha by remember { mutableFloatStateOf(0f) }
    val scrimAlpha by animateFloatAsState(
        targetValue   = rawArcAlpha,
        animationSpec = tween(180),
        label         = "scrim",
    )
    val undoVm: EntryUndoViewModel = hiltViewModel()
    val chips by undoVm.chips.collectAsStateWithLifecycle()

    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // Surface (not a bare Box) so LocalContentColor is set app-wide.
        // Without it, LocalContentColor defaults to black and every screen
        // that doesn't set explicit text/icon colors renders invisibly in
        // dark mode — the recurring "new screen is unreadable" bug.
        Surface(color = MaterialTheme.colorScheme.background) {
            com.eumeter.app.ui.widgets.ProvideAndroidWidgets {
                EumeterNavHost(navController = navController)
            }
        }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = scrimAlpha)))
        // The work task's home destination is only ever a stepping stone
        // (before the route lands, or on the way out): never show it.
        if (workTask && isOnHome) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume() } },
            )
        }
        val pulseCtx = androidx.compose.ui.platform.LocalContext.current
        if (!onTutorial && !(workTask && isOnHome)) PulseOverlay(
            onNavigateToLog   = {
                if (!(isOnHome && WorkTask.openFromHome(pulseCtx, Screen.Log.baseRoute))) {
                    navController.navigate(Screen.Log.route)
                }
            },
            onNavigateToHome  = { navController.navigate(Screen.Home.route) },
            onArcAlphaChanged = { rawArcAlpha = it },
            isOnHome          = isOnHome,
            modifier          = Modifier.fillMaxSize(),
        )
        // ── Undo chip stack ─────────────────────────────────────────────────
        // Rendered above PulseOverlay so chips are never hidden behind it.
        // One chip per active metric burst, stacked vertically. Each chip:
        // swipe-X to dismiss, tap to undo (or redo if Undone).
        Column(
            modifier            = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 80.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            chips.forEach { chip ->
                key(chip.id) {
                    var swipeX by remember { mutableStateOf(0f) }
                    AnimatedVisibility(
                        visible = true,
                        enter   = fadeIn(),
                        exit    = fadeOut(),
                    ) {
                        Surface(
                            shape          = MaterialTheme.shapes.extraLarge,
                            color          = MaterialTheme.colorScheme.surfaceVariant,
                            tonalElevation = 4.dp,
                            modifier       = Modifier
                                .offset { IntOffset(swipeX.roundToInt(), 0) }
                                .pointerInput(chip.id) {
                                    detectHorizontalDragGestures(
                                        onDragEnd    = {
                                            if (abs(swipeX) > 80.dp.toPx()) undoVm.dismiss(chip.id)
                                            else swipeX = 0f
                                        },
                                        onDragCancel = { swipeX = 0f },
                                    ) { _, amount -> swipeX += amount }
                                }
                                .wrapContentWidth(),
                        ) {
                            // Two one-tap segments: "＋ Annotate" (attach an
                            // annotation to the entry) on the left, Undo on the
                            // far right end.
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (chip.phase is UndoChip.Phase.Pending) {
                                    // ONE LINE, always: a long metric name gives way
                                    // (ellipsis) and never squeezes "Edit" or "Undo"
                                    // into broken halves (docs/FAMILY_UI.md §3).
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .weight(1f, fill = false)
                                            .clickable { undoVm.requestAnnotate(chip.id) }
                                            .padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                                    ) {
                                        Text(
                                            text     = chip.metricLabel.ifBlank { "Entry" } +
                                                (if (chip.isSaved) "  ·  saved" else ""),
                                            style    = MaterialTheme.typography.labelLarge,
                                            color    = MaterialTheme.colorScheme.primary,
                                            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        androidx.compose.material3.Icon(
                                            androidx.compose.material.icons.Icons.Outlined.Edit, contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(start = 10.dp, end = 4.dp).size(16.dp),
                                        )
                                        Text(
                                            text     = "Edit",
                                            style    = MaterialTheme.typography.labelLarge,
                                            color    = MaterialTheme.colorScheme.primary,
                                            maxLines = 1, softWrap = false,
                                        )
                                    }
                                    Box(
                                        Modifier
                                            .width(1.dp)
                                            .height(18.dp)
                                            .background(MaterialTheme.colorScheme.outlineVariant),
                                    )
                                    Text(
                                        text     = if (chip.isRedo) "Redone · Undo" else "Undo",
                                        style    = MaterialTheme.typography.labelLarge,
                                        color    = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1, softWrap = false,
                                        modifier = Modifier
                                            .clickable { undoVm.undo(chip.id) }
                                            .padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                                    )
                                } else if (chip.phase is UndoChip.Phase.Notice) {
                                    // A plain notice: a tap just puts it away.
                                    Text(
                                        text     = chip.phase.text,
                                        style    = MaterialTheme.typography.labelLarge,
                                        color    = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier
                                            .clickable { undoVm.dismiss(chip.id) }
                                            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                                    )
                                } else {
                                    Text(
                                        text     = chipText(chip),
                                        style    = MaterialTheme.typography.labelLarge,
                                        color    = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .clickable { undoVm.redo(chip.id) }
                                            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // ── Edit sheet ("✎ Edit" on an undo chip): the full log-editor power —
        // value, recorded time, note, tags — plus the registry annotation and
        // "Discard this observation". Edit is the general act; annotate is one
        // of its parts.
        val annotateTarget by undoVm.annotateTarget.collectAsStateWithLifecycle()
        annotateTarget?.let { target ->
            val availableTags by undoVm.availableTagNames.collectAsStateWithLifecycle()
            com.eumeter.app.ui.components.EntryEditSheet(
                metric            = target.metric,
                entry             = target.entry,
                availableTags     = availableTags,
                onCreateTag       = { undoVm.addTag(it) },
                onSave            = { undoVm.saveEdited(it) },
                onDismiss         = { undoVm.dismissAnnotate() },
                initialAnnotation = target.existingNote,
                onSaveAnnotation  = { text ->
                    undoVm.saveAnnotationText(target.entry.id, text, target.existingNote.isNotBlank())
                },
                onDiscard         = { undoVm.discardObservation() },
            )
        }
    }
}

private fun chipText(chip: UndoChip): String {
    val name = chip.metricLabel.ifBlank { "Entry" }
    return when (chip.phase) {
        is UndoChip.Phase.Pending -> "$name  ·  Undo" // segments are built inline; kept for exhaustiveness
        is UndoChip.Phase.Undone  -> if (chip.isDelete) "$name  ·  Deleted — tap to undo" else "$name  ·  Undone — tap to redo"
        is UndoChip.Phase.Notice  -> chip.phase.text
    }
}
