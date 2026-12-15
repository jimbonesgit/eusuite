package com.eumeter.keys.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.Random
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * HOSTILE INPUT (docs/EUSAFE.md §14.3): everything eusafe reads that someone else wrote, fed random and
 * crafted input from seeds that repeat. The rules, each checked on every case:
 *
 *  - never an Error (no stack overflow, no memory exhausted) and never a hang: each case has a time bound;
 *  - a reader that refuses does so with an ordinary exception or a "no" answer, which the screens turn into
 *    a sentence; the vault's own line reader never throws at all;
 *  - nothing is ever read out of a vault that was not written into it;
 *  - what an importer accepts can be saved, and the vault is then whole.
 *
 * The desktop bridge's socket has its own fuzz (eusafe-desktop `BridgeHostileTest`).
 */
class FuzzTest {
    @get:Rule val tmp = TemporaryFolder()

    private val keys get() = VaultKeys.of(ByteArray(32) { 11 })

    /** Runs [body]; an Error or more than [ms] fails it; an ordinary exception is returned (null = it answered). */
    private fun <T> bounded(what: () -> String, ms: Long = 5_000, body: () -> T): Result<T> {
        val t0 = System.nanoTime()
        val r = try { Result.success(body()) } catch (e: Exception) { Result.failure(e) } catch (e: Throwable) {
            throw AssertionError("an Error, not a refusal (${e.javaClass.simpleName}) on: ${what().take(400)}", e)
        }
        val took = (System.nanoTime() - t0) / 1_000_000
        assertTrue("took $took ms on: ${what().take(400)}", took < ms)
        return r
    }

    private val alphabet = "EL1 0123456789abcdef+/=ABCxyz\n\r\t \u0000\uFEFF\"\\{}[]:,@.;?&%-_é✓\uD83D\uDE00"
    private fun junk(r: Random, max: Int = 200): String = buildString { repeat(r.nextInt(max)) { append(alphabet[r.nextInt(alphabet.length)]) } }

    /** [s] with a few random edits: a character changed, dropped, doubled, a piece cut, junk put in. */
    private fun mutate(r: Random, s: String): String {
        var t = s
        repeat(1 + r.nextInt(4)) {
            if (t.isEmpty()) return junk(r)
            val i = r.nextInt(t.length)
            t = when (r.nextInt(7)) {
                0 -> t.substring(0, i) + alphabet[r.nextInt(alphabet.length)] + t.substring(i + 1)
                1 -> t.substring(0, i) + t.substring(i + 1)
                2 -> t.substring(0, i) + t[i] + t.substring(i)
                3 -> t.substring(0, i)
                4 -> t.substring(i)
                5 -> t.substring(0, i) + junk(r, 30) + t.substring(i)
                else -> t.substring(0, i) + t.substring(i).reversed()
            }
        }
        return t
    }

    // ---- the vault's own line reader ---------------------------------------------------

    @Test fun theLineReaderNeverThrowsAndNeverInvents() {
        val good = (1..12).map { i ->
            Seal.seal(keys, JSONObject().put("uid", "u${i % 5}").put("dev", "d").put("seq", i).put("at", 1000 + i).put("title", "T$i").put("password", "p$i").toString().toByteArray(), Hard.Seeded(i.toLong()))
        }
        val truth = Hard.versions(VaultReader.read(keys, listOf("a" to good.joinToString("\n"))))
        assertEquals(12, truth.size)
        val n = Hard.seeds("fuzz/line reader", 4_000, 3_000) { seed ->
            val r = Hard.rng(seed)
            val files = (0..r.nextInt(3)).map { f ->
                "f$f.eulock" to (0..r.nextInt(20)).joinToString(if (r.nextBoolean()) "\n" else "\r\n") {
                    when (r.nextInt(5)) { 0 -> good[r.nextInt(good.size)]; 1 -> junk(r); 2 -> good[r.nextInt(good.size)] + good[r.nextInt(good.size)]; else -> mutate(r, good[r.nextInt(good.size)]) }
                }
            }
            val state = bounded({ files.toString() }) { VaultReader.read(keys, files) }.getOrThrow()   // it never throws
            assertTrue("a version that was never written: ${Hard.versions(state) - truth}", truth.containsAll(Hard.versions(state)))
            // every line is answered for: whole, or said. (Blank lines, and repeats of a whole line, say nothing.)
            for ((name, text) in files) {
                // (a line that is nothing but a byte-order mark is a blank line: nothing in it to lose or to say)
                val bad = text.lines().count { Seal.open(keys, it).let { o -> o !is Seal.Opened.Ok && o != Seal.Opened.NotALine } }
                if (bad > 0) assertTrue("$name has $bad lines that do not open and says nothing", state.problems.any { it.startsWith("$name:") })
            }
            for (line in files.flatMap { it.second.lines() }) { Seal.keyIdOf(line); Seal.newerFormatOf(line) }
        }
        assertTrue(n >= 3_000)
    }

