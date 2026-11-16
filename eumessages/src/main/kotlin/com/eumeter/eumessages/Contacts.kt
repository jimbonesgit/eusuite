package com.eumeter.eumessages

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import androidx.core.content.ContextCompat

/** A person from the phone's address book, with one of their numbers. */
data class Contact(val name: String, val number: String)

/** Something an app offers to do with a contact (message, voice call, video call), opened through the address book's own link to it. */
data class ContactAction(val label: String, val pkg: String, val intent: Intent, val chat: Boolean)

/**
 * THE ADDRESS BOOK (asked for, never assumed: everything else works without
 * it). Messaging apps hang their own entries on a contact — "Message in
 * WhatsApp", "Signal call" — and opening such an entry is the app's own
 * published way in. With contacts access eumessages can therefore:
 *   · find people by name when starting a message,
 *   · open a person's exact chat, or start a voice or video call, in WhatsApp or Signal,
 *   · learn a conversation's number from the contact of the same name (Signal's
 *     notifications carry no number), which is what links one person across apps.
 */
object Contacts {
    fun allowed(context: Context) = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    // each app's entries on a contact, by the type name the app registered
    private val kinds = listOf(
        Triple("vnd.android.cursor.item/vnd.com.whatsapp.profile", "com.whatsapp", "Message in WhatsApp"),
        Triple("vnd.android.cursor.item/vnd.com.whatsapp.voip.call", "com.whatsapp", "Voice call in WhatsApp"),
        Triple("vnd.android.cursor.item/vnd.com.whatsapp.video.call", "com.whatsapp", "Video call in WhatsApp"),
        Triple("vnd.android.cursor.item/vnd.org.thoughtcrime.securesms.contact", SIGNAL, "Message in Signal"),
        Triple("vnd.android.cursor.item/vnd.org.thoughtcrime.securesms.call", SIGNAL, "Voice call in Signal"),
        Triple("vnd.android.cursor.item/vnd.org.thoughtcrime.securesms.videocall", SIGNAL, "Video call in Signal"),
    )

    /** People whose name or number matches, as the address book ranks them. */
    fun search(context: Context, query: String, max: Int = 12): List<Contact> {
        if (!allowed(context) || query.isBlank()) return emptyList()
        val uri = Uri.withAppendedPath(ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI, Uri.encode(query.trim()))
        return runCatching {
            context.contentResolver.query(uri, arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null)?.use { c ->
                val seen = HashSet<String>()
                buildList {
                    while (c.moveToNext() && size < max) {
                        val name = c.getString(0).orEmpty(); val number = c.getString(1).orEmpty()
                        if (number.isNotBlank() && seen.add(name + "|" + number.filter { it.isDigit() }.takeLast(9))) add(Contact(name, number))
                    }
                }
            }
        }.getOrNull().orEmpty()
    }

    private fun contactIds(context: Context, number: String): List<Long> = runCatching {
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        context.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup._ID), null, null, null)?.use { c -> buildList { while (c.moveToNext()) add(c.getLong(0)) } }
    }.getOrNull().orEmpty()

    /** What WhatsApp and Signal offer for the person with this number: their chat, a voice call, a video call. */
    fun actions(context: Context, number: String): List<ContactAction> {
        if (!allowed(context) || number.isBlank() || '@' in number) return emptyList()
        val ids = contactIds(context, number).ifEmpty { return emptyList() }
        return runCatching {
            context.contentResolver.query(
                ContactsContract.Data.CONTENT_URI, arrayOf(ContactsContract.Data._ID, ContactsContract.Data.MIMETYPE),
                "${ContactsContract.Data.CONTACT_ID} IN (${ids.joinToString(",")}) AND ${ContactsContract.Data.MIMETYPE} IN (${kinds.joinToString(",") { "?" }})",
                kinds.map { it.first }.toTypedArray(), null,
            )?.use { c ->
                val found = HashMap<String, Long>()
                while (c.moveToNext()) found.putIfAbsent(c.getString(1), c.getLong(0))
                kinds.mapNotNull { (mime, pkg, label) ->
                    val row = found[mime] ?: return@mapNotNull null
                    ContactAction(label, pkg, Intent(Intent.ACTION_VIEW).setDataAndType(Uri.withAppendedPath(ContactsContract.Data.CONTENT_URI, row.toString()), mime).setPackage(pkg), chat = mime == kinds.first { it.second == pkg }.first)
                }
            }
        }.getOrNull().orEmpty()
    }

    /** The exact chat with this number in [pkg], through the contact's own entry for that app. */
    fun openChat(context: Context, pkg: String, number: String): Boolean {
        val a = actions(context, number).firstOrNull { it.pkg == pkg && it.chat } ?: return false
        return runCatching { context.startActivity(a.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }

    /** The number of the one contact with exactly this name; null when nobody, or more than one person, has it. */
    fun numberFor(context: Context, name: String): String? {
        if (!allowed(context) || name.isBlank()) return null
        return runCatching {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.CONTACT_ID, ContactsContract.CommonDataKinds.Phone.NUMBER),
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} = ?", arrayOf(name), "${ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY} DESC",
            )?.use { c ->
                var contact = -1L; var number: String? = null
                while (c.moveToNext()) {
                    if (contact == -1L) { contact = c.getLong(0); number = c.getString(1) }
                    else if (c.getLong(0) != contact) return@use null           // two people of that name: not a guess to make
                }
                number?.filter { it.isDigit() || it == '+' }?.takeIf { it.length >= 5 }
            }
        }.getOrNull()
    }
}
