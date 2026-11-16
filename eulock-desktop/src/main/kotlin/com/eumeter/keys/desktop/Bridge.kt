package com.eumeter.keys.desktop

import com.eumeter.keys.core.EntryDraft
import com.eumeter.keys.core.EntryHistory
import com.eumeter.keys.core.EntryVersion
import com.eumeter.keys.core.Import
import com.eumeter.keys.core.Matching
import com.eumeter.keys.core.Totp
import com.eumeter.keys.ui.LockModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * What the person chose about filling in eubrowser, in ~/.config/eulock/bridge.json (0600).
 * [clients] are the browsers they allowed, by a hash of the token each holds.
 */
data class BridgeSettings(
    val enabled: Boolean = false,
    val offerSave: Boolean = true,
    val inline: Boolean = true,
    val clients: List<Client> = emptyList(),
) {
    data class Client(val name: String, val tokenHash: String, val added: Long)

    fun toJson(): String = JSONObject().put("enabled", enabled).put("offerSave", offerSave).put("inline", inline)
        .put("clients", JSONArray(clients.map { JSONObject().put("name", it.name).put("tokenHash", it.tokenHash).put("added", it.added) }))
        .toString(2) + "\n"

    companion object {
        fun parse(text: String?): BridgeSettings = runCatching {
            val o = JSONObject(text ?: return BridgeSettings())
            val a = o.optJSONArray("clients") ?: JSONArray()
            BridgeSettings(o.optBoolean("enabled"), o.optBoolean("offerSave", true), o.optBoolean("inline", true),
                List(a.length()) { a.getJSONObject(it).let { c -> Client(c.getString("name"), c.getString("tokenHash"), c.optLong("added")) } })
        }.getOrDefault(BridgeSettings())
    }
}

/**
 * eulock's door for eubrowser on this computer (the 1Password model: the
 * browser asks, the unlocked app answers). A Unix socket in the person's
 * runtime folder (0700), one JSON request and one JSON answer per connection.
 *
 * What it will and won't do:
 *  - nothing at all unless the person switched it on (Settings);
 *  - nothing for a browser the person hasn't allowed (pairing, in eulock);
 *  - nothing while eulock is locked except bring eulock forward to unlock;
 *  - a password only for an entry saved for the asking site — another
 *    entry only when the browser says the person chose it knowingly
 *    ("elsewhere", after eubrowser's own warning);
 *  - never a list of the whole vault: searches return names, not secrets.
 *
 * On Linux any program running as you could talk to it while eulock is
 * unlocked, just as it could read your keystrokes (docs/EULOCK.md §2).
 */