    // ---- an entry of any shape -----------------------------------------------------------

    private fun anyJson(r: Random, depth: Int): Any = when (r.nextInt(if (depth > 3) 6 else 9)) {
        0 -> junk(r, 40)
        1 -> r.nextLong()
        2 -> r.nextDouble() * 1e12
        3 -> r.nextBoolean()
        4 -> JSONObject.NULL
        5 -> listOf("", "yes", "true", "12/29", "2031-02", "WIFI:S:x;;", "otpauth://totp/a?secret=GEZDGNBV", "0", "-1", "9".repeat(40))[r.nextInt(10)]
        6 -> JSONArray().also { a -> repeat(r.nextInt(5)) { a.put(anyJson(r, depth + 1)) } }
        7 -> JSONObject().also { o -> repeat(r.nextInt(5)) { o.put(listOf("name", "value", "hidden", "x", "uid")[r.nextInt(5)], anyJson(r, depth + 1)) } }
        else -> JSONArray().also { a -> repeat(r.nextInt(4)) { a.put(JSONObject().put("name", anyJson(r, 9)).put("value", anyJson(r, 9)).put("hidden", anyJson(r, 9))) } }
    }

    /**
     * An entry line that opens with the right key but was written by something else (a later eusafe, a bug,
     * another program): any JSON at all in every key. It is read or refused; whatever is read can be shown,
     * searched, judged, exported, edited and written back without a crash, and the keys this eusafe does not
     * know come through the edit.
     */
    @Test fun anEntryOfAnyShapeCanBeReadShownEditedAndExported() {
        val known = listOf("v", "kind", "deleted", "title", "user", "password", "urls", "notes", "totp", "fields", "fav", "tags", "archived")
        val kinds = Kinds.ALL.map { it.id } + listOf("made", "site", "future", "")
        var read = 0
        val n = Hard.seeds("fuzz/entry shape", 5_000, 1_500) { seed ->
            val r = Hard.rng(seed)
            val o = JSONObject().put("uid", "u${r.nextInt(3)}").put("dev", "d${r.nextInt(2)}").put("seq", r.nextInt(50)).put("at", 1 + r.nextInt(1000))
            for (k in known) when (r.nextInt(4)) {
                0 -> {}
                1 -> o.put(k, anyJson(r, 0))
                else -> o.put(k, when (k) {
                    "kind" -> kinds[r.nextInt(kinds.size)]
                    "urls", "tags" -> JSONArray(listOf("https://a.example.com", junk(r, 20)))
                    "fields" -> anyJson(r, 8)
                    "deleted", "fav", "archived" -> r.nextBoolean()
                    else -> junk(r, 30)
                })
            }
            if (r.nextBoolean()) o.put("a key from the future", anyJson(r, 0))
            if (r.nextInt(8) == 0) { o.remove(listOf("uid", "dev", "seq", "at")[r.nextInt(4)]) }
            if (r.nextInt(8) == 0) o.put(listOf("uid", "dev", "seq", "at")[r.nextInt(4)], anyJson(r, 0))
            val line = Seal.seal(keys, o.toString().toByteArray(), Hard.Seeded(seed))
            val state = bounded({ o.toString() }) { VaultReader.read(keys, listOf("x.eulock" to line)) }.getOrThrow()
            val h = state.entries.singleOrNull()
            if (h == null) { assertTrue("refused, and said: $o", state.problems.isNotEmpty()); return@seeds }
            read++
            val v = h.current
            bounded({ o.toString() }) {
                // everything a screen, the filler or an export asks of an entry
                v.title; v.user; v.password; v.notes; v.totp; v.urls; v.fields; v.tags; v.marks; v.favourite; v.archived; v.kind; v.deleted
                Kinds.groupOf(v); Kinds.rowLine(v); Kinds.matches(v, "a"); Kinds.extras(v); Kinds.expiry(v, LocalDate.of(2026, 12, 14))
                Kinds.of(v.kind)?.fields?.forEach { f -> Kinds.shown(f, Kinds.value(v, f)); Kinds.copied(f, Kinds.value(v, f)) }
                WifiQr.text(v); Totp.parse(v.totp)?.let { Totp.code(it, 1_700_000_000) }
                Matching.matches(v, "https://a.example.com/x", null); Matching.matches(v, null, "com.example.app")
                state.live; state.bin; state.binShown; state.kept; state.archived; state.made; state.logins; state.sites
                Health.report(state, 1_800_000_000_000L, 1); Health.judge(v.password)
                SiteMemory.read(v); Made.earlier(h)
                Made.onSubmit(state, "https://a.example.com", null, v.user, v.password)
                val csv = Export.csv(listOf(v)); Import.csv(csv)
                val sealed = Export.sealed(state.entries, "pass phrase".toCharArray(), 5, Hard.Seeded(seed), cost = Hard.LIGHT)
                assertNotNull(Export.openSealed(sealed, "pass phrase".toCharArray()))
                ParkedEditor.parse(ParkedEditor(v.uid, EntryDraft.of(v), 5).toJson().toString())
            }.getOrThrow()
            // an edit keeps every key it does not know, as it was
            val next = Edits.next(v, v.uid, "me", 99, 2_000, EntryDraft.of(v).copy(title = "edited"), false)
            for (k in o.keySet()) if (k !in known && k !in setOf("uid", "dev", "seq", "at")) assertEquals("the unknown key \"$k\" is carried", VaultReader.canon(v.json.opt(k)), VaultReader.canon(next.opt(k)))
            val again = VaultReader.read(keys, listOf("x.eulock" to line + "\n" + Seal.seal(keys, next.toString().toByteArray(), Hard.Seeded(seed + 1))))
            assertEquals("edited", again.entry(v.uid)!!.current.title)
        }
        assertTrue("most shapes are read ($read of $n)", read > n / 2)
        Hard.say("fuzz/entry shape", "$read of $n shapes were entries; the rest were refused and said")
    }

