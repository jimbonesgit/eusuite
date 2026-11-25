package com.fsck.k9.controller

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import app.k9mail.legacy.di.DI
import app.k9mail.legacy.mailstore.MessageListRepository
import app.k9mail.legacy.message.controller.MessageReference
import app.k9mail.legacy.message.controller.MessagingListener
import net.thunderbird.core.android.account.LegacyAccountDto
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.legacy.logging.Log

/**
 * eumail (layer file, laid by eumail/android/apply.py into legacy/core): every delete can be undone.
 * Jim, 2026-11-23: "delete should absolutely have an undo".
 *
 * How: Thunderbird already hides a deleted mail at once (MessageListCache, "suppressed") and then does the
 * real delete in the background (the local move to Trash, then the server command). The layer's patch in
 * MessagingController hands that background step to [hold] instead of running it. The mail is hidden; nothing
 * else has changed yet. The step runs when
 *   - the undo time is over ([WINDOW_MS], 10 s, as the desktop's undo send), or
 *   - the mail screen goes away (the person leaves eumail, the screen turns off, another screen opens), or
 *   - another delete starts (one undo at a time, like Gmail's).
 * Undo = show the mails again. Nothing was moved, flagged or sent, so nothing has to be put back: no
 * un-delete on the server, no guessing at flags.
 *
 * With no mail screen showing the undo (a notification's Delete, a delete while eumail is in the background)
 * a delete is done at once, exactly as upstream does it. If Android ends eumail inside the 10 s (rare: the
 * screen going away does the delete first), the delete is simply not done and the mail stays.
 */
object EumailDeleteUndo {
    const val WINDOW_MS = 10_000L

    /** One person's action (a swipe, a Delete, a multi-select Delete): possibly several accounts/folders. */
    class Batch internal constructor() {
        internal val commits = ArrayList<Runnable>()
        internal val undos = ArrayList<Runnable>()
        internal val accounts = LinkedHashSet<String>()
        internal var sealed = false
        internal var deadline = 0L

        /** Mails (or conversations) deleted, or sent, by this action. */
        var count = 0
            internal set

        /** A send waiting for its undo ("Sending · Undo"), not a delete. */
        var sending = false
            internal set

        fun remainingMs(): Long = (deadline - SystemClock.uptimeMillis()).coerceAtLeast(0L)
    }

    /** The screen that shows the undo. Both calls come on the main thread. */
    interface Listener {
        fun onHeld(batch: Batch)
        fun onDone(batch: Batch)
    }

    private val main by lazy { Handler(Looper.getMainLooper()) } // first touched only with a mail screen open
    private val lock = Any()
    private var listener: Listener? = null
    private var current: Batch? = null
    private val timeout = Runnable { commitAll() }

    /**
     * Called by MessagingController (patch "delete waits for its undo") for each account/folder group of a
     * delete. [commit] is upstream's own background delete; [undo] un-hides the group's mails.
     */
    @JvmStatic
    fun hold(accountUuid: String, count: Int, commit: Runnable, undo: Runnable) {
        hold(accountUuid, count, commit, undo, sending = false)
    }

    private fun hold(accountUuid: String, count: Int, commit: Runnable, undo: Runnable, sending: Boolean) {
        var runNow = false
        var finished: Batch? = null
        synchronized(lock) {
            // A delete needs a mail screen showing its undo. A send does not: it is made in the compose screen,
            // and the mail screen under it shows "Sending · Undo" when it comes back.
            if ((listener == null && !sending) || count == 0) {
                runNow = true
            } else {
                val open = current?.takeIf { !it.sealed }
                val batch: Batch = open ?: Batch().also { opened ->
                    finished = current
                    current = opened
                    // The groups of one action arrive in one go on the caller's thread: they join this batch
                    // until the main thread next gets to it, then the batch is closed and the undo shown.
                    main.post { seal(opened) }
                }
                batch.commits += commit
                batch.undos += undo
                batch.accounts += accountUuid
                batch.count += count
                if (sending) batch.sending = true
            }
        }
        if (runNow) {
            commit.run()
            return
        }
        finished?.let { done(it, undo = false) }
    }

    /** Does every waiting delete now. */
    @JvmStatic
    fun commitAll() {
        take(null)?.let { done(it, undo = false) }
    }

