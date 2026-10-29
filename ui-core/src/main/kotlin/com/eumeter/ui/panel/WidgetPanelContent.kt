package com.eumeter.ui.panel

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
) {
    val host = LocalWidgetHost.current
    val defaults = LocalWidgetDefaults.current
    val spec = WidgetSpec.parse(metric.config)
    val available = spec != null && host?.available(spec) == true
    val on = spec?.kind == WidgetKind.FLASHLIGHT && host?.torchOn() == true
    // THE PANEL'S COLOUR, from its settings (eumeter's swatches or the
    // wheel), when one is chosen; otherwise the widget's ONE colour. A lit
    // flashlight always shows lit.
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
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = surface,
        modifier = modifier
            .fillMaxSize()
            .panelGestures(key = metric.id to "widget") { event ->
                if (pressCue) pressed = event is PanelGestureEvent.Down
                when (event) {
                    is PanelGestureEvent.Tap -> if (spec != null) {
                        // A ghosted widget's tap is the way to wake it.
                        if (available) host?.run(metric.id, metric.name, spec)
                        else host?.configure(metric.id, metric.name, spec)
                    }
                    is PanelGestureEvent.EditMode -> onLongPress()
                    else -> Unit
                }
            },
    ) {
        Box(Modifier.fillMaxSize()) {
        val display = spec?.display ?: defaults.display
        val iconMode = spec?.iconMode ?: defaults.look.iconMode
        // A themed glyph in eumeter tone wears the core amber too.
        val glyphInk = glyphModeInk(iconMode, content)
        val ghost = if (available) 1f else 0.38f
        // THE GLYPH: a chosen icon or picture (PanelIcon) first; then the
        // linked app's or program's own icon when one has been picked —
        // a basic pointed at a specific app included (Jim, 2026-10-28:
        // "update to the local program once picked, vice versa mobile");
        // then the kind's themed glyph, in the panel's colour. A clock
        // wears the time.
        val custom = remember(displayConfig) { PanelIcon.of(displayConfig) }
        val isClock = spec?.kind == WidgetKind.CLOCK && !custom.hasGlyph
        val raw = if (custom.hasGlyph) null else spec?.let { host?.iconFor(it) }
        val bitmap = raw?.let { rememberStyledIcon(it, iconMode, surface, content, euFamily = spec?.euFamily == true) }
        // ONE CELL, all icon: no name, no well, no border.
        val fill = single && display != WidgetDisplay.NAME
        if (fill && bitmap != null) Image(
            bitmap, contentDescription = metric.label(),
            modifier = Modifier.fillMaxSize().alpha(ghost),
            contentScale = ContentScale.Crop,
        )
        else Column(
            modifier = Modifier.fillMaxSize().padding(if (fill) 4.dp else 8.dp).alpha(ghost),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (display != WidgetDisplay.NAME) {
                when {
                    isClock -> ClockFace(content, zone = spec?.zone ?: "", modifier = if (fill || display == WidgetDisplay.ICON) Modifier.fillMaxSize() else Modifier)
                    fill -> BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        val big = (minOf(maxWidth, maxHeight) * 0.58f)
                        if (custom.hasGlyph) PanelGlyph(custom, size = big, tint = glyphInk, contentDescription = metric.label())
                        else Icon(widgetKindIcon(spec?.kind, on), contentDescription = metric.label(), tint = glyphInk, modifier = Modifier.size(big))
                    }
                    else -> {
                        val big = if (display == WidgetDisplay.ICON) 44.dp else 30.dp
                        // A soft well behind a themed glyph, so an icon-only tile
                        // reads as a button rather than a stray symbol.
                        val well = bitmap == null
                        Box(
                            modifier = if (well) Modifier.size(big + 16.dp).background(content.copy(alpha = 0.10f), CircleShape) else Modifier,
                            contentAlignment = Alignment.Center,
                        ) {
                            when {
                                custom.hasGlyph -> PanelGlyph(custom, size = big, tint = glyphInk, contentDescription = metric.label())
                                bitmap != null -> Image(
                                    bitmap, contentDescription = metric.label(), modifier = Modifier.size(big),
                                )
                                else -> Icon(
                                    imageVector = widgetKindIcon(spec?.kind, on),
                                    contentDescription = metric.label(),
                                    tint = glyphInk,
                                    modifier = Modifier.size(big),
                                )
                            }
                        }
                    }
                }
            }
            if (display != WidgetDisplay.ICON && !fill) {
                if (display == WidgetDisplay.BOTH) Spacer(Modifier.height(6.dp))
                Text(
                    metric.label(),
                    style = if (display == WidgetDisplay.NAME) MaterialTheme.typography.titleSmall
                            else MaterialTheme.typography.labelMedium,
                    color = content,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
        // THE DOT (Jim, 2026-10-29: "apps should have notif indicator
        // that's low key"): small, the face's own ink, top-right, only
        // while the app has a notification. Presence, never content.
        if (spec != null && host?.hasNotification(spec) == true) NotificationDot(
            content, Modifier.align(Alignment.TopEnd).padding(if (fill) 5.dp else 7.dp),
        )
        val cueAlpha by pressCueAlpha(pressed)
        if (cueAlpha > 0f) Box(Modifier.fillMaxSize().background(content.copy(alpha = cueAlpha)))
        }
    }
}

/** A quiet dot: 7 dp of ink with a hairline of the surface around it, so
 *  it reads on a logo too. */
@Composable
fun NotificationDot(ink: Color, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(9.dp)
            .background(contrastingContentColor(ink).copy(alpha = 0.6f), CircleShape)
            .padding(1.dp)
            .background(ink.copy(alpha = 0.92f), CircleShape),
    )
}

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
private fun ClockFace(color: Color, zone: String = "", modifier: Modifier = Modifier) {
    val text = liveTimeText(zone)
    val hint = remember(text, zone) { WorldZones.dayHint(zone) }
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        // Digits run about 0.6em wide; the time takes most of the width it
        // has, and never more height than the panel.
        val byWidth = maxWidth.value / (text.length * 0.62f)
        val byHeight = maxHeight.value / 1.5f
        val size = minOf(byWidth, byHeight).coerceIn(14f, 44f)
        Text(
            text,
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
