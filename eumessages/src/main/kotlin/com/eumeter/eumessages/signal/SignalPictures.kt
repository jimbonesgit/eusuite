package com.eumeter.eumessages.signal

import android.content.Context
import com.eumeter.eumessages.Parsed
import com.eumeter.eumessages.R
import com.eumeter.eumessages.SIGNAL
import com.eumeter.eumessages.Store
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URL
import java.net.URLEncoder
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.util.concurrent.Executors
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory

/**
 * THE PICTURES IN A LINKED SIGNAL'S MESSAGES (Jim, 2026-11-17: "would be
 * nice if WhatsApp images could show, signal too"). The message carries only
 * where its picture lies, sealed, and the key to it; it is fetched from
 * Signal's own server, checked, opened and kept beside the other pictures.
 * The server proves itself with Signal's own certificate (res/raw/signal_ca,
 * the one in its published apps) and is told nothing of who asks.
 */
internal object SignalPictures {
    private const val MOST = 40L shl 20
    private val io = Executors.newSingleThreadExecutor { Thread(it, "signal-pictures").apply { isDaemon = true } }

    /** What the conversation says of a picture until it is here (and if it never comes). */
    const val WAITING = "[picture]"
    fun isPicture(a: SignalProtos.Attachment): Boolean =
        a.contentType?.startsWith("image/") == true && a.key?.size == 64 && a.digest != null && a.size in 1..MOST && (a.cdnKey != null || a.cdnId != 0L)

    /** Fetches [a] and lands [p] again with it: the same message, now with its picture (Store.ingest). */
    fun fetch(context: Context, store: Store, p: Parsed, a: SignalProtos.Attachment) = io.execute {
        val name = "signal-" + a.digest!!.take(12).joinToString("") { "%02x".format(it) } + ".jpg"
        val file = File(store.mediaDir, name)
        for (wait in longArrayOf(0, 5_000, 30_000)) {
            if (wait > 0) Thread.sleep(wait)
            val ok = file.length() > 0 || runCatching {
                val open = open(download(context, a), a.key!!, a.digest, a.size.toInt())
                val tmp = File(store.mediaDir, "$name.tmp"); tmp.writeBytes(open); tmp.renameTo(file)
            }.getOrDefault(false)
            if (ok) { store.ingest(SIGNAL, p.copy(messages = p.messages.map { it.copy(media = name) })); return@execute }
        }
    }

    private fun download(context: Context, a: SignalProtos.Attachment): ByteArray {
        val host = if (a.cdnNumber == 0) "cdn.signal.org" else "cdn${a.cdnNumber}.signal.org"
        val what = a.cdnKey?.let { URLEncoder.encode(it, "UTF-8") } ?: java.lang.Long.toUnsignedString(a.cdnId)
        return get(context, "https://$host/attachments/$what", MOST + (1 shl 20))
    }

    /** What lies at [url] on one of Signal's own servers, and nowhere else; a [SignalWords.Refused] when it says no. */
    fun get(context: Context, url: String, most: Long, headers: Map<String, String> = emptyMap()): ByteArray {
        val c = URL(url).openConnection() as HttpsURLConnection
        for ((k, v) in headers) c.setRequestProperty(k, v)
        c.sslSocketFactory = trusting(context).socketFactory
        c.connectTimeout = 20_000; c.readTimeout = 30_000; c.instanceFollowRedirects = false
        try {
            if (c.responseCode != 200) throw SignalWords.Refused(c.responseCode)
            val out = ByteArrayOutputStream()
            c.inputStream.use { s ->
                val b = ByteArray(1 shl 16)
                while (true) { val n = s.read(b); if (n < 0) break; out.write(b, 0, n); check(out.size() <= most) { "too big" } }
            }
            return out.toByteArray()
        } finally { c.disconnect() }
    }

    @Volatile private var trust: SSLContext? = null
    private fun trusting(context: Context): SSLContext = trust ?: run {
        val ca = context.resources.openRawResource(R.raw.signal_ca).use { CertificateFactory.getInstance("X.509").generateCertificate(it) }
        val keys = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null); setCertificateEntry("signal", ca) }
        val tm = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(keys) }
        SSLContext.getInstance("TLS").apply { init(null, tm.trustManagers, null) }.also { trust = it }
    }

    /**
     * Opens a sealed file: 16 bytes of IV, the file under AES-CBC, 32 bytes of MAC. [key] = 32 bytes for the
     * cipher, 32 for the MAC; [digest] = of the whole. Nothing is opened before both agree. [size] = the file's
     * own, without the padding that hides it.
     */
    fun open(sealed: ByteArray, key: ByteArray, digest: ByteArray, size: Int): ByteArray {
        require(sealed.size >= 64 && key.size == 64) { "too short" }
        require(MessageDigest.isEqual(MessageDigest.getInstance("SHA-256").digest(sealed), digest)) { "not the file that was sent" }
        val end = sealed.size - 32
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, 32, 32, "HmacSHA256")); update(sealed, 0, end) }.doFinal()
        require(MessageDigest.isEqual(mac, sealed.copyOfRange(end, sealed.size))) { "damaged" }
        val plain = Cipher.getInstance("AES/CBC/PKCS5Padding").apply { init(Cipher.DECRYPT_MODE, SecretKeySpec(key, 0, 32, "AES"), IvParameterSpec(sealed, 0, 16)) }
            .doFinal(sealed, 16, end - 16)
        require(size <= plain.size) { "shorter than it says" }
        return plain.copyOf(size)
    }
}
