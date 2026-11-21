package com.eumeter.euhome

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import com.eumeter.common.EuApps
import com.eumeter.common.LetThrough

/**
 * THE PHONE'S CONTACTS, for "let through" during a block (docs/ROUTINES.md
 * §8.6). Read here, by euhome, and only once the person allowed it on
 * euhome's page — never by eumeter (which holds no contacts access). What
 * leaves euhome is names and keys for eumeter's chooser ([offer]); the
 * numbers stay here, to match a call or a message ([directory]).
 *
 * Sets: the contact groups / labels the person made ("Family", "Friends"),
 * by title — the same label in two accounts is one set — then the starred
 * contacts, and, with eumessages installed, its "always through"
 * conversations. Android's own system groups ("My contacts") are left out.
 */
object People {
    fun allowed(ctx: Context): Boolean =
        ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    @Volatile private var cache: LetThrough.Directory? = null
    @Volatile private var cacheAt = 0L
    private const val FRESH_MS = 10 * 60_000L

    /** Everyone with a phone number, with their groups and star; read again every ten minutes. Off the main thread. */
    fun directory(ctx: Context): LetThrough.Directory {
        val now = System.currentTimeMillis()
        cache?.let { if (now - cacheAt < FRESH_MS) return it }
        if (!allowed(ctx)) return LetThrough.Directory(emptyList())
        val d = LetThrough.Directory(read(ctx))
        cache = d; cacheAt = now
        return d
    }

    /** Read afresh the next time (a new grant, a choice just made). */
    fun forget() { cache = null }

    private fun read(ctx: Context): List<LetThrough.Known> = runCatching {
        val cr = ctx.contentResolver
        // group id → title (the person's own labels only)
        val titles = HashMap<Long, String>()
        cr.query(
            ContactsContract.Groups.CONTENT_URI,
            arrayOf(ContactsContract.Groups._ID, ContactsContract.Groups.TITLE, ContactsContract.Groups.SYSTEM_ID, ContactsContract.Groups.DELETED),
            null, null, null,
        )?.use { c ->
            while (c.moveToNext()) {
                val title = c.getString(1)?.trim().orEmpty()
                if (title.isEmpty() || !c.isNull(2) || c.getInt(3) != 0) continue
                titles[c.getLong(0)] = title
            }
        }
        // contact id → (lookup key, name, starred, numbers, groups)
        class Row(val lookup: String, val name: String, val starred: Boolean) { val numbers = HashSet<String>(); val groups = HashSet<String>() }
        val rows = HashMap<Long, Row>()
        cr.query(
            ContactsContract.Data.CONTENT_URI,
            arrayOf(
                ContactsContract.Data.CONTACT_ID, ContactsContract.Data.LOOKUP_KEY, ContactsContract.Data.DISPLAY_NAME,
                ContactsContract.Data.STARRED, ContactsContract.Data.MIMETYPE, ContactsContract.Data.DATA1,
            ),
            "${ContactsContract.Data.MIMETYPE} IN (?, ?)",
            arrayOf(ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE, ContactsContract.CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE),
            null,
        )?.use { c ->
            while (c.moveToNext()) {
                val lookup = c.getString(1) ?: continue
                val r = rows.getOrPut(c.getLong(0)) { Row(lookup, c.getString(2).orEmpty(), c.getInt(3) != 0) }
                when (c.getString(4)) {
                    ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE -> c.getString(5)?.let { r.numbers += it }
                    else -> c.getString(5)?.toLongOrNull()?.let { titles[it] }?.let { r.groups += LetThrough.groupKey(it) }
                }
            }
        }
        rows.values.filter { it.name.isNotBlank() && (it.numbers.isNotEmpty() || it.groups.isNotEmpty() || it.starred) }
            .map { LetThrough.Known(LetThrough.personKey(it.lookup), it.name, it.numbers, it.groups, it.starred) }
    }.getOrDefault(emptyList())

    /**
     * What eumeter's chooser may show, and what euhome has to apply it:
     * names and keys only. Sets first (the person's labels in the address
     * book's own order of first appearance, then starred, then eumessages'),
     * then people as the phone's contacts app lists them (by name).
     */
    fun offer(ctx: Context): LetThrough.Offer {
        val contacts = allowed(ctx)
        val d = if (contacts) directory(ctx) else LetThrough.Directory(emptyList())
        val sets = buildList {
            val counts = LinkedHashMap<String, Int>()
            d.people.forEach { p -> p.groups.forEach { g -> counts[g] = (counts[g] ?: 0) + 1 } }
            counts.forEach { (k, n) -> add(LetThrough.Choosable(k, LetThrough.label(k), n)) }
            val starred = d.people.count { it.starred }
            if (contacts) add(LetThrough.Choosable(LetThrough.STARRED, LetThrough.label(LetThrough.STARRED), starred))
            if (com.eumeter.seam.EuSeam.installed(ctx, EuApps.EUMESSAGES))
                add(LetThrough.Choosable(LetThrough.EUMESSAGES, LetThrough.label(LetThrough.EUMESSAGES)))
        }
        val people = d.people.filter { it.numbers.isNotEmpty() }.sortedBy { it.name.lowercase() }
            .map { LetThrough.Choosable(it.key, it.name) }
        return LetThrough.Offer(
            contacts = contacts,
            calls = CallGate.held(ctx),
            quiet = Quiet.canQuiet(ctx),
            messages = com.eumeter.eulock.NotifService.enabled(ctx),
            sets = sets, people = people,
        )
    }
}
