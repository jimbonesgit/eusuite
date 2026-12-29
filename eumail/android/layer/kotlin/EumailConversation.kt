package com.fsck.k9.ui.messageview

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import app.k9mail.legacy.di.DI
import app.k9mail.legacy.message.controller.MessageReference
import com.fsck.k9.controller.MessagingController
import com.fsck.k9.mail.Address
import com.fsck.k9.mailstore.LocalStoreProvider
import com.fsck.k9.mailstore.LockableDatabase
import com.fsck.k9.ui.R
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import net.thunderbird.core.android.account.LegacyAccountDto
import net.thunderbird.core.android.account.LegacyAccountDtoManager
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.legacy.logging.Log

/**
 * eumail (layer file, laid by eumail/android/apply.py into legacy/ui/legacy): a mail opens as its conversation, in
 * one column, as on the computer (docs/EUMAIL.md §26; Jim, 2026-12-28: "thread view doesn't include my own sent
 * message"). The mail opened is shown as Thunderbird shows it; the conversation's other mails are lines in the same
 * column, earlier ones above it and later ones below, and a line opens its mail in place (the same mail view, with
 * its own Reply, attachments and pictures) and closes it again.
 *
 * Thunderbird for Android threads mails inside ONE folder only (ThreadMessageOperations asks by folder), so a reply
 * the person sent, which is in Sent, was never part of an Inbox thread. Here the conversation is every mail of the
 * account that the mails' own Message-ID / References name, whatever folder it is in (Trash, Spam, Drafts and the
 * Outbox left out), each mail once. Only what the phone already holds is read; nothing is fetched.
 *
 * One hook: MessageViewFragment.onCreate calls [attach].
 */