    // ---- the importers ---------------------------------------------------------------------

    private val csvs = listOf(
        "Title,Url,Username,Password,OTPAuth,Favorite,Archived,Tags,Notes\nMail,https://mail.example.org,me,\"p,w\"\"q\",,true,false,work,\"two\nlines\"\nOld,https://old.example.org,me,x,,false,true,,\n",
        "folder,favorite,type,name,notes,fields,reprompt,login_uri,login_username,login_password,login_totp\n,,login,Shop,,\"pin: 9\",0,https://shop.example,me,secret,JBSWY3DPEHPK3PXP\n,,note,Wifi,the code is 7,,0,,,,\n",
        "name,url,username,password,note\nsite,https://a.example.com/,u,p,\n",
        "\"url\",\"username\",\"password\",\"httpRealm\",\"formActionOrigin\",\"guid\",\"timeCreated\",\"timeLastUsed\",\"timePasswordChanged\"\n\"https://www.example.net\",\"u\",\"p\",,\"https://www.example.net\",\"{abc}\",\"1\",\"2\",\"3\"\n",
        "\uFEFFGroup,Title,Username,Password,URL,Notes,TOTP\r\nRoot,K,u,p,https://k.example,n,\r\n",
        "name,url,username,password,totp,notes,type,Network name,Security,eusafe favourite,eusafe tags,eusafe archived\nHome,,,wifipw,,,wifi,Home,WPA,yes,\"a\nb\",\n",
    )

    private fun zip(entries: List<Pair<String, ByteArray>>): ByteArray = ByteArrayOutputStream().also { b ->
        ZipOutputStream(b).use { z -> for ((n, d) in entries) { z.putNextEntry(ZipEntry(n)); z.write(d); z.closeEntry() } }
    }.toByteArray()

    private fun puxish(r: Random): String {
        fun item() = JSONObject().put("uuid", anyJson(r, 3)).put("state", listOf("active", "archived", junk(r, 5))[r.nextInt(3)]).put("categoryUuid", listOf("001", "002", "003", "005", "999", "")[r.nextInt(6)])
            .put("trashed", anyJson(r, 3))
            .put("overview", if (r.nextInt(6) == 0) anyJson(r, 0) else JSONObject().put("title", anyJson(r, 3)).put("url", anyJson(r, 3)).put("urls", anyJson(r, 0)).put("tags", anyJson(r, 0)))
            .put("details", if (r.nextInt(6) == 0) anyJson(r, 0) else JSONObject().put("loginFields", JSONArray().also { a -> repeat(r.nextInt(4)) {
                    a.put(JSONObject().put("designation", listOf("username", "password", "", junk(r, 4))[r.nextInt(4)]).put("value", anyJson(r, 3)).put("name", anyJson(r, 3)).put("fieldType", anyJson(r, 3))) } })
                .put("notesPlain", anyJson(r, 3)).put("password", anyJson(r, 3)).put("passwordHistory", anyJson(r, 0))
                .put("sections", JSONArray().also { a -> repeat(r.nextInt(3)) { a.put(JSONObject().put("title", anyJson(r, 3)).put("fields", JSONArray().also { f -> repeat(r.nextInt(4)) {
                    f.put(JSONObject().put("title", anyJson(r, 3)).put("id", anyJson(r, 3)).put("value", if (r.nextBoolean()) anyJson(r, 0) else
                        JSONObject().put(listOf("concealed", "date", "monthYear", "email", "address", "sshKey", "totp", "file", "string", "x")[r.nextInt(10)], anyJson(r, 2)))) } })) } }))
        return JSONObject().put("accounts", JSONArray().put(JSONObject().put("vaults", JSONArray().also { v -> repeat(1 + r.nextInt(2)) {
            v.put(JSONObject().put("attrs", if (r.nextInt(5) == 0) anyJson(r, 0) else JSONObject().put("uuid", "V$it").put("name", anyJson(r, 3))).put("items", JSONArray().also { a -> repeat(r.nextInt(5)) { a.put(if (r.nextInt(8) == 0) anyJson(r, 0) else item()) } })) } }))).toString()
    }

