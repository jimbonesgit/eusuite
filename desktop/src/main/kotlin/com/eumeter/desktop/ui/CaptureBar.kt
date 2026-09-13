package com.eumeter.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Notes
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.eumeter.ui.OnDismissRequest
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.eumeter.desktop.model.T
import com.eumeter.desktop.model.formatAt
import com.eumeter.desktop.model.isLive
import com.eumeter.desktop.model.strOrNull
import com.eumeter.desktop.model.intOrNull
import com.eumeter.desktop.model.timestampMs
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import com.eumeter.desktop.store.DesktopStore
import com.eumeter.desktop.store.AudioRecorder
import com.eumeter.desktop.store.Ops
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.focus.focusRequester
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.alpha
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.filled.Stop
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import com.eumeter.ui.capture.HueButton
import com.eumeter.ui.capture.HueFieldCanvas
import com.eumeter.ui.capture.hueArcColorAt
import androidx.compose.ui.unit.IntOffset
import com.eumeter.ui.capture.hueArcContains
import com.eumeter.ui.util.parseColorOrNull
import com.eumeter.ui.capture.HueWheel
import com.eumeter.ui.capture.NoteButton
import com.eumeter.ui.capture.PulseButton
import com.eumeter.ui.capture.PulseArcCanvas
import com.eumeter.ui.theme.ArcLow

/**
 * The capture strip: pulse, hue, word and quick note, always within reach.
 *
 * On the phone these live in a root-level overlay above every screen, so
 * capturing never costs a navigation — that is the whole point of them, and
 * a capture you have to go somewhere to make is a capture you don't make.
 * This is the same idea as a thin persistent strip: it sits below the tab
 * content, so it is present on the log, the metrics list, inside a room —
 * everywhere, exactly as on mobile.
 *
 * The phone's buttons are drag-rich (hold-and-drag the pulse to pick a
 * score, drag the hue button around an arc). Those gestures are built for a
 * thumb; here each button opens a small dialog instead, which is the
 * desktop-shaped way to say the same thing. The DATA is identical — same
 * rows, same fields, same tables — so the phone reads these captures exactly
 * as its own.
 *
 * [store] is the surface being recorded into: inside a room this is that
 * room's store, so a capture made in a room lands in the room's record and
 * nowhere else.
 */
/** Width held open for the note menu's three icons (40dp each + gaps), so
 *  opening it never shifts the buttons beside it. */
private val NOTE_MENU_LANE = 150.dp

