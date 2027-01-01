// eumail: checks of the phone translator's plain parts (layer/kotlin/EumailTranslateCore.kt, EumailZstd.kt).
// Run by translate_test.sh. Its servers are stand-ins on 127.0.0.1; it asks nothing of Mozilla or anyone else.
// The unpacker is checked against the `zstd` program's own output.
import com.fsck.k9.ui.messageview.EumailTranslateCore as Core
import com.fsck.k9.ui.messageview.EumailZstd
import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.Random
import kotlin.system.exitProcess

var passed = 0
var failed = 0
fun check(name: String, ok: Boolean, detail: String = "") {
    if (ok) { passed++; println("  ok    $name") } else { failed++; println("  FAIL  $name $detail") }
}
fun <T> throws(block: () -> T): String? = try { block(); null } catch (e: Exception) { e.message ?: e.toString() }

fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 0xFF) }

fun zstd(data: ByteArray, vararg args: String): ByteArray {
    val p = ProcessBuilder(listOf("zstd", "-q", "-c") + args).redirectErrorStream(false).start()
    val t = Thread { p.outputStream.use { it.write(data) } }
    t.start()
    val out = p.inputStream.readBytes()
    t.join(); p.waitFor()
    return out
}
fun unpack(packed: ByteArray): ByteArray {
    val out = ByteArrayOutputStream()
    EumailZstd.decompress(ByteArrayInputStream(packed), out)
    return out.toByteArray()
}

fun rec(id: String, name: String, from: String, to: String, type: String, version: String, bytes: ByteArray = id.toByteArray(), variant: String = "") =
    Core.Record(id, name, from, to, type, version, variant, "main-workspace/translations-models/$id.bin", bytes.size.toLong(), sha(bytes))

fun json(records: List<Core.Record>) = "{\"data\":[" + records.joinToString(",") { r ->
    "{\"id\":\"${r.id}\",\"name\":\"${r.name}\",\"sourceLanguage\":\"${r.sourceLanguage}\",\"targetLanguage\":\"${r.targetLanguage}\"," +
        "\"fileType\":\"${r.fileType}\",\"version\":\"${r.version}\"," + (if (r.variant.isNotEmpty()) "\"variant\":\"${r.variant}\"," else "") +
        "\"last_modified\":1791321446736,\"attachment\":{\"filename\":\"x\",\"location\":\"${r.location}\",\"size\":${r.size},\"hash\":\"${r.hash}\",\"mimetype\":\"application/octet-stream\"}}"
} + "]}"

fun main() {
    // another app's message (EumailTranslateLine.ask): "offer" never shows a translation nobody pressed for, files here or not
    check("offer: only offered, also with the files here", !askReady(AskFound(Any(), 0L), Core.ASK, false) && !askReady(AskFound(Any(), 9L), Core.ASK, false))
    check("translate: at once, but no files fetched on mobile data", askReady(AskFound(Any(), 0L), Core.AUTO, true) && askReady(AskFound(Any(), 9L), Core.AUTO, false) && !askReady(AskFound(Any(), 9L), Core.AUTO, true))
    check("no way between the languages: never by itself", !askReady(AskFound(null, 0L), Core.AUTO, false))
    val tmp = File(System.getProperty("java.io.tmpdir"), "eumail-translate-test-" + System.nanoTime()).apply { mkdirs() }
    try { run(tmp) } finally { tmp.deleteRecursively() }
    println("\n$passed passed, $failed failed")
    exitProcess(if (failed == 0) 0 else 1)
}

