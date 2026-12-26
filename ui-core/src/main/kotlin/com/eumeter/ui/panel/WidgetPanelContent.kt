package com.eumeter.ui.panel

import androidx.compose.ui.graphics.compositeOver
import com.eumeter.look.EuShapes
import com.eumeter.look.drawEuOrb
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eumeter.ui.gesture.LocalPointerDialect
import com.eumeter.ui.gesture.PanelGestureEvent
import com.eumeter.ui.gesture.PointerDialect
import com.eumeter.ui.gesture.panelGestures
import com.eumeter.ui.model.PanelMetric
import com.eumeter.ui.util.completeColor
import com.eumeter.ui.util.contrastingContentColor
import com.eumeter.ui.util.widgetColor
import com.eumeter.ui.util.label
import com.eumeter.ui.widget.LocalWidgetDefaults
import com.eumeter.ui.widget.LocalWidgetHost
import com.eumeter.ui.widget.WidgetDisplay
import com.eumeter.ui.widget.WidgetKind
import com.eumeter.ui.widget.WidgetSpec
import com.eumeter.ui.widget.WorldZones
import kotlinx.coroutines.delay
import java.time.LocalTime

/**
 * A widget panel: its icon and name, a tap that acts. Lit while it is "on"
 * (a flashlight shining), plain otherwise; GHOSTED where this device cannot
 * act on it (see Widgets.kt) — same place, same size, faded, and its tap
 * goes to the host, which on the desktop offers to link it.
 *
 * [single]: the panel is ONE CELL of the grid. An app's own logo then fills
 * the whole square with nothing around it (Jim, 2026-10-26: "perfect for
 * app full logo to take up whole with no grey border"); a themed glyph sits
 * large and alone on the panel's colour. Anything bigger keeps the icon-
 * and-name face, which scales as it always did.
 *
 * A CLOCK's face is the time itself, ticking by the minute.
 */