@Composable
fun CaptureBar(
    store: DesktopStore,
    roomName: String? = null,
    /**
     * Non-null anywhere BUT home: the logo then acts as a way back.
     *
     * The eumeter mark is the one constant on every screen, so it makes a
     * natural anchor — one press returns to the record instead of hunting
     * for the right tab. On home there is nowhere to go, so it stays the
     * pulse button it always was.
     */
    onGoHome: (() -> Unit)? = null,
    /**
     * Where captures are announced, so the home screen can say what just
     * happened and offer to take it back. Null in contexts with nowhere to
     * show it — the capture still records, it just goes unremarked.
     */
    recent: com.eumeter.desktop.store.RecentActions? = null,
) {
    var pulseOpen by remember { mutableStateOf(false) }
    var hueOpen by remember { mutableStateOf(false) }
    var wordOpen by remember { mutableStateOf(false) }
    var noteOpen by remember { mutableStateOf(false) }
    var audioOpen by remember { mutableStateOf(false) }
    var noteMenuOpen by remember { mutableStateOf(false) }
    // Tags travel between devices; offering the ones already in the record
    // is what makes them shared rather than retyped.
    // Keyed on the store revision so a tag created from the "+ tag"
    // field is offered as a chip immediately, not after a reload.
    val tagRev by store.revision.collectAsState()
    val knownTags = remember(store, tagRev) { store.tags() }
    // Where the hue button sits, so its arc can be drawn around it.
    var hueButtonCenter by remember { mutableStateOf(Offset.Zero) }
    var pulseButtonCenter by remember { mutableStateOf(Offset.Zero) }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 3.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
            // Reserving space for the note menu costs ~300dp with its
            // balancer. Below that the row cannot fit and the buttons slide
            // off-centre and then off-screen, so the reservation is dropped
            // and the menu overlays instead — the buttons stay put and
            // stay visible, which matters more than never shifting.
            val roomForLane = maxWidth >= 520.dp
            // Centred as a group, like the phone's BottomCenter row: note,
            // pulse, hue, in that order. The menu's icons are laid out in a
            // fixed-width lane to the LEFT of the note button, so opening
            // them fills reserved space instead of shoving the buttons
            // sideways under the cursor.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (roomForLane) 40.dp else 24.dp),
                modifier = Modifier.align(Alignment.Center),
            ) {
                // A RESERVED lane to the left of the note button, always
                // this wide whether or not the menu is open. Merely
                // reordering the children was not enough: the row is
                // centred, so ANY change in its content re-centres the
                // group and slides the button out from under the cursor.
                if (roomForLane) {
                    Box(Modifier.width(NOTE_MENU_LANE), contentAlignment = Alignment.CenterEnd) {
                        if (noteMenuOpen) {
                            NoteMenuIcons(
                                onQuickNote = { noteMenuOpen = false; noteOpen = true },
                                onWord = { noteMenuOpen = false; wordOpen = true },
                                onAudio = { noteMenuOpen = false; audioOpen = true },
                            )
                        }
                    }
                }
                NoteButton(
                    hasRecentPulse = false,
                    onTap = { noteMenuOpen = !noteMenuOpen },
                    onDragMenuReveal = { noteMenuOpen = true },
                    onDragReleaseAt = { _, _ -> },
                )
                PulseButton(
                    isActive = pulseOpen,
                    onButtonPositioned = { pulseButtonCenter = it },
                    onGestureStart = {},
                    onDrag = {},
                    onGestureEnd = {},
                    // Off home the logo goes home; on home it opens the
                    // pulse arc, as it always has.
                    onSingleTap = { onGoHome?.invoke() ?: run { pulseOpen = true } },
                    onDoubleTap = { onGoHome?.invoke() ?: run { pulseOpen = true } },
                )
                HueButton(
                    isActive = hueOpen,
                    onTap = { hueOpen = true },
                    onButtonPositioned = { hueButtonCenter = it },
                    onGestureStart = {},
                    onGestureEnd = {},
                    onDrag = {},
                )
                // Balances the note-menu lane on the left, so the three
                // BUTTONS sit centred rather than the lane-plus-buttons
                // block sitting centred and pushing them off to one side.
                if (roomForLane) Spacer(Modifier.width(NOTE_MENU_LANE))
            }
            // Only say something when it is NOT the obvious case. Recording
            // to your own record is the default and needs no announcement;
            // being inside a room is the thing worth knowing, because a
            // capture landing in the wrong surface cannot be undone.
            if (!roomForLane && noteMenuOpen) {
                Box(Modifier.align(Alignment.CenterStart)) {
                    NoteMenuIcons(
                        onQuickNote = { noteMenuOpen = false; noteOpen = true },
                        onWord = { noteMenuOpen = false; wordOpen = true },
                        onAudio = { noteMenuOpen = false; audioOpen = true },
                    )
                }
            }
            roomName?.let { name ->
                Text(
                    "→ $name",
                    style = MaterialTheme.typography.labelSmall,
                    color = AmberGlow,
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
            }
        }
    }

    if (pulseOpen) {
        PulseArcOverlay(
            anchor = pulseButtonCenter,
            onPick = { score ->
                val row = Ops.logPulse(store, score, null, null)
                recent?.add("Pulse $score", T.PULSES, row.optString("uid"), store)
                pulseOpen = false
            },
            onDismiss = { pulseOpen = false },
        )
    }
    if (hueOpen) {
        HueArcOverlay(
            anchor = hueButtonCenter,
            onPick = { c ->
                val row = Ops.logHue(store, c.toArgb(), null)
                recent?.add("Colour", T.HUES, row.optString("uid"), store)
                hueOpen = false
            },
            onDismiss = { hueOpen = false },
        )
    }
    if (audioOpen) AudioDialog(store, recent) { audioOpen = false }
    if (wordOpen) {
        TextCaptureDialog(
            knownTags = knownTags,
            store = store,
            title = "Word",
            label = "one word",
            confirm = "Catch it",
            onDismiss = { wordOpen = false },
            onSave = { text, tags ->
                val row = Ops.addWordNote(store, text, tags)
                recent?.add("Word — ${text.take(24)}", T.NOTES, row.optString("uid"), store)
                wordOpen = false
            },
        )
    }
    if (noteOpen) {
        TextCaptureDialog(
            knownTags = knownTags,
            store = store,
            title = "Quick note",
            label = "note",
            confirm = "Save",
            multiline = true,
            historyTable = T.NOTES,
            onDismiss = { noteOpen = false },
            onSave = { text, tags ->
                val row = Ops.addQuickNote(store, text, tags)
                recent?.add("Quick note — ${text.take(24)}", T.NOTES, row.optString("uid"), store)
                noteOpen = false
            },
        )
    }
}

