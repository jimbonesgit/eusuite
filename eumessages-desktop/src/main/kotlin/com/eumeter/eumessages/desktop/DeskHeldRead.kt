package com.eumeter.eumessages.desktop

import com.eumeter.eumessages.HeldReads
import com.eumeter.eumessages.MailView
import com.eumeter.eumessages.ReadSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * MARK ALL READ ON THE COMPUTER, held for the chip's life, as on the phone
 * ([HeldReads] has the rule). Read here at once; told [HeldReads.HOLD_MS]
 * later unless Undo came first: the phone over the link ([Link.read]), the
 * desktop's notifications closed ([Bus.seen]), eumail's threads through its
 * door. Written down in the store's prefs, so a batch whose time came while
 * eumessages was closed goes on the next start.
 */
object DeskHeldRead {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Where a held read that did not reach its place is said (the window's chips, while there is a window). */
    @Volatile var trouble: ((String) -> Unit)? = null

    fun of(store: Store) = HeldReads({ store.pref("heldReads").ifBlank { null } }, { store.setPref("heldReads", it) })

    /** What a read of several did: the batch to undo by, and where it goes / what stays unread there (by name). */
    class Marked(val batch: HeldReads.Batch, val told: List<String>, val stays: List<String>, val mailCant: Boolean) {
        val size get() = batch.counts.size + batch.mail.size
        fun words() = com.eumeter.eumessages.ReadReach.chip(size, told, stays, mailCant)
    }

    /**
     * Where a read of [c] goes from this computer: the phone, for what it carries (it marks read there by its
     * own rule); a program on this computer is not told (its notification only closes).
     */
    fun reach(link: Link?, c: Conv): Pair<String?, String?> =
        if (link?.carries(c.pkg) == true) "the phone" to null else null to Sources.label(c.pkg)

    fun markAllRead(store: Store, bus: Bus?, link: Link?, mail: DeskEumail?, convs: Collection<Conv>, threads: List<MailView.Thread>): Marked {
        val unreadMail = threads.filter { it.unread > 0 }.map { it.id }
        val canMail = unreadMail.isNotEmpty() && mail?.canMarkRead() == true
        val snap = ReadSnapshot.of(convs.map { it.id to it.unread })
        val reach = convs.filter { it.unread > 0 }.map { reach(link, it) }
        val batch = of(store).hold(snap.counts, if (canMail) unreadMail else emptyList(), System.currentTimeMillis())
        for (id in snap.counts.keys) runCatching { store.markRead(id) }   // here only: the rest waits
        store.bump()
        schedule(store, bus, link, mail, batch)
        val told = reach.mapNotNull { it.first } + (if (canMail) listOf("eumail") else emptyList())
        val stays = reach.mapNotNull { it.second }
        return Marked(batch, told, stays, mailCant = unreadMail.isNotEmpty() && !canMail)
    }

    /** Undo: each conversation back to the count it had (and what came since on top). Nothing held went out. */
    fun undo(store: Store, batch: HeldReads.Batch) {
        of(store).take(batch.id)
        val now = batch.counts.keys.mapNotNull { id -> store.conv(id)?.let { id to it.unread } }.toMap()
        store.restoreUnread(batch.snapshot.toRestore(now))
    }

    /** At start: every batch still written down goes when its time comes (at once when it is past). */
    fun resume(store: Store, bus: Bus?, link: Link?, mail: DeskEumail?) {
        store.heldConvs = { of(store).heldConvs() }
        for (b in of(store).all()) schedule(store, bus, link, mail, b)
    }

    private fun schedule(store: Store, bus: Bus?, link: Link?, mail: DeskEumail?, batch: HeldReads.Batch) {
        scope.launch {
            delay((batch.due - System.currentTimeMillis()).coerceAtLeast(0))
            send(store, bus, link, mail, batch.id)
        }
    }

    /** Tells the world about batch [id] — only when this call is the one that took it out of the list. */
    internal fun send(store: Store, bus: Bus?, link: Link?, mail: DeskEumail?, id: Long) {
        val batch = of(store).take(id) ?: return
        for (convId in batch.counts.keys) {
            val c = store.conv(convId) ?: continue
            runCatching { link?.read(c) }
            runCatching { bus?.seen(c.id) }
        }
        // the chip said "also in eumail"; if eumail has closed since, its mail is still unread there — said, and the
        // list shows it unread again at its next look
        if (batch.mail.isNotEmpty() && mail != null && runCatching { mail.markRead(batch.mail) }.getOrDefault(false) != true)
            trouble?.invoke("eumail did not answer, so its mail stays unread there.")
        store.bump()
    }
}