class Bridge(
    private val model: LockModel,
    private val configDir: File,
    val socketPath: Path,
    private val raise: () -> Unit,
) {
    private val file get() = File(configDir, "bridge.json")
    @Volatile var settings: BridgeSettings = BridgeSettings.parse(file.takeIf { it.isFile }?.readText()); private set
    private var server: ServerSocketChannel? = null
    private val random = SecureRandom()

    fun update(f: (BridgeSettings) -> BridgeSettings) {
        val next = f(settings)
        configDir.mkdirs()
        val tmp = File(configDir, ".bridge.json.tmp")
        tmp.writeText(next.toJson())
        runCatching { Files.setPosixFilePermissions(tmp.toPath(), PosixFilePermissions.fromString("rw-------")) }
        Files.move(tmp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
        settings = next
    }

    /** Listen (always: "show" must reach a hidden eulock); every other request needs [BridgeSettings.enabled]. */
    @Synchronized fun start() {
        if (server != null) return
        val dir = socketPath.parent.toFile()
        dir.mkdirs()
        runCatching { Files.setPosixFilePermissions(dir.toPath(), PosixFilePermissions.fromString("rwx------")) }
        Files.deleteIfExists(socketPath)
        val s = ServerSocketChannel.open(StandardProtocolFamily.UNIX).bind(UnixDomainSocketAddress.of(socketPath))
        runCatching { Files.setPosixFilePermissions(socketPath, PosixFilePermissions.fromString("rw-------")) }
        server = s
        Thread({
            while (s.isOpen) {
                val c = runCatching { s.accept() }.getOrNull() ?: break
                Thread({ serve(c) }, "eulock-bridge-client").apply { isDaemon = true }.start()
            }
        }, "eulock-bridge").apply { isDaemon = true }.start()
    }

    @Synchronized fun stop() {
        server?.close(); server = null
        runCatching { Files.deleteIfExists(socketPath) }
    }

    private fun serve(c: SocketChannel) = c.use {
        val request = readLine(c) ?: return
        val answer = try { handle(JSONObject(request)) } catch (e: Exception) { err("bad request") }
        val bytes = (answer.toString() + "\n").toByteArray(Charsets.UTF_8)
        val buf = ByteBuffer.wrap(bytes)
        while (buf.hasRemaining()) c.write(buf)
    }

    private fun readLine(c: SocketChannel): String? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteBuffer.allocate(4096)
        while (out.size() < MAX_REQUEST) {
            buf.clear()
            val n = c.read(buf)
            if (n < 0) break
            for (i in 0 until n) {
                val b = buf.get(i)
                if (b == '\n'.code.toByte()) return out.toString(Charsets.UTF_8)
                out.write(b.toInt())
            }
        }
        return out.takeIf { it.size() > 0 }?.toString(Charsets.UTF_8)
    }

    // ---- the requests ---------------------------------------------------------

    fun handle(req: JSONObject): JSONObject {
        val op = req.optString("op")
        if (op == "show") { raise(); return ok() }
        val s = settings
        if (op == "status") return ok().put("enabled", s.enabled).put("locked", model.openState() == null)
            .put("paired", s.enabled && known(req)).put("offerSave", s.offerSave).put("inline", s.inline)
        if (!s.enabled) return err("off")
        if (op == "pair") return pair(req)
        if (!known(req)) return err("not-allowed")
        val url = req.optString("url")
        val host = Import.hostOf(url)
        return when (op) {
            "logins" -> {
                val state = model.openState() ?: return locked("eubrowser asks to fill a login for ${host ?: "a page"}. Unlock to continue.")
                ok().put("host", host).put("items", rows(Matching.split(state, url, null).first, true))
            }
            "search" -> {
                val state = model.openState() ?: return locked("eubrowser asks for a login. Unlock to continue.")
                val q = req.optString("query").trim().lowercase()
                val found = state.live.filter { it.current.kind == EntryVersion.KIND_LOGIN }
                    .filter { q.isEmpty() || it.current.title.lowercase().contains(q) || it.current.user.lowercase().contains(q) ||
                        it.current.urls.any { u -> u.lowercase().contains(q) } }
                    .take(25)
                ok().put("items", JSONArray(found.map { row(it).put("matches", Matching.matches(it.current, url, null)) }))
            }
            "secret" -> secret(req, url, host)
            "check" -> {
                val state = model.openState() ?: return locked(null)
                val same = state.live.firstOrNull { Matching.matches(it.current, url, null) && it.current.user == req.optString("user") }
                when {
                    same == null -> ok().put("new", true)
                    same.current.password == req.optString("password") -> ok().put("known", true)
                    else -> ok().put("update", same.current.title)
                }
            }
            "save" -> save(req, url, host)
            else -> err("unknown")
        }
    }

    private fun pair(req: JSONObject): JSONObject {
        if (known(req)) return ok()
        val name = req.optString("name", "A browser").take(60)
        val answer = CompletableDeferred<Boolean>()
        model.pairAsk = LockModel.PairAsk(name, answer)
        raise()
        val yes = runBlocking { withTimeoutOrNull(120_000) { answer.await() } } == true
        if (model.pairAsk?.answer === answer) model.pairAsk = null
        if (!yes) return err("declined")
        val token = ByteArray(32).also { random.nextBytes(it) }.joinToString("") { "%02x".format(it) }
        update { it.copy(clients = it.clients + BridgeSettings.Client(name, hash(token), System.currentTimeMillis())) }
        return ok().put("token", token)
    }

    private fun secret(req: JSONObject, url: String, host: String?): JSONObject {
        val state = model.openState() ?: return locked("eubrowser asks to fill a login. Unlock to continue.")
        val h = state.entry(req.optString("id"))?.takeIf { !it.deleted && it.current.kind == EntryVersion.KIND_LOGIN }
            ?: return err("no-such-login")
        val e = h.current
        val matches = Matching.matches(e, url, null)
        if (!matches && !req.optBoolean("elsewhere")) return err("not-for-this-site")
        if (!matches && req.optBoolean("remember") && host != null) {
            runBlocking { model.saveNow(e.uid, EntryDraft.of(e).copy(urls = e.urls + "https://$host")) }
        }
        val code = Totp.parse(e.totp)?.let { Totp.code(it, System.currentTimeMillis() / 1000) }.orEmpty()
        return ok().put("user", e.user).put("password", e.password).put("totp", code)
    }

    private fun save(req: JSONObject, url: String, host: String?): JSONObject {
        if (host == null) return err("no-site")
        val user = req.optString("user"); val password = req.optString("password")
        if (password.isEmpty()) return err("no-password")
        val title = req.optString("title").trim().ifBlank { host }
        fun doSave(): String {
            val state = model.openState() ?: return "locked"
            val same = state.live.firstOrNull { Matching.matches(it.current, url, null) && it.current.user == user }
            if (same != null && same.current.password == password) return "known"
            val draft = same?.let { EntryDraft.of(it.current).copy(password = password) }
                ?: EntryDraft(title = title, user = user, password = password, urls = listOf("https://$host"))
            runBlocking { model.saveNow(same?.uid, draft) }
            return if (same != null) "updated" else "added"
        }
        if (model.openState() == null) {
            model.onNextOpen { doSave() }
            locked("Unlock eulock to save your login for $host.")
            return ok().put("queued", true)
        }
        return ok().put("saved", doSave())
    }

    private fun rows(list: List<EntryHistory>, matches: Boolean) = JSONArray(list.map { row(it).put("matches", matches) })

    private fun row(h: EntryHistory) = JSONObject().put("id", h.uid).put("title", h.current.title.ifBlank { "(untitled)" })
        .put("user", h.current.user).put("totp", h.current.totp.isNotBlank())

    private fun locked(why: String?): JSONObject {
        if (why != null) { model.attention = why; raise() }
        return ok().put("locked", true)
    }

    private fun known(req: JSONObject): Boolean {
        val token = req.optString("token").takeIf { it.isNotEmpty() } ?: return false
        val h = hash(token).toByteArray()
        return settings.clients.any { MessageDigest.isEqual(it.tokenHash.toByteArray(), h) }
    }

    private fun hash(token: String) = MessageDigest.getInstance("SHA-256").digest(token.toByteArray()).joinToString("") { "%02x".format(it) }
    private fun ok() = JSONObject().put("ok", true)
    private fun err(what: String) = JSONObject().put("ok", false).put("error", what)

    companion object {
        const val MAX_REQUEST = 64 * 1024

        /** $XDG_RUNTIME_DIR/eulock/agent.sock, else ~/.cache/eulock/agent.sock — eubrowser uses the same rule. */
        fun defaultSocket(): Path {
            val runtime = System.getenv("XDG_RUNTIME_DIR")?.takeIf { it.isNotBlank() }
            val base = runtime?.let { File(it) } ?: File(System.getProperty("user.home"), ".cache")
            return File(base, "eulock/agent.sock").toPath()
        }

        /** Ask a running eulock to come forward; true if one answered. */
        fun showRunning(path: Path = defaultSocket()): Boolean = runCatching {
            if (!Files.exists(path)) return false
            SocketChannel.open(UnixDomainSocketAddress.of(path)).use { c ->
                c.write(ByteBuffer.wrap("{\"op\":\"show\"}\n".toByteArray()))
                val b = ByteBuffer.allocate(256); c.read(b) > 0
            }
        }.getOrDefault(false)
    }
}