    /** What an importer took can be saved: the vault then holds it, whole, with nothing damaged. */
    private fun canBeSaved(b: Import.Batch, seed: Long) {
        var now = 1_800_000_000_000L
        val s = VaultSession(keys, "dev0000000000001", FileFolder(tmp.newFolder()), null, { now++ }, Hard.Seeded(seed)).also { it.refresh() }
        val first = s.importItems(b.items)
        assertEquals(emptyList<String>(), s.state.problems)
        val again = s.importItems(b.items)
        assertEquals("bringing the same file in again adds nothing", 0, again.added)
        assertEquals(first.added, s.state.entries.size)
    }

    @Test fun theImportersRefuseOrReadButNeverBreak() {
        var took = 0; var refused = 0
        val n = Hard.seeds("fuzz/importers", 8_000, 1_200) { seed ->
            val r = Hard.rng(seed)
            val (name, bytes) = when (r.nextInt(9)) {
                0 -> "x.csv" to ByteArray(r.nextInt(3000)).also { r.nextBytes(it) }
                1 -> "x.csv" to mutate(r, csvs[r.nextInt(csvs.size)]).toByteArray()
                2 -> "x.csv" to (0..r.nextInt(30)).joinToString(if (r.nextBoolean()) "\n" else "\r\n") { (0..r.nextInt(12)).joinToString(",") {
                    listOf("password", "username", "url", "name", "notes", "type", "\"q\"\"q\"", "\"line\nbreak\"", "\"unclosed", junk(r, 15), "wifi", "card", "yes", "", "totp", "eusafe tags")[r.nextInt(16)] } }.toByteArray()
                3 -> "x.1pux" to ByteArray(r.nextInt(3000)).also { r.nextBytes(it) }
                4 -> "x.1pux" to zip(listOf("export.data" to puxish(r).toByteArray(), "files/a" to ByteArray(3)))
                5 -> "x.zip" to zip(listOf("export.data" to mutate(r, puxish(r)).toByteArray()))
                6 -> "x.1pux" to zip(listOf(junk(r, 10).filter { !it.isSurrogate() }.ifEmpty { "n" } to junk(r).toByteArray(), "export.data" to junk(r).toByteArray()))
                7 -> "x.csv" to puxish(r).toByteArray()
                else -> "x.1pux" to zip(listOf("export.data" to r.nextInt(20_000).let { d -> ("{\"accounts\":" + "[".repeat(d) + "{\"a\":".repeat(d) + "1" + "}".repeat(d) + "]".repeat(d) + "}").toByteArray() }))     // nested past any stack
            }
            val got = bounded({ "$name: " + String(bytes.copyOf(minOf(bytes.size, 300)), Charsets.ISO_8859_1) }) { Import.read(name) { bytes.inputStream() } }
            val batch = got.getOrNull()
            if (batch == null) { refused++; assertFalse("a refusal has words", got.exceptionOrNull()!!.let { (it.message ?: it.javaClass.simpleName).isBlank() }) }
            else { took++; bounded({ name }) { canBeSaved(batch, seed) }.getOrThrow() }
            // the same bytes as a file that says it is eusafe's own sealed export
            val text = String(bytes, Charsets.UTF_8)
            bounded({ text.take(200) }) { if (Export.isSealed(text)) Export.openSealed(text, "x".toCharArray()) }
        }
        assertTrue("some are read ($took) and some refused ($refused)", took > n / 20 && refused > n / 20)
        Hard.say("fuzz/importers", "$took read and saved, $refused refused in words")
    }

    /** A small ZIP that unpacks to far more than any export: refused in words, not read until memory runs out. */
    @Test(timeout = 120_000) fun aZipThatUnpacksToGigabytesIsRefused() {
        // ~96 MB of zeros (over the 64 MB bound), about 100 KB as a ZIP
        val bomb = ByteArrayOutputStream().also { b -> ZipOutputStream(b).use { z ->
            z.putNextEntry(ZipEntry("export.data")); val block = ByteArray(1 shl 20); repeat(96) { z.write(block) }; z.closeEntry() } }.toByteArray()
        assertTrue("the ZIP itself is small (${bomb.size} bytes)", bomb.size < 1_000_000)
        val got = bounded({ "bomb" }, ms = 60_000) { Import.read("x.1pux") { bomb.inputStream() } }
        assertTrue("refused: ${got.exceptionOrNull()?.message}", got.exceptionOrNull()?.message?.contains("too large") == true)
        val big = bounded({ "big csv" }, ms = 60_000) { Import.text { java.io.SequenceInputStream(java.util.Collections.enumeration(List(70) { ByteArray(1 shl 20).inputStream() })) } }
        assertTrue(big.exceptionOrNull()?.message?.contains("too large") == true)
    }

