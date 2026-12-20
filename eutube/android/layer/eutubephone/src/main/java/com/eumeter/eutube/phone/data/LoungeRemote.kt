package com.eumeter.eutube.phone.data

import android.os.Handler
import android.os.Looper
import com.eumeter.eutube.phone.core.Cancel
import com.eumeter.eutube.phone.core.DialLink
import com.eumeter.eutube.phone.core.FoundTv
import com.eumeter.eutube.phone.core.LocalAsk
import com.eumeter.eutube.phone.core.LoungeWire
import com.eumeter.eutube.phone.core.RemoteCommand
import com.eumeter.eutube.phone.core.RemoteDevice
import com.eumeter.eutube.phone.core.RemoteEvent
import com.eumeter.eutube.phone.core.RemoteTransport
import com.eumeter.eutube.phone.core.TextStore
import java.io.IOException
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.Executors

/**
 * The remote's commands carried over YouTube's "lounge": the protocol SmartTube's receiver
 * already listens to (its LoungeService), spoken here from the remote's end. The words are
 * core/LoungeWire; this is only the asking, off the main thread, answering on it.
 *
 * NEVER RUN. Not against YouTube, not against a TV: it compiles, and LoungeWire's text is tested
 * against hand-written records in the shape of SmartTube's own. How a remote joins (the pairing
 * address and the opening request) is not in SmartTube's source and may be wrong in a detail the
 * first real try will show (eutube/docs/remote.md §2).
 *
 * Every request goes to youtube.com, only while the person is linking or linked to a TV, and
 * carries the screen's id and token, a random id for this phone and the name it shows on the TV.
 * No account is involved.
 */
class LoungeRemote(private val store: TextStore, private val remoteName: String, private val local: LocalAsk? = null, private val words: (DialLink.Failed) -> String = { it.why.name }) : RemoteTransport {
    private val main = Handler(Looper.getMainLooper())
    private val sender = Executors.newSingleThreadExecutor()
    @Volatile private var live: Session? = null

    private val remoteId: String by lazy {
        store.read(KEY_ID)?.takeIf { it.isNotEmpty() } ?: UUID.randomUUID().toString().also { store.write(KEY_ID, it) }
    }

    override fun pair(code: String, onResult: (RemoteDevice) -> Unit, onError: (String) -> Unit): Cancel {
        var cancelled = false
        sender.execute {
            try {
                val screen = LoungeWire.parseScreen(post(LoungeWire.PAIR_URL, LoungeWire.form(LoungeWire.pairForm(code)))) ?: throw IOException("no screen for this code")
                main.post { if (!cancelled) onResult(screen.device) }
            } catch (e: Exception) {
                val message = SmartTubeData.say(e)
                main.post { if (!cancelled) onError(message) }
            }
        }
        return Cancel { cancelled = true }
    }

    /**
     * A TV found on this network (core/Dial.kt, [DialLink]): its YouTube app is asked, on the
     * local network, which screen of the lounge it is, started with a pairing code made up here
     * when it does not say. On its own thread: it may wait some seconds for the TV.
     */
    override fun pairFound(tv: FoundTv, onResult: (RemoteDevice) -> Unit, onError: (String) -> Unit): Cancel {
        val ask = local ?: return super.pairFound(tv, onResult, onError)
        var cancelled = false
        Thread({
            try {
                val device = DialLink(ask, { url, form -> post(url, LoungeWire.form(form)) }, { UUID.randomUUID().toString() }, { Thread.sleep(it) }, { cancelled }).screen(tv)
                main.post { if (!cancelled) onResult(device) }
            } catch (e: DialLink.Failed) {
                val message = words(e)
                main.post { if (!cancelled) onError(message) }
            } catch (e: Exception) {
                val message = SmartTubeData.say(e)
                main.post { if (!cancelled) onError(message) }
            }
        }, "eutube-dial-link").apply { isDaemon = true }.start()
        return Cancel { cancelled = true }
    }

    override fun connect(device: RemoteDevice, onEvent: (RemoteEvent) -> Unit): Cancel {
        live?.close()
        val session = Session(device, onEvent)
        live = session
        Thread(session, "eutube-remote").apply { isDaemon = true }.start()
        return Cancel { session.close(); if (live === session) live = null }
    }

    override fun send(command: RemoteCommand) {
        val session = live ?: return
        sender.execute { session.send(command) }
    }

