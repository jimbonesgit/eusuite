package com.eumeter.eusync

import android.content.Context
import com.eumeter.eusync.core.CheapLook
import com.eumeter.eusync.core.DriveFeed
import com.google.android.gms.auth.api.signin.GoogleSignIn
import java.io.File

/**
 * THE CHEAP LOOK ON THE PHONE (eusync-core CheapLook; docs/EUSYNC_SPEC.md §11): one for the Google account in use,
 * kept for the life of the process, its book in `files/eusync-look.json` (tokens and file ids of the storage, no
 * names of entries and nothing of the record). Null where no Google account is signed in: WebDAV has no change feed,
 * and every look there goes into the folders as before.
 */
object Looks {
    private var who: String? = null
    private var cheap: CheapLook? = null

    @Synchronized
    fun of(context: Context): CheapLook? = runCatching {
        val app = context.applicationContext
        val account = GoogleSignIn.getLastSignedInAccount(app)?.account ?: return null
        // not the address itself: a short fingerprint is enough to tell one account's token from another's
        val id = java.security.MessageDigest.getInstance("SHA-256").digest(account.name.toByteArray()).take(8).joinToString("") { "%02x".format(it) }
        cheap?.takeIf { who == id }?.let { return it }
        val file = File(app.filesDir, "eusync-look.json")
        val book = CheapLook.Book.parse(runCatching { file.readText() }.getOrNull(), id)
        CheapLook(DriveFeed(DriveClient(app, account, background = true).rest), book, save = { b ->
            runCatching { val tmp = File(file.path + ".tmp"); tmp.writeText(b.text()); if (!tmp.renameTo(file)) { file.writeText(b.text()); tmp.delete() } }
        }).also { cheap = it; who = id }
    }.getOrNull()

    /**
     * The surfaces and parts of this phone's storage, for [CheapLook.plan]. [eusafeHere]: eusafe is on this phone and
     * lets eusync carry what it shares through rooms; asked at most once a plan, and only where a room has its own storage.
     */
    fun surfaces(store: EusyncStore, eusafeHere: () -> Boolean = { true }): List<CheapLook.Surface> = store.rooms().filter { it.mirrored }.map { room ->
        val covered = room.recipe != "webdav"
        val parts = if (room.kind == "main") {
            val suite by lazy { store.loadSyncState(com.eumeter.eusync.core.SuitePass.stateKey(room.key)) }
            listOf(
                CheapLook.Part(CheapLook.RECORD) { store.loadSyncState(room.key) },
                CheapLook.Part(CheapLook.VAULT) { suite.filterKeys { com.eumeter.eusync.core.VaultPass.isVault(it) } },
                CheapLook.Part(CheapLook.BOOKS) { store.loadSyncState(com.eumeter.eusync.core.BooksPass.stateKey(room.key)) },
                CheapLook.Part(CheapLook.SUITE) { suite.filterKeys { !com.eumeter.eusync.core.VaultPass.isVault(it) } },
                CheapLook.Part(CheapLook.REFERENCES) { store.loadSyncState(com.eumeter.eusync.core.RefsPass.stateKey(room.key)) },
            )
        } else listOf(
            CheapLook.Part(CheapLook.RECORD) { store.loadSyncState(room.key) },
            CheapLook.Part(CheapLook.PEOPLE, here = eusafeHere) { store.loadSyncState(com.eumeter.eusync.core.PeoplePass.stateKey(room.key)) },
        )
        CheapLook.Surface(room.key, room.endpoint.optString("folderId"), covered, parts)
    }
}
