package com.eumeter.eutube.phone.tv

import android.content.Context
import android.content.Intent
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import com.eumeter.eutube.carrier.CarrierBook
import com.eumeter.eutube.carrier.CarrierCommand
import com.eumeter.eutube.carrier.CarrierIdentity
import com.eumeter.eutube.carrier.CarrierReport
import com.eumeter.eutube.carrier.CarrierScreen
import com.eumeter.eutube.carrier.CarrierSocket
import com.eumeter.eutube.carrier.CarrierStore
import com.eumeter.eutube.carrier.CarrierWire
import com.eumeter.eutube.carrier.Paired
import com.eumeter.eutube.phone.R
import com.eumeter.eutube.phone.core.Card
import com.eumeter.eutube.phone.core.Phase
import com.eumeter.eutube.phone.data.CarrierLog
import com.eumeter.eutube.phone.ui.PhonePlayerActivity
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Playlist
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.VideoLoaderController
import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter
import com.liskovsoft.smartyoutubetv2.common.utils.Utils

/**
 * The TV's end of eutube's own carrier (eutube/docs/remote.md §8): what listens for the person's
 * phones, and what does what they ask. It listens ONLY while "Remote control from eutube" is on
 * (off until the person turns it on), on this device's local-network address only, and only
 * while eutube is running here. The conversation's rules, who is known and what may be said are
 * the carrier's (com.eumeter.eutube.carrier); nothing reaches this file that did not come sealed
 * from a paired remote and pass the carrier's checks.
 *
 * "Away from this network" (remote.md §27; a second switch, off until the person turns it on):
 * it then listens on every address this TV has, and a phone ALREADY PAIRED is answered from
 * outside the local network too. Pairing is never answered from there, nor anything else.
 *
 * What a remote can cause here is the closed list in [run] and nothing else: a video of YouTube's
 * handed to SmartTube's own player the way its remote control does (PlaybackPresenter), an http(s)
 * media address played by our plain player, and the transport keys.
 *
 * NEVER RUN ON A TV. It compiles; the carrier under it is tested, this hand-over is not.
 */
object TvCarrier : CarrierScreen.Host {
    private const val PREFS = "eutube_carrier"
    private const val KEY_ON = "on"
    private const val KEY_AWAY = "away"
    private val main = Handler(Looper.getMainLooper())
    private lateinit var app: Context
    private var log: (String) -> Unit = {}
    private var screen: CarrierScreen? = null
    private var server: CarrierSocket.Server? = null
    private var registered: NsdManager.RegistrationListener? = null
    private val waiting = ArrayDeque<CarrierCommand.Queue>()      // addresses queued behind the one our plain player plays
    private var last: CarrierReport.Now? = null
    private var lastAt = 0L
    private var lastVolume = -1
    private var endedSeen = false

    /** The pairing screen is open: only then is a phone never seen before answered at all. */
    @Volatile var pairing = false
    /** The code on show and the answer to give, while a phone waits. */
    class Asking(val code: String, val name: String, val decide: (Boolean) -> Unit)
    var asking: Asking? = null
        private set
    /** Redraws the settings screen when something it shows changed. */
    var onChange: (() -> Unit)? = null
    /** Where it listens, as the person types it on a phone; null when off or without a local network. */
    var address: String? = null
        private set

    private val store by lazy {
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        object : CarrierStore {
            override fun read(key: String): String? = prefs.getString(key, null)
            override fun write(key: String, text: String) { prefs.edit().putString(key, text).apply() }
        }
    }

    fun init(context: Context) { if (!::app.isInitialized) { app = context.applicationContext; log = CarrierLog.of(app, "tv") } }

    /** At the app's start: listening again if the person left it on. */
    fun boot(context: Context) { init(context); if (isOn()) start() }

