package com.eumeter.desktop.ui

import com.eumeter.look.EuLabel
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import com.eumeter.look.EuSwitch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.Ops
import com.eumeter.desktop.store.RoomOps
import org.json.JSONObject

// A PORT OF the phone's RoomSettingsDialog (HomeScreen.kt): the door
// panel's gear. Same sections, same strings, same builtRoom() config
// writer. On the desktop the same dialog also CREATES a room (room = null),
// with the fields the phone's "New room" form has — a room is the same
// thing on both devices, a definition row plus its own folder. What could
// not be copied: "+ New survey" / "Edit selected survey" (the survey
// builder is its own tab here) and the phone's share-sheet — the share
// file is saved through the native file dialog instead.

/** The phone's CAPTURE_KINDS, for the per-kind scope chooser. */
private val CAPTURE_KINDS = listOf(
    "pulses" to "Pulses",
    "words"  to "Words",
    "notes"  to "Quick notes",
    "hues"   to "Hues",
    "audio"  to "Audio",
)

/** The three destinations, in chip order (the phone's CAPTURE_SCOPES). */
private val CAPTURE_SCOPES = listOf("general" to "Personal record", "room" to "In room", "both" to "Both")

private fun captureScopeSummary(scopes: Map<String, String>): String {
    val all = CAPTURE_KINDS.map { (k, _) -> scopes[k] ?: "general" }.distinct()
    return if (all.size == 1) CAPTURE_SCOPES.first { it.first == all[0] }.second else "Mixed"
}

/** The phone's CaptureScopeSelector, verbatim: one summary line, an
 *  "All kinds" row that sets everything at once, per-kind rows behind
 *  "Change". */