@Composable
fun WidgetPanelContent(
    metric: PanelMetric,
    displayConfig: String = "{}",
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
    single: Boolean = false,
    /** This metric's total for its reset period — only a website tile that counts shows it. */
    periodTotal: Double? = null,
) {
    val host = LocalWidgetHost.current
    val defaults = LocalWidgetDefaults.current
    val spec = WidgetSpec.parse(metric.config)
    val available = spec != null && host?.available(spec) == true
    // LIT = ON: a burning flashlight, or a shade switch (Wi-Fi, Bluetooth…)
    // that is on, where the device can tell (Jim, 2026-11-03).
    val on = when {
        spec == null -> false
        spec.kind == WidgetKind.FLASHLIGHT -> host?.torchOn() == true
        spec.kind in WidgetKind.quickSettings -> host?.switchOn(spec.kind) == true
        else -> false
    }
    // THE PANEL'S COLOUR, from its settings (eumeter's swatches or the
    // wheel), when one is chosen; otherwise the widget's ONE colour. A lit
    // flashlight or switch always shows lit.
    val chosen = remember(displayConfig) {
        runCatching { org.json.JSONObject(displayConfig).optString("colorHex", "") }.getOrDefault("")
            .let { com.eumeter.ui.util.parseColorOrNull(it) }
    }
    val surface = when {
        on -> metric.completeColor()
        chosen != null -> chosen
        else -> metric.widgetColor(glow = spec?.glow == true || defaults.look.lit)
    }
    val content = contrastingContentColor(surface)
    // THE PRESS CUE a mouse gets on every other panel (Jim, 2026-10-27:
    // "responsiveness on widgets to desktop click … slight colour response
    // to know it worked"): lit on the press, fading after the release.
    val pressCue = LocalPointerDialect.current == PointerDialect.Mouse
    var pressed by remember { mutableStateOf(false) }
    // A CLOCK HIDDEN UNTIL TAPPED (WidgetSpec.peek): shown by a tap, hidden by the next, and hidden again whenever home is left
    val peek = spec?.kind == WidgetKind.CLOCK && spec.peek
    var peeking by remember(metric.id) { mutableStateOf(false) }
    // The dot sits OUTSIDE the clipped face, so it may lean a little past
    // the panel's corner (Jim, 2026-10-29: "can, but doesn't have to").
    // A LIVE WIDGET takes its own taps (they are handed to it); the panel's
    // tap must not ALSO open its app on top of whatever the widget did.
    val liveHosted = spec?.kind == WidgetKind.HOSTED && spec.hostedId != 0 && host?.hostsWidgets == true &&
        !com.eumeter.ui.widget.LocalPanelInert.current
    val drawerToFront = com.eumeter.ui.panel.LocalDrawerToFront.current
    Box(modifier.fillMaxSize()) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = surface,
        modifier = Modifier
            .fillMaxSize()
            .panelGestures(key = metric.id to "widget") { event ->
                if (pressCue) pressed = event is PanelGestureEvent.Down
                when (event) {
                    is PanelGestureEvent.Tap -> if (spec != null && !liveHosted) {
                        // A ghosted widget's tap is the way to wake it.
                        if (peek) peeking = !peeking
                        else if (available) host?.run(metric.id, metric.name, spec)
                        else host?.configure(metric.id, metric.name, spec)
                    }
                    // Two taps: a switch's settings page; anything else runs
                    // once (a fast double tap used to be swallowed whole).
                    // In a closed drawer whose double tap goes back to its
                    // front (DrawerFront), that is all it does. A live
                    // widget keeps both taps for itself, as ever.
                    is PanelGestureEvent.DoubleTap -> if (drawerToFront != null) {
                        if (!liveHosted) drawerToFront()
                    } else if (spec != null && !liveHosted) {
                        if (available) host?.open(metric.id, metric.name, spec)
                        else host?.configure(metric.id, metric.name, spec)
                    }
                    is PanelGestureEvent.EditMode -> onLongPress()
                    else -> Unit
                }
            },
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
        // ANOTHER APP'S LIVE WIDGET, where this device can host one: it
        // fills the panel but for a thin rim, and the rim is still the
        // panel's — a hold there is edit mode, as on every panel. Inert
        // (edit grid, a drawer being arranged): the app's plain face below.
        if (spec?.kind == WidgetKind.HOSTED && spec.hostedId != 0 && host?.hostsWidgets == true && !com.eumeter.ui.widget.LocalPanelInert.current) {
            androidx.compose.runtime.CompositionLocalProvider(
                com.eumeter.ui.widget.LocalHostedGround provides surface.compositeOver(MaterialTheme.colorScheme.background),
            ) {
                host.HostedWidget(
                    spec,
                    Modifier.fillMaxSize().padding(6.dp).clip(EuShapes.Small),
                )
            }
            return@BoxWithConstraints
        }
        val room = minOf(maxWidth, maxHeight)
        val display = spec?.display ?: defaults.display
        val iconMode = spec?.iconMode ?: defaults.look.iconMode
        // A themed glyph in eumeter tone wears the core amber too.
        // A LIT flashlight's (or switch's) face is the amber itself, so a glyph in the
        // eumeter tone vanished into it (Jim, 2026-11-01: "when illuminated
        // see nothing but the illumination"); lit, it takes the contrast ink.
        val glyphInk = if (on) content else glyphModeInk(iconMode, content)
        // A FAMILY APP NOT ON THIS DEVICE wears its own mark, faded as the name-and-glyph face of any app not here
        // (UNLINKED_ALPHA): at the ghost's 0.38 a dark mark on a dark tile was hard to know (docs/LAUNCHER_AND_ICONS.md §9).
        val absentFamily = !available && spec != null && host?.familyApp(spec) != null
        val ghost = if (available) 1f else if (absentFamily) UNLINKED_ALPHA else 0.38f
        // THE GLYPH: a chosen icon or picture (PanelIcon) first; then the
        // linked app's or program's own icon, for a tile that IS an app;
        // a basic keeps its themed glyph whatever app it opens
        // (WidgetSpec.keepsOwnFace). A clock wears the time.
        val custom = remember(displayConfig) { PanelIcon.of(displayConfig) }
        val isClock = spec?.kind == WidgetKind.CLOCK && !custom.hasGlyph
        // THE ICON NEVER HOLDS UP THE HOME (2026-10-30: loading and styling
        // every app icon in the first composition was most of a cold home's
        // 4 s stall): what is already in memory shows on the first frame;
        // anything else loads off the main thread, the slot empty meanwhile
        // (not the kind's glyph, which would flash and change).
        val wantIcon = !custom.hasGlyph && spec != null && host != null && !spec.keepsOwnFace
        val euFam = spec?.euFamily == true
        val make = LocalArgbImage.current
        val masked = host?.iconsMasked == true
        // an app that came or went: the icon is looked for again
        val appsRev = host?.appsRev ?: 0
        val instant = remember(spec, iconMode, surface, content, appsRev) {
            if (!wantIcon) null
            else host!!.cachedIconFor(spec!!)?.let { styledIconCached(it, iconMode, surface, content, euFam, masked) }
        }
        // (done, icon): done = false while the background load is out.
        // KEYED STATE, not produceState: produceState keeps its value across
        // key changes, so when panels shifted (one removed, the next taking
        // its slot) each kept the OLD panel's icon (2026-10-31: "icon
        // positions and logos were wrong and wack").
        val loadedState = remember(spec, iconMode, surface, content, appsRev) { mutableStateOf((instant != null || !wantIcon) to instant) }
        LaunchedEffect(spec, iconMode, surface, content, appsRev) {
            if (loadedState.value.first) return@LaunchedEffect
            loadedState.value = true to kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                runCatching { host!!.iconFor(spec!!)?.let { styledIconCaching(it, iconMode, surface, content, euFam, make, masked) } }.getOrNull()
            }
        }
        val loaded = loadedState.value
        val iconPending = !loaded.first
        val bitmap = loaded.second
        // AN APP NOT LINKED ON THIS DEVICE SAYS WHICH APP IT IS (Jim,
        // 2026-10-31: "all phone apps just look like the same greyed out
        // 'app' on desktop — how the hell supposed to link them to device
        // appropriate program if you cant see what they are"). With no icon
        // of its own here, the kind's glyph is the same on every one of
        // them — so it wears that glyph AND its name, small, whatever the
        // display (Jim: "just text is ugly … the app icon with the text
        // name underneath so we have both … depending on panel shape above
        // or beside, but even in smallest panels"). Syncing the other
        // device's icon images is not worth what it costs.
        val unlinked = !available && bitmap == null && !iconPending && !custom.hasGlyph &&
            (spec?.kind == WidgetKind.APP || spec?.kind == WidgetKind.HOSTED)
        val shownDisplay = display
        val title = if (unlinked) unlinkedAppName(metric.label(), spec!!) else metric.label()
        // ONE CELL, all icon: no name, no well, no border.
        val fill = single && shownDisplay != WidgetDisplay.NAME
        if (unlinked) UnlinkedAppFace(
            title, widgetKindIcon(spec?.kind, on), content,
            Modifier.fillMaxSize().padding(if (single) 2.dp else 6.dp).alpha(UNLINKED_ALPHA),
        )
        else if (fill && bitmap != null) Image(
            bitmap, contentDescription = title,
            modifier = Modifier.fillMaxSize().alpha(ghost),
            contentScale = ContentScale.Crop,
        )
        else Column(
            modifier = Modifier.fillMaxSize().padding(if (fill) 4.dp else 8.dp).alpha(ghost),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (shownDisplay != WidgetDisplay.NAME) {
                when {
                    isClock -> ClockFace(content, zone = spec?.zone ?: "", show = if (peek) peeking else null, modifier = if (fill || shownDisplay == WidgetDisplay.ICON) Modifier.fillMaxSize() else Modifier)
                    fill -> BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        val big = (minOf(maxWidth, maxHeight) * 0.58f)
                        if (custom.hasGlyph) PanelGlyph(custom, size = big, tint = glyphInk, contentDescription = title)
                        else if (!iconPending) Icon(widgetKindIcon(spec?.kind, on), contentDescription = title, tint = glyphInk, modifier = Modifier.size(big))
                    }
                    else -> {
                        // THE ICON GROWS WITH ITS PANEL (Jim, 2026-10-30: "at a
                        // certain point the icon becomes tiny relative to a giant
                        // panel"): the old fixed sizes are the floor, a share of the
                        // panel's short side the size, with a ceiling so it stays
                        // an icon and not a poster.
                        val big = if (shownDisplay == WidgetDisplay.ICON) (room * 0.5f).coerceIn(44.dp, 128.dp)
                                  else (room * 0.36f).coerceIn(30.dp, 96.dp)
                        // A soft well behind a themed glyph, so an icon-only tile
                        // reads as a button rather than a stray symbol.
                        val well = bitmap == null && !iconPending
                        Box(
                            modifier = if (well) Modifier.size(big + 16.dp).background(content.copy(alpha = 0.10f), CircleShape) else Modifier,
                            contentAlignment = Alignment.Center,
                        ) {
                            when {
                                custom.hasGlyph -> PanelGlyph(custom, size = big, tint = glyphInk, contentDescription = title)
                                bitmap != null -> Image(
                                    bitmap, contentDescription = title, modifier = Modifier.size(big),
                                )
                                iconPending -> Spacer(Modifier.size(big))
                                else -> Icon(
                                    imageVector = widgetKindIcon(spec?.kind, on),
                                    contentDescription = title,
                                    tint = glyphInk,
                                    modifier = Modifier.size(big),
                                )
                            }
                        }
                    }
                }
            }
            if (shownDisplay != WidgetDisplay.ICON && !fill) {
                if (shownDisplay == WidgetDisplay.BOTH) Spacer(Modifier.height(6.dp))
                Text(
                    title,
                    style = if (shownDisplay == WidgetDisplay.NAME && !single) MaterialTheme.typography.titleSmall
                            else MaterialTheme.typography.labelMedium,
                    color = content,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                // A ROUTINE'S TILE says when it last ran here (RoutineRuns).
                if (spec?.kind == WidgetKind.ROUTINE && spec.routineUid.isNotBlank()) {
                    val last = com.eumeter.ui.routine.RoutineRuns.lastRun(spec.routineUid)
                    val clockHidden = com.eumeter.ui.time.ClockHide.hidden
                    // "Not run today: condition not met" (docs/ROUTINES.md §11.2): judged while the tile shows, never stored
                    val minute = liveTimeText()
                    val notRun by androidx.compose.runtime.produceState<String?>(null, spec.routineUid, last, minute) {
                        value = runCatching { com.eumeter.ui.routine.RoutineTiles.note?.invoke(spec.routineUid) }.getOrNull()
                    }
                    val line = remember(last, minute, clockHidden, notRun) {
                        notRun ?: com.eumeter.ui.routine.RoutineRuns.label(last, System.currentTimeMillis(), java.time.ZoneId.systemDefault(), clock = !clockHidden)
                    }
                    Text(
                        line,
                        style = MaterialTheme.typography.labelSmall,
                        color = content.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
        // THE COUNT of a website tile that was asked to count (Jim,
        // 2026-11-14): the person's visits to its site over the stretch they
        // chose, small in the lower corner so the tile stays a tile at every
        // size. Nothing at all where this device cannot read the numbers.
        if (spec != null && spec.visits.isNotBlank() && host?.browserCounts == true && !unlinked) {
            val n = (periodTotal ?: 0.0).toLong()
            Text(
                if (n >= 10_000) "${n / 1000}k" else n.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = surface,
                maxLines = 1,
                modifier = Modifier.align(Alignment.BottomEnd).padding(3.dp).alpha(ghost)
                    .background(content.copy(alpha = 0.86f), EuShapes.Pill)
                    .padding(horizontal = 5.dp, vertical = 1.dp),
            )
        }
        val cueAlpha by pressCueAlpha(pressed)
        if (cueAlpha > 0f) Box(Modifier.fillMaxSize().background(content.copy(alpha = cueAlpha)))
        }
    }
    // THE DOT (Jim, 2026-10-29: "apps should have notif indicator that's
    // low key"): only while the app has a notification, and only when this
    // panel has not turned its dot off. Presence, never content.
    // ON THE CORNER, NOT ON THE FACE (Jim, 2026-10-30: "too much over the
    // panel, should be more on the corner edge off the panel"), and then not
    // floating off it either ("put the center of the orb on the corner edge
    // of the panel exactly"). THE PANEL'S corner, not the cell's ("corner of
    // the cell is ambiguous to all that share the corner, corner of panel is
    // identifiable"): the orb's centre sits ON the rounded edge, where the
    // corner arc crosses the diagonal — R(1 − 1/√2) in from each side.
    // PAINTED, NOT LAID OUT: a one-cell tile (~36 dp) is smaller than the
    // orb, and a child is squeezed to its parent's size — the phone drew a
    // shrunken orb whose centre missed the corner (2026-10-30 screenshot).
    // Drawn over the panel, the orb is its full size and lands exactly.
    if (spec != null && spec.dot && host?.hasNotification(spec) == true) {
        val corner = MaterialTheme.shapes.medium.topEnd
        androidx.compose.foundation.Canvas(Modifier.matchParentSize()) {
            val r = corner.toPx(this.size, this)
            val inset = r * (1f - 1f / kotlin.math.sqrt(2f))
            drawNotificationOrb(
                androidx.compose.ui.geometry.Offset(this.size.width - inset, inset),
                DOT_SIZE.toPx() / 2f,
            )
        }
    }
    }
}