fun run(tmp: File) {
    // whose turn it is: a pressed translation goes before the mails that only came in (2026-12-30)
    val turns = Core.Turns<String>()
    listOf("came 1", "came 2", "came 3").forEach { turns.add(it, first = false) }
    turns.add("pressed", first = true)
    turns.first { it == "came 3" } // that mail is opened: its press joins the work already waiting
    turns.first { it == "not there" }
    check("a pressed translation goes before the mails waiting since they came, then those in their order",
        generateSequence { turns.next() }.toList() == listOf("pressed", "came 3", "came 1", "came 2"))
    turns.add("came", first = false); turns.add("pressed", first = true); turns.ahead("made room"); turns.ahead("opened")
    check("the mail on screen goes before those that came, and the one that made room for it is next; what was pressed before both",
        turns.peek() == "pressed" && generateSequence { turns.next() }.toList() == listOf("pressed", "opened", "made room", "came"))
    turns.add("a", first = false); turns.add("b", first = true); turns.add("c", first = false)
    check("one taken back waits no more, and all can be sent home", turns.remove { it == "a" } && !turns.remove { it == "a" } && turns.clear() == listOf("b", "c") && turns.next() == null)

    // ── the unpacker, against the zstd program ──
    println("unpacking (Zstandard)")
    val rnd = Random(7)
    val text = buildString { val w = listOf("der", "die", "das", "Übersetzung", "Brief", "und", "nicht", "ein", "Sprache", "Telefon", "\n", "über"); repeat(400_000) { append(w[rnd.nextInt(w.size)]).append(' ') } }.toByteArray()
    val noise = ByteArray(300_000).also { rnd.nextBytes(it) }
    val skewed = ByteArray(3_000_000) { (rnd.nextGaussian() * 9).toInt().toByte() } // like a model's weights: literals, few matches
    val runs = ByteArray(700_000) { ((it / 5000) % 7).toByte() }
    val mixed = ByteArrayOutputStream().apply { write(text, 0, 900_000); write(noise); write(runs); write(skewed, 0, 500_000); write(text, 100_000, 600_000); write(noise, 0, 1000) }.toByteArray()
    val big = ByteArrayOutputStream().apply { repeat(4) { write(mixed); write(skewed) } }.toByteArray() // ~22 MB, repeats far apart
    val cases = listOf(
        Triple("nothing", ByteArray(0), arrayOf("-3")), Triple("one byte", byteArrayOf(65), arrayOf("-3")),
        Triple("a short line", "Guten Tag, das ist ein Brief.".toByteArray(), arrayOf("-3")),
        Triple("words, level 1", text, arrayOf("-1")), Triple("words, level 3", text, arrayOf("-3")), Triple("words, level 19", text, arrayOf("-19")),
        Triple("words, no checksum", text, arrayOf("-3", "--no-check")), Triple("words, with checksum", text, arrayOf("-3", "--check")),
        Triple("noise (kept as it is)", noise, arrayOf("-3")), Triple("runs", runs, arrayOf("-5")),
        Triple("model-like numbers, level 3", skewed, arrayOf("-3")), Triple("model-like numbers, level 19", skewed, arrayOf("-19")),
        Triple("mixed, level 9", mixed, arrayOf("-9")), Triple("mixed, fast", mixed, arrayOf("--fast=3")),
        Triple("22 MB, level 3", big, arrayOf("-3")), Triple("22 MB, long window", big, arrayOf("-10", "--long=27")),
        Triple("22 MB, level 19", big, arrayOf("-19")),
    )
    for ((name, data, args) in cases) {
        val packed = zstd(data, *args)
        val problem = throws { check("$name (${data.size} → ${packed.size})", unpack(packed).contentEquals(data)) }
        if (problem != null) check(name, false, problem)
    }
    // the length not written in the frame (as when zstd reads a pipe of unknown length): the rolling window
    run {
        val p = ProcessBuilder("sh", "-c", "cat | zstd -q -c -3 --no-check").start()
        val t = Thread { p.outputStream.use { it.write(big) } }; t.start()
        val packed = p.inputStream.readBytes(); t.join(); p.waitFor()
        check("22 MB, length not in the frame", unpack(packed).contentEquals(big))
    }
    val two = zstd(text, "-3") + zstd(noise, "-3")
    check("two frames one after another", unpack(two).contentEquals(text + noise))
    val skippable = byteArrayOf(0x50, 0x2A, 0x4D, 0x18, 3, 0, 0, 0, 9, 9, 9) + zstd(text, "-3")
    check("a skippable frame first", unpack(skippable).contentEquals(text))
    val good = zstd(text, "-3", "--check")
    check("cut short: refused", throws { unpack(good.copyOf(good.size / 2)) } != null)
    check("its checksum wrong: refused", throws { unpack(good.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }) } != null)
    check("not Zstandard: refused", throws { unpack("plain words".toByteArray()) } != null)
    var survived = 0
    for (i in 0 until 300) { // damaged anywhere: an error or other bytes, never a crash of another kind or a hang
        val bad = good.copyOf().also { it[12 + rnd.nextInt(it.size - 12)] = rnd.nextInt(256).toByte() }
        try { unpack(bad); survived++ } catch (e: EumailZstd.Damaged) { survived++ } catch (e: Throwable) { println("        damaged file: $e") }
    }
    check("300 damaged files: each refused or unpacked, none crashes", survived == 300, "$survived")
    check("isZstd", EumailZstd.isZstd(good.copyOf(4)) && !EumailZstd.isZstd("word".toByteArray()))

    // ── versions, as the engine orders them ──
    println("versions")
    check("3.0a1 < 3.0", Core.compareVersions("3.0a1", "3.0") < 0)
    check("3.0a < 3.0a1", Core.compareVersions("3.0a", "3.0a1") < 0)
    check("3.0 < 3.1 < 3.10", Core.compareVersions("3.0", "3.1") < 0 && Core.compareVersions("3.1", "3.10") < 0)
    check("3 = 3.0", Core.compareVersions("3", "3.0") == 0)
    check("major 3 only: 3.0a1, 3.0, 3.9 in; 2.2, 4.0a1, 4.0 out",
        listOf("3.0a1", "3.0", "3.9").all { Core.better(3, 3, it, null) } && listOf("2.2", "4.0a1", "4.0", "1.0").none { Core.better(3, 3, it, null) })
    check("a newer one is better, an older one is not", Core.better(3, 3, "3.1", "3.0") && !Core.better(3, 3, "3.0", "3.1") && !Core.better(3, 3, "3.0", "3.0"))

    // ── choosing records ──
    println("choosing the files")
    val models = listOf(
        rec("de-en-m-30", "model.deen.intgemm.alphas.bin", "de", "en", "model", "3.0"),
        rec("de-en-m-31", "model.deen.intgemm.alphas.bin", "de", "en", "model", "3.1"),
        rec("de-en-m-40", "model.deen.intgemm.alphas.bin", "de", "en", "model", "4.0"),
        rec("de-en-m-22", "model.deen.intgemm.alphas.bin", "de", "en", "model", "2.2"),
        rec("de-en-v-31", "vocab.deen.spm", "de", "en", "vocab", "3.1"),
        rec("de-en-v-30", "vocab.deen.spm", "de", "en", "vocab", "3.0"),
        rec("de-en-l-31", "lex.50.50.deen.s2t.bin", "de", "en", "lex", "3.1"),
        rec("de-en-x-31", "model.deen.other.bin", "de", "en", "model", "3.5", variant = "base-memory"),
        rec("en-fr-m", "model.enfr.intgemm8.bin", "en", "fr", "model", "3.0"),
        rec("en-fr-v", "vocab.enfr.spm", "en", "fr", "vocab", "3.0"),
        rec("en-de-m", "model.ende.intgemm.alphas.bin", "en", "de", "model", "3.0"),
        rec("en-de-v", "vocab.ende.spm", "en", "de", "vocab", "3.0"),
        rec("ja-en-m", "model.jaen.intgemm.alphas.bin", "ja", "en", "model", "3.0"),
        rec("ja-en-s", "srcvocab.jaen.spm", "ja", "en", "srcvocab", "3.0"),
        rec("ja-en-t", "trgvocab.jaen.spm", "ja", "en", "trgvocab", "3.0"),
        rec("ja-en-old", "vocab.jaen.spm", "ja", "en", "vocab", "3.0a1"),      // left over from before the split: not the model's version
        rec("zh-en-m", "model.zhen.intgemm.alphas.bin", "zh-Hans", "en", "model", "3.0"),
        rec("zh-en-v", "vocab.zhen.spm", "zh-Hans", "en", "vocab", "3.0"),
        rec("is-en-m", "model.isen.intgemm.alphas.bin", "is", "en", "model", "3.0"), // no vocabulary: unusable
        rec("nb-en-m", "model.nben.bin", "nb", "en", "model", "2.0"), rec("nb-en-v", "vocab.nben.spm", "nb", "en", "vocab", "2.0"), // old kind only
    )
    val wasms = listOf(
        rec("w30", "bergamot-translator", "", "", "", "3.0"), rec("w40", "bergamot-translator", "", "", "", "4.0"),
        rec("w41", "bergamot-translator", "", "", "", "4.1"), rec("w50", "bergamot-translator", "", "", "", "5.0"),
        rec("other", "something-else", "", "", "", "4.9"),
    )
    val usable = Core.usable(models).map { it.id }.toSet()
    check("the newest version 3 of each file, no lex, no variant, none of another major version",
        usable == setOf("de-en-m-31", "de-en-v-31", "en-fr-m", "en-fr-v", "en-de-m", "en-de-v", "ja-en-m", "ja-en-s", "ja-en-t", "zh-en-m", "zh-en-v", "is-en-m"), usable.toString())
    check("the binary: the newest of major version 4", Core.wasm(wasms)?.id == "w41")
    val direct = Core.plan(models, wasms, "de", listOf("en-GB", "fr"))
    check("German for an English reader: one step", direct != null && direct.steps.size == 1 && direct.from == "de" && direct.to == "en" &&
        direct.records.map { it.id } == listOf("w41", "de-en-m-31", "de-en-v-31"), direct.toString())
    val pivot = Core.plan(models, wasms, "de-AT", listOf("fr-FR", "en"))
    check("German for a French reader: two steps through English", pivot != null && pivot.steps.map { it.from + ">" + it.to } == listOf("de>en", "en>fr") && pivot.to == "fr")
    check("the reader's first language the translator cannot write is passed over", Core.plan(models, wasms, "de", listOf("is", "sv", "en"))?.to == "en")
    val split = Core.plan(models, wasms, "ja", listOf("en"))
    check("a pair with two vocabularies takes both, not the one left over", split?.steps?.single()?.files?.keys == setOf("model", "srcvocab", "trgvocab"))
    check("Chinese (mainland) is the list's zh-Hans; Chinese (Taiwan) is not", Core.plan(models, wasms, "zh-CN", listOf("en"))?.from == "zh-Hans" && Core.plan(models, wasms, "zh-TW", listOf("en")) == null)
    check("a language without a usable pair: nothing", Core.plan(models, wasms, "is", listOf("en")) == null && Core.plan(models, wasms, "nb", listOf("en")) == null && Core.plan(models, wasms, "xx", listOf("en")) == null)
    check("no binary of this major version: nothing", Core.plan(models, wasms.filter { !it.version.startsWith("4") }, "de", listOf("en")) == null)
    check("never into the mail's own language", Core.plan(models, wasms, "en", listOf("en-US")) == null)

    // ── when a mail is left alone ──
    println("which mails")
    check("sure enough", Core.told(listOf("de" to 0.93f, "nl" to 0.05f)) == "de")
    check("not sure: left", Core.told(listOf("de" to 0.5f, "nl" to 0.45f)) == null && Core.told(emptyList()) == null && Core.told(listOf("und" to 0.99f)) == null)
    check("one of the person's languages: left", Core.decide("de", listOf("en-US", "de-DE"), emptyList()) == null)
    check("a language never translated: left", Core.decide("de", listOf("en"), listOf("de")) == null)
    check("another language: translated or offered", Core.decide("de", listOf("en-US", "fr"), listOf("ja")) == "de")
    check("the offer names the person's first other language", Core.firstOther("fr", listOf("fr-FR", "en-GB", "de")) == "en-GB")
    check("the three choices; offer when nothing was chosen", Core.mode(null) == Core.ASK && Core.mode("auto") == Core.AUTO && Core.mode("off") == Core.OFF && Core.mode("zzz") == Core.ASK)
    val html = "<html><head><style>p{color:red}</style><title>t</title></head><body><!-- x --><p>Guten&nbsp;Tag &amp; willkommen</p><script>var a=1</script><div>Gr&#252;&#xDF;e</div></body></html>"
    check("a mail's words: no styles, scripts, tags", Core.words(html) == "Guten Tag & willkommen Grüße", Core.words(html))
    check("too few words: no language told", Core.sample("<p>ok 12</p>") == null && Core.sample("<p>Passt gut, bis morgen!</p>") == "Passt gut, bis morgen!")
    check("letters written by name are letters", Core.sample("<p>D&eacute;j&agrave; r&eacute;gl&eacute;, merci ! Gr&uuml;&szlig;e &Uuml;ber &nbsp; K&oslash;benhavn</p>") == "Déjà réglé, merci ! Grüße Über K\u00f8benhavn", Core.sample("<p>D&eacute;j&agrave; r&eacute;gl&eacute;, merci ! Gr&uuml;&szlig;e &Uuml;ber &nbsp; K&oslash;benhavn</p>").orEmpty())
    check("the language is told from what the mail says itself, not from what it quotes", Core.sample("<div>Passt mir sehr gut, bis morgen!</div><div class=\"gmail_quote\">On Monday Ann wrote:<blockquote>Shall we meet tomorrow?</blockquote></div>") == "Passt mir sehr gut, bis morgen!")
    check("nor from the line above the quote", Core.sample("<pre class=\"k9mail\">Passt dir morgen um zehn?\n\nOn Monday Robin wrote:\n\n<blockquote class=\"gmail_quote\">Shall we meet tomorrow?</blockquote></pre>") == "Passt dir morgen um zehn?" &&
        Core.sample("<p>Danke, bis morgen</p><p>On Monday Robin wrote:</p>\n<blockquote>Shall we meet tomorrow?</blockquote>") == "Danke, bis morgen")
    check("nor from links and addresses", Core.sample("<p>Hier ist der Link, bitte sehr: https://www.example.invalid/some/english/words oder robin@hale.invalid</p>") == "Hier ist der Link, bitte sehr: oder")
    check("a forwarded mail is told by what it carries", Core.sample("<div>fyi</div><div class=\"gmail_quote\">Sehr geehrte Damen und Herren</div>") == "fyi Sehr geehrte Damen und Herren")
    val said = "Kommst du <morgen>?\n\nJa & nein"
    check("a message goes in a paragraph a line", Core.asHtml(said) == "<p>Kommst du &lt;morgen&gt;?</p><p>Ja &amp; nein</p>", Core.asHtml(said))
    check("and comes back on its lines", Core.asText(said, Core.asHtml(said)) == said && Core.asText("a\nb", "<p>x y</p>") == "x y", Core.asText(said, Core.asHtml(said)))
    check("sizes as the line says them", Core.megabytes(34_400_000) == 34L && Core.megabytes(1000) == 1L)
    check("the daily rule", Core.fresh(1000, 1000 + Core.DAY - 1) && !Core.fresh(1000, 1000 + Core.DAY) && !Core.fresh(0, 5) && !Core.fresh(2000, 1000))

    // ── the lists: what is refused ──
    println("reading a list")
    val listed = Core.parseRecords(json(models))
    check("records read back whole", listed == models)
    val odd = "{\"data\":[{\"id\":\"a\",\"name\":\"n\",\"version\":\"3.0\",\"attachment\":{\"location\":\"../../etc/passwd\",\"size\":3,\"hash\":\"${sha(byteArrayOf(1))}\"}}," +
        "{\"id\":\"b\",\"name\":\"n\",\"version\":\"3.0\",\"attachment\":{\"location\":\"https://elsewhere.example/x\",\"size\":3,\"hash\":\"${sha(byteArrayOf(1))}\"}}," +
        "{\"id\":\"c\",\"name\":\"n\",\"version\":\"3.0\",\"attachment\":{\"location\":\"ok/x.bin\",\"size\":3,\"hash\":\"zz\"}}," +
        "{\"id\":\"d\",\"name\":\"n\\u00e9 \\\"q\\\"\",\"version\":\"3.0\",\"attachment\":{\"location\":\"ok/x.bin\",\"size\":3,\"hash\":\"${sha(byteArrayOf(1)).uppercase()}\"}}," +
        "{\"id\":\"e\",\"name\":\"n\"}]}"
    val kept = Core.parseRecords(odd)
    check("a file place that leaves Mozilla's server, or a hash that is none: record left out", kept.map { it.id } == listOf("d") && kept[0].name == "né \"q\"")
    check("not a list: refused", throws { Core.parseRecords("[1,2]") } != null && throws { Core.parseRecords("<html>") } != null)

    // ── the source: stand-in servers on this machine ──
    println("the source (stand-in servers on 127.0.0.1)")
    val modelBytes = skewed.copyOf(400_000)
    val modelPacked = zstd(modelBytes, "-3")
    val vocabBytes = "▁der\t-3.1\n▁die\t-3.2\n".repeat(50).toByteArray() // not packed: used as it is
    val served = listOf(
        Core.Record("m1", "model.deen.intgemm.alphas.bin", "de", "en", "model", "3.0", "", "main-workspace/translations-models/m1.bin", modelPacked.size.toLong(), sha(modelPacked)),
        Core.Record("v1", "vocab.deen.spm", "de", "en", "vocab", "3.0", "", "main-workspace/translations-models/v1.spm", vocabBytes.size.toLong(), sha(vocabBytes)),
        Core.Record("bad", "model.xxen.bin", "xx", "en", "model", "3.0", "", "main-workspace/translations-models/bad.bin", modelPacked.size.toLong(), sha(modelPacked)),
        Core.Record("short", "model.yyen.bin", "yy", "en", "model", "3.0", "", "main-workspace/translations-models/short.bin", 999, sha(modelPacked)),
    )
    val hits = HashMap<String, Int>()
    var up = true
    val sent = ArrayList<String>()
    val server = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0)
    server.createContext("/") { x ->
        val path = x.requestURI.path
        synchronized(hits) { hits[path] = (hits[path] ?: 0) + 1; sent += x.requestHeaders.entries.joinToString(";") { it.key + "=" + it.value } }
        val body: ByteArray? = when {
            !up -> null
            path == "/lists/translations-models-v2/records" -> json(served).toByteArray()
            path == "/lists/translations-wasm-v2/records" -> json(listOf(rec("w40", "bergamot-translator", "", "", "", "4.0"))).toByteArray()
            path == "/files/main-workspace/translations-models/m1.bin" -> modelPacked
            path == "/files/main-workspace/translations-models/v1.spm" -> vocabBytes
            path == "/files/main-workspace/translations-models/bad.bin" -> modelPacked.copyOf().also { it[100] = (it[100] + 1).toByte() }
            path == "/files/main-workspace/translations-models/short.bin" -> modelPacked
            else -> null
        }
        if (body == null) { x.sendResponseHeaders(if (up) 404 else 503, -1) } else { x.sendResponseHeaders(200, body.size.toLong()); x.responseBody.use { it.write(body) } }
        x.close()
    }
    server.start()
    try {
        val at = "http://127.0.0.1:${server.address.port}"
        var clock = 1_800_000_000_000L
        val folder = File(tmp, "files"); val scratch = File(tmp, "cache")
        fun source() = Core.Source(folder, scratch, "$at/lists/", "$at/files", { clock })
        var s = source()
        check("nothing kept, nothing asked: no list", !s.hasList(Core.MODELS) && s.records(Core.MODELS, mayFetch = false) == null && hits.isEmpty())
        val first = s.records(Core.MODELS)!!
        check("the list is read from the server", first == served && hits["/lists/translations-models-v2/records"] == 1)
        s.records(Core.MODELS); s = source(); s.records(Core.MODELS)
        check("…once: asked again the same day (also after a restart), the kept copy serves", hits["/lists/translations-models-v2/records"] == 1 && s.hasList(Core.MODELS))
        clock += Core.DAY + 1
        s.records(Core.MODELS)
        check("a day later it is read again", hits["/lists/translations-models-v2/records"] == 2)
        clock += Core.DAY + 1; up = false
        val offline = s.records(Core.MODELS)
        check("the server away: the kept list serves", offline == served && hits["/lists/translations-models-v2/records"] == 3)
        s.records(Core.MODELS); clock += Core.HOUR + 1; s.records(Core.MODELS)
        check("…and the server is asked again after an hour, not before", hits["/lists/translations-models-v2/records"] == 4)
        clock += Core.DAY + 1
        val later = ArrayList<Runnable>(); val quick = Core.Source(folder, scratch, "$at/lists/", "$at/files", { clock }, { later += it })
        check("for the mail on screen a day-old list serves at once, and is read again behind it, once", quick.records(Core.MODELS) == served && quick.records(Core.MODELS) == served && hits["/lists/translations-models-v2/records"] == 4 && later.size == 1)
        later.forEach { it.run() }; check("…which is when the server is asked", hits["/lists/translations-models-v2/records"] == 5)
        clock += Core.MONTH + 1; quick.records(Core.MODELS); check("one older than a month is not used before the server was tried", hits["/lists/translations-models-v2/records"] == 6)
        check("nothing kept and the server away: an error, said", throws { source().let { Core.Source(File(tmp, "none"), scratch, "$at/lists/", "$at/files", { clock }).records(Core.WASM) } } != null)
        up = true

        val m1 = served[0]; val v1 = served[1]
        check("what would be fetched: the files not kept yet", s.toFetch(listOf(m1, v1)) == m1.size + v1.size && !s.has(m1))
        var seen = 0L
        val f = s.file(m1) { seen = it }
        check("a file is fetched, checked, kept", f.isFile && f.readBytes().contentEquals(modelPacked) && seen == m1.size && hits["/files/main-workspace/translations-models/m1.bin"] == 1)
        s.file(m1); source().file(m1)
        check("…once", hits["/files/main-workspace/translations-models/m1.bin"] == 1 && s.has(m1) && s.toFetch(listOf(m1, v1)) == v1.size)
        check("a file that is not the one listed is refused and not kept", throws { s.file(served[2]) } != null && !s.kept(served[2]).exists() && folder.list()!!.none { it.endsWith(".part") })
        check("a file longer than listed is refused and not kept", throws { s.file(served[3]) } != null && !s.kept(served[3]).exists())
        f.writeBytes(modelPacked.copyOf().also { it[5] = 0 })
        val again = s.file(m1)
        check("a kept file damaged on disk is fetched again", again.readBytes().contentEquals(modelPacked) && hits["/files/main-workspace/translations-models/m1.bin"] == 2)
        val ready = s.ready(m1)
        check("a packed file is unpacked for the translator", ready.readBytes().contentEquals(modelBytes) && ready.parentFile == scratch)
        val readyAgain = s.ready(m1)
        check("…once, and no server is asked for it", readyAgain == ready && hits["/files/main-workspace/translations-models/m1.bin"] == 2)
        ready.delete()
        check("the unpacked copy thrown away: made again from the kept file", s.ready(m1).readBytes().contentEquals(modelBytes) && hits["/files/main-workspace/translations-models/m1.bin"] == 2)
        check("a file that is not packed is used as it is", s.ready(v1).readBytes().contentEquals(vocabBytes))
        val plan = Core.plan(s.records(Core.MODELS)!!, s.records(Core.WASM)!!, "de", listOf("en"))
        check("the lists as served give a plan", plan != null && plan.records.map { it.id } == listOf("w40", "m1", "v1"))
        check("nothing of the person's goes out: no cookie, a plain client name, each request a GET of a list or a file",
            sent.all { h -> !h.lowercase().contains("cookie") && h.contains("User-agent=[eumail]") } && hits.keys.all { it.startsWith("/lists/") || it.startsWith("/files/") }, sent.firstOrNull() ?: "")
        s.clear()
        check("clearing forgets the lists and the files", !s.hasList(Core.MODELS) && !s.has(m1) && (folder.list()?.isEmpty() ?: true))
    } finally {
        server.stop(0)
    }
}
