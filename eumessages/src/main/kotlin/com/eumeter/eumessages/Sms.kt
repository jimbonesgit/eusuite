package com.eumeter.eumessages

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.app.Service
import android.app.role.RoleManager
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.provider.ContactsContract
import android.provider.Telephony
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors

/**
 * TEXT MESSAGES, CARRIED BY EUMESSAGES ITSELF (stage SMS1, Jim
 * 2026-11-20: "definitely eumessages can get sms permission. not forced of
 * course and usable without").
 *
 * Only while the person has made eumessages the phone's SMS app (Android's
 * SMS role, asked for from Settings › Text messages, never on its own).
 * Without the role nothing here runs and texts keep arriving as they always
 * did: through the SMS app's notifications.
 *
 * While it holds the role, eumessages is what Android delivers texts to:
 * it writes them where the phone keeps texts (the Telephony provider —
 * required of the SMS app, and what lets the next SMS app find them), lands
 * them in its own store as conversations of [PKG], notifies, and sends
 * through the phone's SmsManager. Reading here marks them read there.
 *
 * NOT YET (said plainly in Settings before the switch): picture and group
 * messages (MMS). While eumessages holds the role an MMS is announced but
 * not fetched.
 */
object Sms {
    /** The "app" a text conversation belongs to in the store. */
    const val PKG = "sms"
    const val LABEL = "Text messages"

    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "eumessages-sms").apply { isDaemon = true } }

    fun isDefault(context: Context): Boolean = runCatching { Telephony.Sms.getDefaultSmsPackage(context) == context.packageName }.getOrDefault(false)

    fun canSend(context: Context): Boolean = isDefault(context)

    private fun prefs(context: Context) = context.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    /** The SMS app before eumessages took the role: its notifications are no longer taken in while eumessages holds it (OwnRoutes.supersedes). */
    fun formerApp(context: Context): String? = prefs(context).getString("smsFormer", null)

    /** The intent that asks Android to make eumessages the SMS app (the person answers in Android's own dialog). */
    /** This phone can make an app its SMS app at all (a tablet without telephony cannot). Asks nothing, records nothing. */
    fun roleAvailable(context: Context): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= 29) context.getSystemService(RoleManager::class.java)?.isRoleAvailable(RoleManager.ROLE_SMS) == true
        else context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)
    }.getOrDefault(false)

    fun roleRequest(context: Context): Intent? {
        val now = runCatching { Telephony.Sms.getDefaultSmsPackage(context) }.getOrNull()
        if (now != null && now != context.packageName) prefs(context).edit().putString("smsFormer", now).apply()
        return if (Build.VERSION.SDK_INT >= 29) {
            val rm = context.getSystemService(RoleManager::class.java) ?: return null
            if (!rm.isRoleAvailable(RoleManager.ROLE_SMS)) null else rm.createRequestRoleIntent(RoleManager.ROLE_SMS)
        } else {
            @Suppress("DEPRECATION")
            Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT).putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, context.packageName)
        }
    }

    /** Android's own default-apps page, where the person gives the role back. */
    fun defaultAppsSettings(): Intent = Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)

    /** The name the person's contacts give a number, when contacts are allowed; else the number as it came. */
    private fun nameFor(context: Context, address: String): String = runCatching {
        if (!Contacts.allowed(context)) return address
        context.contentResolver.query(
            Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(address)),
            arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null,
        )?.use { if (it.moveToFirst()) it.getString(0) else null } ?: address
    }.getOrDefault(address)

    /** The conversation texts with [address] land in (created when there is none; [name] when known, else the contacts' or the number). */
    internal fun convFor(context: Context, store: Store, address: String, name: String = ""): Long {
        val key = SmsRules.key(address)
        store.convByKey(PKG, key)?.let { return it.id }
        val id = store.convForShortcut(PKG, key, name.ifBlank { nameFor(context, address) })
        store.setAddr(id, address)
        return id
    }

    // ── what is already on the phone ────────────────────────────────────────

    /** Can the texts already on the phone be read? (The SMS app always can; otherwise READ_SMS, asked for only when the person asks to bring them in.) */
    fun canRead(context: Context) = isDefault(context) || ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

    /**
     * Brings in the texts the phone already keeps, as raw rows, each once
     * (Store.importMessages matches the same words from the same side within
     * a minute and a half). Returns (messages new, conversations). Off the main thread.
     */
    fun importAll(context: Context, store: Store): Pair<Int, Int> {
        if (!canRead(context)) return 0 to 0
        val byAddress = LinkedHashMap<String, MutableList<Incoming>>()
        val addressOf = HashMap<String, String>()
        context.contentResolver.query(
            Telephony.Sms.CONTENT_URI, arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.TYPE),
            null, null, Telephony.Sms.DATE + " ASC",
        )?.use { c ->
            while (c.moveToNext()) {
                val address = c.getString(0) ?: continue
                val type = c.getInt(3)
                if (!SmsRules.kept(type)) continue
                val key = SmsRules.key(address)
                addressOf.putIfAbsent(key, address)
                byAddress.getOrPut(key) { ArrayList() } += Incoming(if (SmsRules.isOut(type)) "" else address, c.getString(1).orEmpty(), c.getLong(2), SmsRules.isOut(type))
            }
        }
        var added = 0
        for ((key, msgs) in byAddress) {
            val conv = convFor(context, store, addressOf[key] ?: continue)
            added += store.importMessages(conv, msgs)
        }
        return added to byAddress.size
    }

    // ── arriving ────────────────────────────────────────────────────────────

    /** A text delivered to eumessages as the SMS app: kept where the phone keeps texts, landed here, told. */
    internal fun deliver(context: Context, texts: List<SmsRules.Text>) {
        val store = Store.get(context)
        for (t in texts) {
            runCatching {
                context.contentResolver.insert(Telephony.Sms.Inbox.CONTENT_URI, ContentValues().apply {
                    put(Telephony.Sms.ADDRESS, t.from); put(Telephony.Sms.BODY, t.body); put(Telephony.Sms.DATE, System.currentTimeMillis())
                    put(Telephony.Sms.DATE_SENT, t.time); put(Telephony.Sms.READ, 0); put(Telephony.Sms.SEEN, 0); put(Telephony.Sms.TYPE, SmsRules.TYPE_INBOX)
                })
            }
            if (!store.showMessages) continue        // messages switched off: kept by the phone, not recorded here
            val conv = convFor(context, store, t.from)
            val title = store.conv(conv)?.title ?: t.from
            val parsed = Parsed(SmsRules.key(t.from), title, group = false, styled = true,
                messages = listOf(Incoming(title, t.body, t.time, out = false)), addr = t.from, own = true)
            val landed = store.ingest(PKG, parsed)
            if (landed.fresh > 0) Codes.offer(context, landed.conv, title, parsed)
            // eumessages is the only one who tells of a text now: it always notifies (a quiet conversation stays quiet)
            if (landed.fresh > 0 && Notifier.allowed(context)) {
                if (Later.holding(store) && store.conv(landed.conv)?.notify != 2) { Later.hold(store, PKG + landed.conv); Later.arm(context) }
                else Notifier.post(context, store, landed.conv, quiet = false)
            }
        }
    }

    /** The conversation picture messages land their line in when the announcement named no sender. */
    const val MMS_NOBODY = "Picture messages"

    /**
     * A picture or group message was announced and eumessages can't fetch it yet (stage SMS2). It says so WHERE
     * THE PERSON LOOKS FOR THAT SENDER'S MESSAGES: a line in their conversation (docs/USABILITY_2026-11-21.md
     * U17 — it used to be only a notification without a name, and nothing in the inbox; with notifications
     * refused, nothing at all). The line counts as unread and notifies like any text.
     */
    internal fun mmsArrived(context: Context, from: String?) {
        val store = Store.get(context)
        val former = formerApp(context)?.let { appLabel(context, it) }
        val line = SmsRules.mmsLine(former)
        val now = System.currentTimeMillis()
        val landed = runCatching {
            if (from != null) {
                val conv = convFor(context, store, from)
                val title = store.conv(conv)?.title ?: from
                store.ingest(PKG, Parsed(SmsRules.key(from), title, group = false, styled = true, messages = listOf(Incoming(title, line, now, out = false)), addr = from, own = true))
            } else store.ingest(PKG, Parsed("t:$MMS_NOBODY", MMS_NOBODY, group = false, styled = true, messages = listOf(Incoming(MMS_NOBODY, line, now, out = false))))
        }.getOrNull() ?: return
        if (landed.fresh > 0 && Notifier.allowed(context)) Notifier.post(context, store, landed.conv, quiet = false)
    }

    // ── sending ─────────────────────────────────────────────────────────────

    const val ACTION_SENT = "com.eumeter.eumessages.SMS_SENT"
    const val ACTION_DELIVERED = "com.eumeter.eumessages.SMS_DELIVERED"

    /** Hands [text] to the phone for the conversation [key]; false when eumessages isn't the SMS app or has no number for it. */
    fun send(context: Context, key: String, text: String, row: Long = -1): Boolean {
        if (!isDefault(context) || text.isBlank()) return false
        val store = Store.get(context)
        val conv = store.convByKey(PKG, key) ?: return false
        val to = conv.addr.ifBlank { return false }
        return sendTo(context, to, text, conv.id, row)
    }

    /** [msg] = the message's row in eumessages' store: the phone's report on each part is written there (SmsSentReceiver). */
    internal fun sendTo(context: Context, to: String, text: String, conv: Long = -1, msg: Long = -1): Boolean {
        var row: Uri? = null
        return runCatching { row = handOver(context, to, text, conv, msg) { row = it }; true }.getOrElse {
            // the phone refused it outright (no service, no SIM): the phone's own sent box must not say it went
            row?.let { r -> runCatching { context.contentResolver.update(r, ContentValues().apply { put(Telephony.Sms.TYPE, SmsRules.TYPE_FAILED) }, null, null) } }
            false
        }
    }

    @Suppress("DEPRECATION")
    private fun handOver(context: Context, to: String, text: String, conv: Long, msg: Long, wrote: (Uri?) -> Unit): Uri? {
        val sms = if (Build.VERSION.SDK_INT >= 31) context.getSystemService(SmsManager::class.java) else SmsManager.getDefault()
        // written down as sent first: the SMS app keeps the sent box (Android writes it only for other apps)
        val row = context.contentResolver.insert(Telephony.Sms.Sent.CONTENT_URI, ContentValues().apply {
            put(Telephony.Sms.ADDRESS, to); put(Telephony.Sms.BODY, text); put(Telephony.Sms.DATE, System.currentTimeMillis())
            put(Telephony.Sms.READ, 1); put(Telephony.Sms.TYPE, SmsRules.TYPE_SENT)
        })
        wrote(row)
        val parts = sms.divideMessage(text)
        val sent = ArrayList<PendingIntent>()
        for (i in parts.indices) sent += PendingIntent.getBroadcast(
            context, (System.nanoTime() and 0x7fffffff).toInt() + i,
            Intent(context, SmsSentReceiver::class.java).setAction(ACTION_SENT).putExtra("conv", conv).putExtra("row", row?.toString()).putExtra("msg", msg),
            PendingIntent.FLAG_IMMUTABLE,
        )
        // a delivery report, asked only with "Ask for delivery reports" on, on the last part: a long text has arrived
        // when its last part has. Mutable (to an explicit receiver of ours) so the phone can put the report into it.
        val reports: ArrayList<PendingIntent?>? = if (!Store.get(context).smsReports) null else ArrayList<PendingIntent?>().apply {
            for (i in parts.indices) add(if (i < parts.size - 1) null else PendingIntent.getBroadcast(
                context, (System.nanoTime() and 0x7fffffff).toInt() + parts.size + 1,
                Intent(context, SmsDeliveredReceiver::class.java).setAction(ACTION_DELIVERED).putExtra("row", row?.toString()).putExtra("msg", msg),
                PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0),
            ))
        }
        sms.sendMultipartTextMessage(to, null, parts, sent, reports)
        return row
    }

    // ── read ────────────────────────────────────────────────────────────────

    /** Read here = read in the phone's texts (only the SMS app may write that). */
    fun markRead(context: Context, key: String) {
        if (!isDefault(context)) return
        io.execute {
            runCatching {
                val ids = ArrayList<Long>()
                context.contentResolver.query(Telephony.Sms.Inbox.CONTENT_URI, arrayOf(Telephony.Sms._ID, Telephony.Sms.ADDRESS), Telephony.Sms.READ + "=0", null, null)?.use { c ->
                    while (c.moveToNext()) if (SmsRules.key(c.getString(1).orEmpty()) == key) ids += c.getLong(0)
                }
                for (id in ids) context.contentResolver.update(
                    Uri.withAppendedPath(Telephony.Sms.CONTENT_URI, id.toString()), ContentValues().apply { put(Telephony.Sms.READ, 1); put(Telephony.Sms.SEEN, 1) }, null, null,
                )
            }
        }
    }

    /** Marked unread here: the newest text from them is unread again in the phone's texts (only the SMS app may write that). */
    fun markUnread(context: Context, key: String) {
        if (!isDefault(context)) return
        io.execute {
            runCatching {
                var newest = -1L
                context.contentResolver.query(Telephony.Sms.Inbox.CONTENT_URI, arrayOf(Telephony.Sms._ID, Telephony.Sms.ADDRESS), null, null, Telephony.Sms.DATE + " DESC")?.use { c ->
                    while (c.moveToNext()) if (SmsRules.key(c.getString(1).orEmpty()) == key) { newest = c.getLong(0); break }
                }
                if (newest >= 0) context.contentResolver.update(
                    Uri.withAppendedPath(Telephony.Sms.CONTENT_URI, newest.toString()), ContentValues().apply { put(Telephony.Sms.READ, 0) }, null, null,
                )
            }
        }
    }
}


