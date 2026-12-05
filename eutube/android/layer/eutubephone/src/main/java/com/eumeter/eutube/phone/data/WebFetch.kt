package com.eumeter.eutube.phone.data

import android.os.Handler
import android.os.Looper
import com.eumeter.eutube.phone.core.Cancel
import com.eumeter.eutube.phone.core.Feeds
import com.eumeter.eutube.phone.core.SourceFetch
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Fetches one of the person's own addresses as text, off the main thread, answering on it. A
 * plain GET with nothing of the person in it: no cookies, no account, no identifier; the address
 * and this app's name as the agent are all the site learns beyond the connection itself. At most
 * [MAX_BYTES] are read. Requests go only to addresses the person put in (or the feed such a page
 * names), and only when they open or refresh that source.
 */
object WebFetch : SourceFetch {
    private const val MAX_BYTES = 4 * 1024 * 1024
    private const val MAX_REDIRECTS = 5
    private val workers = Executors.newFixedThreadPool(2)
    private val main = Handler(Looper.getMainLooper())

    override fun get(address: String, onResult: (text: String, from: String) -> Unit, onError: (String) -> Unit): Cancel {
        var cancelled = false
        val task = workers.submit {
            try {
                var at = address
                var hops = 0
                while (true) {
                    val connection = URL(at).openConnection() as HttpURLConnection
                    try {
                        connection.connectTimeout = 15_000
                        connection.readTimeout = 20_000
                        connection.instanceFollowRedirects = false   // followed here, so http ↔ https is allowed and the final address is known
                        connection.setRequestProperty("User-Agent", "eutube")
                        connection.setRequestProperty("Accept", "application/rss+xml, application/atom+xml, application/xml;q=0.9, text/xml;q=0.9, text/html;q=0.8, */*;q=0.5")
                        val code = connection.responseCode
                        val moved = connection.getHeaderField("Location")
                        if (code in 300..399 && moved != null && hops++ < MAX_REDIRECTS) {
                            at = Feeds.resolve(at, moved) ?: moved
                            if (!at.startsWith("http://") && !at.startsWith("https://")) throw java.io.IOException("redirect to $at")
                            continue
                        }
                        if (code !in 200..299) throw java.io.IOException("HTTP $code")
                        val bytes = ByteArrayOutputStream()
                        connection.inputStream.use { input ->
                            val buffer = ByteArray(16 * 1024)
                            while (bytes.size() < MAX_BYTES) {
                                val n = input.read(buffer, 0, minOf(buffer.size, MAX_BYTES - bytes.size()))
                                if (n < 0) break
                                bytes.write(buffer, 0, n)
                            }
                        }
                        val text = Feeds.text(bytes.toByteArray(), connection.contentType)
                        val from = at
                        main.post { if (!cancelled) onResult(text, from) }
                        return@submit
                    } finally {
                        connection.disconnect()
                    }
                }
            } catch (e: Exception) {
                val message = SmartTubeData.say(e)
                main.post { if (!cancelled) onError(message) }
            }
        }
        return Cancel { cancelled = true; task.cancel(true) }
    }
}