    /** Does [batch]'s deletes now (the undo was swiped away). */
    fun commit(batch: Batch) {
        take(batch)?.let { done(it, undo = false) }
    }

    /** Brings [batch]'s mails back. False when it was already done (too late to undo). */
    fun undo(batch: Batch): Boolean {
        val taken = take(batch) ?: return false
        done(taken, undo = true)
        return true
    }

    fun setListener(newListener: Listener) {
        val showing = synchronized(lock) {
            listener = newListener
            current?.takeIf { it.sealed }
        }
        // A screen coming back (a turned phone) shows the undo still running, for the time left.
        if (showing != null) main.post { newListener.onHeld(showing) }
    }

    /** [commit]: the screen is really going away (not just being re-made for a turned phone). */
    fun clearListener(oldListener: Listener, commit: Boolean) {
        synchronized(lock) {
            if (listener === oldListener) listener = null
        }
        if (commit) commitAll()
    }

    private fun seal(batch: Batch) {
        val toTell = synchronized(lock) {
            if (current !== batch) return
            batch.sealed = true
            batch.deadline = SystemClock.uptimeMillis() + WINDOW_MS
            listener
        }
        main.removeCallbacks(timeout)
        main.postDelayed(timeout, WINDOW_MS)
        toTell?.onHeld(batch)
    }

    private fun take(only: Batch?): Batch? {
        val batch = synchronized(lock) {
            val waiting = current ?: return null
            if (only != null && waiting !== only) return null
            current = null
            waiting
        }
        main.removeCallbacks(timeout)
        return batch
    }

    private fun done(batch: Batch, undo: Boolean) {
        if (undo) {
            batch.undos.forEach { it.run() }
            // Un-hiding alone does not redraw the list (upstream redraws after the database changes).
            val repository = DI.get<MessageListRepository>()
            batch.accounts.forEach { repository.notifyMessageListChanged(it) }
        } else {
            batch.commits.forEach { it.run() }
        }
        main.post { synchronized(lock) { listener }?.onDone(batch) }
    }

    // ── Undo send (coordinator, 2026-11-23: "Sending · Undo", 10 s, as the desktop) ──────────────────────────
    //
    // Upstream's Send first writes the mail into the Outbox (on disk), then sends what the Outbox holds. The patch
    // "a sent mail waits for its undo" leaves the first step alone and holds the second: the mail sits in the
    // Outbox, and the send pass (also when started by a mail check or push) skips it while it is held. So it can
    // never be lost: if Android ends eumail during the 10 s, the hold (kept only in memory) is gone with it and the
    // mail is sent by the next pass, as any Outbox mail. Undo moves it from the Outbox to Drafts exactly as
    // upstream's own "Move to Drafts" does (draft saved first, Outbox copy removed only after) and reopens the
    // draft in compose. Thunderbird cannot safely edit an Outbox mail in place: compose would treat it as a draft
    // of the Drafts folder and leave the Outbox copy to be sent.

    private val heldSends = HashSet<String>()

    /** The compose opener (the mail screen); a draft that comes back while none is there waits for the next. */
    fun interface Reopener { fun reopen(draft: MessageReference?) }
    private var reopener: Reopener? = null
    private var waitingReopen: MessageReference? = null
    private var waitingKept = false

    private fun key(accountUuid: String, messageId: Long) = "$accountUuid/$messageId"

    // An account whose new mail is being written to the Outbox right now: its send pass waits (at most 5 s) until
    // the mail's hold or send-later time is registered, so no pass can slip in between and send it early.
    private val pausedUntil = HashMap<String, Long>()

    /** Patch "the Outbox waits while a mail is written": just before upstream writes a sent mail to the Outbox. */
    @JvmStatic
    fun pauseOutbox(accountUuid: String) = synchronized(lock) {
        pausedUntil[accountUuid] = SystemClock.uptimeMillis() + 5_000L
    }

    /** Patch "the send pass skips a held mail". */
    @JvmStatic
    fun isSendHeld(accountUuid: String, messageId: Long): Boolean = synchronized(lock) {
        key(accountUuid, messageId) in heldSends ||
            (pausedUntil[accountUuid]?.let { it > SystemClock.uptimeMillis() } ?: false)
    }

