package com.eumeter.eutube.phone.core

/** A data layer that answers when the test says so, the way the real one answers some time later. */
class FakeData : PhoneData {
    class Ask(val what: String, val onBatch: (List<Shelf>) -> Unit, val onError: (String) -> Unit, val onDone: () -> Unit) {
        var cancelled = false
    }
    class Suggest(val text: String, val onResult: (List<String>) -> Unit) { var cancelled = false }
    class More(val shelf: Shelf, val onResult: (Shelf?) -> Unit, val onError: (String) -> Unit) { var cancelled = false }

    val asks = ArrayList<Ask>()
    val suggests = ArrayList<Suggest>()
    val mores = ArrayList<More>()

    override fun shelves(section: Section, onBatch: (List<Shelf>) -> Unit, onError: (String) -> Unit, onDone: () -> Unit): Cancel =
        Ask("section:$section", onBatch, onError, onDone).let { asks += it; Cancel { it.cancelled = true } }

    override fun search(query: String, onBatch: (List<Shelf>) -> Unit, onError: (String) -> Unit, onDone: () -> Unit): Cancel =
        Ask("search:$query", onBatch, onError, onDone).let { asks += it; Cancel { it.cancelled = true } }

    override fun suggestions(text: String, onResult: (List<String>) -> Unit): Cancel =
        Suggest(text, onResult).let { suggests += it; Cancel { it.cancelled = true } }

    override fun more(shelf: Shelf, onResult: (Shelf?) -> Unit, onError: (String) -> Unit): Cancel =
        More(shelf, onResult, onError).let { mores += it; Cancel { it.cancelled = true } }
}

fun card(id: String, title: String = "Video $id") = Card(videoId = id, title = title)
fun shelf(title: String?, vararg ids: String, more: Boolean = false) = Shelf(title, ids.map { card(it) }, hasMore = more, handle = title)

/** A player engine that does what it is told and remembers it. */
class FakeEngine(override var durationMs: Long = 600_000) : Engine {
    override var positionMs = 0L
    override var bufferedMs = 0L
    val did = ArrayList<String>()
    override fun play() { did += "play" }
    override fun pause() { did += "pause" }
    override fun seekTo(positionMs: Long) { did += "seek:$positionMs"; this.positionMs = positionMs }
}

/** A store that is a map. */
class FakeStore(val held: MutableMap<String, String> = HashMap()) : TextStore {
    override fun read(key: String): String? = held[key]
    override fun write(key: String, text: String) { held[key] = text }
}

/** A carrier to a screen that answers when the test says so and remembers what it was asked to send. */
class FakeTransport : RemoteTransport {
    class Pairing(val code: String, val onResult: (RemoteDevice) -> Unit, val onError: (String) -> Unit) { var cancelled = false }
    class Session(val device: RemoteDevice, val onEvent: (RemoteEvent) -> Unit) { var cancelled = false }

    val pairings = ArrayList<Pairing>()
    val sessions = ArrayList<Session>()
    val sent = ArrayList<RemoteCommand>()

    override fun pair(code: String, onResult: (RemoteDevice) -> Unit, onError: (String) -> Unit): Cancel =
        Pairing(code, onResult, onError).let { pairings += it; Cancel { it.cancelled = true } }

    override fun connect(device: RemoteDevice, onEvent: (RemoteEvent) -> Unit): Cancel =
        Session(device, onEvent).let { sessions += it; Cancel { it.cancelled = true } }

    override fun send(command: RemoteCommand) { sent += command }
}

/** Addresses that answer when the test says so. */
class FakeFetch : SourceFetch {
    class Ask(val address: String, val onResult: (String, String) -> Unit, val onError: (String) -> Unit) { var cancelled = false }
    val asks = ArrayList<Ask>()
    override fun get(address: String, onResult: (text: String, from: String) -> Unit, onError: (String) -> Unit): Cancel =
        Ask(address, onResult, onError).let { asks += it; Cancel { it.cancelled = true } }
}