/** Texts delivered to the SMS app (SMS_DELIVER, sent by Android only to the SMS app; guarded by BROADCAST_SMS). */
class SmsDeliverReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_DELIVER_ACTION) return
        val parts = runCatching { Telephony.Sms.Intents.getMessagesFromIntent(intent) }.getOrNull().orEmpty().mapNotNull { m ->
            m ?: return@mapNotNull null
            SmsRules.Part(m.displayOriginatingAddress ?: m.originatingAddress ?: return@mapNotNull null, m.displayMessageBody ?: "", m.timestampMillis)
        }
        if (parts.isEmpty()) return
        val done = goAsync()
        Thread { try { Sms.deliver(context.applicationContext, SmsRules.join(parts)) } finally { done.finish() } }.start()
    }
}

/**
 * A picture or group message's arrival (WAP_PUSH_DELIVER, sent only to the
 * SMS app). Not fetched yet (stage SMS2): eumessages says so in a line in
 * the sender's own conversation ([Sms.mmsArrived]), so nothing arrives unseen.
 */
class MmsDeliverReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.WAP_PUSH_DELIVER_ACTION) return
        val from = SmsRules.mmsFrom(intent.getByteArrayExtra("data"))
        val done = goAsync()
        Thread { try { Sms.mmsArrived(context.applicationContext, from) } finally { done.finish() } }.start()
    }
}