    @Test fun aSealedExportOfAnyShapeIsRefusedOrRead() {
        val entries = VaultReader.read(keys, listOf("a" to Seal.seal(keys, JSONObject().put("uid", "u").put("dev", "d").put("seq", 1).put("at", 5).put("title", "T").put("password", "p").toString().toByteArray(), Hard.Seeded(1)))).entries
        // as written now (Argon2id, "v":2) and as written until 2026-12-15 (PBKDF2, "v":1): both are read, both are fuzzed
        val now = Export.sealed(entries, "right".toCharArray(), 5, Hard.Seeded(2), cost = Hard.LIGHT)
        val plain = PassphraseWrap.open(JSONObject(now), "right".toCharArray(), "eulock-export v1".toByteArray())!!
        val before = PassphraseWrap.sealPbkdf2(plain, "right".toCharArray(), "eulock-export v1".toByteArray(), Hard.Seeded(3), rounds = 2)
            .put("kind", Export.KIND).put("v", 1).put("created", 5).toString()
        for (good in listOf(now, before)) {
            assertEquals(1, Export.openSealed(good, "right".toCharArray())!!.items.size)
            assertEquals(null, Export.openSealed(good, "wrong".toCharArray()))
        }
        val fields = listOf("salt", "iv", "blob", "rounds", "kind", "v", "kdf", "m", "t", "p")
        // (numbers a file might name; none of them is a cost inside the bounds that would take long: those are DamagedInputTest's)
        val numbers = listOf(0, -1, 1, 2, 3, 7, 8, 63, 65, PassphraseWrap.MAX_ROUNDS + 1, PassphraseWrap.MAX_MEMORY_KIB + 1, PassphraseWrap.MAX_PASSES + 1, PassphraseWrap.MAX_LANES + 1, Int.MAX_VALUE, Int.MIN_VALUE)
        val names = listOf("argon2id", "argon2i", "argon2d", "Argon2id", "argon2id ", "pbkdf2", "scrypt", "none", "")
        var opened = 0
        val n = Hard.seeds("fuzz/sealed export", 3_000, 1_500) { seed ->
            val r = Hard.rng(seed)
            val o = JSONObject(if (r.nextInt(3) == 0) before else now)
            when (r.nextInt(9)) {
                0 -> o.put(fields[r.nextInt(fields.size)], anyJson(r, 3))
                1 -> o.put(listOf("rounds", "m", "t", "p", "v")[r.nextInt(5)], numbers[r.nextInt(numbers.size)])
                2 -> o.put("blob", mutate(r, o.getString("blob")))
                3 -> o.put("iv", mutate(r, o.getString("iv")))
                4 -> o.put("salt", mutate(r, o.getString("salt")))
                5 -> o.put("kdf", names[r.nextInt(names.size)])
                6 -> o.put("kdf", mutate(r, "argon2id"))
                // one export's stretching said by the other's fields
                7 -> if (o.has("kdf")) o.put("rounds", 2) else o.put("kdf", "argon2id").put("m", 64).put("t", 1).put("p", 1)
                else -> o.remove(fields[r.nextInt(fields.size)])
            }
            val text = if (r.nextInt(5) == 0) mutate(r, o.toString()) else o.toString()
            val got = bounded({ text }) { if (Export.isSealed(text)) Export.openSealed(text, "right".toCharArray()) else null }
            // it opens only as what was sealed: any change to what is sealed, or to how, and it does not open
            got.getOrNull()?.let { b -> opened++; assertEquals("opened, so it is the export that was made", listOf("T"), b.items.map { it.draft.title }) }
        }
        assertTrue(n >= 1_500)
        Hard.say("fuzz/sealed export", "$opened of $n still opened (a change that changed nothing sealed), each as the export that was made")
    }

