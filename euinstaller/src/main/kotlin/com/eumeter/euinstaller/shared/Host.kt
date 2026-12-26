package com.eumeter.euinstaller.shared

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import com.eumeter.euinstaller.core.Kind
import com.eumeter.euinstaller.core.Picture
import com.eumeter.euinstaller.core.StoreBook

/**
 * ONE STORE ON EVERY DEVICE (docs/EUINSTALLER.md, "The store"): every screen is in this folder and compiled by the
 * phone's app (a TV's too) and the computer's window; what each device does its own way is behind [StoreHost].
 */
enum class Device(val here: String, val word: String) { PHONE("this phone", "phone"), TV("this TV", "tv"), COMPUTER("this computer", "computer") }

/** One app as this device sees it. */
data class Item(
    val app: String,
    /** What the device knows it by: the Android package, the computer's package. Null: nothing for this device. */
    val pkg: String?,
    val name: String, val line: String,
    /** Null: there is no such app for this device (its page says where it runs). */
    val kind: Kind?,
    val built: Long = 0, val size: Long = 0, val version: String = "",
    val installed: Boolean = false, val installedVersion: String? = null, val installedAt: Long = 0,
    val canOpen: Boolean = false,
    /** Downloaded, and waiting for the person to allow it (phone). */
    val waiting: Boolean = false,
    /** Downloaded; goes on when the app is next closed (computer). */
    val whenClosed: Boolean = false,
    /**
     * With [whenClosed]: what is known of the app still running, in words a person can act on ("eumessages is still
     * running, with no window"); empty where it is not known (the row then says "Goes on when you close …").
     */
    val running: String = "",
    /** With [whenClosed]: it can be asked to quit, so that its update goes on ([StoreHost.close]). */
    val canClose: Boolean = false,
    /** With [canClose]: what the button says it does. */
    val closeWord: String = "Quit and update",
    /** What is offered is an early build ("Try early builds"). */
    val early: Boolean = false,
    /** The copy that is here is an early build, and no public one has passed it. */
    val onEarly: Boolean = false,
    /** Another way this copy got here, worth saying on its page; empty in the ordinary case. */
    val note: String = "",
    /** This device's own build can be exchanged for the public one ([StoreHost.install] does it). */
    val canExchange: Boolean = false,
    /** euinstaller itself can take it off ([StoreHost.remove]). */
    val canRemove: Boolean = false,
)

data class StoreUi(
    val items: List<Item> = emptyList(),
    val book: StoreBook? = null,
    val release: String = "",
    /** The list is being read. */
    val checking: Boolean = false,
    /** The app being put on now, the words for what is being done with it, and how far (0..1; null: not known). */
    val now: String? = null, val doing: String? = null, val progress: Float? = null,
    /** Asked for and not begun. */
    val queued: List<String> = emptyList(),
    /** The one being put on can still be stopped. */
    val canStop: Boolean = false,
    /** What waits its turn can be taken out (the computer asks for the password once for all of it, so there it cannot). */
    val canUnqueue: Boolean = true,
    val trouble: String? = null,
    /** The trouble is only that nothing has been published: said quietly. */
    val quiet: Boolean = false,
    val lastCheck: Long = 0,
    /** Android has not yet been told that euinstaller may install; null where there is no such question. */
    val mayInstall: Boolean = true,
    /** Something said once about how this device asks (the phone: why Android asked about an update); null: nothing. */
    val said: String? = null,
    /** What was put on or updated lately, one quiet line each, the newest first. */
    val lately: List<String> = emptyList(),
    /** The app being asked to quit now ([StoreHost.close]); null: none. */
    val asking: String? = null,
    /** "Try early builds" is on; the early release read; what there is to say of the early list (none out, not read). */
    val early: Boolean = false, val earlyRelease: String = "", val earlySaid: String? = null,
) {
    val updates: List<Item> get() = items.filter { it.kind == Kind.UPDATE && !it.whenClosed }
    val have: List<Item> get() = items.filter { it.installed }
    val own: List<Item> get() = items.filter { it.canExchange }
    fun item(app: String) = items.firstOrNull { it.app == app }
    fun busy(app: String) = now == app || app in queued
}

/** What each device does its own way. None of it blocks but [picture]. */
interface StoreHost {
    val device: Device
    fun check()
    /** Puts [apps] on, or brings them up to date, one after another. */
    fun install(apps: List<String>)
    /** Takes [app] out of the queue, or stops its download. */
    fun stop(app: String)
    fun open(app: String)
    /** The device's own page about an installed app (Android's: storage, permissions, uninstall); null where there is none. */
    val about: ((app: String) -> Unit)?
    /** Android's question again, for an install that waits for the person. */
    fun allow(app: String)
    /** Where the person lets euinstaller install apps. */
    fun allowInstalling()
    /** A web address, with whatever the person opens those with. */
    fun link(url: String)
    /** A picture's bytes, checked; null when it cannot be had now. Blocking. */
    fun picture(p: Picture): ByteArray?
    /** [bytes] as Compose draws them (each device's own decoder); null when they are no picture. */
    fun decode(bytes: ByteArray): ImageBitmap?
    /** Takes an app off this device, where euinstaller does that itself (the computer); null where [about] leads to it. */
    val remove: ((app: String) -> Unit)?
    /**
     * Asks a running app to quit, by its own Quit, so that the update waiting for it goes on (the computer; never a
     * kill, and nothing is started again: the person starts it from the menu). Null where there is no such thing.
     */
    val close: ((app: String) -> Unit)? get() = null
    /** Switches "Try early builds" on this device; [StoreUi.early] follows once it is so (the computer asks for the password first). */
    fun tryEarly(on: Boolean)
    /** This device's own lines of Settings (updating by itself, telling). */
    @Composable fun Settings()
    @Composable fun Back(enabled: Boolean, onBack: () -> Unit)
    /** What this euinstaller is ("0.1.0, put on 2026/12/20"). */
    val self: String
}