/**
 * The pulse arc, drawn around its own button.
 *
 * Same shape as the hue picker, and for the same reason Jim gave: the
 * button you pressed is the button you press again to cancel, so backing
 * out never means travelling anywhere. A sheet with a Cancel elsewhere on
 * screen fails that however the sheet is arranged, which is why moving the
 * button around inside one never fixed it.
 *
 * Angle around the arc is the score: the canvas sweeps 270 degrees from
 * bottom-left, and 1..100 maps along it, so the hit test mirrors exactly
 * what PulseArcCanvas draws rather than assuming a shape of its own.
 */
@Composable
private fun PulseArcOverlay(
    anchor: Offset,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val density = LocalDensity.current
    val cancelPx = with(density) { 30.dp.toPx() }
    val strokePx = with(density) { 28.dp.toPx() }
    // A FIXED radius. PulseArcCanvas sizes itself from the button's distance
    // to the window edge, which on a desktop window is most of the screen —
    // the arc came out ginormous. The canvas is handed a synthetic centre far
    // enough from the origin to produce the radius we want, and the arc is
    // then translated back over the real button.
    val arcRadius = with(density) { 108.dp.toPx() }
    val canvasCentre = remember(arcRadius) { Offset(arcRadius / 0.82f, arcRadius / 0.82f) }

    var score by remember { mutableStateOf(50) }
    var over by remember { mutableStateOf(false) }

    OnDismissRequest { onDismiss() }
    Popup(onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) {
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(anchor) {
                    awaitPointerEventScope {
                        while (true) {
                            val e = awaitPointerEvent()
                            val pos = e.changes.firstOrNull()?.position ?: continue
                            val dx = pos.x - anchor.x
                            val dy = pos.y - anchor.y
                            val r = kotlin.math.sqrt(dx * dx + dy * dy)

                            // Back on the button = cancel: the same spot
                            // that opened this closes it, so backing out
                            // never means travelling across the window.
                            val onButton = r <= cancelPx
                            over = !onButton &&
                                r in (arcRadius - strokePx)..(arcRadius + strokePx)
                            if (over) {
                                // Canvas convention: y grows downward, and
                                // the sweep runs 135 -> 405.
                                var deg = Math.toDegrees(
                                    kotlin.math.atan2(dy.toDouble(), dx.toDouble()),
                                ).toFloat()
                                if (deg < 135f) deg += 360f
                                val frac = ((deg - 135f) / 270f).coerceIn(0f, 1f)
                                score = ((frac * 99f).toInt() + 1).coerceIn(1, 100)
                            }

                            if (e.type == PointerEventType.Press) {
                                if (onButton || !over) onDismiss() else onPick(score)
                                e.changes.forEach { it.consume() }
                            }
                        }
                    }
                },
        ) {
            PulseArcCanvas(
                value = score,
                buttonCenter = canvasCentre,
                gestureAlpha = 1f,
                modifier = Modifier
                    .matchParentSize()
                    .offset {
                        IntOffset(
                            (anchor.x - canvasCentre.x).toInt(),
                            (anchor.y - canvasCentre.y).toInt(),
                        )
                    },
            )
        }
    }
}

