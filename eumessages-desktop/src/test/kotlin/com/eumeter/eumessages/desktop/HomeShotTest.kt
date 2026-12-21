package com.eumeter.eumessages.desktop

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import com.eumeter.eumessages.ByApp
import com.eumeter.eumessages.ByAppActs
import com.eumeter.eumessages.ByAppView
import com.eumeter.eumessages.AppHead
import com.eumeter.eumessages.AppStrip
import com.eumeter.eumessages.Places
import com.eumeter.eumessages.stripEntries
import com.eumeter.eumessages.Communities
import com.eumeter.eumessages.HomeView
import com.eumeter.eumessages.Kinds
import com.eumeter.eumessages.ReactionList
import com.eumeter.eumessages.SentList
import com.eumeter.eumessages.withCommunities
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * PICTURES OF THE HOME'S VIEWS, only when EUMESSAGES_SHOT names a folder: the computer's whole window, and at a phone's
 * size the parts both apps draw (shared HomeParts, PeopleGrid). Everything in them is made up, in a folder thrown away.
 */
class HomeShotTest {
    @get:Rule val tmp = TemporaryFolder()
    private val out = System.getenv("EUMESSAGES_SHOT")?.takeIf { it.isNotBlank() }
    private val now = System.currentTimeMillis()
    private val tg = "org.telegram.messenger"; private val slack = "com.Slack"

    private fun store(): Store = Store(tmp.newFolder()).apply {
        fun says(pkg: String, title: String, text: String, min: Long, group: Boolean = false, who: String = title, me: Boolean = false, context: String = "") =
            ingest(pkg, Parsed("t:$title", title, group, true, listOf(Incoming(if (me) "" else who, text, now - min * 60_000, me)), context = context)).conv
        says(slack, "Tom", "The old printer is gone", 60 * 24 * 50)
        says(Sources.WHATSAPP, "Elm Street: Parking", "The space by the gate is free again", 2900, true, "Tom")
        says(Sources.WHATSAPP, "Elm Street: Announcements", "Meeting on Thursday at seven", 1500, true, "Ana")
        says(Sources.WHATSAPP, "Gardening", "I have seeds to spare", 300, true, "Grandma", context = "Elm Street")
        says(tg, "Choir", "Friday at six, as always", 200, true, "Tom"); says(tg, "Choir", "Bring the blue folders", 190, true, "Ana")
        val ana = says(Sources.SIGNAL, "Ana", "Shall we walk after lunch?", 130); says(Sources.SIGNAL, "Ana", "Yes, by the river", 120, me = true)
        says(Sources.SIGNAL, "Ana", "Reacted 👍 to \"Yes, by the river\"", 118)
        says(Sources.WHATSAPP, "Grandma", "Thank you for the pictures", 90); says(Sources.WHATSAPP, "Grandma", "More on Sunday", 80, me = true)
        says(Sources.WHATSAPP, "Grandma", "Reacted ❤️ to \"The garden this morning\"", 70)
        says(Sources.WHATSAPP, "Tom", "Can I borrow the ladder?", 12)
        markRead(ana); noteUse(ana, ByApp.OPENED)
        for ((k, t) in listOf(Sources.SIGNAL to "Ana", Sources.WHATSAPP to "Grandma", tg to "Choir")) addTile("conv", convByKey(k, "t:$t")!!.id.toString())
        addTile("space", "Elm Street")
    }

