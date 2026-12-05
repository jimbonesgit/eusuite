package com.eumeter.seam

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import com.eumeter.common.EuApps
import com.eumeter.common.LinkFamily
import com.eumeter.common.LinkFrames
import org.json.JSONObject

/**
 * THE DEVICE LINK, FROM ANY FAMILY APP ON THE PHONE (docs/DEVICE_LINK.md):
 * eusync owns it; everyone else asks eusync's door. No app but eusync holds
 * Bluetooth, and eumeter reaches it only through here (it never gets
 * Bluetooth or INTERNET itself).
 *
 * Absent eusync, or its Nearby off, every ask answers "no" quietly: an app
 * shows its "Open on computer" only when [offers] says the channel is on.
 * Blocking (a seam call): off the main thread.
 */
object EuNearby {
    /** Whether eusync's Nearby has [ch] switched on (it then carries once the computer has it on too). */
    fun offers(ctx: Context, ch: String): Boolean =
        EuSeam.hello(ctx, EuApps.EUSYNC)?.offers?.contains(LinkFamily.offer(ch)) == true

    data class Status(val on: Boolean, val linked: Boolean, val peer: String, val chs: List<String>, val line: String)

    fun status(ctx: Context): Status? = EuSeam.call(ctx, EuApps.EUSYNC, LinkFamily.STATUS)?.let {
        Status(it.getBoolean("on"), it.getBoolean("linked"), it.getString("peer").orEmpty(), it.getStringArrayList("chs").orEmpty(), it.getString("line").orEmpty())
    }

    /** Sends [frame] on [ch]; null when it went, else why not (plain words). */
    fun send(ctx: Context, ch: String, frame: JSONObject): String? {
        val r = EuSeam.call(ctx, EuApps.EUSYNC, LinkFamily.SEND, ch, Bundle().apply { putString("frame", frame.toString()) }, timeoutMs = 4_000)
            ?: return "eusync didn't answer. Nearby lives in eusync › Settings › Nearby."
        return if (r.getBoolean("ok")) null else r.getString("why") ?: "It could not be sent."
    }

    /** "Open on computer": a web address or a family link; null when it went. */
    fun openOnComputer(ctx: Context, url: String, title: String = ""): String? =
        if (!LinkFrames.openable(url)) "Only web addresses and eu links can be opened on the computer."
        else send(ctx, LinkFrames.OPEN, LinkFrames.open(url, title))

    /** Text onto the computer's clipboard; null when it went. */
    fun clipToComputer(ctx: Context, text: String): String? = send(ctx, LinkFrames.CLIP, LinkFrames.clip(text))

    /**
     * Files (content or file URIs this app can read) to the computer, by eusync's
     * own "Send to computer" (the share target): eusync copies them and sends
     * them one after another. False when eusync isn't there to take them.
     */
    fun sendFiles(ctx: Context, uris: List<Uri>, mime: String = "*/*"): Boolean {
        if (uris.isEmpty()) return false
        val i = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
            else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        i.setType(mime).setClassName(EuApps.EUSYNC.androidPackage!!, SEND_ACTIVITY)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        i.clipData = ClipData.newRawUri("", uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        return try { ctx.startActivity(i); true } catch (_: ActivityNotFoundException) { false } catch (_: SecurityException) { false }
    }

    /** eusync's share target ("Send to computer"). */
    const val SEND_ACTIVITY = "com.eumeter.eusync.nearby.SendActivity"
}