/**
 * The hue arc, drawn where the button is.
 *
 * The phone puts nothing behind it: the arc simply appears around the hue
 * button and you pick a colour off it. Wrapping it in a titled sheet with a
 * surface behind it — which is what this was — buries a one-gesture capture
 * under furniture.
 *
 * A half-circle rather than the phone's corner-anchored quarter: the button
 * sits mid-bar here, not in a screen corner, so there is room on both sides
 * and the sweep can be the full 180°.
 */
@Composable
private fun HueArcOverlay(
    anchor: Offset,
    onPick: (Color) -> Unit,
    onDismiss: () -> Unit,
) {
    val density = LocalDensity.current
    val innerPx = with(density) { 34.dp.toPx() }
    val outerPx = with(density) { 150.dp.toPx() }
    // 180° opening upward from the button: 180 -> 360 in screen degrees,
    // where 270 is straight up.
    val startDeg = 180f
    val sweepDeg = 180f

    var preview by remember { mutableStateOf(Offset.Zero) }
    var previewColor by remember { mutableStateOf(Color.Transparent) }
    var showHex by remember { mutableStateOf(false) }
    // The hex button sits on the same ring as the arc's outer edge, up and
    // to the left — the phone's placement, which keeps it clear of the sweep.
    val hexCenter = remember(anchor, outerPx) {
        val r = outerPx + with(density) { 34.dp.toPx() }
        val rad = Math.toRadians(135.0)
        Offset(
            anchor.x + (r * kotlin.math.cos(rad)).toFloat(),
            anchor.y - (r * kotlin.math.sin(rad)).toFloat(),
        )
    }

    // Escape closes the FIELD — but not while the hex dialog is up, or one
    // press would dismiss both and the typed colour would be lost along with
    // the picker that asked for it. The dialog owns Escape while it is open.
    OnDismissRequest(enabled = !showHex) { onDismiss() }
    Popup(
        onDismissRequest = { if (!showHex) onDismiss() },
        properties = PopupProperties(focusable = true),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                // The whole field takes the colour under the cursor, as on
                // the phone: you see the choice at full size before
                // committing to it, not just a dot on an arc.
                //
                // FULL OPACITY, exactly as the phone does it (PulseOverlay's
                // hueFieldAlpha reaches 1f once the gesture is engaged). At
                // 30% every colour was washed toward the background, so the
                // thing you were choosing was never actually the thing you
                // saw — which is the entire point of filling the field.
                .background(previewColor)
                .pointerInput(anchor) {
                    awaitPointerEventScope {
                        while (true) {
                            // THE FINAL PASS, not the default Main one.
                            //
                            // Main runs parent-before-child, so this field saw
                            // every press first — including presses on the
                            // hex button sitting inside it. The press landed
                            // outside the arc, so this read it as "not this
                            // after all", called onDismiss(), and tore the
                            // whole overlay down before the button's own
                            // click handler ever ran. That is why # did
                            // nothing.
                            //
                            // Final runs child-before-parent and reports what
                            // the children already consumed, so a press the
                            // hex button took is skipped here rather than
                            // being treated as a click on empty space.
                            val e = awaitPointerEvent(PointerEventPass.Final)
                            val pos = e.changes.firstOrNull()?.position ?: continue
                            val handledByChild = e.changes.any { it.isConsumed }
                            val inside =
                                hueArcContains(pos, anchor, innerPx, outerPx, startDeg, sweepDeg)
                            if (inside && !handledByChild) {
                                preview = pos
                                previewColor = hueArcColorAt(pos, anchor, innerPx, outerPx, startDeg, sweepDeg)
                            }
                            if (e.type == PointerEventType.Press && !handledByChild) {
                                // Outside the arc means "not this after all".
                                if (inside) onPick(previewColor) else onDismiss()
                                e.changes.forEach { it.consume() }
                            }
                        }
                    }
                },
        ) {
            HueFieldCanvas(
                alpha = 1f,
                anchorScreen = anchor,
                innerRadiusPx = innerPx,
                outerRadiusPx = outerPx,
                arcStartDeg = startDeg,
                arcSweepDeg = sweepDeg,
                thumbScreenPos = preview,
                thumbColor = previewColor,
                modifier = Modifier.matchParentSize(),
            )
            // NO CURSOR-CHASING CANCEL. There used to be an ✕ that followed
            // the pointer around the field, on the theory that backing out
            // should not cost a journey across the window. In practice it
            // was a permanent distraction sitting on top of the very colour
            // being judged, and it was never needed: clicking anywhere
            // outside the arc already cancels, and so does Escape. Two ways
            // out, neither of which draws anything on screen.
            // Hex entry, for a colour you already know the name of.
            Box(
                Modifier
                    .offset {
                        IntOffset(
                            (hexCenter.x - with(density) { 22.dp.toPx() }).toInt(),
                            (hexCenter.y - with(density) { 22.dp.toPx() }).toInt(),
                        )
                    }
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .handCursor()
                    .clickable { showHex = true },
                contentAlignment = Alignment.Center,
            ) {
                Text("#", style = MaterialTheme.typography.titleMedium, color = AmberGlow)
            }
        }
    }

    if (showHex) {
        HexEntryDialog(
            onDismiss = { showHex = false },
            onPick = { showHex = false; onPick(it) },
        )
    }
}