    private fun shot(name: String, w: Int, h: Int, density: Float = 1f, clicks: List<Offset> = emptyList(), content: @Composable () -> Unit) {
        val s = ImageComposeScene((w * density).toInt(), (h * density).toInt(), Density(density)) { content() }
        try {
            var t = 0L
            fun settle() = repeat(14) { s.render(t); t += 120_000_000L; Thread.sleep(50) }
            settle()
            for (c in clicks) {
                val at = c * density
                s.sendPointerEvent(PointerEventType.Move, at); s.sendPointerEvent(PointerEventType.Press, at); s.sendPointerEvent(PointerEventType.Release, at); settle()
            }
            File(out, "$name.png").writeBytes(s.render(t).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        } finally { s.close() }
    }

    private fun phone(name: String, content: @Composable () -> Unit) = shot(name, 400, 800, 2f) { EuTheme(Look.state.value) { Surface { content() } } }

    @Test fun pictures() {
        assumeTrue(out != null)
        val s = store()
        try {
            // each app for itself: where it starts (the app used most), then the other places of the strip
            Look.set(s) { it.copy(home = HomeView.LIST, inbox = true) }
            shot("desktop-app", 1100, 760) { App(s, null) }
            shot("desktop-settings-home", 1100, 760) { App(s, null, startSettings = true) }
            s.place = Places.INBOX
            shot("desktop-inbox", 1100, 760) { App(s, null) }
            Look.set(s) { it.copy(home = HomeView.GRID) }
            shot("desktop-inbox-grid", 1100, 760) { App(s, null) }
            Look.set(s) { it.copy(home = HomeView.LIST) }
            s.place = Places.APPS
            shot("desktop-all-apps", 1100, 760) { App(s, null) }
            Look.set(s) { it.copy(inbox = false) }; s.place = Places.INBOX
            shot("desktop-inbox-off", 1100, 760) { App(s, null) }
            Look.set(s) { it.copy(inbox = true) }; s.place = ""

            val rows = DeskApps.rows(s, null) { true }.map {
                when (it.pkg) { Sources.SIGNAL -> it.copy(reach = ByApp.Reach.HERE); Sources.WHATSAPP -> it.copy(reach = ByApp.Reach.REPLY, linkable = true); else -> it }
            }
            val order = ByApp.order(s.uses(rows.map { it.pkg to it.time }))
            val acts = ByAppActs({}, {}, {}, {}, {}, {})
            phone("phone-strip") {
                Column(Modifier.fillMaxSize()) {
                    AppStrip(stripEntries(order, rows, Sources.WHATSAPP, true, s.unreadSources().size), Sources.WHATSAPP, deskLook(), {})
                    val wa = rows.first { it.pkg == Sources.WHATSAPP }
                    AppHead(wa, ByApp.lacks(wa.name, wa.reach), {}, {}, {})
                    val sig = rows.first { it.pkg == Sources.SIGNAL }
                    AppHead(sig, ByApp.lacks(sig.name, sig.reach, ByApp.Own.SIGNAL), {}, {}, {})
                }
            }
            phone("phone-by-app") { ByAppView(rows, order, ByApp.Hand(), false, deskLook(), acts, othersOpen = true) }
            phone("phone-by-app-arrange") { ByAppView(rows, order, ByApp.Hand(), true, deskLook(), acts) }
            phone("phone-sent") { SentList(s.sent(50), Sources::label, deskLook(), Kinds.why(Kinds.SENT, false, "WhatsApp"), "WhatsApp", {}, {}, {}) { _, _ -> } }
            phone("phone-reactions") { ReactionList(s.reactions(50), Sources::label, deskLook(), null, null, {}, {}, {}) { _, _ -> } }
            val hits = s.conversations(null, "", archived = false, unreadOnly = false)
            // an app's own place as the phone draws it: the strip, the app's head, its conversations
            phone("phone-places") {
                Column(Modifier.fillMaxSize()) {
                    AppStrip(stripEntries(order, rows, Sources.WHATSAPP, true, s.unreadSources().size), Sources.WHATSAPP, deskLook(), {})
                    val wa = rows.first { it.pkg == Sources.WHATSAPP }
                    AppHead(wa, ByApp.lacks(wa.name, wa.reach), {}, {}, {})
                    LazyColumn {
                        withCommunities(Communities.arrange(hits.filter { it.conv.pkg == Sources.WHATSAPP }) { h -> h.conv.takeIf { it.community }?.let { it.pkg to it.space } }, { it.conv.id }, emptySet(), {}, { null }) { h ->
                            ConvRow(s, null, null, h, false, false, com.eumeter.look.rememberEuSelection<String>(), null, {}, {})
                        }
                    }
                }
            }
            phone("phone-communities") {
                Column { LazyColumn {
                    withCommunities(Communities.arrange(hits) { h -> h.conv.takeIf { it.community }?.let { it.pkg to it.space } }, { it.conv.id }, emptySet(), {}, { Sources.label(it) }) { h ->
                        ConvRow(s, null, null, h, true, false, com.eumeter.look.rememberEuSelection<String>(), null, {}, {})
                    }
                } }
            }
        } finally { Look.set(s) { it.copy(home = HomeView.LIST, inbox = true) } }
    }

}