internal val DOT_SIZE = 45.dp

/**
 * THE DOT, in the family's parts: a glowing orb in eumeter's amber — a
 * bright yellow heart fading out through orange, the same on every face
 * (Jim, 2026-10-29: "less coloured circle and more glowing orb").
 * ONE CONTINUOUS FADE (Jim, 2026-10-30: "less lines concentric in it …
 * more diffuse orb with strong center than sphere with an aura"): no
 * separate heart disc and no few-stop bands, but a single radial falloff
 * sampled finely, its colour drifting outward as its light thins.
 */
@Composable
fun NotificationDot(modifier: Modifier = Modifier, size: Dp = 50.dp) {
    androidx.compose.foundation.Canvas(modifier.size(size)) {
        val r = this.size.minDimension / 2f
        drawNotificationOrb(androidx.compose.ui.geometry.Offset(r, r), r)
    }
}

/** The orb itself, centred on [center]; free to spill past the bounds it is drawn in. The family's one orb (eu-look EuOrb). */
fun androidx.compose.ui.graphics.drawscope.DrawScope.drawNotificationOrb(
    center: androidx.compose.ui.geometry.Offset,
    radius: Float,
    alpha: Float = 1f,
) = drawEuOrb(center, radius, alpha)

/** The orb's colour along its radius (eu-look EuOrb: cream → yellow → gold → amber, no orange). */
internal val ORB_HUES get() = com.eumeter.look.EU_ORB_HUES

