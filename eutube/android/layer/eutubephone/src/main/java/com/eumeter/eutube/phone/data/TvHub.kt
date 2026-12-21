package com.eumeter.eutube.phone.data

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Base64
import com.eumeter.eutube.phone.core.Dial
import com.eumeter.eutube.phone.core.PhoneKey
import com.eumeter.eutube.phone.core.TvLink
import com.eumeter.eutube.phone.core.TvUi
import com.eumeter.eutube.phone.core.TvWire
import com.eumeter.eutube.phone.core.WholeTv
import com.eumeter.eutube.phone.core.WholeTvs
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket

/**
 * The one remote for a whole TV (core/TvLink), and what is kept for it: this phone's key, the TVs
 * paired. The connection is there only while the remote's screen is, and half a minute after, so
 * a look at another app does not cost a new one. No permission was added: it is a plain connection
 * to an address on the Wi-Fi, under the INTERNET permission eutube has anyway.
 */
object TvHub {
    private const val KEY = "whole_tv_key"
    private const val LINGER_MS = 30_000L
    private val main = Handler(Looper.getMainLooper())
    private var held: TvLink? = null
    var listener: ((TvUi) -> Unit)? = null

    fun link(context: Context): TvLink = held ?: run {
        val app = context.applicationContext
        TvLink({ key(app) }, Build.MODEL?.takeIf { it.isNotBlank() } ?: "eutube", { host, port -> reach(app, host, port) }, { main.post(it) },
            { tv -> main.post { val store = PhoneStore(app); WholeTvs.write(store, WholeTvs.with(WholeTvs.read(store), tv)) } }) { listener?.invoke(it) }.also { held = it }
    }

    private val leave = Runnable { held?.stop() }
    fun here() = main.removeCallbacks(leave)
    fun away() { main.removeCallbacks(leave); main.postDelayed(leave, LINGER_MS) }

    /** Made at the first pairing, kept in the app's private store. */
    @Synchronized private fun key(app: Context): PhoneKey {
        val store = PhoneStore(app)
        store.read(KEY)?.split(' ')?.let { try { return PhoneKey.of(Base64.decode(it[0], Base64.NO_WRAP), Base64.decode(it[1], Base64.NO_WRAP)) } catch (e: Exception) { /* unreadable: a new one, and the TVs ask for their code again */ } }
        return PhoneKey.make("eutube").also { store.write(KEY, Base64.encodeToString(it.pair.private.encoded, Base64.NO_WRAP) + " " + Base64.encodeToString(it.certificate.encoded, Base64.NO_WRAP)) }
    }

    /** Only an address on the local network, and by the Wi-Fi itself where Android allows it, so a VPN on the phone is not in between. */
    private fun reach(app: Context, host: String, port: Int): Socket {
        if (Dial.local("http://$host") == null) throw IOException("not a local address")
        val via = LocalNetwork.of(app) ?: throw IOException("no local network")
        fun open(bound: Boolean): Socket {
            val socket = Socket()
            try {
                if (bound && via is LocalNetwork.Via.On && Build.VERSION.SDK_INT >= 21) via.network.bindSocket(socket)
                socket.connect(InetSocketAddress(host, port), 5_000)
                return socket
            } catch (e: Exception) { try { socket.close() } catch (x: IOException) { }; throw e }
        }
        return try { open(true) } catch (e: IOException) { if (!LocalNetwork.behindVpn(app)) throw e; open(false) }
    }

    /** Whether the remote answers at [host]; blocking. */
    fun answers(app: Context, host: String): Boolean = try { reach(app.applicationContext, host, TvWire.REMOTE_PORT).close(); true } catch (e: Exception) { false }
}

/**
 * The TVs whose remote answers on this network: the ones that announce it, and, because some
 * routers do not pass announcements on, the ones whose YouTube app was found ([DialFind]) and that
 * answer there too. Runs only while the remote's screen asks for a TV.
 */
class TvFind(context: Context, private val onChange: (List<WholeTv>) -> Unit, private val onDone: () -> Unit) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var said: List<WholeTv> = emptyList()
    private var asked = LinkedHashMap<String, WholeTv>()
    private var on = false
    private val announced = CarrierFind(app, TvWire.SERVICE_TYPE) { list -> said = list.map { WholeTv(it.host, it.name) }; tell() }
    private val dial = DialFind(app, { tvs ->
        for (tv in tvs) {
            val host = Dial.authority(tv.appUrl).substringBefore(':')
            if (host in asked || said.any { it.host == host }) continue
            asked[host] = WholeTv("", tv.name)
            Thread({ if (TvHub.answers(app, host)) main.post { if (on) { asked[host] = WholeTv(host, tv.name); tell() } } }, "eutube-tv-ask").apply { isDaemon = true }.start()
        }
    }, { _, _ -> onDone() })

    val tvs: List<WholeTv> get() = (said + asked.values.filter { it.host.isNotEmpty() }).distinctBy { it.host }
    private fun tell() { if (on) onChange(tvs) }

    fun start() { if (!on) { on = true; announced.start() }; asked.values.removeAll { it.host.isEmpty() }; dial.look() }
    fun stop() { if (!on) return; on = false; announced.stop(); dial.stop(); said = emptyList(); asked.clear() }
}