    /**
     * Patch "a sent mail waits for its undo": [messageId] is already in the Outbox. False = not held (no Drafts
     * folder to bring it back to): the caller sends at once, as upstream.
     */
    @JvmStatic
    fun holdSend(
        controller: MessagingController,
        account: LegacyAccountDto,
        outboxFolderId: Long,
        messageId: Long,
        message: com.fsck.k9.mail.Message,
        listener: MessagingListener?,
    ): Boolean {
        try {
            return holdOrSchedule(controller, account, outboxFolderId, messageId, message, listener)
        } finally {
            synchronized(lock) { pausedUntil.remove(account.uuid) }
        }
    }

    private fun holdOrSchedule(
        controller: MessagingController,
        account: LegacyAccountDto,
        outboxFolderId: Long,
        messageId: Long,
        message: com.fsck.k9.mail.Message,
        listener: MessagingListener?,
    ): Boolean {
        // Send later (EumailSendLater): the mail waits in the Outbox for its time; anything else there goes now.
        val at = EumailSendLater.take(message)
        if (at > 0L) {
            val uid = runCatching {
                controller.getLocalStoreOrThrow(account).getFolder(outboxFolderId).also { it.open() }.getMessage(messageId)?.uid
            }.getOrNull()
            if (uid != null) {
                EumailSendLater.schedule(account.uuid, uid, at)
                synchronized(lock) { pausedUntil.remove(account.uuid) }
                controller.sendPendingMessages(account, listener)
                return true
            }
            Log.w("eumail: send later could not find the mail in the Outbox; it is sent now")
        }
        if (account.draftsFolderId == null) return false
        val key = key(account.uuid, messageId)
        synchronized(lock) { heldSends += key }
        val commit = Runnable {
            synchronized(lock) { heldSends -= key }
            controller.sendPendingMessages(account, listener)
        }
        val undo = Runnable {
            controller.putBackground("eumailUndoSend", null) {
                val uid = runCatching {
                    controller.getLocalStoreOrThrow(account).getFolder(outboxFolderId).also { it.open() }.getMessage(messageId)?.uid
                }.getOrNull()
                val draft = uid?.let { outboxToDrafts(controller, account, outboxFolderId, it) }
                synchronized(lock) { heldSends -= key }
                main.post { deliverReopen(draft) }
            }
        }
        hold(account.uuid, 1, commit, undo, sending = true)
        return true
    }

    fun setReopener(newReopener: Reopener?) {
        val (draft, kept) = synchronized(lock) {
            reopener = newReopener
            val pending = waitingReopen to waitingKept
            if (newReopener != null) { waitingReopen = null; waitingKept = false }
            pending
        }
        if (newReopener != null && (draft != null || kept)) main.post { newReopener.reopen(draft) }
    }

    fun deliverReopen(draft: MessageReference?) {
        val target = synchronized(lock) {
            reopener ?: run { waitingReopen = draft; waitingKept = draft == null; null }
        }
        target?.reopen(draft)
    }

    /**
     * Upstream's moveToDraftsFolderInBackground for one mail, returning the new draft. If it cannot be saved as a
     * draft it stays in the Outbox marked as a draft (the send pass skips drafts), never sent: null.
     */
    fun outboxToDrafts(
        controller: MessagingController,
        account: LegacyAccountDto,
        outboxFolderId: Long,
        uid: String,
    ): MessageReference? {
        var inOutbox: com.fsck.k9.mailstore.LocalMessage? = null
        return try {
            val localStore = controller.getLocalStoreOrThrow(account)
            val message = controller.loadMessage(account, outboxFolderId, uid)
            inOutbox = message
            val draftsFolderId = account.draftsFolderId ?: error("no Drafts folder")
            val draftId = controller.saveDraft(account, message, null, message.subject)
            if (draftId == null) {
                message.setFlag(Flag.DRAFT, true)
                return null
            }
            message.destroy()
            val drafts = localStore.getFolder(draftsFolderId).also { it.open() }
            val draftUid = drafts.getMessage(draftId)?.uid ?: return null
            MessageReference(account.uuid, draftsFolderId, draftUid)
        } catch (e: Exception) {
            Log.e(e, "eumail: undo send could not move the mail to Drafts; it stays in the Outbox, unsent")
            runCatching { inOutbox?.setFlag(Flag.DRAFT, true) }
            null
        }
    }
}