/** The time now (here, or in [zone]), in the locale's short form, re-read at each new minute. */
@Composable
fun liveTimeText(zone: String = ""): String {
    val text by produceState(initialValue = WorldZones.timeIn(zone), zone) {
        while (true) {
            val now = LocalTime.now()
            value = WorldZones.timeIn(zone)
            delay(60_000L - (now.second * 1000L + now.nano / 1_000_000L) + 50L)
        }
    }
    return text
}

/** A clock widget's face: the time, sized to the room it has; a world
 *  clock adds "tomorrow"/"yesterday" when its date is not ours. */
@Composable
private fun ClockFace(color: Color, zone: String = "", /** A clock hidden until tapped: shown or not, whatever the rest of eumeter does; null = an ordinary clock. */ show: Boolean? = null, modifier: Modifier = Modifier) {
    // THE CLOCK HIDDEN (ui-core ClockHide; a room's rule or a routine's step):
    // the face stays where it is, so the grid does not move, and says nothing.
    val hidden = if (show != null) !show else com.eumeter.ui.time.ClockHide.hidden
    val text = if (hidden) "\u2013:\u2013" else liveTimeText(zone)
    val hint = remember(text, zone, hidden) { if (hidden) "" else WorldZones.dayHint(zone) }
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        // Digits run about 0.6em wide; the time takes most of the width it
        // has, and never more height than the panel.
        // a place too small for "7:21 AM" shows the figures whole, never a piece of a letter
        val shown = if (maxWidth.value / (text.length * 0.62f) < 14f) text.substringBefore(' ') else text
        val byWidth = maxWidth.value / (shown.length * 0.62f)
        val byHeight = maxHeight.value / 1.5f
        val size = minOf(byWidth, byHeight).coerceIn(14f, 44f)
        Text(
            shown,
            color = color,
            fontSize = size.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleLarge.copy(lineHeight = androidx.compose.ui.unit.TextUnit.Unspecified),
        )
        if (hint.isNotEmpty()) Text(
            hint, color = color.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}

/** How far an app that is not on this device is faded: plainly not here, still known at a glance. */
internal const val UNLINKED_ALPHA = 0.72f

/** The name an unlinked app wears: the panel's own, unless that is only the
 *  kind's title ("App"), then the app's own name from its package, program
 *  or widget provider ("com.zomato.android" → "Zomato"). */
fun unlinkedAppName(label: String, spec: WidgetSpec): String {
    if (label.isNotBlank() && label != spec.kind.title) return label
    // the family's own name, lowercase as it is always written ("com.eumeter.eufiles" is eufiles, not "Eumeter")
    (spec.familyOn(true) ?: spec.familyOn(false) ?: spec.familyApp)?.let { return it.name }
    val raw = spec.packageName.ifBlank { spec.hostedProvider.substringBefore('/') }
    val fromPackage = raw.split('.').filter { it.isNotBlank() && it !in setOf("com", "org", "net", "android", "app", "apps", "mobile", "io", "co") }
        .firstOrNull()
    val fromProgram = spec.desktopTarget.trim().substringAfterLast('/').substringBefore(' ').substringBeforeLast(".desktop")
    val name = fromPackage ?: fromProgram.ifBlank { null } ?: return label.ifBlank { spec.kind.title }
    return name.replaceFirstChar { it.uppercase() }
}

/** An unlinked app's face: the kind's glyph with the app's name in small
 *  type — under it on a squarish or tall panel, beside it on a wide one. */
@Composable
private fun UnlinkedAppFace(name: String, glyph: androidx.compose.ui.graphics.vector.ImageVector, ink: Color, modifier: Modifier) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val wide = maxWidth > maxHeight * 1.6f
        val short = minOf(maxWidth, maxHeight)
        if (wide) {
            val g = (short * 0.6f).coerceAtMost(56.dp)
            androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(glyph, contentDescription = null, tint = ink, modifier = Modifier.size(g))
                Spacer(Modifier.width((short * 0.12f).coerceIn(2.dp, 10.dp)))
                Text(
                    name, color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    fontSize = (short.value * 0.24f).coerceIn(7f, 14f).sp, lineHeight = (short.value * 0.28f).coerceIn(8f, 17f).sp,
                )
            }
        } else {
            // Even a one-cell tile keeps both: the type shrinks before the
            // name goes.
            val fs = minOf((maxWidth.value * 0.2f).coerceAtMost(13f), maxWidth.value * 0.92f / (name.length.coerceAtLeast(3) * 0.6f)).coerceAtLeast(5f)
            val g = (minOf(maxWidth, maxHeight - (fs * 1.25f).dp) * 0.62f).coerceIn(10.dp, 72.dp)
            val lines = if (maxHeight > 80.dp) 2 else 1
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(glyph, contentDescription = null, tint = ink, modifier = Modifier.size(g))
                Text(
                    name, color = ink, maxLines = lines, overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center, fontSize = fs.sp, lineHeight = (fs * 1.15f).sp,
                )
            }
        }
    }
}