    @Test fun aDevicesWrapOfAnyShapeIsRefusedOrOpensAsWhatWasWrapped() {
        val e = ByteArray(32) { (it * 3 + 1).toByte() }
        val now = PassphraseWrap.wrap(e, "right".toCharArray(), "dev1", Hard.Seeded(4), cost = Hard.LIGHT).toString()
        val before = PassphraseWrap.sealPbkdf2(e, "right".toCharArray(), "eulock-device dev1".toByteArray(), Hard.Seeded(5), rounds = 2).put("type", PassphraseWrap.TYPE_PBKDF2).toString()
        for (good in listOf(now, before)) {
            assertEquals(e.toHex(), PassphraseWrap.unwrap(JSONObject(good), "right".toCharArray(), "dev1")!!.toHex())
            assertEquals(null, PassphraseWrap.unwrap(JSONObject(good), "wrong".toCharArray(), "dev1"))
        }
        val fields = listOf("type", "salt", "iv", "blob", "rounds", "kdf", "m", "t", "p", "digits")
        val numbers = listOf(0, -1, 1, 2, 3, 7, 8, 63, 65, PassphraseWrap.MAX_ROUNDS + 1, PassphraseWrap.MAX_MEMORY_KIB + 1, PassphraseWrap.MAX_PASSES + 1, PassphraseWrap.MAX_LANES + 1, Int.MAX_VALUE, Int.MIN_VALUE)
        var opened = 0
        val n = Hard.seeds("fuzz/device wrap", 3_000, 1_500) { seed ->
            val r = Hard.rng(seed)
            var o = JSONObject(if (r.nextInt(3) == 0) before else now)
            when (r.nextInt(8)) {
                0 -> o.put(fields[r.nextInt(fields.size)], anyJson(r, 3))
                1 -> o.put(listOf("rounds", "m", "t", "p")[r.nextInt(4)], numbers[r.nextInt(numbers.size)])
                2 -> listOf("blob", "iv", "salt")[r.nextInt(3)].let { k -> o.put(k, mutate(r, o.getString(k))) }
                3 -> o.put("kdf", mutate(r, "argon2id"))
                4 -> o.put("type", listOf(PassphraseWrap.TYPE, PassphraseWrap.TYPE_PBKDF2, "android-pin", "android-keystore", mutate(r, PassphraseWrap.TYPE))[r.nextInt(5)])
                5 -> if (o.has("kdf")) o.put("rounds", 2) else o.put("kdf", "argon2id").put("m", 64).put("t", 1).put("p", 1)
                6 -> o.remove(fields[r.nextInt(fields.size)])
                // the whole record's text damaged, as a disk would: it parses to a record or to none
                else -> {
                    val rec = mutate(r, DeviceRecord("dev1", "a85b1cc58c8c556e", quick = o).toJson())
                    o = bounded({ rec }) { DeviceRecord.parse(rec) }.getOrThrow()?.quick ?: return@seeds
                }
            }
            val got = bounded({ o.toString() }) { PassphraseWrap.unwrap(o, "right".toCharArray(), "dev1") }
            assertTrue("a wrap never throws for what it holds, it answers no: ${got.exceptionOrNull()} on $o", got.isSuccess)
            got.getOrNull()?.let { opened++; assertEquals("opened, so it is what was wrapped: $o", e.toHex(), it.toHex()) }
            bounded({ o.toString() }) { PassphraseWrap.stale(o); PassphraseWrap.readable(o) }.getOrThrow()
        }
        assertTrue(n >= 1_500)
        Hard.say("fuzz/device wrap", "$opened of $n still opened, each as what was wrapped")
    }

    // ---- codes a camera reads -------------------------------------------------------------

    @Test fun oneTimeCodeLinksOfAnyShape() {
        val good = listOf(
            "otpauth://totp/ACME:me@example.com?secret=JBSWY3DPEHPK3PXP&issuer=ACME&algorithm=SHA256&digits=8&period=60",
            "otpauth://totp/x?secret=GEZDGNBVGY3TQOJQ", "otpauth://hotp/x?secret=GEZDGNBVGY3TQOJQ&counter=1",
            "otpauth-migration://offline?data=CjEKCkhlbGxvId6tvu8SGEV4YW1wbGU6YWxpY2VAZ29vZ2xlLmNvbRoHRXhhbXBsZTAC",
            "GEZD GNBV GY3T QOJQ",
        )
        var keys = 0
        val n = Hard.seeds("fuzz/one-time codes", 3_000, 3_000) { seed ->
            val r = Hard.rng(seed)
            val text = when (r.nextInt(4)) { 0 -> junk(r); 1 -> "otpauth://totp/" + junk(r); 2 -> "otpauth-migration://offline?data=" + java.util.Base64.getEncoder().encodeToString(ByteArray(r.nextInt(120)).also { r.nextBytes(it) }); else -> mutate(r, good[r.nextInt(good.size)]) }
            val res = bounded({ text }, 2_000) { OtpScan.read(text) }.getOrThrow()            // it answers, always
            val specs = when (res) { is OtpScan.Result.Key -> listOf(res.spec to res.text); is OtpScan.Result.Many -> res.keys.map { it.spec to it.text }; is OtpScan.Result.No -> { assertTrue(res.why.isNotBlank()); emptyList() } }
            for ((spec, stored) in specs) {
                keys++
                val code = bounded({ text }) { Totp.code(spec, 1_700_000_000L) }.getOrThrow()
                assertTrue("a code of ${spec.digits} digits: $code", code.length == spec.digits && code.all { it.isDigit() })
                // what goes into the entry reads back as the same key
                val back = Totp.parse(stored)
                assertTrue("stored as it reads back: $stored", back != null && back.secret.contentEquals(spec.secret) && back.digits == spec.digits && back.period == spec.period && back.algorithm == spec.algorithm)
                assertTrue(Totp.secondsLeft(spec, 1_700_000_000L) in 1..spec.period)
            }
            bounded({ text }) { Totp.parse(text)?.let { Totp.code(it, r.nextLong()) } }.getOrThrow()
        }
        assertTrue("some were keys ($keys of $n)", keys > 20)
        Hard.say("fuzz/one-time codes", "$keys keys read among $n codes")
    }

