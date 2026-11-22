package com.eumeter.look

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * THE FAMILY'S OWN SLIM BAR, in place of the phone's status bar while the
 * clock is hidden (Jim, 2026-11-22: "status bar we still want like battery
 * and signal i think as info, so with no notifs and no time nothing else on
 * the status bar needs to go"; docs/ROUTINES.md §11.4). It shows what the
 * person asked to keep and nothing else: signal, Wi-Fi, battery. No time, no
 * notification icons.
 *
 * Only draws: the app gives the numbers (eu-seam PhoneBar on a phone) and
 * the height (the status bar's own, so nothing below moves). The marks sit at
 * the end, where the phone's own are; [endInset] keeps them clear of a
 * camera cut-out in that corner.
 */
@Composable
fun EuStatusStrip(
    /** 0..100, or null when not known. */
    battery: Int?,
    charging: Boolean,
    airplane: Boolean,
    /** Mobile signal 0..4, or null (no SIM, not told). */
    mobile: Int?,
    /** Wi-Fi signal 0..4 while connected, or null. */
    wifi: Int?,
    modifier: Modifier = Modifier,
    endInset: Dp = 0.dp,
    /** What stands at the bar's start (the phone host: "Clock hidden", the way back). */
    start: @Composable () -> Unit = {},
) {
    val ink = MaterialTheme.colorScheme.onSurface
    val faint = ink.copy(alpha = 0.28f)
    val low = MaterialTheme.colorScheme.error
    val said = listOfNotNull(
        if (airplane) "Airplane mode" else null,
        mobile?.let { "Mobile signal $it of 4" },
        wifi?.let { "Wi-Fi $it of 4" },
        battery?.let { "Battery $it percent" + if (charging) ", charging" else "" },
    ).joinToString(", ")
    Row(modifier.padding(start = 16.dp, end = 16.dp + endInset), verticalAlignment = Alignment.CenterVertically) {
      start()
      Row(
        Modifier.weight(1f).clearAndSetSemantics { contentDescription = said },
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        if (airplane) {
            Text("Airplane", style = MaterialTheme.typography.labelSmall, color = ink, maxLines = 1)
            Spacer(Modifier.width(8.dp))
        }
        if (wifi != null) {
            // the fan: a quarter-wedge standing on its point, filled as far as the signal reaches
            Canvas(Modifier.size(width = 16.dp, height = 12.dp)) {
                fun wedge(fraction: Float, color: Color) {
                    val r = size.height * fraction
                    val cx = size.width / 2f
                    val p = Path().apply {
                        moveTo(cx, size.height)
                        arcTo(androidx.compose.ui.geometry.Rect(cx - r, size.height - r, cx + r, size.height + r), 225f, 90f, false)
                        close()
                    }
                    drawPath(p, color)
                }
                wedge(1f, faint)
                wedge((wifi.coerceIn(0, 4) + 1) / 5f, ink)
            }
            Spacer(Modifier.width(8.dp))
        }
        if (mobile != null) {
            // four rising bars
            Canvas(Modifier.size(width = 15.dp, height = 12.dp)) {
                val gap = size.width / 15f
                val w = (size.width - 3 * gap) / 4f
                for (i in 0 until 4) {
                    val h = size.height * (i + 1) / 4f
                    drawRect(if (i < mobile.coerceIn(0, 4)) ink else faint, Offset(i * (w + gap), size.height - h), Size(w, h))
                }
            }
            Spacer(Modifier.width(8.dp))
        }
        if (battery != null) {
            Canvas(Modifier.size(width = 22.dp, height = 11.dp)) {
                val nub = size.width * 0.08f
                val body = Size(size.width - nub, size.height)
                val stroke = size.height * 0.11f
                val corner = CornerRadius(size.height * 0.22f)
                drawRoundRect(faint, Offset(stroke / 2, stroke / 2), Size(body.width - stroke, body.height - stroke), corner, style = Stroke(stroke))
                drawRect(faint, Offset(body.width, size.height * 0.3f), Size(nub, size.height * 0.4f))
                val inset = stroke * 1.8f
                val full = body.width - inset * 2
                drawRoundRect(
                    if (battery <= 15 && !charging) low else ink,
                    Offset(inset, inset), Size(full * battery.coerceIn(0, 100) / 100f, body.height - inset * 2), CornerRadius(size.height * 0.1f),
                )
            }
            Spacer(Modifier.width(4.dp))
            Text((if (charging) "+" else "") + "$battery%", style = MaterialTheme.typography.labelSmall, color = ink, maxLines = 1)
        }
    }
    }
}
