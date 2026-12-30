package com.eumeter.eumessages.signal

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.Executors

/**
 * SIGNAL'S CODE ON ANOTHER SCREEN (Jim, 2026-12-20: "its incoherent about what screens where"). Signal links a
 * device only by its camera seeing a code, and a phone cannot see its own screen. So while a link is being made,
 * eumessages answers one page on the Wi-Fi it is on: the person types its address into any browser (a computer, a
 * tablet), the code stands there, and Signal on this phone scans it. A code that runs out is replaced there by itself.
 *
 * It answers nothing but that page: the code (a public key and the address of a waiting line: nothing of the
 * account), and how the linking stands. The address ends in four digits made for this one time; after a few wrong
 * ones, or when the linking ends, it answers nobody.
 */
object CodePage {
    class Standing(val code: String?, val linked: Boolean)

    @Volatile private var server: ServerSocket? = null
    @Volatile private var digits = ""
    @Volatile private var wrong = 0
    val running: Boolean get() = server != null

    /** Starts answering; the address to type, or null when this phone is on no network of its own (mobile data only). */
    fun start(standing: () -> Standing, host: String? = address()): String? {
        host ?: return null
        server?.let { return "$host:${it.localPort}/$digits" }
        val s = (4711..4720).firstNotNullOfOrNull { runCatching { ServerSocket(it) }.getOrNull() } ?: return null
        digits = (1000 + SecureRandom().nextInt(9000)).toString(); wrong = 0; server = s
        Thread({
            val pool = Executors.newFixedThreadPool(3)
            while (server === s) {
                val c = runCatching { s.accept() }.getOrNull() ?: break
                if (server !== s) { runCatching { c.close() }; break }        // (Java may let one more in as it closes)
                pool.execute { runCatching { c.use { answer(it, standing()) } } }
            }
            pool.shutdown()
        }, "signal-code-page").apply { isDaemon = true }.start()
        return "$host:${s.localPort}/$digits"
    }

    fun stop() { val s = server; server = null; runCatching { s?.close() } }

    private fun answer(c: Socket, now: Standing) {
        c.soTimeout = 5_000
        val line = c.getInputStream().bufferedReader(Charsets.ISO_8859_1).readLine().orEmpty().take(200)
        val path = line.split(' ').getOrElse(1) { "" }.trim('/')
        val (status, type, body) = when {
            !line.startsWith("GET ") -> Triple("405 Method Not Allowed", "text/plain", "")
            path == digits -> Triple("200 OK", "text/html; charset=utf-8", PAGE)
            path == "$digits/now" -> Triple("200 OK", "text/plain; charset=utf-8", if (now.linked) "linked" else now.code?.let { svg(it) }.orEmpty())
            else -> { if (path.isNotEmpty() && path != "favicon.ico" && ++wrong > 30) stop(); Triple("404 Not Found", "text/plain; charset=utf-8", "Look at the address on your phone again: the four digits at its end belong to it.") }
        }
        val b = body.toByteArray()
        c.getOutputStream().apply {
            write("HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: ${b.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n".toByteArray()); write(b); flush()
        }
    }

    /** This phone's address on the Wi-Fi (or cable) it is on. */
    fun address(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().asSequence().filter { it.isUp && !it.isLoopback && !it.isPointToPoint }
            .flatMap { n -> n.inetAddresses.asSequence().filter { it is Inet4Address && it.isSiteLocalAddress }.map { n.name to it.hostAddress } }
            .filter { (n, _) -> !n.startsWith("rmnet") && !n.startsWith("ccmni") && !n.startsWith("tun") }
            .sortedBy { (n, _) -> if (n.startsWith("wlan")) 0 else 1 }.firstOrNull()?.second
    }.getOrNull()

    internal fun svg(text: String): String {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0)
        val d = StringBuilder()
        for (y in 0 until m.height) for (x in 0 until m.width) if (m[x, y]) d.append("M$x ${y}h1v1h-1z")
        return """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${m.width} ${m.height}" shape-rendering="crispEdges"><rect width="100%" height="100%" fill="#fff"/><path d="$d"/></svg>"""
    }

    private val PAGE = """<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width"><title>eumessages: link with Signal</title>
<style>body{background:#0d0a08;color:#e4dacd;font:18px/1.5 system-ui,sans-serif;display:flex;flex-direction:column;align-items:center;margin:5vh 24px}h1{font-size:24px;font-weight:500}#c svg{width:min(380px,80vw);border-radius:12px;display:block}ol{max-width:30em}#c{min-height:120px;margin:12px}</style>
<h1 id="h">Scan this with Signal on your phone</h1><div id="c">Asking for a code…</div>
<ol id="l"><li>On your phone, open <b>Signal</b>.</li><li>Touch your picture at the top, then <b>Linked devices</b>, then <b>Link a new device</b>.</li><li>Point the phone at this code.</li></ol><p id="n"></p>
<script>const c=document.getElementById("c"),n=document.getElementById("n");let last="";
async function look(){try{const t=await(await fetch(location.pathname.replace(/\/$/,"")+"/now",{cache:"no-store"})).text();n.textContent="";
if(t==="linked"){document.getElementById("h").textContent="Linked. You can close this page.";c.textContent="";document.getElementById("l").remove();return}
if(t.startsWith("<svg")&&t!==last){last=t;c.innerHTML=t}else if(!t)c.textContent="Asking for a code…"}catch(e){n.textContent="The phone isn't answering just now. If Signal doesn't take this code, go back to eumessages on the phone for a moment."}
setTimeout(look,1500)}look()</script></html>"""
}