    @Test fun wifiCodesOfAnyShapeAndEveryNameComesBack() {
        val chars = "ab ;:,\\\"'WIFI:S:T:P:H:é✓\uD83D\uDE00\n\t"
        fun any(r: Random, min: Int) = buildString { repeat(min + r.nextInt(12)) { append(chars[r.nextInt(chars.length)]) } }
        var read = 0
        val n = Hard.seeds("fuzz/wifi codes", 2_000, 3_000) { seed ->
            val r = Hard.rng(seed)
            // what eusafe writes, a phone reads, and eusafe reads back: the same network
            val name = any(r, 1).trim().ifEmpty { "n" }; val pw = any(r, 0)
            val sec = WifiQr.SECURITIES[r.nextInt(WifiQr.SECURITIES.size)]; val hidden = r.nextBoolean()
            val text = WifiQr.text(name, pw, sec, hidden)
            val back = WifiQr.parse(text)
            // (a name is kept as typed except where the code itself cannot carry it: surrounding double quotes mean "text", and are not part of it)
            if (!(name.length >= 2 && name.startsWith("\"") && name.endsWith("\"")) && !(pw.length >= 2 && pw.startsWith("\"") && pw.endsWith("\""))) {
                assertTrue("reads back: $text", back != null && back.name == name && back.security == sec && back.hidden == hidden && back.password == (if (sec == WifiQr.OPEN) "" else pw))
            }
            // anything else a camera might hand over
            val hostile = when (r.nextInt(3)) { 0 -> "WIFI:" + any(r, 0); 1 -> mutate(r, text); else -> junk(r) }
            bounded({ hostile }, 2_000) { WifiQr.parse(hostile)?.let { net -> read++; assertTrue(net.name.isNotEmpty()); WifiQr.draft(net); WifiQr.text(net.name, net.password, net.security, net.hidden) } }.getOrThrow()
        }
        assertTrue(n >= 3_000 && read > 50)
    }

    // ---- what a page says a password may be -----------------------------------------------

    @Test fun passwordRulesOfAnyShapeStillGiveAPasswordTheBoxTakes() {
        val words = listOf("required", "allowed", "max-consecutive", "minlength", "maxlength", "upper", "lower", "digit", "special", "ascii-printable", "unicode",
            "[", "]", "[-().&@?'#,/\"+]", "[a]", "[!]", "[];,:]", ":", ";", ",", " ", "0", "1", "2", "8", "64", "9999999999", "-3", "é", "\u0000")
        val n = Hard.seeds("fuzz/password rules", 3_000, 4_000) { seed ->
            val r = Hard.rng(seed)
            val rules = if (r.nextInt(6) == 0) junk(r) else buildString { repeat(r.nextInt(14)) { append(words[r.nextInt(words.size)]) } }
            val site = SiteRules(listOf(null, -5, 0, 1, 3, 12, 500, Int.MAX_VALUE)[r.nextInt(8)], listOf(null, -5, 0, 1, 6, 40, 500, Int.MAX_VALUE)[r.nextInt(8)], rules.takeIf { r.nextInt(5) != 0 })
            val choice = Choice(listOf(-1, 0, 1, 8, 20, 64, 129, Int.MAX_VALUE)[r.nextInt(8)], r.nextBoolean(), r.nextBoolean(), r.nextBoolean())
            val what = { "$site with $choice" }
            val limits = bounded(what, 1_000) { Limits.of(site) }.getOrThrow()
            val recipe = bounded(what, 1_000) { Suggest.recipe(choice, limits) }.getOrThrow()
            val pw = bounded(what, 1_000) { Suggest.make(recipe, Hard.Seeded(seed)) }.getOrThrow()
            limits.note()
            assertTrue("a password of the recipe's length (${recipe.length}): \"$pw\"", pw.length == recipe.length && pw.length in 1..Limits.HARD_MAX)
            // never longer than the box takes (where the box's limit is one a password can meet)
            listOfNotNull(site.maxLength).filter { it > 0 }.minOrNull()?.let { max -> assertTrue("at most $max: \"$pw\"", pw.length <= max) }
            // only characters of the sets in the recipe
            val allowed = (if (recipe.lower) Generator.LOWER else "") + (if (recipe.upper) Generator.UPPER else "") + (if (recipe.digits) Generator.DIGITS else "") + (if (recipe.symbols) recipe.symbolSet else "")
            assertTrue("only what the recipe allows: \"$pw\" of \"$allowed\"", pw.all { it in allowed })
            assertTrue("printable, nothing a box would choke on", pw.all { it.code in 33..126 })
            // what is remembered for a site reads back as a choice that can be made again
            Suggest.make(Suggest.recipe(recipe.choice, limits), Hard.Seeded(seed + 1))
        }
        assertTrue(n >= 4_000)
    }