    /** One link to one screen: opened, listened to on its own thread until closed, commands posted beside it. */
    private inner class Session(private val device: RemoteDevice, private val onEvent: (RemoteEvent) -> Unit) : Runnable {
        @Volatile private var closed = false
        @Volatile private var listening: HttpURLConnection? = null
        @Volatile private var token: String? = null
        @Volatile private var sid: String? = null
        @Volatile private var gsession: String? = null
        @Volatile private var lastIndex = -1
        private var rid = (Math.random() * 80_000).toInt() + 10_000
        private var ofs = 0

        fun close() { closed = true; listening?.disconnect() }

        private fun tell(event: RemoteEvent) { main.post { if (!closed) onEvent(event) } }

        /** Said once, and after it nothing more: the model drops what a link it gave up on still says. */
        private fun lost(error: Exception) {
            if (closed) return
            closed = true
            val message = SmartTubeData.say(error)
            main.post { onEvent(RemoteEvent.Lost(message)) }
        }

        override fun run() {
            try {
                val token = LoungeWire.parseToken(post(LoungeWire.TOKEN_URL, LoungeWire.form(LoungeWire.tokenForm(device.id))), device.id)
                    ?: throw IOException("the TV is not known to the service any more")
                this.token = token
                // The opening request: the answer names the session.
                val opened = LoungeWire.Chunks().feed(post(bind(LoungeWire.openQuery(nextRid())), LoungeWire.form(LoungeWire.openFields(remoteId, remoteName, token))))
                opened.forEach(::hear)
                if (sid == null || gsession == null) throw IOException("no session")
                tell(RemoteEvent.Connected)
                // The long request the screen's events arrive on; it ends now and then and is asked again.
                var failures = 0
                while (!closed) {
                    try {
                        listenOnce(token)
                        failures = 0
                    } catch (e: IOException) {
                        if (closed) break
                        if (++failures > MAX_LISTEN_FAILURES) throw e
                        Thread.sleep(1_500L * failures)
                    }
                }
            } catch (e: InterruptedException) {
                // closed
            } catch (e: Exception) {
                lost(e)
            }
        }

        private fun listenOnce(token: String) {
            val query = LoungeWire.bindQuery(remoteId, remoteName, token, 0, sid, gsession, listen = true, lastIndex = lastIndex)
            val connection = URL(bind(query)).openConnection() as HttpURLConnection
            listening = connection
            try {
                connection.connectTimeout = 15_000
                connection.readTimeout = 90_000
                connection.setRequestProperty("User-Agent", AGENT)
                val code = connection.responseCode
                if (code == 400 || code == 404 || code == 410) throw SessionOver("HTTP $code")
                if (code !in 200..299) throw IOException("HTTP $code")
                val chunks = LoungeWire.Chunks()
                InputStreamReader(connection.inputStream, Charsets.UTF_8).use { reader ->
                    val buffer = CharArray(4096)
                    while (!closed) {
                        val n = reader.read(buffer)
                        if (n < 0) break
                        chunks.feed(String(buffer, 0, n)).forEach(::hear)
                    }
                }
            } finally {
                listening = null
                connection.disconnect()
            }
        }

        private fun hear(message: LoungeWire.Message) {
            if (message.index > lastIndex) lastIndex = message.index
            LoungeWire.sessionId(message)?.let { sid = it }
            LoungeWire.gsessionId(message)?.let { gsession = it }
            LoungeWire.event(message)?.let(::tell)
        }

        fun send(command: RemoteCommand) {
            val token = token ?: return
            if (closed || sid == null) return
            try {
                post(bind(LoungeWire.bindQuery(remoteId, remoteName, token, nextRid(), sid, gsession, lastIndex = lastIndex)), LoungeWire.form(LoungeWire.fields(command, ofs++)))
            } catch (e: Exception) {
                lost(e)
            }
        }

        @Synchronized private fun nextRid(): Int = rid++

        private fun bind(query: Map<String, String>): String = LoungeWire.BIND_URL + "?" + LoungeWire.form(query)
    }

    /** The service says the session is no more: not to be asked again. */
    private class SessionOver(message: String) : RuntimeException(message)

    private fun post(address: String, body: String): String {
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 20_000
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            connection.setRequestProperty("User-Agent", AGENT)
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            return connection.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val KEY_ID = "remote.id"
        const val MAX_LISTEN_FAILURES = 4
        const val AGENT = "Mozilla/5.0"
    }
}
