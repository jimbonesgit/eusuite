package com.eumeter.eumessages

import android.content.Context
import com.eumeter.widgetkit.EuFace
import com.eumeter.widgetkit.EuGlyph
import com.eumeter.widgetkit.EuWidgetProvider
import com.eumeter.widgetkit.EuWidgets
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * THE HOME-SCREEN WIDGET — a real Android app widget on the family's shared
 * face (:eu-widget-kit): how many conversations are unread, and WHO is
 * waiting — names only, never a word of a message: a home screen is seen by
 * whoever is beside you. A tap on a name opens that conversation; anywhere
 * else, the inbox.
 *
 * It shows only what the app already keeps (Store). Without notification
 * access and with nothing kept it is a quiet door into the app — it does
 * not ask for the access; that is the app's own conversation to have.
 */
/**
 * The words under the widget's number: what it counts ([kind] null = messages and mail, one place).
 * A side is named only while there are sides ([sides]: mail shows here on a tab of its own); with mail
 * off there is nothing called "Messages" in the app, so it says the plain thing (Jim, 2026-11-22).
 */
internal fun widgetSide(count: Int, kind: Int?, sides: Boolean = true): String = when {
    sides && kind == Rules.MESSAGES -> "unread in Messages"
    sides && kind == Rules.EMAILS -> "unread in Email"
    else -> if (count == 1) "unread conversation" else "unread conversations"
}

class MessagesWidget : EuWidgetProvider() {
    override fun draw(ctx: Context, face: EuFace) {
        val store = Store.get(ctx)
        face.tap(EuFace.open(ctx, MainActivity::class.java))
        // WHAT IT LABELS (Jim, 2026-11-21: the count must follow messages or mail): with mail on a side of
        // its own the widget is the Messages side's — it opens there — and counts messages, and says so; with
        // mail off it counts the same and says the plain "unread conversations"; with one place it counts both. (eumail's own threads are not asked from here: a widget reads only
        // what eumessages keeps.)
        val shows = Eumail.effective(ctx, store)
        val kind = MailView.kindFor(shows, emailSide = false)
        // muted conversations are out of the count, as in the inbox's own total (Store.unreadCount)
        val unread = store.conversations(null, "", archived = false, unreadOnly = true, kind = kind).filter { !it.conv.quiet }
        val count = unread.size
        if (face.tile) {
            face.glyph(EuGlyph.MESSAGE)
            if (count > 0) face.value(count.toString()) else face.title("Messages")
            return
        }
        face.title("eumessages")
        face.glyph(EuGlyph.MESSAGE)
        if (count == 0) {
            // Nothing to say is said once, quietly; whether the app is set up at all is its own business.
            val nothingKept = !InboxService.enabled(ctx) && store.conversations(null, "", archived = false, unreadOnly = false).isEmpty()
            face.side(if (nothingKept) "Open to set up" else "Nothing unread")
            return
        }
        face.value(count.toString())
        face.side(widgetSide(count, kind, sides = shows == MailView.Shows.TWO_SIDES))
        // Who is waiting, newest first (pinned lead, as in the inbox) — as many as the height holds.
        val room = ((face.size.h - 16 - 16 - 40) / 24).coerceIn(0, 4)
        face.rows(unread.take(room).map { hit ->
            val c = hit.conv
            (c.title.ifBlank { c.lastSender }.ifBlank { "Unknown" } as CharSequence) to
                EuFace.open(ctx, MainActivity::class.java, key = (c.id % Int.MAX_VALUE).toInt() + 1) {
                    action = android.content.Intent.ACTION_VIEW; putExtra(Notifier.EXTRA_CONV, c.id)
                }
        })
    }

    companion object {
        /**
         * Keeps placed widgets in step with the store: whenever anything a
         * screen shows may have changed (Store.version), they are redrawn a
         * moment later — once for a burst of arrivals.
         */
        @OptIn(DelicateCoroutinesApi::class)
        fun follow(app: Context, store: Store) {
            GlobalScope.launch(Dispatchers.Default) {
                store.version.drop(1).collectLatest { delay(600); EuWidgets.refresh(app, MessagesWidget::class.java) }
            }
        }
    }
}