    // ---- a range answer of the known-breach check (it comes from outside, through another program) ----

    @Test fun aRangeAnswerOfAnyShapeIsRefusedOrReadAndNeverInvents() {
        val hex = "0123456789ABCDEF"
        var read = 0
        val n = Hard.seeds("fuzz/range", 4_000, 2_000) { seed ->
            val r = Hard.rng(seed)
            val rows = List(r.nextInt(40)) { (1..35).map { hex[r.nextInt(16)] }.joinToString("") to if (r.nextInt(3) == 0) 0L else r.nextInt(1_000_000).toLong() + 1 }
            val good = rows.joinToString(if (r.nextBoolean()) "\r\n" else "\n") { "${it.first}:${it.second}" }
            val text = when (r.nextInt(6)) { 0 -> junk(r, 400); 1 -> good; 2 -> good + junk(r, 20); 3 -> junk(r, 20) + good; else -> mutate(r, good) }
            val answer = bounded({ text }) { Breach.parseRange(text) }.getOrThrow()      // never throws: an exception here is a failure
            when (answer) {
                is Breach.Range.Refused -> assertTrue("a refusal says why", answer.why.isNotBlank())
                is Breach.Range.Rows -> {
                    read++
                    assertTrue(answer.counts.size <= answer.rows && answer.rows <= Breach.MAX_ROWS)
                    // NOTHING INVENTED: every row it gives is in the text as that row, with that count above 0
                    val lines = text.split("\n").map { it.removeSuffix("\r") }
                    for ((suffix, count) in answer.counts) {
                        assertTrue(suffix.length == 35 && suffix.all { it in hex } && count > 0)
                        assertTrue("\"$suffix:$count\" is not a line of the text", lines.any { l -> l.substringBefore(':').equals(suffix, ignoreCase = true) && l.substringAfter(':').toLongOrNull() == count })
                    }
                    // and what was read is exactly as many lines as the text has
                    assertEquals(lines.filter { it.isNotEmpty() }.size, answer.rows)
                }
            }
            // a run handed such an answer ends that prefix one way or the other, and never holds a count that was not in it
            val run = Breach.Run("j", listOf("password"), ByteArray(16), asked = true, random = r)
            val p = run.take(1).single()
            bounded({ text }) { run.answer(p, text) }.getOrThrow()
            assertTrue(run.finished)
            run.results().values.forEach { res -> assertTrue(res.count == 0L || text.contains(Breach.sha1Hex("password").substring(5), ignoreCase = true)) }
        }
        assertTrue("some were read ($read of $n)", read > n / 20)
    }

    @Test fun theWordsAsTypedOfAnyShape() {
        val p = Phrase(ByteArray(32) { 21 })
        val right = p.words().joinToString(" ")
        val id = VaultKeys.of(p).keyId
        var fixed = 0
        val n = Hard.seeds("fuzz/words", 4_000, 150) { seed ->
            val r = Hard.rng(seed)
            val typed = when (r.nextInt(4)) { 0 -> junk(r); 1 -> mutate(r, right); 2 -> right.split(" ").shuffled(r).joinToString(" "); else -> right.split(" ").toMutableList().also { it[r.nextInt(24)] = "?" }.joinToString(if (r.nextBoolean()) " " else ",\n ") }
            bounded({ typed }, 20_000) {
                PhraseReader.read(typed)
                when (val fix = PhraseRepair.repair(typed, setOf(id))) {
                    is PhraseRepair.Result.Found -> { fixed++; assertEquals("a repair is only ever the vault's own words", id, VaultKeys.of(fix.phrase).keyId) }
                    PhraseRepair.Result.NotFound -> {}
                }
                // with no vault to confirm it, nothing is ever guessed
                assertEquals(PhraseRepair.Result.NotFound, PhraseRepair.repair(typed, emptySet()))
            }.getOrThrow()
        }
        assertTrue("some slips were put right ($fixed of $n)", fixed > n / 10)
        if (n < 0) fail()
    }
}
