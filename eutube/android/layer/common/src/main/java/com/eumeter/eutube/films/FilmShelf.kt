package com.eumeter.eutube.films

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors

/**
 * What the person set for films and series, and the asking. Nothing is asked until there is a key
 * and a ticked service; then one question per search submitted (not per letter typed), carrying
 * the words or the kind of film searched, the country, the services ticked and the key, and nothing else of the person or of YouTube.
 * The key stays in the app's private store and is never written to a log.
 */
class FilmShelf(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("eutube_films", Context.MODE_PRIVATE)

    var key: String
        get() = prefs.getString("key", null).orEmpty()
        set(value) { prefs.edit().putString("key", Films.key(value)).apply(); forget() }

    /** Two letters: the person's choice, or where this device is ([Here]). Empty when neither is known; then it is asked, never guessed. */
    var country: String
        get() = prefs.getString("country", null) ?: Here.country(app)
        set(value) { if (Films.isCountry(value)) { prefs.edit().putString("country", value.lowercase()).apply(); forget() } }

    /** The services the person has, by id. Kept with their names, so they can be said before the list is fetched again. */
    val ticked: List<Service>
        get() = prefs.getString("services", null).orEmpty().lines().mapNotNull { line -> line.split('\t').takeIf { it.size == 2 && it[0].isNotEmpty() }?.let { Service(it[0], it[1]) } }

    fun tick(service: Service, on: Boolean) {
        val next = ticked.filter { it.id != service.id } + if (on) listOf(service) else emptyList()
        prefs.edit().putString("services", next.joinToString("\n") { it.id + "\t" + it.name.replace(Regex("[\\t\\n]"), " ") }).apply()
        forget()
    }

    val ready: Boolean get() = key.isNotEmpty() && country.isNotEmpty() && ticked.isNotEmpty()

    /**
     * Answers on the main thread; nothing at all once [Asked.stop] was called. Words that say a kind
     * of film and no title ("comedies", "animated films from the 90s") are browsed for, not looked up as a name.
     */
    fun search(words: String, onAnswer: (FilmAnswer) -> Unit): Asked {
        val heard = FilmAsks.hear(words, ticked)
        if (heard.all && heard.sure) return browse(heard.ask, null, onAnswer)
        if (words.isBlank()) return Asked()
        val where = country; val have = ticked.mapTo(HashSet()) { it.id }
        return films(Films.searchAddress(words, where, Locale.getDefault().language), KEPT_MS, { answer ->
            // No title of that name, and the words do say a kind ("horror film"): that is what was meant.
            if (heard.all && answer is FilmAnswer.Found && answer.films.isEmpty()) browse(heard.ask, null, onAnswer) else onAnswer(answer)
        }) { text -> Films.read(text, where, have, words)?.let { FilmAnswer.Found(it) } }
    }

    /** What [ask] describes on the person's services, a page at a time ([cursor]: the page before's [FilmAnswer.Found.next]). */
    fun browse(ask: FilmAsk, cursor: String?, onAnswer: (FilmAnswer) -> Unit): Asked {
        val where = country; val have = ticked.map { it.id }
        return films(Films.browseAddress(ask, where, Locale.getDefault().language, have, cursor), DAY_MS, onAnswer) { text -> Films.readPage(text, where, have.toSet(), ask) }
    }

    private fun films(address: String, keep: Long, onAnswer: (FilmAnswer) -> Unit, read: (String) -> FilmAnswer.Found?): Asked {
        val asked = Asked()
        if (!ready) return asked
        synchronized(recent) { recent[address]?.takeIf { System.currentTimeMillis() - it.first < keep }?.second }?.let { was -> main.post { if (!asked.stopped) onAnswer(was) }; return asked }
        get(address, asked, { text -> read(text)?.also { synchronized(recent) { recent[address] = System.currentTimeMillis() to it } } ?: FilmAnswer.Failed(FilmTrouble.NOT_ANSWERING) }, { FilmAnswer.Failed(it) }, onAnswer)
        return asked
    }

    /** Every service of the country the person could tick: asked of the catalogue, so a new one is simply there. */
    fun services(onAnswer: (List<Service>?, FilmTrouble?) -> Unit): Asked {
        val asked = Asked()
        get(Films.servicesAddress(country, Locale.getDefault().language), asked,
            { text -> Films.services(text).let { it to if (it == null) FilmTrouble.NOT_ANSWERING else null } }, { null to it }) { (list, why) -> onAnswer(list, why) }
        return asked
    }

    class Asked { @Volatile var stopped = false; private set; fun stop() { stopped = true } }

    private fun <T> get(address: String, asked: Asked, read: (String) -> T, failed: (FilmTrouble) -> T, onAnswer: (T) -> Unit) {
        val key = key
        workers.execute {
            if (asked.stopped) return@execute
            val answer: T = try {
                val connection = URL(address).openConnection() as HttpURLConnection
                try {
                    connection.connectTimeout = 10_000
                    connection.readTimeout = 15_000
                    connection.instanceFollowRedirects = false   // the key goes to the catalogue and to no other address
                    connection.setRequestProperty("X-API-Key", key)
                    connection.setRequestProperty("User-Agent", "eutube")
                    connection.setRequestProperty("Accept", "application/json")
                    val status = connection.responseCode
                    if (status != 200) failed(Films.trouble(status)) else read(text(connection))
                } finally { connection.disconnect() }
            } catch (e: Exception) { failed(FilmTrouble.NOT_ANSWERING) }
            main.post { if (!asked.stopped) onAnswer(answer) }
        }
    }

    private fun text(connection: HttpURLConnection): String {
        val bytes = ByteArrayOutputStream()
        connection.inputStream.use { input ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                if (bytes.size() + n > MAX_BYTES) throw java.io.IOException("the answer is too long")
                bytes.write(buffer, 0, n)
            }
        }
        return String(bytes.toByteArray(), Charsets.UTF_8)
    }

    private fun forget() = synchronized(recent) { recent.clear() }

    private companion object {
        const val MAX_BYTES = 8 * 1024 * 1024
        /** A search turned back to within the hour is not asked twice: the free key has a number of questions a month. */
        const val KEPT_MS = 60 * 60 * 1000L
        /** What is on the services changes once a day in the catalogue, so a page browsed is as good all day. */
        const val DAY_MS = 24 * KEPT_MS
        val workers = Executors.newFixedThreadPool(2)
        val main = Handler(Looper.getMainLooper())
        val recent = object : LinkedHashMap<String, Pair<Long, FilmAnswer.Found>>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, FilmAnswer.Found>>) = size > 60
        }
    }
}