/**
 * Type a colour instead of picking one.
 *
 * Accepts the same forms the phone does — #RGB, #RRGGBB, #AARRGGBB, with or
 * without the hash — through the shared parser, so a hex typed here and one
 * typed on the phone land on the same colour.
 */
@Composable
private fun HexEntryDialog(onDismiss: () -> Unit, onPick: (Color) -> Unit) {
    // TextFieldValue, not String: the caret is state here, and the whole
    // point is that it is already in the right place.
    //
    // Prefilled with "#" and the caret behind it — reaching for this button
    // means you know the value, so the field should be ready to receive it
    // with no click and no leading character to remember.
    var field by remember {
        mutableStateOf(
            androidx.compose.ui.text.input.TextFieldValue(
                text = "#",
                selection = androidx.compose.ui.text.TextRange(1),
            ),
        )
    }
    val raw = field.text
    val parsed = remember(raw) { parseColorOrNull(raw) }
    val hexFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        runCatching { hexFocus.requestFocus() }
    }
    CaptureSheet(
        title = "Hex colour",
        onDismiss = onDismiss,
        confirm = {
            TextButton(enabled = parsed != null, onClick = { parsed?.let(onPick) }) {
                Text("Use it")
            }
        },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = field,
                onValueChange = { field = it },
                label = { Text("#RRGGBB") },
                singleLine = true,
                // A lone "#" is the starting state, not a mistake — only
                // complain once something has actually been typed.
                isError = raw.trimStart('#').isNotBlank() && parsed == null,
                // Enter commits, as on every other single-line field here.
                modifier = Modifier.weight(1f)
                    .focusRequester(hexFocus)
                    .onEnterKey { parsed?.let(onPick) },
            )
            Spacer(Modifier.width(12.dp))
            Box(
                Modifier.size(44.dp).clip(CircleShape)
                    .background(parsed ?: MaterialTheme.colorScheme.surfaceVariant),
            )
        }
    }
}