internal object EumailConversation {
    private const val TAG = "eumail-conversation:"
    private const val ROUNDS = 8
    private const val CHUNK = 400
    private const val LINES_ABOVE = 3
    private val main = Handler(Looper.getMainLooper())
    private val reading: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "eumail-conversation").apply { isDaemon = true } }

    private class Mail(
        val reference: MessageReference,
        val id: Long,
        val header: String?,
        val from: String,
        val date: Long,
        val preview: String,
        val read: Boolean,
    )

    @JvmStatic
    fun attach(fragment: MessageViewFragment) {
        try {
            if (fragment.parentFragment is MessageViewFragment) return // a mail opened inside a conversation
            // mails opened in place before the screen was turned: their places are made anew, so they start closed
            val old = fragment.childFragmentManager.fragments.filter { it.tag?.startsWith(TAG) == true }
            if (old.isNotEmpty()) {
                val change = fragment.childFragmentManager.beginTransaction()
                old.forEach { change.remove(it) }
                change.commitNowAllowingStateLoss()
            }
            fragment.viewLifecycleOwnerLiveData.observe(fragment) { owner -> if (owner != null) read(fragment) }
        } catch (e: Throwable) { // the mail is shown whatever happens here
            Log.e(e, "eumail conversation")
        }
    }

    private fun read(fragment: MessageViewFragment) {
        val view = fragment.view ?: return
        val reference = fragment.messageReference
        val app = fragment.requireContext().applicationContext
        reading.execute {
            try {
                val account = DI.get(LegacyAccountDtoManager::class.java).getAccount(reference.accountUuid) ?: return@execute
                val mails = find(account, reference)
                if (mails.size < 2) return@execute
                val me = app.getString(R.string.message_view_from_me_text)
                main.post {
                    if (fragment.view === view) {
                        try {
                            show(fragment, view, account, reference, mails, me)
                        } catch (e: Throwable) {
                            Log.e(e, "eumail conversation")
                        }
                    }
                }
            } catch (e: Throwable) {
                Log.e(e, "eumail conversation")
            }
        }
    }

    // ── which mails ──────────────────────────────────────────────────────────────────────────────────
    private fun find(account: LegacyAccountDto, opened: MessageReference): List<Mail> {
        val store = DI.get(LocalStoreProvider::class.java).getInstance(account)
        val out = setOf(account.trashFolderId, account.spamFolderId, account.draftsFolderId).filterNotNull()
        return store.database.execute(
            false,
            LockableDatabase.DbCallback { db ->
                val roots = LinkedHashSet<Long>()
                db.rawQuery(
                    "SELECT threads.root FROM messages JOIN threads ON (threads.message_id = messages.id) " +
                        "WHERE messages.folder_id = ? AND messages.uid = ?",
                    arrayOf(opened.folderId.toString(), opened.uid),
                ).use { c -> while (c.moveToNext()) roots.add(c.getLong(0)) }
                if (roots.isEmpty()) return@DbCallback emptyList<Mail>()
                // (the ids are bound as text: only a bare column, `threads.root`, is compared with them as a number; the
                // schema's trigger sets it on every row)
                // the threads of other folders that name the same mails, until nothing more joins
                val headers = HashSet<String>()
                for (round in 0 until ROUNDS) {
                    val more = strings(
                        db,
                        "SELECT DISTINCT messages.message_id FROM threads JOIN messages ON (messages.id = threads.message_id) " +
                            "WHERE messages.message_id IS NOT NULL AND threads.root IN",
                        roots.map { it.toString() },
                    ).filter { headers.add(it) }
                    if (more.isEmpty()) break
                    val joined = strings(
                        db,
                        "SELECT DISTINCT threads.root FROM messages JOIN threads ON (threads.message_id = messages.id) " +
                            "WHERE messages.message_id IN",
                        more,
                    ).count { roots.add(it.toLong()) }
                    if (joined == 0) break
                }
                val found = ArrayList<Mail>()
                for (part in roots.map { it.toString() }.chunked(CHUNK)) {
                    db.rawQuery(
                        "SELECT messages.id, messages.folder_id, messages.uid, messages.message_id, messages.sender_list, messages.date, " +
                            "messages.preview, messages.read FROM messages JOIN threads ON (threads.message_id = messages.id) " +
                            "JOIN folders ON (folders.id = messages.folder_id) " +
                            "WHERE (folders.local_only IS NULL OR folders.local_only = 0) AND messages.empty = 0 AND messages.deleted = 0 AND messages.uid IS NOT NULL " +
                            "AND threads.root IN (" + part.joinToString(",") { "?" } + ")",
                        part.toTypedArray(),
                    ).use { c ->
                        while (c.moveToNext()) {
                            val folder = c.getLong(1)
                            val reference = MessageReference(account.uuid, folder, c.getString(2))
                            if (folder in out && reference != opened) continue
                            val from = Address.unpack(c.getString(4))
                            found.add(
                                Mail(
                                    reference,
                                    c.getLong(0),
                                    c.getString(3),
                                    if (account.isAnIdentity(from)) "" else from.firstOrNull()?.let { it.personal ?: it.address }.orEmpty(),
                                    c.getLong(5),
                                    c.getString(6).orEmpty(),
                                    c.getInt(7) != 0,
                                ),
                            )
                        }
                    }
                }
                // each mail once (Gmail keeps a copy in All Mail; a mail to oneself is in Sent and in the Inbox): the opened
                // one, else the first found
                val once = LinkedHashMap<String, Mail>()
                for (m in found.sortedBy { if (it.reference == opened) 0 else 1 }) once.putIfAbsent(m.header ?: ("id:" + m.id), m)
                once.values.sortedBy { it.date }
            },
        )
    }

    private fun strings(db: SQLiteDatabase, select: String, values: List<String>): List<String> {
        val got = ArrayList<String>()
        for (part in values.chunked(CHUNK)) {
            db.rawQuery(select + " (" + part.joinToString(",") { "?" } + ")", part.toTypedArray()).use { c ->
                while (c.moveToNext()) c.getString(0)?.let { got.add(it) }
            }
        }
        return got
    }

    // ── the column ───────────────────────────────────────────────────────────────────────────────────
    private fun show(fragment: MessageViewFragment, view: View, account: LegacyAccountDto, opened: MessageReference, mails: List<Mail>, me: String) {
        val scroll = view.findViewById<ScrollView>(R.id.message_scrollview) ?: return
        val column = scroll.getChildAt(0) as? LinearLayout ?: return
        val context = column.context
        val at = mails.indexOfFirst { it.reference == opened }
        if (at < 0) return
        val earlier = group(context)
        val later = group(context)
        mails.forEachIndexed { i, m -> if (i != at) (if (i < at) earlier else later).addView(line(fragment, m, me)) }
        column.addView(earlier, 0, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        column.addView(later, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // the mail opened is what is in view, with the lines of the last few before it above; earlier ones are a scroll
        // away. Held while the mail's own text is still coming (the column grows), let go at the first touch.
        var hold = earlier.childCount > 0
        column.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            val top = if (earlier.childCount > LINES_ABOVE) earlier.getChildAt(earlier.childCount - LINES_ABOVE).top else 0
            if (hold && scroll.scrollY < top) scroll.scrollTo(0, top)
        }
        val letGo = { hold = false }
        main.postDelayed(letGo, 2500)
        for (g in listOf(earlier, later)) for (i in 0 until g.childCount) g.getChildAt(i).setTag(R.id.message_scrollview, letGo)

        // reading the conversation reads its mails, as opening one mail reads that mail
        val unread = mails.filter { !it.read && it.reference != opened }.map { it.id }
        if (unread.isNotEmpty() && account.isMarkMessageAsReadOnView) {
            var done = false
            val mark = {
                if (!done && fragment.isResumed) {
                    done = true
                    DI.get(MessagingController::class.java).setFlag(account, unread, Flag.SEEN, true)
                }
            }
            mark()
            fragment.viewLifecycleOwner.lifecycle.addObserver(LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) mark() })
        }
    }

    private fun group(context: Context) = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    /** One mail of the conversation: its line (who, the first words, when), and under it the mail itself once opened. */
    private fun line(fragment: MessageViewFragment, mail: Mail, me: String): View {
        val context = fragment.requireView().context
        val dp = { v: Int -> TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt() }
        val primary = colour(context, android.R.attr.textColorPrimary)
        val secondary = colour(context, android.R.attr.textColorSecondary)
        val whole = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            isClickable = true
            isFocusable = true
            val ripple = TypedValue()
            if (context.theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)) setBackgroundResource(ripple.resourceId)
        }
        val who = TextView(context).apply {
            text = mail.from.ifEmpty { me }
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            primary?.let { setTextColor(it) }
            if (!mail.read) setTypeface(typeface, android.graphics.Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = dp(140)
        }
        val words = TextView(context).apply {
            text = mail.preview
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            secondary?.let { setTextColor(it) }
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(10), 0, dp(10), 0)
        }
        val date = TextView(context).apply {
            text = day(context, mail.date)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            secondary?.let { setTextColor(it) }
            maxLines = 1
        }
        row.addView(who, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        row.addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(date, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val place = FrameLayout(context).apply {
            id = View.generateViewId()
            visibility = View.GONE
        }
        val rule = View(context).apply { secondary?.let { setBackgroundColor(it.defaultColor) }; alpha = 0.25f }
        whole.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        whole.addView(place, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        whole.addView(rule, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxOf(1, dp(1))))
        val tag = TAG + mail.reference.toIdentityString()
        row.setOnClickListener {
            try {
                (whole.getTag(R.id.message_scrollview) as? Function0<*>)?.invoke()
                val manager = fragment.childFragmentManager
                val open = manager.findFragmentByTag(tag)
                if (open == null) {
                    place.visibility = View.VISIBLE
                    words.visibility = View.INVISIBLE // the mail's own words are under the line now
                    who.setTypeface(null, android.graphics.Typeface.NORMAL)
                    manager.beginTransaction().add(place.id, MessageViewFragment.newInstance(mail.reference, false), tag).commitAllowingStateLoss()
                } else {
                    manager.beginTransaction().remove(open).commitAllowingStateLoss()
                    place.visibility = View.GONE
                    words.visibility = View.VISIBLE
                }
            } catch (e: Throwable) {
                Log.e(e, "eumail conversation")
            }
        }
        return whole
    }

    private fun colour(context: Context, attr: Int): android.content.res.ColorStateList? {
        val value = TypedValue()
        if (!context.theme.resolveAttribute(attr, value, true)) return null
        return if (value.resourceId != 0) androidx.core.content.ContextCompat.getColorStateList(context, value.resourceId)
        else android.content.res.ColorStateList.valueOf(value.data)
    }

    /** Today: the time. Any other day: 2026/12/20, as everywhere in the family. */
    private fun day(context: Context, at: Long): String {
        val then = Calendar.getInstance().apply { timeInMillis = at }
        val now = Calendar.getInstance()
        val today = then.get(Calendar.YEAR) == now.get(Calendar.YEAR) && then.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR)
        return if (today) DateFormat.getTimeFormat(context).format(Date(at)) else SimpleDateFormat("yyyy/MM/dd", Locale.ROOT).format(Date(at))
    }
}