/**
 * How a text that was handed to the phone went, written on the message's own row: its bubble then says sent, or
 * "Not sent · Retry" (Sending). A failure is ALSO told in a notification, for when the thread isn't on screen —
 * never only there: a notification is not shown at all when notifications are refused.
 */
class SmsSentReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Sms.ACTION_SENT) return
        val ok = resultCode == Activity.RESULT_OK
        val row = intent.getStringExtra("row")?.let(Uri::parse)
        if (row != null) runCatching {
            // a long text reports once per part: one part that failed stays failed, whatever the others say after it
            // (as the message's own row does, Store.sendResult)
            if (ok) context.contentResolver.update(row, ContentValues().apply { put(Telephony.Sms.TYPE, SmsRules.TYPE_SENT) }, Telephony.Sms.TYPE + "!=" + SmsRules.TYPE_FAILED, null)
            else context.contentResolver.update(row, ContentValues().apply { put(Telephony.Sms.TYPE, SmsRules.TYPE_FAILED) }, null, null)
        }
        val conv = intent.getLongExtra("conv", -1)
        val msg = intent.getLongExtra("msg", -1)
        val done = goAsync()
        Thread {
            try {
                val store = Store.get(context)
                store.sendResult(msg, ok)
                if (!ok && conv >= 0) Notifier.note(context, store, conv, "A text didn't go: the phone couldn't send it. It is in the conversation, marked Not sent.")
            } finally { done.finish() }
        }.start()
    }
}

