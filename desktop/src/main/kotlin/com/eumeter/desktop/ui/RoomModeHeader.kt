package com.eumeter.desktop.ui

import com.eumeter.look.EuLabel
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.launch
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.lngOrNull
import com.eumeter.desktop.model.strOrNull
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.ui.util.parseColorOrNull
import org.json.JSONObject

/**
 * The in-room header, as the phone does it.
 *
 * COLOUR says where you are. A tinted band in the room's own colour tells
 * you at a glance, so the header does not have to spell it out in a
 * sentence — the previous version spent a full-width bar saying "in room:
 * X — everything on these tabs records here", which is a paragraph doing a
 * colour's job.
 *
 * It also carries the SESSION controls, which the desktop had none of: a
 * room could be entered but never used, because nothing records until a
 * session is running.
 */
@Composable
fun RoomModeHeader(
    store: DesktopStore,
    /** The personal record — its writers registry names this person's devices. */
    mainStore: DesktopStore? = null,
    roomName: String,
    onExit: () -> Unit,
    /** The ROOM's settings — the phone's gear in this banner. */
    onGear: () -> Unit = {},
) {
    // THE ROOM IN VIEW, for another family app's `capture`: during the person's own session here,
    // an entry into one of this room's metrics goes into this room's record (DesktopCapture, the phone's rule)
    androidx.compose.runtime.DisposableEffect(store) {
        com.eumeter.desktop.FamilyDoor.roomsInView.add(store)
        onDispose { com.eumeter.desktop.FamilyDoor.roomsInView.remove(store) }
    }
    val revision by store.revision.collectAsState()
    val room = remember(revision) {
        store.rows(T.ROOMS).firstOrNull { it.optString("uid") == store.roomUid }
    }
    val followRev by com.eumeter.desktop.store.SessionsHere.followRev.collectAsState()
    // The person's OWN session (never another person's — view only, Jim 2026-11-20) …
    val session = remember(revision, followRev) { Ops.activeSession(store) }
    // … and other people's running here at the same time: shown, never touched.
    val others = remember(revision, followRev) {
        Ops.othersSessions(store).map { o ->
            o to runCatching { com.eumeter.desktop.store.SessionsHere.describe(mainStore ?: store, store, roomName, o).where }.getOrNull()
        }
    }
    // ONE SESSION, EVERY DEVICE (docs/SESSIONS_ACROSS_DEVICES.md): whose it
    // is as this computer sees it — null words = followed here.
    val where = remember(revision, followRev, session?.optString("uid"), session?.optString("writerId")) {
        session?.let { s ->
            runCatching { com.eumeter.desktop.store.SessionsHere.describe(mainStore ?: store, store, roomName, s) }.getOrNull()
        }
    }
    val accent = remember(room) {
        runCatching {
            JSONObject(room?.strOrNull("config") ?: "{}")
                .optString("bannerColorHex").takeIf { it.isNotBlank() }
        }.getOrNull()?.let { parseColorOrNull(it) }
    } ?: MaterialTheme.colorScheme.primary

    // Does this room gate recording on a session at all? Absent = yes
    // (rooms made before the default flipped); the phone reads it the
    // same way (HomeViewModel.sessionGateOk).
    val requireSession = remember(room) {
        runCatching {
            JSONObject(room?.strOrNull("config") ?: "{}").optBoolean("requireSession", true)
        }.getOrDefault(true)
    }
    // THE START SURVEY (the phone's, ported 2026-11-19): asked when a
    // session starts, and fillable AHEAD so Start is then just Start.
    val startSurvey = remember(revision, room) {
        room?.strOrNull("startSurveyUid")
            ?.let { SurveyAdapter(store).surveyByUid(it) }
            ?.takeIf { it.questions.isNotEmpty() }
    }
    val surveyKey = startSurvey?.let { "uid:" + room?.strOrNull("startSurveyUid") }
    var prepared by remember(store.roomUid) {
        mutableStateOf(com.eumeter.desktop.store.Prefs.preparedStartSurvey(store.roomUid))
    }
    /** The sheet open: what refills it and when that was prepared. */
    val bellAlways = com.eumeter.desktop.store.DesktopBell.settings.collectAsState().value.always
    var surveyAsk by remember { mutableStateOf<Pair<List<com.eumeter.ui.survey.SurveyAnswer>, Long?>?>(null) }
    /** A room's start questions of the old kind, asked as the phone asks them. */
    var promptsAsk by remember { mutableStateOf(false) }
    fun setPrepared(p: com.eumeter.ui.room.PreparedStartSurvey?) {
        prepared = p
        com.eumeter.desktop.store.Prefs.setPreparedStartSurvey(store.roomUid, p)
    }
    fun startWith(answers: List<com.eumeter.ui.survey.SurveyAnswer>, answeredAt: Long) {
        val survey = startSurvey ?: return
        val surveyRow = SurveyAdapter(store).rowOf(survey) ?: return
        if (Ops.startSessionWithSurvey(store, store.roomUid, surveyRow, answers, answeredAt) != null) {
            setPrepared(null)
        }
    }
    fun onStart() {
        val survey = startSurvey
        if (survey == null || surveyKey == null) {
            if (com.eumeter.ui.room.StartPrompts.of(room?.strOrNull("config")).isNotEmpty()) promptsAsk = true else Ops.startSession(store, store.roomUid)
            return
        }
        when (val d = com.eumeter.ui.room.PreparedStartSurveys.decide(prepared, surveyKey, survey)) {
            is com.eumeter.ui.room.PreparedStartSurveys.Decision.StartNow -> startWith(d.answers, d.answeredAt)
            is com.eumeter.ui.room.PreparedStartSurveys.Decision.Ask -> surveyAsk = d.initial to d.preparedAt
        }
    }
    // "Start new" on the nudge over the page is this same Start
    val gate = LocalSessionGate.current
    if (gate?.start === store) LaunchedEffect(Unit) { gate.start = null; if (session == null) onStart() }
    fun onPrepare() {
        val survey = startSurvey ?: return
        val p = prepared?.takeIf { it.surveyKey == surveyKey }
        val initial = p?.let { com.eumeter.ui.room.PreparedStartSurveys.fit(it, survey) }.orEmpty()
        surveyAsk = initial to p?.answeredAt?.takeIf { initial.isNotEmpty() }
    }
    val preparedAt = prepared?.takeIf { it.surveyKey == surveyKey }?.answeredAt

    val paused = session?.lngOrNull("pauseStartedAt") != null
    var showTime by remember(store.roomUid) { mutableStateOf(com.eumeter.desktop.store.Prefs.sessionTimeShown(store.roomUid)) }
    val flipTime = { showTime = !showTime; com.eumeter.desktop.store.Prefs.setSessionTimeShown(store.roomUid, showTime) }
    var confirmDiscard by remember(session?.optString("uid")) { mutableStateOf(false) }

    // A live clock while the session runs, so the elapsed time is true
    // rather than frozen at whatever it was when the screen last drew.
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(session?.optString("uid"), paused, others.isEmpty()) {
        while ((session != null && !paused) || others.isNotEmpty()) {
            now = System.currentTimeMillis()
            kotlinx.coroutines.delay(1_000)
        }
    }
    val clock = remember(session?.optString("uid"), now, paused) {
        val s = session ?: return@remember ""
        val started = s.optLong("startedAt")
        val pausedMs = s.optLong("pausedAccumMs") +
            (s.lngOrNull("pauseStartedAt")?.let { now - it } ?: 0L)
        com.eumeter.ui.room.SessionsAcross.clock(now - started - pausedMs)
    }

    Column(Modifier.fillMaxWidth().background(accent.copy(alpha = 0.28f))) {
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 6.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onExit, modifier = Modifier.size(36.dp)) {
                Icon(
                    Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "Leave room",
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    roomName,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                // a click hides the running time, another brings it back, and an eye says so; the switch by name is in the menu
                if (session != null) com.eumeter.ui.room.SessionHeadline(
                    com.eumeter.ui.room.SessionsAcross.headline(paused, null, where?.where),
                    showTime, { flipTime() }, MaterialTheme.typography.labelSmall, Modifier.handCursor(), clock = clock.takeIf { showTime },
                ) else Text(
                    if (requireSession) "room · no session running" else "room",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // SYNC THIS ROOM — the same circular arrows the home header has,
            // in the same place, but for this room only: eusync carries the
            // room ahead of anything else it has queued and leaves the
            // personal record alone. Shown only when eusync carries the room.
            val carried = remember(roomName, revision) {
                runCatching { com.eumeter.desktop.store.EusyncCall.carryOf(roomName) != null }
                    .getOrDefault(false)
            }
            if (carried) {
                var pressedAt by remember { mutableStateOf(0L) }
                var spinning by remember { mutableStateOf(false) }
                val syncScope = androidx.compose.runtime.rememberCoroutineScope()
                IconButton(
                    onClick = {
                        pressedAt = System.currentTimeMillis()
                        spinning = true
                        syncScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                            runCatching { store.save() }
                            runCatching { store.flushSnapshot() }
                            val asked = runCatching {
                                com.eumeter.desktop.store.EusyncCall.requestRoomSync(roomName)
                            }.getOrDefault(false)
                            // Spin while eusync reports a carry in flight,
                            // capped so a wedged carry cannot pin the arrow.
                            if (asked) {
                                kotlinx.coroutines.delay(1200)
                                val deadline = System.currentTimeMillis() + 120_000L
                                while (System.currentTimeMillis() < deadline &&
                                    runCatching { com.eumeter.desktop.store.EusyncCall.carrying() }
                                        .getOrDefault(false)
                                ) kotlinx.coroutines.delay(500)
                                runCatching { store.reloadIfChanged() }
                            }
                            spinning = false
                        }
                    },
                    modifier = Modifier.size(36.dp).handCursor(),
                ) {
                    Icon(
                        androidx.compose.material.icons.Icons.Outlined.Sync,
                        contentDescription = "Sync this room",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = if (spinning) turning() else Modifier,
                    )
                }
            }
            // THE BELL, as in the phone's room banner (beside the gear): ui-core's
            // shared bell, the same one as the top bar (DesktopTrayBell)
            DesktopTrayBell(size = 36.dp, tint = MaterialTheme.colorScheme.onSurface)
            // The ROOM's settings — the phone's gear in this banner.
            IconButton(onClick = onGear, modifier = Modifier.size(36.dp).handCursor()) {
                Icon(
                    Icons.Outlined.Settings,
                    contentDescription = "Room settings",
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            if (session != null || others.isNotEmpty()) {
                var more by remember { mutableStateOf(false) }
                androidx.compose.foundation.layout.Box {
                    IconButton(onClick = { more = true }, modifier = Modifier.size(36.dp).handCursor()) {
                        Icon(Icons.Outlined.MoreVert, contentDescription = "More", tint = MaterialTheme.colorScheme.onSurface)
                    }
                    com.eumeter.look.EuMenu(expanded = more, onDismissRequest = { more = false }) {
                        androidx.compose.material3.DropdownMenuItem(
                            text = { EuLabel(com.eumeter.ui.room.SessionsAcross.TIME_SWITCH) },
                            trailingIcon = { com.eumeter.look.EuSwitch(checked = showTime, onCheckedChange = { flipTime() }) },
                            onClick = { flipTime() },
                        )
                        // for this session only, and only one this computer follows (T74's switches, the phone's menu)
                        if (session != null && where?.where == null) com.eumeter.ui.room.SessionSwitchItems(
                            session.optString("uid"), com.eumeter.common.HouseRules.of(room?.strOrNull("config")), bell = !bellAlways,
                        )
                    }
                }
            }
        }
        // No sessions = no session row at all (the phone's rule). A session
        // still running from before the switch was turned off keeps its
        // controls until it ends.
        if (requireSession || session != null) Row(
            Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (session == null) {
                FilledTonalButton(onClick = { onStart() }, modifier = Modifier.handCursor()) {
                    EuLabel("Start session")
                }
                Spacer(Modifier.width(if (startSurvey != null) 4.dp else 10.dp))
                // PREPARE AHEAD: the start survey filled in before starting,
                // so Start is then just Start. Once prepared, this says when,
                // and a click looks it over (change, or discard).
                if (startSurvey != null) TextButton(onClick = { onPrepare() }, modifier = Modifier.handCursor()) {
                    EuLabel(
                        if (preparedAt != null)
                            "Prepared \u00B7 ${com.eumeter.ui.room.PreparedStartSurveys.whenLabel(preparedAt)}"
                        else "Prepare",
                    )
                }
                if (startSurvey == null || preparedAt == null) Text(
                    "Nothing records until you start.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                TextButton(onClick = {
                    if (paused) Ops.resumeSession(store, session) else Ops.pauseSession(store, session)
                }) { EuLabel(if (paused) "Resume" else "Pause") }
                // the banner's main act: tonal, as on the phone (FAMILY_UI §10)
                FilledTonalButton(onClick = { Ops.endSession(store, session); onExit() }, modifier = Modifier.handCursor()) {
                    EuLabel("Save & end")
                }
                TextButton(onClick = { confirmDiscard = true }) {
                    Text("Discard", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        // OTHER PEOPLE'S SESSIONS here at the same time: one quiet line each,
        // under the person's own, never a control — "Anna’s session · 0:12:03 · view only".
        others.forEach { (o, whose) ->
            val oPaused = o.lngOrNull("pauseStartedAt") != null
            val oPausedMs = o.optLong("pausedAccumMs") + (o.lngOrNull("pauseStartedAt")?.let { now - it } ?: 0L)
            Text(
                com.eumeter.ui.room.SessionsAcross.othersLine(oPaused, com.eumeter.ui.room.SessionsAcross.clock(now - o.optLong("startedAt") - oPausedMs).takeIf { showTime }, whose),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 16.dp, end = 8.dp, bottom = 4.dp),
            )
        }
        // THE SESSION RUNS ELSEWHERE: how old this computer's picture of it
        // is, past a couple of minutes, with the room's quick sync beside it;
        // and Join for the person's own (the phone's banner, ported).
        if (session != null && where?.where != null) {
            var gapNow by remember { mutableStateOf(System.currentTimeMillis()) }
            LaunchedEffect(session.optString("uid")) {
                while (true) { kotlinx.coroutines.delay(15_000L); gapNow = System.currentTimeMillis() }
            }
            val gap = remember(gapNow, roomName) {
                com.eumeter.ui.room.SessionsAcross.syncGap(
                    com.eumeter.desktop.store.SessionsHere.lastSyncAt(roomName), gapNow,
                )
            }
            val gapScope = androidx.compose.runtime.rememberCoroutineScope()
            com.eumeter.ui.note.SessionElsewhereRow(
                gap = gap,
                onSyncNow = {
                    gapScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                        runCatching { store.save() }
                        runCatching { com.eumeter.desktop.store.EusyncCall.requestRoomSurface(roomName) }
                    }
                },
                joinLabel = "Join on this computer",
                onJoin = if (where.whose == com.eumeter.ui.room.SessionsAcross.Whose.MY_OTHER_DEVICE)
                    ({ com.eumeter.desktop.store.SessionsHere.join(session.optString("uid")) }) else null,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        if (promptsAsk && session == null) com.eumeter.ui.room.StartPromptsDialog(
            roomName, room?.strOrNull("config") ?: "{}",
            onConfirm = { params -> promptsAsk = false; Ops.startSession(store, store.roomUid, paramsJson = params) },
            onDismiss = { promptsAsk = false },
        )
        val ask = surveyAsk
        if (ask != null && startSurvey != null && session == null) {
            com.eumeter.ui.room.StartSurveySheet(
                roomName   = roomName,
                survey     = startSurvey,
                initial    = ask.first,
                preparedAt = ask.second,
                onStart    = { answers -> surveyAsk = null; startWith(answers, System.currentTimeMillis()) },
                onSaveForLater = { answers ->
                    surveyAsk = null
                    if (answers.isNotEmpty() && surveyKey != null) setPrepared(
                        com.eumeter.ui.room.PreparedStartSurvey(surveyKey, System.currentTimeMillis(), answers),
                    )
                },
                onDiscardPrepared = { surveyAsk = null; setPrepared(null) },
                onDismiss  = { surveyAsk = null },
            )
        }
        // Throwing a sitting away is a HOLD in its own dialog, as on the phone
        // (Jim, 2026-11-17: "extra super sure") — never a second click
        // beside the first.
        if (confirmDiscard && session != null) {
            val elapsedMs = run {
                val pausedMs = session.optLong("pausedAccumMs") +
                    (session.lngOrNull("pauseStartedAt")?.let { now - it } ?: 0L)
                (now - session.optLong("startedAt") - pausedMs).coerceAtLeast(0L)
            }
            com.eumeter.ui.util.HoldToDiscardDialog(
                title     = "Throw this session away?",
                lost      = "This session has run for " +
                    com.eumeter.ui.util.HoldToDiscard.length(elapsedMs) +
                    ". Discarding ends it and throws the whole sitting away: it is not a data " +
                    "point and never shows in the log, the files or the counts. " +
                    "There is no undo.",
                keepLabel = "Keep session",
                onKeep    = { confirmDiscard = false },
                onDiscard = {
                    Ops.discardSession(store, session)
                    confirmDiscard = false
                    onExit()
                },
            )
        }
    }
}
