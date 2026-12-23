package com.fsck.k9.mail

import java.text.Normalizer
import java.util.Locale

/**
 * eumail (layer file; docs/EUMAIL.md §24): which folders are put aside, so that no unread figure that sums folders
 * counts them. Jim, 2026-12-23: "treating 475 spam messages like 475 unread again". Plain Kotlin
 * (tests/aside_test.sh). The computer says the same in desktop/layer/ui/EumailHomeRules.sys.mjs: a word changed here
 * is changed there, and both tests name the same list.
 *
 * Upstream leaves out of an account's figure only the folders the ACCOUNT names as its Spam, Bin, Drafts, Sent and
 * Outbox. A server that marks no folder as spam leaves a folder that is only NAMED "Spam" or "Junk" unnamed there,
 * and all of it was counted as unread mail.
 */
object EumailAsideCore {
    /** A folder's own name, lowered and trimmed, that means spam. Whole names only: "Spam reports from the choir" is
     *  the person's own folder. */
    val SPAM_NAMES: Set<String> = setOf(
        "spam", "junk", "junk mail", "junk email", "junk e-mail", "junk-e-mail", "junkmail", "bulk", "bulk mail", "bulk email",
        "spamverdacht", "courrier indésirable", "courriers indésirables", "indésirables", "pourriel", "pourriels",
        "correo no deseado", "posta indesiderata", "ongewenste e-mail", "ongewenste post", "lixo eletrônico", "lixo eletrónico",
        "迷惑メール", "迷惑メールフォルダ", "スパム", "垃圾邮件", "垃圾郵件", "спам", "스팸", "스팸메일",
    )

    /** Whether [name] means spam. A folder kept under another ("INBOX/Spam", "[Gmail]/Spam") is known by its last part. */
    fun spamName(name: String?): Boolean {
        val whole = Normalizer.normalize(name.orEmpty(), Normalizer.Form.NFC).trim().lowercase(Locale.ROOT)
        return whole in SPAM_NAMES || whole.substringAfterLast('/').trim() in SPAM_NAMES
    }

    /** The kinds of folder (upstream's FolderType, by name) that are never news. */
    val ASIDE_TYPES: Set<String> = setOf("SPAM", "TRASH", "DRAFTS", "SENT", "OUTBOX")

    /** Whether a folder of this [type] (FolderType's name) and [name] is put aside. An inbox never is, whatever it
     *  is named. */
    fun aside(type: String, name: String?): Boolean = type != "INBOX" && (type in ASIDE_TYPES || spamName(name))
}
