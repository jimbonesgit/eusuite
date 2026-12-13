package com.eumeter.euclock

import android.content.Context
import android.net.Uri
import com.eumeter.common.SoundStore
import com.eumeter.ui.phone.OwnRingSounds
import com.eumeter.ui.phone.RingSoundLibrary
import com.eumeter.ui.phone.RingSoundStore

/**
 * EUTIME'S CUSTOM RING SOUNDS (Jim, 2026-11-20: "store them in shared place
 * where both access or copy it if needed to the app that doesnt have it").
 *
 * The app that rings keeps the audio. eutime always keeps its own copy
 * (ui-core/src/phone RingSoundStore, the same store eumeter has), so alone it
 * rings from it; with eumeter on the phone every sound it picks is also HANDED
 * to eumeter over the seam ([Eumeter.giveSound]) before eumeter's alarm is
 * told to use it, and the picker lists eumeter's library with its own — one
 * library in both apps. A sound eumeter keeps that eutime hasn't got is
 * fetched when it is previewed. Blocking calls: off the main thread.
 */
object ClockSounds : RingSoundLibrary {

    override fun sounds(ctx: Context): List<Pair<String, String>> {
        val own = OwnRingSounds.sounds(ctx)
        val theirs = if (Eumeter.keepsSounds(ctx)) Eumeter.sounds(ctx).map { it.name to it.ref } else emptyList()
        return (theirs + own).distinctBy { SoundStore.parse(it.second)?.hash ?: it.second }
    }

    override fun keep(ctx: Context, uri: Uri): String? {
        val ref = RingSoundStore.importUri(ctx, uri) ?: return null
        if (Eumeter.keepsSounds(ctx)) Eumeter.giveSound(ctx, ref)   // tried again by [carry] when the alarm is saved
        return ref.toString()
    }

    override fun playable(ctx: Context, setting: String): String? {
        val ref = SoundStore.parse(setting) ?: return OwnRingSounds.playable(ctx, setting)
        RingSoundStore.fileUri(ctx, ref)?.let { return it }
        if (!Eumeter.keepsSounds(ctx)) return null
        val name = runCatching { Eumeter.sounds(ctx).firstOrNull { it.ref == setting }?.name }.getOrNull()
        return if (Eumeter.fetchSound(ctx, ref, name)) RingSoundStore.fileUri(ctx, ref) else null
    }

    /**
     * THE SOUND TO HAND EUMETER with an alarm or timer (an edit, a hand-over):
     * a sound eutime keeps goes over first, so eumeter can always play what
     * its config names. Null = eumeter didn't take the audio (the change is
     * then not sent, and an own alarm stays here, ringing). Anything else —
     * random, the phone's default, a phone sound, an older eumeter — as it is.
     */
    fun carry(ctx: Context, sound: String): String? {
        if (sound.isBlank() || sound == com.eumeter.ui.phone.AlarmSounds.SYSTEM || sound == com.eumeter.ui.phone.AlarmSounds.TIMER || sound == com.eumeter.ui.phone.AlarmSounds.RANDOM_NAMED) return sound
        if (!Eumeter.keepsSounds(ctx)) return sound
        val ref = SoundStore.parse(sound) ?: RingSoundStore.adopt(ctx, sound) ?: return sound
        return when {
            RingSoundStore.library(ctx).has(ref) -> if (Eumeter.giveSound(ctx, ref)) ref.toString() else null
            else -> sound   // not here to give (eumeter may have it already): nothing better to send
        }
    }
}
