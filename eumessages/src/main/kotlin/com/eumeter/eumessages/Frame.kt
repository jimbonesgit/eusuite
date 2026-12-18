package com.eumeter.eumessages

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.eumeter.look.drawEuOrb

/**
 * EACH APP AS ITSELF (Jim, 2026-12-18: "a simpler version … a switch in eumessages … at the top is like just filter for
 * app with notif orbs if any, and tapping goes and you just see that app its full thing itself then below … a messaging
 * app manager rather than the version where its the full messaging app replacement itself").
 *
 * With Settings › "Each app as itself" on, eumessages opens on a strip of the messaging apps its messages came from, each
 * with the family's orb when it has unread conversations; "Together" (first) is eumessages as it always was. A tile
 * shows its app as itself below the strip where eumessages can: WhatsApp's own page once it is linked here, texts while
 * eumessages is the SMS app, a linked Signal (eumessages is those apps' client). Android lets no app draw another app
 * inside itself, so any other tile opens that app as itself (beside eumessages where the phone is showing two apps at
 * once), and Back comes back to the strip.
 */
object Frame {
    /** The "Together" tile: eumessages' own inbox. */
    const val TOGETHER = ""

    class Tile(val pkg: String, val unread: Int)

    /** The tiles, in the order kept (FrameOrder): apps with messages, switched on; a mail app only while mail shows here by itself. */
    fun tiles(store: Store): List<Tile> {
        val mailAlone = store.showEmails
        val seen = store.sources().filter { it.included && it.lastTime > 0 && (mailAlone || it.kind != Rules.EMAILS) }
        val (order, keep) = FrameOrder.order(seen.map { it.pkg to it.lastTime }, FrameOrder.read(store.frameOrder))
        FrameOrder.write(keep).let { if (it != store.frameOrder) store.frameOrder = it }
        val counts = store.unreadBySource()
        return order.map { Tile(it, counts[it] ?: 0) }
    }

    /** Whether eumessages can show [pkg] as itself below the strip (it is that app's client here). */
    fun inside(context: Context, pkg: String): Boolean = when {
        pkg == Sms.PKG -> Sms.isDefault(context)
        pkg == SIGNAL -> com.eumeter.eumessages.signal.SignalLink.linked(context)
        else -> pkg.isNotEmpty() && com.eumeter.eumessages.web.WaWeb.linkedTo(context) == pkg
    }

    /** The app opened as itself; false = it isn't on this phone. Beside eumessages where two apps show at once. */
    fun open(context: Context, pkg: String): Boolean {
        val launch = context.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        return runCatching { context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)) }.isSuccess
    }
}

/** The strip: Together, then each app, the chosen one marked; [choose] is told the tile tapped. */
@Composable
internal fun FrameStrip(store: Store, shown: String, choose: (String) -> Unit) {
    val tiles = loaded(store, initial = emptyList(), keep = "frameTiles") { Frame.tiles(store) }
    val together = loaded(store, initial = 0, keep = "unreadAll") { store.unreadCount() }
    Column {
        LazyRow(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item(key = "together") { FrameTile("Together", Frame.TOGETHER, shown == Frame.TOGETHER, together, choose) }
            items(tiles, key = { it.pkg }) { t -> FrameTile(appLabel(LocalContext.current, t.pkg), t.pkg, shown == t.pkg, t.unread, choose) }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
private fun FrameTile(label: String, pkg: String, on: Boolean, unread: Int, choose: (String) -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(
        Modifier.width(72.dp).clip(RoundedCornerShape(14.dp)).background(if (on) c.primary.copy(alpha = 0.16f) else androidx.compose.ui.graphics.Color.Transparent)
            .clickable { choose(pkg) }.padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // the family's orb over the icon's top right corner, as eumeter's app icons wear it
        Box(Modifier.size(40.dp).drawWithContent { drawContent(); if (unread > 0) drawEuOrb(Offset(size.width - 3.dp.toPx(), 3.dp.toPx()), 10.dp.toPx()) }) {
            if (pkg == Frame.TOGETHER) Icon(Icons.Outlined.Forum, null, Modifier.size(40.dp).padding(6.dp), tint = if (on) c.primary else c.onSurfaceVariant)
            else AppIcon(pkg, 40)
        }
        Spacer(Modifier.height(4.dp))
        Text(
            label + if (unread > 0) " $unread" else "", style = MaterialTheme.typography.labelSmall,
            color = if (on) c.primary else c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}