/**
 * The network's DELIVERY REPORT on a text sent from here (asked only with "Ask for delivery reports" on; Sms.handOver):
 * delivered = "Arrived" under it, with the time the report came; the phone's own text store is told the same (its
 * STATUS column), so another SMS app shows it too. A report that the network is still trying, or gave up, leaves
 * "Arrived" unsaid.
 */
class SmsDeliveredReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Sms.ACTION_DELIVERED) return
        val pdu = intent.getByteArrayExtra("pdu") ?: return
        val format = intent.getStringExtra("format")
        val status = runCatching { android.telephony.SmsMessage.createFromPdu(pdu, format)?.status }.getOrNull() ?: return
        val said = SmsRules.report(status, format)
        intent.getStringExtra("row")?.let(Uri::parse)?.let { row ->
            val s = when (said) { SmsRules.DELIVERED -> Telephony.Sms.STATUS_COMPLETE; SmsRules.PENDING -> Telephony.Sms.STATUS_PENDING; else -> Telephony.Sms.STATUS_FAILED }
            runCatching { context.contentResolver.update(row, ContentValues().apply { put(Telephony.Sms.STATUS, s) }, null, null) }
        }
        if (said != SmsRules.DELIVERED) return
        val msg = intent.getLongExtra("msg", -1)
        val done = goAsync()
        Thread { try { Store.get(context).delivered(msg, System.currentTimeMillis()) } finally { done.finish() } }.start()
    }
}

/**
 * "Reply with a message" from the incoming-call screen (RESPOND_VIA_MESSAGE,
 * asked only of the SMS app): sends the chosen words to the caller.
 */
class SmsRespondService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val to = intent?.data?.schemeSpecificPart?.substringBefore('?')
        val text = intent?.getStringExtra(Intent.EXTRA_TEXT)
        if (!to.isNullOrBlank() && !text.isNullOrBlank()) Thread {
            val store = Store.get(this)
            val key = SmsRules.key(to)
            val conv = store.convByKey(Sms.PKG, key)?.id ?: store.convForShortcut(Sms.PKG, key, to).also { store.setAddr(it, to) }
            // written down as sending, then as the phone reports it: a reply from the call screen that didn't go says so in its thread
            val row = store.addOutgoing(conv, text, System.currentTimeMillis(), Sending.SENDING)
            if (!Sms.sendTo(this, to, text, conv, row)) store.sendResult(row, false)
            stopSelf(startId)
        }.start() else stopSelf(startId)
        return START_NOT_STICKY
    }
}
