// eumail's layer (copied into Thunderbird's app module by eumail/android/apply.py).
package net.thunderbird.android.eumail

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import app.k9mail.legacy.message.controller.MessageReference
import com.fsck.k9.activity.MessageHomeActivity
import com.fsck.k9.activity.compose.MessageActions

/**
 * THE FAMILY'S LINKS INTO EUMAIL (eu://eumail/…), opened from eumessages,
 * a note in eumeter, a tile: a trampoline that hands each to Thunderbird's
 * own screen and closes.
 *
 *  eu://eumail/thread/<message reference>   the message, in its thread
 *  eu://eumail/reply/<message reference>    a reply to it, in the composer
 *  eu://eumail/compose?to=<address>         a new mail (a plain mailto: hand-off)
 *
 * The family's VIEW links are not BROWSABLE: a web page cannot fire them.
 */
class EumailLinkActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching { open(intent?.data) }
        finish()
    }

    private fun open(uri: Uri?) {
        if (uri == null || uri.scheme != "eu" || uri.host != "eumail") return
        val kind = uri.pathSegments.getOrNull(0) ?: return
        val id = uri.pathSegments.drop(1).joinToString("/")
        when (kind) {
            "thread" -> MessageReference.parse(id)?.let { startActivity(MessageHomeActivity.actionDisplayMessageIntent(this, it)) }
            "reply" -> MessageReference.parse(id)?.let { startActivity(MessageActions.getActionReplyIntent(this, it)) }
            "compose" -> {
                val to = uri.getQueryParameter("to").orEmpty()
                startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + Uri.encode(to, "@,"))).setPackage(packageName))
            }
        }
    }
}