    fun isOn(): Boolean = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ON, false)

    fun set(on: Boolean) {
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ON, on).apply()
        if (on) start() else stop()
        onChange?.invoke()
    }

    /** "Away from this network": paired phones are answered from outside the local network too. Off until the person turns it on. */
    fun isAway(): Boolean = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_AWAY, false)

    fun setAway(on: Boolean) {
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_AWAY, on).apply()
        // What listens is closed and opened again the other way; the phones linked now are told and come back.
        val was = server
        if (was == null) { if (isOn()) start(); onChange?.invoke(); return }
        halt()
        Thread({ was.close(); main.post { if (isOn()) start(); onChange?.invoke() } }, "eutube-carrier-stop").start()
        onChange?.invoke()
    }

    /** This TV's other addresses, as a paired phone is told them and as the screen shows them; empty when there are none or the switch is off. */
    fun reach(): List<String> {
        val made = server ?: return emptyList()
        if (!isAway()) return emptyList()
        val cards = CarrierSocket.cards()
        return CarrierSocket.reach(cards, CarrierSocket.pick(cards), made.port)
    }

    /** The port it listens on, for the page that says which port a router would have to pass on. */
    fun port(): Int = server?.port ?: CarrierWire.PORT

    fun name(): String = listOfNotNull("eutube", Build.MODEL?.takeIf { it.isNotBlank() }).joinToString(" · ").take(CarrierWire.MAX_NAME)

    private val identity by lazy { CarrierIdentity(store, "tv.me") }
    private fun id(): String = com.eumeter.eutube.carrier.CarrierCrypto.fingerprint(identity.pub)
    private fun screen(): CarrierScreen = screen ?: CarrierScreen(identity, CarrierBook(store, "tv.remotes"), SystemClock::elapsedRealtime, ::name, this).also { screen = it }

    fun remotes(): List<Paired> = screen().book.list
    fun waitMs(): Long = screen().gate.waitMs()

    /** A remote is turned away: it is forgotten, and dropped if it is linked now. It can only come back by pairing again. */
    fun turnAway(id: String) {
        screen().book.remove(id)
        server?.dismiss(id)
        log("turned away ${id.take(8)}")
        onChange?.invoke()
    }

    private fun start() {
        if (server != null) return
        val bind = CarrierSocket.localAddress()
        val away = isAway()
        if (bind == null && !away) { address = null; log("not listening: no local network address"); return }
        // Away on: every address of this TV, and each connection is judged as it comes (the local address may have changed since).
        fun serve(port: Int) = if (away) CarrierSocket.serveWide(screen(), port) { socket -> CarrierSocket.fromOutside(socket.inetAddress, socket.localAddress, CarrierSocket.localAddress()) }
            else CarrierSocket.serve(screen(), bind!!, port)
        val made = try { serve(CarrierWire.PORT) } catch (e: Exception) {
            try { serve(0) } catch (e2: Exception) { log("not listening: ${e2.javaClass.simpleName}"); null }
        } ?: return
        server = made
        address = bind?.let { it.hostAddress.orEmpty() + (if (made.port == CarrierWire.PORT) "" else ":" + made.port) }
        log(if (away) "listening, away from this network too" else "listening on the local network")
        announce(made.port)
        main.removeCallbacks(watch); main.postDelayed(watch, 1000)
    }

    private fun stop() {
        val was = halt()
        pairing = false
        if (was != null) { Thread({ was.close() }, "eutube-carrier-stop").start(); log("stopped listening") }
    }

    /** Nothing is announced or held any more; the server that was, for the caller to close. */
    private fun halt(): CarrierSocket.Server? {
        main.removeCallbacks(watch)
        registered?.let { try { (app.getSystemService(Context.NSD_SERVICE) as NsdManager).unregisterService(it) } catch (e: Exception) { } }
        registered = null
        val was = server
        server = null; address = null; asking = null
        return was
    }

    /** Said on the local network (mDNS) only while listening: a name, a port and this device's id, nothing else. */
    private fun announce(port: Int) {
        try {
            // With the name and the port goes this device's id (the hash of its public key, which every pairing shows anyway):
            // by it a paired phone knows its TV again at a new address, and proves it with the key before believing it.
            val info = NsdServiceInfo().apply { serviceName = name(); serviceType = CarrierWire.SERVICE_TYPE; setPort(port); setAttribute(com.eumeter.eutube.phone.data.CarrierFind.ID, id()) }
            val listener = object : NsdManager.RegistrationListener {
                override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) { log("not announced ($errorCode): the address still works") }
                override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) {}
                override fun onServiceRegistered(info: NsdServiceInfo) { log("announced on the local network") }
                override fun onServiceUnregistered(info: NsdServiceInfo) {}
            }
            (app.getSystemService(Context.NSD_SERVICE) as NsdManager).registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
            registered = listener
        } catch (e: Exception) { log("not announced: the address still works") }
    }

    // ── the carrier asking (from its own threads) ──

    override fun pairingOpen(): Boolean = pairing

    override fun showCode(code: String, remoteName: String, decide: (Boolean) -> Unit) {
        log("pairing: a remote asks, code on show")
        main.post { asking = Asking(code, remoteName, decide); onChange?.invoke() }
    }

    override fun codeDone(paired: Paired?) {
        log(if (paired != null) "pairing: allowed, ${paired.id.take(8)}" else "pairing: over, nothing kept")
        main.post { asking = null; onChange?.invoke() }
    }

    override fun joined(session: CarrierScreen.Session) {
        val who = session.remote ?: return
        log("session: ${who.id.take(8)} joined")
        log(if (session.outside) "session: from outside the local network" else "session: from the local network")
        main.post {
            // Said on the screen, and said differently when the remote is not in the house.
            note(app.getString(if (session.outside) R.string.eutubephone_tv_remote_joined_away else R.string.eutubephone_tv_remote_joined, who.name))
            session.report(now()); volume()?.let { session.report(CarrierReport.Volume(it)) }
            // Where else this TV is, or that it is nowhere else any more: only ever inside a paired phone's session.
            val others = reach()
            Thread({ session.report(CarrierReport.Reach(others)) }, "eutube-carrier-tell").start()
        }
    }

    override fun left(session: CarrierScreen.Session) { log("session: ${session.remote?.id?.take(8) ?: "a stranger"} left") }

    override fun command(session: CarrierScreen.Session, command: CarrierCommand) {
        log("command: ${command.javaClass.simpleName}")
        main.post { try { run(command, session.remote?.name.orEmpty()) } catch (e: Exception) { log("command failed: ${e.javaClass.simpleName}") }; main.postDelayed({ tell(true) }, 300) }
    }

    // ── doing what a remote asked (main thread) ──

    private fun presenter() = PlaybackPresenter.instance(app)
    /** SmartTube's player, when it is up. */
    private fun theirs() = presenter().takeIf { it.isEngineInitialized }?.player
    /** Our plain player, when it is the one showing (a media address). */
    private fun ours() = PhonePlayerActivity.showing

    private fun run(command: CarrierCommand, who: String) {
        when (command) {
            is CarrierCommand.Play -> {
                waiting.clear()
                note(app.getString(R.string.eutubephone_tv_remote_plays, who, command.title.ifEmpty { command.videoId ?: app.getString(R.string.eutubephone_tv_an_address) }))
                play(command.videoId, command.address, command.title, command.positionMs)
            }
            is CarrierCommand.Queue -> when {
                ours() == null && theirs() == null -> play(command.videoId, command.address, command.title, 0)
                command.address != null -> waiting.addLast(command)
                command.videoId != null -> Playlist.instance().add(Video.from(command.videoId).also { it.title = command.title.ifEmpty { null } })
            }
            CarrierCommand.Resume -> ours()?.remotePlay(true) ?: theirs()?.setPlayWhenReady(true)
            CarrierCommand.Pause -> ours()?.remotePlay(false) ?: theirs()?.setPlayWhenReady(false)
            is CarrierCommand.Seek -> ours()?.remoteSeek(command.positionMs) ?: theirs()?.setPositionMs(command.positionMs)
            CarrierCommand.Next -> if (ours() != null) nextWaiting() else if (theirs() != null) presenter().getController(VideoLoaderController::class.java)?.loadNext()
            CarrierCommand.Previous -> if (ours() != null) ours()?.remoteSeek(0) else if (theirs() != null) presenter().getController(VideoLoaderController::class.java)?.loadPrevious()
            is CarrierCommand.Volume -> Utils.setVolume(app, theirs(), command.percent)
            CarrierCommand.Stop -> { waiting.clear(); ours()?.finish(); if (theirs() != null) presenter().forceFinish() }
            CarrierCommand.Ask -> {}
        }
    }

    private fun play(videoId: String?, address: String?, title: String, positionMs: Long) {
        if (address != null) {
            // An address that plays as it is: our plain player (the same one the phone uses), full screen.
            if (theirs() != null) presenter().forceFinish()
            ours()?.finish()
            endedSeen = false
            app.startActivity(PhonePlayerActivity.intent(app, Card(videoId = address, title = title, mediaUrl = address, fromSource = true)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } else if (videoId != null) {
            // A video of YouTube's: SmartTube's own player, opened the way its remote control opens one.
            ours()?.finish()
            presenter().openVideo(videoId, false, if (positionMs > 0) positionMs else -1, false)
        }
    }

    private fun nextWaiting() {
        val next = waiting.removeFirstOrNull() ?: return
        play(next.videoId, next.address, next.title, 0)
    }

    /** A brief note on the screen when a remote starts something: nobody's TV changes without saying who did it. */
    private fun note(text: String) { try { Toast.makeText(app, text, Toast.LENGTH_LONG).show() } catch (e: Exception) { } }

    // ── telling the remotes what plays ──

    private fun volume(): Int? = try { Utils.getVolume(app, theirs()).takeIf { it in 0..100 } } catch (e: Exception) { null }

    private fun now(): CarrierReport.Now {
        val mine = ours()
        if (mine != null) {
            val ui = mine.remoteUi()
            val state = when (ui.phase) { Phase.PLAYING -> 1; Phase.PAUSED -> 2; Phase.LOADING, Phase.BUFFERING -> 3; Phase.ENDED, Phase.FAILED -> 2 }
            return CarrierReport.Now(null, CarrierWire.address(mine.remoteCard().mediaUrl), CarrierWire.words(mine.remoteCard().title, CarrierWire.MAX_TITLE), state, ui.positionMs.coerceIn(0, CarrierWire.MAX_POSITION_MS), ui.durationMs.coerceIn(0, CarrierWire.MAX_POSITION_MS))
        }
        val player = theirs()
        val video = presenter().video
        val id = CarrierWire.videoId(video?.videoId)
        if (player == null || id == null) return CarrierReport.Now(null, null, "", 0, 0, 0)
        val state = if (player.isPlaying) 1 else if (!player.playWhenReady) 2 else 3
        return CarrierReport.Now(id, null, CarrierWire.words(video?.title?.toString(), CarrierWire.MAX_TITLE), state, player.positionMs.coerceIn(0, CarrierWire.MAX_POSITION_MS), player.durationMs.coerceIn(0, CarrierWire.MAX_POSITION_MS))
    }

    /** A report when what plays changed, when the position is not where the last report put it, and every few seconds anyway. */
    private fun tell(force: Boolean) {
        val to = server ?: return
        val report = try { now() } catch (e: Exception) { return }
        val at = SystemClock.elapsedRealtime()
        val was = last
        val expected = if (was != null && was.state == 1) was.positionMs + (at - lastAt) else was?.positionMs ?: 0
        val changed = was == null || was.videoId != report.videoId || was.address != report.address || was.state != report.state || was.durationMs != report.durationMs || kotlin.math.abs(report.positionMs - expected) > 2500
        if (force || changed || at - lastAt > 10_000) { last = report; lastAt = at; Thread({ to.report(report) }, "eutube-carrier-tell").start() }
        val volume = volume()
        if (volume != null && volume != lastVolume) { lastVolume = volume; Thread({ to.report(CarrierReport.Volume(volume)) }, "eutube-carrier-tell").start() }
    }

    private val watch = object : Runnable {
        override fun run() {
            if (server == null) return
            try {
                // Our plain player reached the end: the next address that waits, if any.
                val mine = ours()
                val ended = mine != null && mine.remoteUi().phase == Phase.ENDED
                if (ended && !endedSeen) { endedSeen = true; if (waiting.isNotEmpty()) nextWaiting() }
                if (!ended) endedSeen = false
                tell(false)
            } catch (e: Exception) { }
            main.postDelayed(this, 1000)
        }
    }
}
