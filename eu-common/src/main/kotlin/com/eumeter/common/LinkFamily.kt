package com.eumeter.common

/**
 * HOW FAMILY APPS REACH THE DEVICE LINK, which eusync owns on both devices
 * (docs/DEVICE_LINK.md §5.1). No other app asks for Bluetooth: on the phone
 * they call eusync's door (eu-seam `EuNearby`), on the computer its family
 * socket (eu-desk `DeskNearby`). The same words on both:
 *
 *  - hello offers [OFFER] while the link is on, and `nearby.<ch>` for each
 *    channel switched on at eusync's end (it carries once the other end has
 *    it on too; [STATUS] says whether it does now);
 *  - [STATUS] → on, linked, peer, chs (carrying now), line (plain words);
 *  - [SEND] ch + frame (open / clip / code: [LinkFrames]'s frame as JSON) or
 *    line (msg: an eumessages v1 line) → ok, why;
 *  - [FILE] (computer) path / paths → ok, why; on the phone files go by the
 *    share sheet to eusync ("Send to computer");
 *  - [CODE] (computer) → the newest one-time code from the phone, while fresh;
 *  - [IN] — eusync to eumessages: line (a msg line from the other device), or
 *    event "up" / "down" (the msg channel started or stopped carrying).
 */
object LinkFamily {
    const val OFFER = "nearby"
    const val STATUS = "linkStatus"
    const val SEND = "linkSend"
    const val FILE = "linkFile"
    const val CODE = "linkCode"
    const val CLIPBOARD = "linkClipboard"
    const val IN = "linkIn"

    fun offer(ch: String) = "$OFFER.$ch"

    /** How long a one-time code from the phone is offered on the computer. */
    const val CODE_FRESH_MS = 5 * 60_000L

    /** What a send says when it can't go, in words for a toast or a status line. */
    fun whyNot(on: Boolean, linked: Boolean, carrying: Boolean, ch: String, peer: String, phone: Boolean): String = when {
        !on -> "Nearby is off in eusync."
        !linked -> "${peer.ifBlank { if (phone) "The computer" else "The phone" }} is not linked right now."
        !carrying -> "${LinkFrames.label(ch)} is switched off in eusync's Nearby at one end."
        else -> ""
    }
}
