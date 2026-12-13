package com.eumeter.ui.phone

import android.content.Context
import android.net.Uri
import com.eumeter.common.SoundStore
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

// CUSTOM RING SOUNDS ON THE PHONE (eu-common SoundStore is the plain part:
// hashing, dedupe, the `eusound:` reference). PHONE-ONLY SHARED SOURCE, like
// RingSounds.kt beside it: compiled by eumeter (:app) and eutime.
//
// A custom file picked in either app is COPIED into the app that rings it
// (Jim, 2026-11-20: "copy it if needed to the app that doesnt have it …
// they can talk to each other and share the audio"), so no lost grant and no
// grant held by the other app can ever silence an alarm. The config keeps
// `eusound:<sha-256>.<ext>`; [RingSoundStore.forRing] turns that into this
// app's own file, which the ring path opens like any URI.

/** This app's own sound folder (files/sounds) and the Android side of reading into it. */
object RingSoundStore {

    fun library(ctx: Context): SoundStore.Library = SoundStore.Library(File(ctx.filesDir, SoundStore.DIR))

    /**
     * Copies a picked file into this app's store; its reference, or null when
     * it couldn't be read (no grant, gone, too big). Blocking: off the main thread.
     */
    fun importUri(ctx: Context, uri: Uri): SoundStore.Ref? = runCatching {
        var display: String? = null
        runCatching {
            ctx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) display = c.getString(0)
            }
        }
        if (display == null) display = uri.lastPathSegment?.substringAfterLast('/')
        val mime = runCatching { ctx.contentResolver.getType(uri) }.getOrNull()
        ctx.contentResolver.openInputStream(uri)?.use { library(ctx).put(it, SoundStore.nameOf(display), SoundStore.extOf(display, mime)) }
    }.getOrNull()

    /** A file URI for a stored sound kept here, or null when it isn't on this phone. */
    fun fileUri(ctx: Context, ref: SoundStore.Ref): String? =
        library(ctx).takeIf { it.has(ref) }?.let { Uri.fromFile(it.file(ref)).toString() }

    /** The words for a stored sound kept here (the picked file's name), or null. */
    fun title(ctx: Context, ref: SoundStore.Ref): String? = runCatching { library(ctx).name(ref) }.getOrNull()

    /**
     * WHAT THE RING OPENS for a chosen sound [setting] (not "" / "system"), as
     * (uri, title): a stored sound → its file here (uri null when it isn't on
     * this phone: the ring then starts its chain at the phone's default
     * alarm); an old picker URI already copied here (lazy migration) → the
     * copy; anything else → null (the caller keeps the setting as it was).
     */
    fun forRing(ctx: Context, setting: String): Pair<String?, String?>? {
        SoundStore.parse(setting)?.let { ref -> return fileUri(ctx, ref) to title(ctx, ref) }
        if (SoundStore.isRef(setting)) return null to null
        val ref = runCatching { library(ctx).alias(setting) }.getOrNull() ?: return null
        val uri = fileUri(ctx, ref) ?: return null
        return uri to title(ctx, ref)
    }

    private val tried = ConcurrentHashMap.newKeySet<String>()

    /**
     * THE LAZY MIGRATION of a sound picked before this store: an old picker
     * URI that can still be read is copied here and noted as an alias, so the
     * ring plays the copy from now on (the config is not touched: an edit
     * writes the reference, see RingSoundRow). Unreadable → left exactly as
     * it is (it rings, or not, as it did before). Tried once per URI per run
     * of the app. Returns the copy's reference, or null. Blocking.
     */
    fun adopt(ctx: Context, setting: String?, systemSounds: () -> Set<String> = { AlarmSounds.library(ctx).map { it.second }.toSet() }): SoundStore.Ref? {
        val s = setting?.trim().orEmpty()
        if (s.isEmpty() || s == AlarmSounds.SYSTEM || s == AlarmSounds.TIMER || s == AlarmSounds.RANDOM_NAMED) return null
        SoundStore.parse(s)?.let { return it }
        if (SoundStore.isRef(s)) return null
        runCatching { library(ctx).alias(s) }.getOrNull()?.let { if (library(ctx).has(it)) return it }
        if (!s.startsWith("content://") && !s.startsWith("file://")) return null
        if (!tried.add(s)) return null
        if (s in systemSounds()) return null   // the phone's own alarm sounds stay where they are
        val ref = importUri(ctx, Uri.parse(s)) ?: return null
        runCatching { library(ctx).setAlias(s, ref) }
        return ref
    }

    private val adopting = AtomicBoolean(false)

    /** [adopt] for every sound in [settings], on a thread of its own (never in the way of arming). */
    fun adoptAllAsync(ctx: Context, settings: Collection<String?>) {
        val wanted = settings.mapNotNull { it?.trim() }.filter {
            it.isNotEmpty() && it != AlarmSounds.SYSTEM && it != AlarmSounds.TIMER && it != AlarmSounds.RANDOM_NAMED && !SoundStore.isRef(it) && it !in tried
        }.distinct()
        if (wanted.isEmpty() || !adopting.compareAndSet(false, true)) return
        val app = ctx.applicationContext
        Thread({
            try {
                val system by lazy { AlarmSounds.library(app).map { it.second }.toSet() }
                wanted.forEach { runCatching { adopt(app, it) { system } } }
            } finally { adopting.set(false) }
        }, "eu-sound-adopt").apply { isDaemon = true }.start()
    }
}

/**
 * THE CUSTOM SOUNDS A PICKER SHOWS AND WHERE A PICKED FILE GOES. eumeter keeps
 * them itself ([OwnRingSounds]); eutime, with eumeter on the phone, hands each
 * one to eumeter (which rings) and lists eumeter's library with its own.
 * Every call is blocking: off the main thread.
 */
interface RingSoundLibrary {
    /** The custom sounds to list, as (words, setting), newest first. */
    fun sounds(ctx: Context): List<Pair<String, String>>

    /** Keeps a picked file where it will ring; the setting to store, or null when it couldn't be read. */
    fun keep(ctx: Context, uri: Uri): String?

    /** A URI a preview can play for a stored sound [setting] (fetched first when it is kept elsewhere); null = can't. */
    fun playable(ctx: Context, setting: String): String?
}

/** This app's own store: what eumeter uses, and eutime alone. */
object OwnRingSounds : RingSoundLibrary {
    override fun sounds(ctx: Context): List<Pair<String, String>> =
        runCatching { RingSoundStore.library(ctx).list().map { it.name to it.ref.toString() } }.getOrDefault(emptyList())

    override fun keep(ctx: Context, uri: Uri): String? = RingSoundStore.importUri(ctx, uri)?.toString()

    override fun playable(ctx: Context, setting: String): String? =
        SoundStore.parse(setting)?.let { RingSoundStore.fileUri(ctx, it) }
            ?: RingSoundStore.forRing(ctx, setting)?.first
            ?: setting.takeUnless { SoundStore.isRef(it) }
}