@Composable
private fun CaptureScopeSelector(
    scopes  : Map<String, String>,
    onChange: (kind: String, scope: String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val everyKindSame = CAPTURE_KINDS.map { (k, _) -> scopes[k] ?: "general" }.distinct().singleOrNull()
    Column(Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text  = "Captures taken in this room",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text  = "Go to: " + captureScopeSummary(scopes),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = { expanded = !expanded }) {
                EuLabel(if (expanded) "Done" else "Change")
            }
        }
        if (!expanded) return@Column
        Text(
            text  = "Personal record: only your own data, nothing lands in the room. " +
                "In room: kept only here. Both: here and in your " +
                "personal record. At least one place, always.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        )
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                text     = "All kinds",
                style    = MaterialTheme.typography.bodySmall,
                color    = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            CAPTURE_SCOPES.forEach { (value, chipLabel) ->
                FilterChip(
                    selected = everyKindSame == value,
                    onClick  = { CAPTURE_KINDS.forEach { (kind, _) -> onChange(kind, value) } },
                    label    = { Text(chipLabel, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.padding(start = 4.dp),
                )
            }
        }
        CAPTURE_KINDS.forEach { (kind, kindLabel) ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text     = kindLabel,
                    style    = MaterialTheme.typography.bodySmall,
                    color    = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                CAPTURE_SCOPES.forEach { (value, chipLabel) ->
                    FilterChip(
                        selected = (scopes[kind] ?: "general") == value,
                        onClick  = { onChange(kind, value) },
                        label    = { Text(chipLabel, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
            }
        }
    }
}

/**
 * Room settings via the door panel's gear: name, colour, start survey,
 * capture scope, session rules, tags, share, archive, delete. [room] null
 * = creating one (Save creates it; [onCreated] gets the folder).
 */
@Composable
internal fun RoomSettingsDialog(
    store           : DesktopStore,
    room            : JSONObject?,
    /** The room's own store when the host can open it (layouts, repaint, surveys). */
    roomStore       : DesktopStore? = null,
    onSaved         : () -> Unit,
    /** Created: the room's uid, its folder, and its (real, unsanitised) name. */
    onCreated       : (uid: String, dir: java.io.File, name: String) -> Unit = { _, _, _ -> },
    onDismiss       : () -> Unit,
    onArchive       : (() -> Unit)? = null,
    onDelete        : (() -> Unit)? = null,
    isShared        : Boolean = false,
    /** Creating INSIDE a room: (parent uid, parent folder) — containment. */
    parent          : Pair<String, java.io.File>? = null,
    /** The survey builder: the draft is saved FIRST, as on the phone. */
    onCreateSurvey  : (() -> Unit)? = null,
) {
    val uid = room?.optString("uid").orEmpty()
    val config = room?.optString("config").orEmpty().ifBlank { "{}" }
    var showDeleteConfirm by remember(uid) { mutableStateOf(false) }
    var name by remember(uid) { mutableStateOf(room?.optString("name").orEmpty()) }
    // a name another room beside this one has is refused as it is typed (RoomNames)
    val rooms = remember(uid) { RoomOps.named(store) }
    val nameTaken = remember(name, uid) { com.eumeter.common.RoomNames.taken(name, uid.ifBlank { null }, parent?.first ?: rooms.firstOrNull { it.uid == uid }?.parent, rooms, was = room?.optString("name")) }
    var colorHex by remember(uid) {
        mutableStateOf(
            runCatching { JSONObject(config).optString("bannerColorHex") }.getOrDefault("")
                .ifBlank {
                    if (room == null) {
                        val count = store.rows(T.ROOMS).count { it.isLive }
                        com.eumeter.ui.util.ROOM_COLOUR_SEQUENCE[count % com.eumeter.ui.util.ROOM_COLOUR_SEQUENCE.size]
                    } else ""
                },
        )
    }
    var roomTags by remember(uid) {
        mutableStateOf(runCatching { JSONObject(config).optString("tags") }.getOrDefault("").ifBlank { null })
    }
    var captureScopes by remember(uid) {
        mutableStateOf(CAPTURE_KINDS.associate { (kind, _) -> kind to RoomOps.roomCaptureScope(config, kind) })
    }
    // Appearance follows across devices unless this room says otherwise (absent = on).
    var followLayout by remember(uid) {
        mutableStateOf(runCatching { JSONObject(config).optBoolean("followLayout", true) }.getOrDefault(true))
    }
    var requireSession by remember(uid) {
        // A NEW room defaults to no sessions (the phone's rule); an existing
        // room without the key was made when absent meant required.
        mutableStateOf(
            if (room == null) false
            else runCatching { JSONObject(config).optBoolean("requireSession", true) }.getOrDefault(true),
        )
    }
    var startSurveyId by remember(uid) {
        mutableStateOf(runCatching { JSONObject(config).optLong("startSurveyId", -1L).takeIf { it > 0 } }.getOrNull())
    }
    var sessionCleanSlate by remember(uid) {
        mutableStateOf(runCatching { JSONObject(config).optBoolean("sessionCleanSlate", true) }.getOrDefault(true))
    }
    // HOUSE RULES (docs/INTEGRATION.md §3.5): what the family's apps do while you're here.
    var houseRules by remember(uid) { mutableStateOf(com.eumeter.common.HouseRules.of(config)) }
    var storeInPersonal by remember(uid) {
        mutableStateOf(runCatching { JSONObject(config).optBoolean("personalRecord", false) }.getOrDefault(false))
    }
    val rev by store.revision.collectAsState()
    val availableSurveys = remember(rev, roomStore) {
        // THIS ROOM'S OWN SURVEYS FIRST, then the main record's — each group
        // A–Z by title (case-insensitive), never the store's write order.
        fun titled(rows: List<JSONObject>) = rows
            .filter { it.isLive }
            .map { it.optLong("id") to it.optString("title").ifBlank { "Survey" } }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.second })
        (titled(roomStore?.rows(T.SURVEYS).orEmpty()) + titled(store.rows(T.SURVEYS)))
            .distinctBy { it.first }
    }

    // One builder for the saved config so every path out carries the draft.
    fun builtConfig(): String {
        val cfg = runCatching { JSONObject(config) }.getOrDefault(JSONObject())
        if (colorHex.isBlank()) cfg.remove("bannerColorHex") else cfg.put("bannerColorHex", colorHex.trim())
        startSurveyId?.let { cfg.put("startSurveyId", it) } ?: cfg.remove("startSurveyId")
        roomTags?.takeIf { it.isNotBlank() }?.let { cfg.put("tags", it) } ?: cfg.remove("tags")
        cfg.put("requireSession", requireSession)  // explicit: absent = required (legacy)
        cfg.put(com.eumeter.common.FamilyContext.RULES_KEY, houseRules.toJson())
        if (!houseRules.asksFamily && !houseRules.sessionWindow) cfg.remove(com.eumeter.common.FamilyContext.RULES_KEY)
        if (followLayout) cfg.remove("followLayout") else cfg.put("followLayout", false)
        cfg.remove("roomCaptures")   // legacy single switch — superseded per kind
        if (captureScopes.values.all { it == "general" }) cfg.remove("captureScope")
        else cfg.put("captureScope", JSONObject().apply {
            captureScopes.forEach { (k, v) -> if (v != "general") put(k, v) }
        })
        if (sessionCleanSlate) cfg.remove("sessionCleanSlate") else cfg.put("sessionCleanSlate", false)
        if (storeInPersonal && !isShared) cfg.put("personalRecord", true) else cfg.remove("personalRecord")
        return cfg.toString()
    }
    /** The person's own session ends with the room it runs in, as on the phone: left running it had nowhere to be stopped from. */
    fun endOwn() { roomStore?.let { rs -> Ops.activeSession(rs)?.let { Ops.endSession(rs, it, clear = false) } } }
    fun save() {
        if (room == null) {
            val n = name.trim()
            if (n.isBlank() || nameTaken != null) return
            val (row, dir) = RoomOps.createRoom(store, n, builtConfig(), parent)
            onCreated(row.optString("uid"), dir, n)
        } else {
            RoomOps.saveRoom(store, uid, name.trim().takeIf { nameTaken == null }.orEmpty().ifBlank { room.optString("name") }, builtConfig())
            // Sessions off ends the one running (the phone's updateRoom rule).
            if (!requireSession && roomStore != null) {
                Ops.activeSession(roomStore)?.let { Ops.endSession(roomStore, it, clear = false) }
            }
            onSaved()
        }
    }

    com.eumeter.look.EuFieldBox(
        onDismissRequest = onDismiss,
        title = if (room == null) "New room" else "Room settings",
        content = { _ ->
            // THIS COLUMN MUST SCROLL (the phone's lesson: without it the
            // capture-scope chooser sat below the fold, unreachable).
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState()),
            ) {
                com.eumeter.look.EuOutlinedTextField(
                    value         = name,
                    onValueChange = { name = it },
                    label         = { Text("Name") },
                    singleLine    = true,
                    isError       = nameTaken != null,
                    supportingText = nameTaken?.let { { Text(com.eumeter.common.RoomNames.words(it)) } },
                    modifier      = Modifier.fillMaxWidth(),
                )
                Text(
                    text  = "Room colour",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ColourPickerRow(
                    selectedHex = colorHex.ifBlank { null },
                    onSelectHex = { hex -> colorHex = hex ?: "" },
                )
                if (room == null) {
                    Text(
                        text  = "The room's colour everywhere: its room door and its banner.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // THE ROOM'S BACKGROUND PICTURE (Jim, 2026-11-06): its own,
                // a file in the room's folder, synced; its cabinets show it.
                if (room != null && roomStore != null) {
                    val roomPicture by roomStore.backgroundFile.collectAsState()
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text("Background image", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                if (roomPicture == null) "None: the room's colour." else "Behind this room and its cabinets, on every device.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (roomPicture != null) {
                            TextButton(onClick = { com.eumeter.desktop.store.BackgroundFiles.set(roomStore, null) }) { EuLabel("Remove") }
                        }
                        TextButton(onClick = {
                            pickPictureFile()?.let { com.eumeter.desktop.store.BackgroundFiles.set(roomStore, it) }
                        }) { EuLabel(if (roomPicture == null) "Choose\u2026" else "Change\u2026") }
                    }
                }
                // HOW THIS ROOM IS ARRANGED — the phone's section, same
                // strings. Follow switch ON (default): the newest arrangement
                // from any participant is adopted automatically on every
                // device (HomeScreen's follow effect), so this only says so
                // and names the newest. OFF: personal copies, taken by name.
                if (room != null && isShared && roomStore != null) {
                    val offers = roomStore.otherRoomLayouts()
                    Text(
                        text  = "How this room is arranged",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (followLayout) {
                        val newest = offers.firstOrNull()
                        Text(
                            text  = "This room's arrangement and colours follow the newest " +
                                "change from anyone in it." +
                                (newest?.let { o ->
                                    "\nNewest arrangement: ${store.displayNameFor(o.optString("writerId"))} · " +
                                        java.text.SimpleDateFormat(com.eumeter.look.EuClock.pattern("yyyy/MM/dd HH:mm", "yyyy/MM/dd"), java.util.Locale.getDefault())
                                            .format(java.util.Date(com.eumeter.app.domain.sync.MergeCore.stampOf(o)))
                                } ?: ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else if (offers.isEmpty()) {
                        Text(
                            text  = "Only your own arrangement so far. When another " +
                                "participant syncs theirs, you can take a copy " +
                                "of it from here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Text(
                            text  = "Take a copy of another participant's arrangement of this " +
                                "room. Yours is replaced; nothing recorded changes, and " +
                                "arrangements drift apart from then on.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        offers.forEach { offer ->
                            val wid = offer.optString("writerId")
                            var confirm by remember(wid) { mutableStateOf(false) }
                            val isOwnDevice = store.rows("writers").any {
                                it.optString("writerId") == wid && it.optString("userUid") == store.userUid
                            }
                            val panelCount = com.eumeter.desktop.store.PanelOps.panelsOf(offer).size
                            // The registry's fallback is "another device" — no
                            // name to match by, so say what it is instead.
                            val named = store.rows("writers").any { it.optString("writerId") == wid }
                            TextButton(onClick = {
                                if (confirm) { roomStore.adoptLayout(offer); confirm = false } else confirm = true
                            }, modifier = Modifier.handCursor()) {
                                Text(
                                    if (confirm) "Tap again: replaces your arrangement of this room"
                                    else if (isOwnDevice) (if (named) "Match your ${store.displayNameFor(wid)}" else "Match the newest arrangement") + " ($panelCount tiles)"
                                    else "Use ${if (named) store.displayNameFor(wid) else "another participant"}'s arrangement ($panelCount tiles)",
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                // Lowkey bulk action: recolour the room's existing metrics to match.
                if (room != null && roomStore != null && colorHex.isNotBlank()) {
                    var confirmRepaint by remember(uid) { mutableStateOf(false) }
                    // Armed = SEEN, not read (Jim): the quiet text button
                    // becomes a filled one in the room's own colour, and
                    // disarms by itself if the second click never comes.
                    androidx.compose.runtime.LaunchedEffect(confirmRepaint) {
                        if (confirmRepaint) { kotlinx.coroutines.delay(5_000); confirmRepaint = false }
                    }
                    val armedColour = com.eumeter.ui.util.parseColorOrDefault(colorHex, MaterialTheme.colorScheme.primary)
                    if (confirmRepaint) {
                        androidx.compose.material3.Button(
                            onClick = { RoomOps.repaintContents(roomStore, colorHex); confirmRepaint = false },
                            colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                                containerColor = armedColour,
                                contentColor = com.eumeter.ui.util.contrastingContentColor(armedColour),
                            ),
                            modifier = Modifier.handCursor(),
                        ) {
                            Text("Repaint now: every metric in this room", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                        }
                    } else {
                        TextButton(onClick = { confirmRepaint = true }, modifier = Modifier.handCursor()) {
                            Text("Repaint room contents to match", style = MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                // The phone's rule: a start survey only exists when sessions
                // do, and on a NEW room it sits behind "Add…" until asked for.
                var showSurvey by remember(uid) { mutableStateOf(room != null) }
                var showTags by remember(uid) { mutableStateOf(room != null) }
                // KEEP IN STEP ACROSS DEVICES — on by default (the phone's row).
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Keep this room's appearance in step across devices and people", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text  = if (followLayout)
                                        "Layout and colours follow the newest change from anyone in this room, on any device: the room looks the same wherever the change came from."
                                    else
                                        "Each device keeps its own arrangement of this room; take a copy by hand from “How this room is arranged” above.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        )
                    }
                    EuSwitch(checked = followLayout, onCheckedChange = { followLayout = it })
                }
                Spacer(Modifier.height(8.dp))
                CaptureScopeSelector(
                    scopes   = captureScopes,
                    onChange = { kind, scope -> captureScopes = captureScopes + (kind to scope) },
                )
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Use sessions in this room",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface)
                        Text(
                            text  = if (requireSession)
                                        "The room has sessions: a Start button in its banner, recording only while one runs, entries linked to it: sessions export as units."
                                    else
                                        "No sessions at all: the room is a space you record into freely, with nothing to start or end. A session running now ends when you save.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        )
                    }
                    EuSwitch(checked = requireSession, onCheckedChange = { requireSession = it })
                }
                Spacer(Modifier.height(8.dp))
                if (requireSession) Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("New session starts clean",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface)
                        Text(
                            text  = if (sessionCleanSlate)
                                        "Starting a session clears every metric in the room: a blank slate, even for never-resetting metrics. Past data stays."
                                    else
                                        "Metrics carry their state from one session into the next.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        )
                    }
                    EuSwitch(checked = sessionCleanSlate, onCheckedChange = { sessionCleanSlate = it })
                }
                // ── HOUSE RULES (2026-11-18): the phone's editor, shared — they sync with the room.
                com.eumeter.ui.room.HouseRulesEditor(
                    rules        = houseRules,
                    usesSessions = requireSession,
                    onChange     = { houseRules = it },
                    // what a session's start or end can call: the main record's routines, in the order made
                    routines     = remember(rev) {
                        if (store.roomMode) emptyList()
                        else com.eumeter.desktop.store.DesktopRoutines.routines(store).map { it.uid to it.name }
                    },
                )
                Spacer(Modifier.height(8.dp))
                if (requireSession && room != null) {
                    var showTime by remember(uid) { mutableStateOf(com.eumeter.desktop.store.Prefs.sessionTimeShown(uid)) }
                    com.eumeter.look.EuSwitchRow(
                        com.eumeter.ui.room.SessionsAcross.TIME_SWITCH, showTime,
                        { on -> showTime = on; com.eumeter.desktop.store.Prefs.setSessionTimeShown(uid, on) },
                        about = "In the room's banner, on this computer. A click on the time there does the same.",
                    )
                }
                // ── Start survey — BELOW the sessions switch, because it is a
                // consequence of sessions: asked when one begins, so without
                // sessions it is not shown at all (the phone's rule).
                if (requireSession) {
                if (!showSurvey && startSurveyId == null) {
                    TextButton(onClick = { showSurvey = true }) { EuLabel("Add a start survey…") }
                } else {
                Text(
                    text  = "Start survey: asked when a session begins",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    FilterChip(
                        selected = startSurveyId == null,
                        onClick  = { startSurveyId = null },
                        label    = { EuLabel("None") },
                    )
                    availableSurveys.forEach { (id, title) ->
                        FilterChip(
                            selected = startSurveyId == id,
                            onClick  = { startSurveyId = id },
                            label    = { EuLabel(title) },
                        )
                    }
                    if (onCreateSurvey != null && room != null) {
                        FilterChip(
                            selected = false,
                            // Save the draft FIRST — building a survey must
                            // never discard the room being configured.
                            onClick  = { save(); onCreateSurvey() },
                            label    = { EuLabel("+ New survey") },
                        )
                    }
                }
                Text(
                    text  = "Build or import surveys on the Surveys screen. Answers save as normal survey responses, linked to the session.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                }
                }
                Spacer(Modifier.height(8.dp))
                if (!isShared) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Store in personal data",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface)
                            Text(
                                text  = if (storeInPersonal)
                                            "This room's data is also woven into your main personal record."
                                        else
                                            "Sectioned off (default): this room's data lives only in the room's own folder.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                            )
                        }
                        EuSwitch(checked = storeInPersonal, onCheckedChange = { storeInPersonal = it })
                    }
                } else {
                    Text(
                        text  = "Shared room, kept fully apart from your personal record.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    )
                }
                Spacer(Modifier.height(8.dp))
                if (!showTags && roomTags.isNullOrBlank()) {
                    TextButton(onClick = { showTags = true }) { EuLabel("Add tags…") }
                } else {
                    TagField(
                        value = roomTags.orEmpty(),
                        onValueChange = { roomTags = it.ifBlank { null } },
                        known = remember(store, rev) { store.tags() },
                        onCreateTag = { store.addTag(it) },
                    )
                }
                if (room != null) {
                    // SHARING GOES THROUGH EUSYNC (the phone's rule): this
                    // line says what eusync knows about the room, and the
                    // button lands in eusync on this room's share step.
                    // The file export lives on the Rooms screen.
                    val carried = remember(uid, rev) {
                        com.eumeter.desktop.store.EusyncCall.carryOf(room.optString("name"))
                    }
                    var shareSaid by remember(uid) { mutableStateOf<String?>(null) }
                    val shareScope = rememberCoroutineScope()
                    // WITHOUT EUSYNC, NOTHING ABOUT IT HERE (Jim: eusync is
                    // never pushed outside the bottom of Settings) — no line
                    // sending people to Settings, no button that cannot work.
                    val eusyncHere = remember { com.eumeter.desktop.store.EusyncCall.installed() }
                    val line = shareSaid ?: when {
                        carried != null -> com.eumeter.desktop.store.EusyncCall.describe(carried)
                        !eusyncHere -> null
                        else -> "Not shared. Share it through eusync to let others in: nothing else of yours goes with it."
                    }
                    if (line != null) Text(
                        text  = line,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (eusyncHere) TextButton(onClick = {
                            val name = room.optString("name")
                            shareSaid = "Opening eusync\u2026"
                            shareScope.launch {
                                val ok = withContext(Dispatchers.IO) {
                                    com.eumeter.desktop.store.EusyncCall.share(name)
                                }
                                shareSaid = if (ok) null
                                else "eusync isn't running and couldn't be started. Open it from Settings."
                            }
                        }, modifier = Modifier.handCursor()) {
                            EuLabel(if (carried != null) "Open in eusync" else "Share with eusync\u2026")
                        }
                        Spacer(Modifier.weight(1f))
                        if (onArchive != null) TextButton(onClick = { endOwn(); onArchive(); onDismiss() }) { EuLabel("Archive") }
                        if (onDelete != null) TextButton(onClick = { showDeleteConfirm = true }) {
                            Text("Delete", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (showDeleteConfirm) {
                        Text(
                            text  = "Delete this room? It goes with everything recorded in it, kept together and apart from the rest; Rooms \u203a Deleted rooms brings it back. Tap Delete again to confirm.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                        TextButton(onClick = { endOwn(); onDelete?.invoke(); onDismiss() }) {
                            Text("Delete room permanently", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        },
        confirmButton = {
            FilledTonalButton(onClick = { save() }, enabled = nameTaken == null && (room != null || name.isNotBlank()), modifier = Modifier.handCursor()) {
                EuLabel(if (room == null) "Create & enter" else "Save")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { EuLabel("Cancel") } },
    )
}

/** Native save dialog (zenity / kdialog), Swing fallback — the folder picker's sibling. */
internal fun pickSaveFileNative(suggested: String): String? {
    val candidates = listOf(
        listOf("zenity", "--file-selection", "--save", "--confirm-overwrite", "--filename=$suggested", "--title=Save room file"),
        listOf("kdialog", "--getsavefilename", suggested),
    )
    for (cmd in candidates) {
        try {
            val p = ProcessBuilder(cmd).start()
            val out = p.inputStream.bufferedReader().readText().trim()
            val code = p.waitFor()
            if (code == 0 && out.isNotBlank()) return out
            if (code == 1) return null
        } catch (_: Exception) { }
    }
    val chooser = javax.swing.JFileChooser().apply {
        dialogTitle = "Save room file"
        selectedFile = java.io.File(suggested)
        preferredSize = java.awt.Dimension(820, 540)
    }
    return if (chooser.showSaveDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) chooser.selectedFile.absolutePath else null
}