@Composable
private fun TextCaptureDialog(
    knownTags: List<String>,
    store: DesktopStore,
    title: String,
    label: String,
    confirm: String,
    multiline: Boolean = false,
    /** Which table to show recent entries from, when there is one worth
     *  offering. Null = no history for this capture. */
    historyTable: String? = null,
    onDismiss: () -> Unit,
    onSave: (String, String?) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    var tags by remember { mutableStateOf("") }
    var showHistory by remember { mutableStateOf(false) }
    // OPENING IS TYPING. The hue's hex field next door already focuses
    // itself; this one needed a second click before a word could be
    // written (Jim). Same rule as the phone's capture overlay.
    val entryFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { entryFocus.requestFocus() } }
    CaptureSheet(
        title = title,
        onDismiss = onDismiss,
        confirm = {
            TextButton(
                enabled = text.isNotBlank(),
                onClick = { onSave(text.trim(), tags.ifBlank { null }) },
            ) { Text(confirm) }
        },
    ) {
        Column {
                OutlinedTextField(
                    value = text, onValueChange = { text = it },
                    label = { Text(label) },
                    modifier = Modifier.fillMaxWidth().focusRequester(entryFocus),
                    singleLine = !multiline,
                    minLines = if (multiline) 4 else 1,
                )
                Spacer(Modifier.height(8.dp))
                TagField(
                    value = tags,
                    onValueChange = { tags = it },
                    known = knownTags,
                    onCreateTag = { store.addTag(it) },
                )
                // WHAT YOU WROTE BEFORE. Capturing a thought usually
                // benefits from seeing the last few — and there was no way
                // to reach them from here at all, so the only recourse was
                // to leave the dialog and go looking.
                if (historyTable != null) {
                    val recent = remember(historyTable, showHistory) {
                        store.rows(historyTable)
                            .filter { it.isLive && !it.strOrNull("text").isNullOrBlank() }
                            .sortedByDescending { it.timestampMs }
                            .take(20)
                    }
                    if (recent.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        TextButton(
                            onClick = { showHistory = !showHistory },
                            modifier = Modifier.handCursor(),
                        ) {
                            Text(
                                if (showHistory) "Hide earlier notes"
                                else "Earlier notes (${recent.size})",
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                        if (showHistory) {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 220.dp)
                                    .verticalScroll(rememberScrollState()),
                            ) {
                                recent.forEach { n ->
                                    Column(Modifier.padding(vertical = 4.dp)) {
                                        Text(
                                            formatAt(
                                                n.timestampMs,
                                                n.intOrNull("tzOffsetMin"),
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Text(
                                            n.strOrNull("text").orEmpty(),
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 3,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
        }
    }
}

/**
 * Voice capture.
 *
 * A microphone is not a phone-only device, so audio is a first-class
 * capture here. Recording writes straight into the folder's `audio/`
 * directory and the row references it as `audio/<name>` exactly as
 * BACKUP_SPEC requires, so the phone picks the recording up as its own.
 *
 * A note can be typed while recording, the way it can on the phone — the
 * thought that prompted the recording is usually worth keeping next to it.
 */
@Composable
private fun AudioDialog(
    store: DesktopStore,
    recent: com.eumeter.desktop.store.RecentActions?,
    onClose: () -> Unit,
) {
    // Keyed on the store revision so a tag created from the "+ tag"
    // field is offered as a chip immediately, not after a reload.
    val tagRev by store.revision.collectAsState()
    val knownTags = remember(store, tagRev) { store.tags() }
    val recorder = remember { AudioRecorder() }
    val supported = remember { recorder.isSupported() }
    var recording by remember { mutableStateOf(false) }
    var elapsed by remember { mutableStateOf(0L) }
    var savedFile by remember { mutableStateOf<java.io.File?>(null) }
    var savedMs by remember { mutableStateOf(0L) }
    var text by remember { mutableStateOf("") }
    var showNoteField by remember { mutableStateOf(false) }
    var tags by remember { mutableStateOf("") }

    // Tick while recording so the duration is visibly live.
    androidx.compose.runtime.LaunchedEffect(recording) {
        while (recording) {
            elapsed = recorder.elapsedMs()
            kotlinx.coroutines.delay(100)
        }
    }
    // A dialog dismissed mid-take must not leave the line open.
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { if (recorder.isRecording) recorder.stop() }
    }

    // The phone's pulse ring: a soft halo breathing behind the button while
    // the mic is live. It is the thing that says "this is running" from
    // across the room, and it is why the phone needs no blinking dot.
    val pulse = rememberInfiniteTransition(label = "mic_pulse")
    val pulseScale by pulse.animateFloat(
        initialValue = 1f,
        targetValue = 1.22f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(
                700, easing = androidx.compose.animation.core.LinearEasing,
            ),
            androidx.compose.animation.core.RepeatMode.Reverse,
        ),
        label = "mic_scale",
    )
    val pulseAlpha by pulse.animateFloat(
        initialValue = 0.35f,
        targetValue = 0f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(
                700, easing = androidx.compose.animation.core.LinearEasing,
            ),
            androidx.compose.animation.core.RepeatMode.Reverse,
        ),
        label = "mic_alpha",
    )

    fun durationLabel(ms: Long): String {
        val secs = ms / 1000
        return "%d:%02d".format(secs / 60, secs % 60)
    }

    val hasRecordedContent = recording || savedFile != null

    fun discardAll() {
        if (recorder.isRecording) recorder.stop()
        // Nothing was kept, so don't leave the file behind either.
        savedFile?.let { f -> runCatching { f.delete() } }
        onClose()
    }

    fun saveAndClose() {
        if (recorder.isRecording) {
            savedMs = recorder.stop() ?: 0L
            recording = false
        }
        val f = savedFile
        val note = text.trim().ifBlank { null }
        // The phone's rule: keep it if there is real audio OR a note. A
        // half-second of silence with nothing written is not an entry.
        if (f != null && savedMs > 500L) {
            val row = Ops.addAudio(store, f.name, savedMs, note, tags.ifBlank { null })
            recent?.add("Audio ${durationLabel(savedMs)}", T.AUDIO, row.optString("uid"), store)
        } else {
            f?.let { runCatching { it.delete() } }
        }
        onClose()
    }

    CaptureSheet(
        title = "Audio",
        // Dismissing SAVES when there is something to keep — the phone's
        // behaviour, and the reason Discard has to be an explicit act.
        onDismiss = { if (hasRecordedContent) saveAndClose() else discardAll() },
        confirm = {},
        showFooter = false,
    ) {
        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (!supported) {
                Text(
                    "No microphone available on this machine.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            } else {
                // THE TIMER, big — the phone's displayMedium. What you want
                // to know while recording is how long you have been talking,
                // so it is the largest thing on the sheet.
                Text(
                    durationLabel(if (recording) elapsed else savedMs),
                    style = MaterialTheme.typography.displaySmall,
                    color = when {
                        recording -> MaterialTheme.colorScheme.primary
                        savedFile != null -> MaterialTheme.colorScheme.onSurfaceVariant
                        else -> MaterialTheme.colorScheme.onSurface
                    },
                )

                // The central mic/stop button, with the pulse ring behind it.
                // Fixed 88dp so the halo never shifts the sheet's height.
                Box(Modifier.size(88.dp), contentAlignment = Alignment.Center) {
                    if (recording) {
                        Box(
                            Modifier
                                .size(88.dp)
                                .scale(pulseScale)
                                .alpha(pulseAlpha)
                                .background(MaterialTheme.colorScheme.primary, CircleShape),
                        )
                    }
                    FilledIconButton(
                        onClick = {
                            if (recording) {
                                savedMs = recorder.stop() ?: 0L
                                recording = false
                            } else {
                                // Re-recording replaces the previous take —
                                // leaving the old file behind would orphan it
                                // in the folder with nothing referencing it.
                                savedFile?.let { old -> runCatching { old.delete() } }
                                val name = "desktop-%d.wav".format(System.currentTimeMillis())
                                val target =
                                    java.io.File(java.io.File(store.folder, "audio"), name)
                                if (recorder.start(target)) {
                                    savedFile = target
                                    savedMs = 0L
                                    elapsed = 0L
                                    recording = true
                                }
                            }
                        },
                        modifier = Modifier.size(64.dp).handCursor(),
                    ) {
                        Icon(
                            if (recording) Icons.Filled.Stop else Icons.Outlined.Mic,
                            contentDescription = when {
                                recording -> "Stop recording"
                                savedFile != null -> "Record again"
                                else -> "Start recording"
                            },
                            modifier = Modifier.size(32.dp),
                        )
                    }
                }

                // The status line, in the phone's own words.
                Text(
                    when {
                        recording -> "Click to stop"
                        savedFile != null -> "Recorded — click to record again"
                        else -> "Click to record"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // The note, behind a button — same as the phone, and for the
            // same reason: an always-open field pushes the record button
            // around and implies a note is expected when it is optional.
            if (!showNoteField) {
                FilledTonalIconButton(
                    onClick = { showNoteField = true },
                    modifier = Modifier.size(36.dp).handCursor(),
                ) {
                    Icon(
                        Icons.AutoMirrored.Outlined.Notes,
                        contentDescription = "Add note",
                        modifier = Modifier.size(18.dp),
                    )
                }
            } else {
                val noteFocus = remember { androidx.compose.ui.focus.FocusRequester() }
                androidx.compose.runtime.LaunchedEffect(Unit) {
                    runCatching { noteFocus.requestFocus() }
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    placeholder = { Text("Add a note…") },
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth().focusRequester(noteFocus),
                )
            }

            TagField(
                value = tags,
                onValueChange = { tags = it },
                known = knownTags,
                onCreateTag = { store.addTag(it) },
                modifier = Modifier.fillMaxWidth(),
            )

            // DISCARD and DONE, labelled, side by side, equal width — the
            // phone's own pair. The desktop had a single "Save recording"
            // and left throwing a take away to closing the window, which is
            // not a decision anyone should have to infer.
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(
                    onClick = { discardAll() },
                    modifier = Modifier.weight(1f).handCursor(),
                ) {
                    Text(
                        "Discard",
                        color = if (hasRecordedContent) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(
                    onClick = { saveAndClose() },
                    enabled = hasRecordedContent,
                    modifier = Modifier.weight(1f).handCursor(),
                ) {
                    Text("Done", color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

/**
 * The note button's three kinds, as three little icons.
 *
 * On the phone they fan out around the button when you tap it, and you tap
 * the one you want. Same here: they appear directly above the note button,
 * in the phone's order — quick note, word, audio.
 */
@Composable
private fun NoteMenuIcons(
    onQuickNote: () -> Unit,
    onWord: () -> Unit,
    onAudio: () -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NoteMenuIcon(Icons.Outlined.Notes, "Quick note", onQuickNote)
        NoteMenuIcon(Icons.Outlined.Edit, "Word", onWord)
        NoteMenuIcon(Icons.Outlined.Mic, "Audio", onAudio)
    }
}

@Composable
private fun NoteMenuIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = CircleShape,
        tonalElevation = 4.dp,
        modifier = Modifier.size(40.dp).handCursor().clickable { onClick() },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = label, tint = AmberGlow)
        }
    }
}

/**
 * A capture surface that rises from the BOTTOM, where its button is.
 *
 * The phone opens these as bottom sheets: the button you pressed sits at
 * the bottom of the screen, so what it opens comes up from there. A
 * centred dialog throws that away and makes every capture feel like it
 * jumped to the middle of the window — which is what it did.
 */
@Composable
private fun CaptureSheet(
    title: String,
    onDismiss: () -> Unit,
    confirm: @Composable () -> Unit,
    /**
     * Sheets that carry their OWN labelled actions (audio's Discard/Done —
     * the phone's pair) suppress this footer. Otherwise the sheet would end
     * in three buttons, one of them a bare "Cancel" that says less than the
     * "Discard" sitting beside it.
     */
    showFooter: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    // Escape closes it, like every other dismissible surface here.
    OnDismissRequest { onDismiss() }
    Popup(
        alignment = Alignment.BottomCenter,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp,
            shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(20.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = AmberGlow)
                Spacer(Modifier.height(12.dp))
                // Whatever the sheet holds can EXPAND — tag chips, earlier
                // notes, a long draft. The content scrolls inside the window
                // while the title and the footer buttons stay on screen; a
                // sheet must never push its own Save out of reach.
                Column(
                    Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                ) { content() }
                if (showFooter) {
                    Spacer(Modifier.height(16.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(onClick = onDismiss) { Text("Cancel") }
                        Spacer(Modifier.width(8.dp))
                        confirm()
                    }
                }
            }
        }
    }
}

