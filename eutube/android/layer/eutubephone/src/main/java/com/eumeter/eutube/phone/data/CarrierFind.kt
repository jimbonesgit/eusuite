package com.eumeter.eutube.phone.data

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import com.eumeter.eutube.carrier.CarrierSocket
import com.eumeter.eutube.carrier.CarrierWire

/**
 * The eutubes that say they are here, on the local network only (Android's own network service
 * discovery, mDNS): a TV says so only while its "Remote control from eutube" is on. Looking runs
 * only while the "Play on TV" screen is up. What is found is a name and an address to try; being
 * found proves nothing, the pairing does.
 * With [type] it looks for another kind of service the same way: the remote every Android TV answers to (core/TvWire.kt).
 */
class CarrierFind(context: Context, private val type: String = CarrierWire.SERVICE_TYPE, private val onChange: (List<Found>) -> Unit) {
    /** [id]: what the announcement says the device's id is (the hash of its key, public). A claim, proven only by the key when linking. */
    data class Found(val name: String, val host: String, val port: Int, val id: String? = null) { val address: String get() = "$host:$port" }

    companion object { const val ID = "id" }

    private val nsd = context.applicationContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val main = Handler(Looper.getMainLooper())
    private val found = LinkedHashMap<String, Found>()
    private val waiting = ArrayDeque<NsdServiceInfo>()
    private var resolving = false
    private var listener: NsdManager.DiscoveryListener? = null

    fun start() {
        if (listener != null || nsd == null) return
        val mine = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { main.post { if (listener === this) listener = null } }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onServiceFound(info: NsdServiceInfo) { main.post { if (listener === this) { waiting.addLast(info); next() } } }
            override fun onServiceLost(info: NsdServiceInfo) { main.post { if (listener === this && found.remove(info.serviceName) != null) onChange(found.values.toList()) } }
        }
        listener = mine
        try { nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, mine) } catch (e: Exception) { listener = null }
    }

    fun stop() {
        val mine = listener ?: return
        listener = null
        waiting.clear(); found.clear(); resolving = false
        try { nsd?.stopServiceDiscovery(mine) } catch (e: Exception) { }
    }

    // The system resolves one service at a time.
    private fun next() {
        if (resolving) return
        val info = waiting.removeFirstOrNull() ?: return
        val mine = listener
        resolving = true
        try {
            @Suppress("DEPRECATION")
            nsd?.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) { main.post { resolving = false; next() } }
                override fun onServiceResolved(info: NsdServiceInfo) {
                    main.post {
                        resolving = false
                        val host = info.host
                        if (listener === mine && mine != null && host != null && CarrierSocket.isLocal(host) && host.hostAddress != null && !host.hostAddress!!.contains(':')) {
                            val id = try { info.attributes?.get(ID)?.let { String(it, Charsets.US_ASCII) }?.takeIf { text -> text.length == 32 && text.all { c -> c in '0'..'9' || c in 'a'..'f' } } } catch (e: Exception) { null }
                            found[info.serviceName] = Found(info.serviceName.take(CarrierWire.MAX_NAME), host.hostAddress!!, info.port, id)
                            onChange(found.values.toList())
                        }
                        next()
                    }
                }
            })
        } catch (e: Exception) { resolving = false }
    }
}
