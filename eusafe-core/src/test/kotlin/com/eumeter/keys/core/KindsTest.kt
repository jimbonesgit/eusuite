package com.eumeter.keys.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.SecureRandom
import java.time.LocalDate

/**
 * The kinds of entry (2026-12-14) and how entries are organised: every kind
 * of the table through a sealed vault and back, an eusafe from before the
 * kinds keeping all of it through an edit, the marks (favourite, tags,
 * archived) across two devices, the export and the import of each kind, what
 * is offered at a login box, and what search may and may not find.
 */
class KindsTest {
    @get:Rule val tmp = TemporaryFolder()
    private var now = 1_800_000_000_000L

    private fun session(phrase: Phrase, device: String, sync: File?, local: File = tmp.newFolder()) =
        VaultSession(VaultKeys.of(phrase), device, FileFolder(local), sync?.let { FileFolder(File(it, "eulock")) }, { now++ }).also { it.refresh() }

    companion object {
        /** An entry of [k] with something in every one of its fields. */
        fun full(k: Kinds.Kind): EntryDraft {
            var d = EntryDraft(kind = k.id, title = "My ${k.one}")
            for (f in k.fields) d = Kinds.with(d, k, f, when (f.input) {
                Kinds.Input.CHOICE -> f.options.first()
                Kinds.Input.YESNO -> "yes"
                Kinds.Input.MONTH -> "04/31"
                Kinds.Input.DATE -> "2031-04-30"
                Kinds.Input.GROUPED -> "4111111111111111"
                Kinds.Input.LINES -> "${k.id} ${f.name}\nsecond line"
                else -> if (f.slot == Kinds.Slot.TOTP) "GEZDGNBVGY3TQOJQ" else if (f.slot == Kinds.Slot.URLS) "https://${k.id}.example.org" else "${k.id} ${f.name} ✓"
            })
            return d.normalized()
        }
    }

    @Test fun theTableIsWhatItSaysItIs() {
        assertEquals(listOf("login", "wifi", "card", "bank", "identity", "document", "server", "licence", "membership", "password", "note"), Kinds.ALL.map { it.id })
        for (k in Kinds.ALL) {
            assertEquals("${k.id}: a field name twice", k.fields.size, k.fields.map { it.name }.distinct().size)
            // a stored field's name must not be one the CSV reader takes for a fixed column, or its value would move on the way back
            for (f in k.fields.filter { it.slot == Kinds.Slot.FIELD })
                assertFalse("${k.id}/${f.name}", f.name.lowercase() in setOf("title", "name", "url", "website", "username", "user", "password", "totp", "otp", "notes", "note", "type", "archived", "tags"))
            k.nameFrom?.let { assertNotNull(k.field(it)) }
            k.rowFields.forEach { assertNotNull("${k.id}/$it", k.field(it)) }
            assertTrue(k.fields.filter { it.input == Kinds.Input.CHOICE }.all { it.options.isNotEmpty() })
        }
        // what must be hidden is
        fun hidden(kind: String, name: String) = Kinds.of(kind)!!.field(name)!!.hidden
        assertTrue(hidden("card", "Card number") && hidden("card", "Security code") && hidden("card", "PIN") && hidden("bank", "PIN"))
        assertTrue(hidden("server", "Private key") && hidden("licence", "Licence key") && hidden("membership", "PIN") && hidden("wifi", "Password") && hidden("password", "Password"))
        assertFalse(hidden("card", "Cardholder") || hidden("identity", "Email") || hidden("wifi", "Network name"))
    }

    @Test fun everyKindGoesThroughASealedVaultAndComesBackWhole() {
        val p = Phrase.generate()
        val sync = tmp.newFolder("sync")
        val a = session(p, "aaaa000000000001", sync)
        val ids = Kinds.ALL.associate { k -> k.id to a.save(null, full(k)) }
        // nothing of it is readable in the files
        val files = File(sync, "eulock/vault").listFiles()!!.joinToString("\n") { it.readText() }
        assertFalse(files.contains("4111111111111111") || files.contains("Card number") || files.contains("Network name"))

        // another device, from the folder alone
        val b = session(p, "bbbb000000000002", sync)
        for (k in Kinds.ALL) {
            val v = b.state.entry(ids.getValue(k.id))!!.current
            assertEquals(k.id, v.kind)
            assertEquals(full(k), EntryDraft.of(v))
            for (f in k.fields) {
                assertTrue("${k.id}/${f.name} is empty", Kinds.value(v, f).isNotEmpty())
                if (f.slot == Kinds.Slot.FIELD) assertEquals("${k.id}/${f.name} hidden", f.hidden, v.fields.first { it.name == f.name }.hidden)
            }
            assertTrue(Kinds.extras(v).isEmpty())
        }
        assertEquals(Kinds.ALL.size, b.state.kept.size)
    }

    @Test fun aNameLeftEmptyIsTakenFromTheKindsNamingField() {
        val wifi = Kinds.of(Kinds.WIFI)!!
        val d = Kinds.finished(Kinds.with(EntryDraft(kind = Kinds.WIFI), wifi, wifi.field(Kinds.WIFI_NETWORK)!!, "Attic 5G"))
        assertEquals("Attic 5G", d.title)
        assertEquals("a typed name stays", "Home", Kinds.finished(d.copy(title = "Home")).title)
        // emptying a field takes it out of the line; filling one puts it in the table's order
        val card = Kinds.of(Kinds.CARD)!!
        var c = EntryDraft(kind = Kinds.CARD, fields = listOf(EntryVersion.Field("Mine", "x", false)))
        c = Kinds.with(c, card, card.field("Issuer")!!, "Bank"); c = Kinds.with(c, card, card.field("Cardholder")!!, "A B"); c = Kinds.with(c, card, card.field("PIN")!!, "1234")
        assertEquals(listOf("Cardholder", "PIN", "Issuer", "Mine"), c.fields.map { it.name })
        assertTrue(c.fields.first { it.name == "PIN" }.hidden)
        assertEquals(listOf("Cardholder", "Issuer", "Mine"), Kinds.with(c, card, card.field("PIN")!!, "").fields.map { it.name })
    }

    /**
     * AN EUSAFE FROM BEFORE THE KINDS, simulated to the letter: it knows
     * "login" and "note", reads the fixed slots and the fields array, and
     * writes the next version the way its Edits.next did (the previous
     * version's JSON, with the keys it knows put over it).
     */
    private object OldEusafe {
        fun edit(previous: EntryVersion, device: String, seq: Long, at: Long, change: (EntryDraft) -> EntryDraft, deleted: Boolean = false): JSONObject {
            val draft = change(EntryDraft(previous.kind, previous.title, previous.user, previous.password, previous.urls, previous.notes, previous.totp, previous.fields)).normalized()
            val o = JSONObject(previous.json.toString())
            o.put("v", 1); o.put("uid", previous.uid); o.put("dev", device); o.put("seq", seq); o.put("at", maxOf(at, previous.at + 1)); o.put("deleted", deleted)
            o.put("kind", draft.kind); o.put("title", draft.title); o.put("user", draft.user); o.put("password", draft.password)
            o.put("urls", JSONArray(draft.urls)); o.put("notes", draft.notes); o.put("totp", draft.totp)
            o.put("fields", JSONArray(draft.fields.map { JSONObject().put("name", it.name).put("value", it.value).put("hidden", it.hidden) }))
            return o
        }
    }

    @Test fun anOlderEusafeKeepsEveryFieldKindAndMarkThroughItsEdits() {
        val p = Phrase.generate()
        val sync = tmp.newFolder("sync")
        val new = session(p, "new0000000000001", sync)
        val ids = Kinds.ALL.associate { k -> k.id to new.save(null, full(k)) }
        ids.values.forEach { id -> new.mark(id) { Marks(favourite = true, tags = listOf("home", "paper"), archived = false) } }
        new.mark(ids.getValue("membership")) { it.copy(archived = true) }

        // the old eusafe on another device: reads the folder, renames each entry, adds a field of its own, writes its own file
        val keys = VaultKeys.of(p)
        val vaultDir = File(sync, "eulock/vault")
        val seen = VaultReader.read(keys, vaultDir.listFiles()!!.map { it.name to it.readText() })
        var seq = 0L
        val lines = seen.live.map { h ->
            val json = OldEusafe.edit(h.current, "old0000000000002", ++seq, now++, { it.copy(title = it.title + " (edited)", fields = it.fields + EntryVersion.Field("Added by old", "x", false)) })
            Seal.seal(keys, json.toString().toByteArray(), SecureRandom())
        }
        File(vaultDir, "old0000000000002.eulock").writeText(lines.joinToString("\n", postfix = "\n"))

        new.refresh()
        for (k in Kinds.ALL) {
            val v = new.state.entry(ids.getValue(k.id))!!.current
            assertEquals("old0000000000002", v.dev)
            assertEquals("the kind is kept", k.id, v.kind)
            assertEquals("My ${k.one} (edited)", v.title)
            for (f in k.fields) assertEquals("${k.id}/${f.name}", Kinds.value(full(k), f), Kinds.value(v, f))
            assertEquals(listOf("Added by old"), Kinds.extras(v).map { it.name })
            assertTrue("favourite kept", v.favourite)
            assertEquals(listOf("home", "paper"), v.tags)
            assertEquals(k.id == "membership", v.archived)
        }
    }

    @Test fun aKindFromANewerEusafeSurvivesThisOnesEdit() {
        val p = Phrase.generate()
        val keys = VaultKeys.of(p)
        // written by an eusafe that knows a kind and keys this one does not
        val future = JSONObject().put("v", 1).put("uid", "future-entry-0001").put("dev", "zzzz000000000009").put("seq", 1).put("at", now++)
            .put("kind", "passkey").put("title", "A passkey").put("deleted", false)
            .put("fields", JSONArray().put(JSONObject().put("name", "Credential", ).put("value", "abc").put("hidden", true)))
            .put("rp", JSONObject().put("id", "example.org")).put("counter", 7)
        val local = tmp.newFolder("future")
        File(local, "vault").mkdirs()
        File(local, "vault/zzzz000000000009.eulock").writeText(Seal.seal(keys, future.toString().toByteArray(), SecureRandom()) + "\n")
        val t = VaultSession(keys, "aaaa000000000001", FileFolder(local), null, { now++ }).also { it.refresh() }
        val h = t.state.entry("future-entry-0001")!!
        assertEquals(Kinds.OTHER, Kinds.groupOf(h.current))
        assertTrue("never a login", t.state.logins.isEmpty())
        t.save(h.uid, EntryDraft.of(h.current).copy(title = "Renamed here"))
        t.mark(h.uid) { it.copy(favourite = true) }
        val v = t.state.entry(h.uid)!!.current
        assertEquals("passkey", v.kind); assertEquals("Renamed here", v.title); assertTrue(v.favourite)
        assertEquals("example.org", v.json.getJSONObject("rp").getString("id")); assertEquals(7, v.json.getInt("counter"))
        assertEquals("abc", v.field("Credential"))
    }

    // ---- favourite, tags, archive ---------------------------------------------------

    @Test fun marksAreVersionsAndLeaveTheContentAlone() {
        val s = session(Phrase.generate(), "aaaa000000000001", null)
        val id = s.save(null, full(Kinds.of("card")!!))
        s.mark(id) { it.copy(favourite = true, tags = listOf(" travel ", "travel", "", "work")) }
        val v = s.state.entry(id)!!
        assertEquals(2, v.versions.size)
        assertEquals(Marks(true, listOf("travel", "work"), false), v.current.marks)
        assertEquals(full(Kinds.of("card")!!), EntryDraft.of(v.current))
        s.mark(id) { it }                                         // nothing changed: nothing written
        assertEquals(2, s.state.entry(id)!!.versions.size)
        // an edit carries them; an older version made current again keeps today's marks
        s.save(id, EntryDraft.of(v.current).copy(title = "Renamed"))
        assertTrue(s.state.entry(id)!!.current.favourite)
        s.restore(v.versions.first())
        assertEquals(Marks(true, listOf("travel", "work"), false), s.state.entry(id)!!.current.marks)
        // a deleted entry takes no mark
        s.delete(id); val n = s.state.versionCount
        s.mark(id) { it.copy(archived = true) }
        assertEquals(n, s.state.versionCount)
    }

    @Test fun archivedIsOutOfTheListsAndComesBackAndIsNotDeleted() {
        val s = session(Phrase.generate(), "aaaa000000000001", null)
        val login = s.save(null, EntryDraft(title = "Shop", user = "me", password = "pw-for-the-shop", urls = listOf("https://shop.example.com")))
        val wifi = s.save(null, full(Kinds.of("wifi")!!))
        s.mark(login) { it.copy(archived = true) }
        assertEquals(listOf(wifi), s.state.kept.map { it.uid })
        assertEquals(listOf(login), s.state.archived.map { it.uid })
        assertTrue(s.state.bin.isEmpty())
        assertTrue("never offered at a login box", Matching.split(s.state, "https://shop.example.com/login", null).let { it.first.isEmpty() && it.second.isEmpty() })
        assertEquals(Made.Submit.New, Made.onSubmit(s.state, "https://shop.example.com/login", null, "me", "pw-for-the-shop"))
        assertEquals("nor judged", 1, Health.report(s.state, now).checked)
        s.mark(login) { it.copy(archived = false) }
        assertEquals(setOf(login, wifi), s.state.kept.map { it.uid }.toSet())
        assertEquals(1, Matching.split(s.state, "https://shop.example.com/login", null).first.size)
    }

    @Test fun onlyLoginsAreEverOfferedAtALoginBox() {
        val s = session(Phrase.generate(), "aaaa000000000001", null)
        // every kind, each with the site's address forced onto it (as an older eusafe's editor could)
        for (k in Kinds.ALL) s.save(null, full(k).copy(urls = listOf("https://bank.example.com")))
        Made.hold(s, "https://bank.example.com/new", null, "made-for-the-bank-1")
        SiteMemory.remember(s, "https://bank.example.com/new", null, Choice(18))
        val (here, others) = Matching.split(s.state, "https://bank.example.com/login", null)
        assertEquals(listOf("login"), here.map { it.current.kind })
        assertTrue(others.isEmpty())
        assertEquals(listOf("login"), s.state.logins.map { it.current.kind })
        // and none of them is a row among what is kept or what is deleted
        assertFalse(s.state.kept.any { it.current.kind == EntryVersion.KIND_SITE || it.current.kind == EntryVersion.KIND_MADE })
        assertEquals(1, s.state.sites.size)
        s.delete(s.state.sites.single().uid)
        assertTrue("a forgotten site is not shown in Deleted", s.state.binShown.isEmpty())
        assertEquals(1, s.state.bin.size)
        assertNull(SiteMemory.choice(s.state, "https://bank.example.com/new", null))
        // set again there, it is the same entry
        SiteMemory.remember(s, "https://bank.example.com/new", null, Choice(22))
        assertEquals(22, SiteMemory.choice(s.state, "https://bank.example.com/x", null)!!.length)
        assertEquals(1, s.state.entries.count { it.current.kind == EntryVersion.KIND_SITE })
    }

    @Test fun marksMergeAcrossTwoDevicesTheNewestVersionWinning() {
        val p = Phrase.generate()
        val sync = tmp.newFolder("sync")
        val a = session(p, "aaaa000000000001", sync)
        val id = a.save(null, full(Kinds.of("identity")!!))
        val b = session(p, "bbbb000000000002", sync)
        // each does something the other has not seen yet
        a.mark(id) { it.copy(favourite = true) }                    // earlier
        b.mark(id) { it.copy(tags = listOf("family")) }             // later: built on what b had seen
        a.refresh(); b.refresh()
        for (s in listOf(a, b)) {
            val v = s.state.entry(id)!!
            assertEquals("both versions are kept", 3, v.versions.size)
            // the entry is its newest version, whole, as with every edit: b's, which never saw the favourite
            assertEquals(Marks(false, listOf("family"), false), v.current.marks)
            assertEquals(full(Kinds.of("identity")!!), EntryDraft.of(v.current))
        }
        // now that each has the other's, the next mark builds on the merged entry and both agree
        a.mark(id) { it.copy(favourite = true) }
        b.refresh(); b.mark(id) { it.copy(archived = true) }
        a.refresh()
        assertEquals(Marks(true, listOf("family"), true), a.state.entry(id)!!.current.marks)
        assertEquals(a.state.entry(id)!!.current.json.toString(), b.state.entry(id)!!.current.json.toString())
        assertEquals(listOf(id), a.state.archived.map { it.uid })
        // files arriving twice or the other way round change nothing
        val c = session(p, "cccc000000000003", sync)
        assertEquals(a.state.entry(id)!!.current.identity, c.state.entry(id)!!.current.identity)
        // an archive and a delete on two devices: the later one is what the entry is, and either can be undone
        a.delete(id); b.refresh(); b.undelete(id); a.refresh()
        assertFalse(a.state.entry(id)!!.deleted)
        assertTrue("restored from the bin, it is still archived", a.state.entry(id)!!.current.archived)
    }

    // ---- out and back in ---------------------------------------------------------------

    @Test fun theSealedExportCarriesEveryKindFieldAndMarkWithoutLoss() {
        val s = session(Phrase.generate(), "aaaa000000000001", null)
        val ids = Kinds.ALL.associate { k -> k.id to s.save(null, full(k)) }
        s.mark(ids.getValue("card")) { Marks(true, listOf("travel", "work"), false) }
        s.mark(ids.getValue("server")) { it.copy(archived = true) }
        Made.hold(s, "https://shop.example.com", null, "made-for-the-shop-1")
        SiteMemory.remember(s, "https://shop.example.com", null, Choice(18, symbols = false))
        val text = Export.sealed(s.state.entries, "for this file".toCharArray(), now, SecureRandom(), cost = Hard.LIGHT)
        assertFalse(text.contains("4111111111111111") || text.contains("travel") || text.contains("Card number"))

        val t = session(Phrase.generate(), "bbbb000000000001", null)
        val batch = Export.openSealed(text, "for this file".toCharArray())!!
        assertEquals(Kinds.ALL.size + 2, t.importItems(batch.items).added)
        for (k in Kinds.ALL) {
            val v = t.state.entry(ids.getValue(k.id))!!.current
            assertEquals(k.id, v.kind)
            assertEquals(full(k), EntryDraft.of(v))
            assertEquals("${k.id}: hidden marks", full(k).fields.map { it.hidden }, v.fields.map { it.hidden })
        }
        assertEquals(Marks(true, listOf("travel", "work"), false), t.state.entry(ids.getValue("card"))!!.current.marks)
        assertEquals(listOf(ids.getValue("server")), t.state.archived.map { it.uid })
        assertEquals(1, t.state.made.size); assertEquals(18, SiteMemory.choice(t.state, "https://shop.example.com", null)!!.length)
        assertTrue(batch.byCategory.keys.containsAll(listOf("Wi-Fi network", "Payment card", "Login", "Kept safe")))
        // again: nothing changes
        val again = t.importItems(batch.items)
        assertEquals(0, again.added); assertEquals(0, again.updated)
        // a mark changed here and the same export brought in again: the export's say is put back, as its content is
        t.mark(ids.getValue("card")) { it.copy(favourite = false) }
        assertEquals(1, t.importItems(batch.items).updated)
        assertTrue(t.state.entry(ids.getValue("card"))!!.current.favourite)
    }

    @Test fun anExportFromBeforeTheMarksLeavesTheMarksThatAreHere() {
        val s = session(Phrase.generate(), "aaaa000000000001", null)
        val id = s.save(null, EntryDraft(title = "Mail", user = "me", password = "a-long-enough-password"))
        val text = Export.sealed(s.state.entries, "p".toCharArray(), now, SecureRandom(), cost = Hard.LIGHT)
        // as an older eusafe wrote it: no fav, tags or archived in the entries
        val o = JSONObject(text)
        val inner = String(PassphraseWrap.open(o, "p".toCharArray(), "eulock-export v1".toByteArray())!!)
        val stripped = JSONObject(inner).also { r -> r.getJSONArray("entries").let { a -> for (i in 0 until a.length()) a.getJSONObject(i).apply { remove("fav"); remove("tags"); remove("archived") } } }
        val old = PassphraseWrap.sealPbkdf2(stripped.toString().toByteArray(), "p".toCharArray(), "eulock-export v1".toByteArray(), SecureRandom(), 1000)
            .put("kind", Export.KIND).put("v", 1).put("created", now).toString()
        s.mark(id) { Marks(true, listOf("kept"), false) }
        val r = s.importItems(Export.openSealed(old, "p".toCharArray())!!.items)
        assertEquals(1, r.unchanged)
        assertEquals(Marks(true, listOf("kept"), false), s.state.entry(id)!!.current.marks)
    }

    @Test fun theCsvCarriesEveryKindSensiblyAndSaysNothingItCannot() {
        val s = session(Phrase.generate(), "aaaa000000000001", null)
        val ids = Kinds.ALL.associate { k -> k.id to s.save(null, full(k)) }
        s.mark(ids.getValue("wifi")) { Marks(true, listOf("home", "guests"), false) }
        s.mark(ids.getValue("bank")) { it.copy(archived = true) }
        val text = Export.csv(s.state.live.map { it.current })
        val head = Import.parseCsv(text).first()
        assertEquals(Export.COLUMNS, head.take(Export.COLUMNS.size))
        assertEquals(listOf(Export.MARK_FAVOURITE, Export.MARK_TAGS, Export.MARK_ARCHIVED), head.takeLast(3))

        val batch = Import.csv(text)
        assertEquals(Kinds.ALL.size, batch.items.size)
        for (k in Kinds.ALL) {
            val item = batch.items.first { it.draft.title == "My ${k.one}" }
            assertEquals(k.id, item.draft.kind)
            // every value back in its place, and what the table hides is hidden again (a CSV column cannot say so)
            assertEquals(k.id, full(k), item.draft)
            assertFalse(item.deleted)
        }
        assertEquals(Marks(true, listOf("home", "guests"), false), batch.items.first { it.draft.kind == "wifi" }.marks)
        assertEquals(Marks(false, emptyList(), true), batch.items.first { it.draft.kind == "bank" }.marks)
        val t = session(Phrase.generate(), "bbbb000000000001", null)
        t.importItems(batch.items)
        assertEquals(1, t.state.archived.size); assertEquals(Kinds.ALL.size - 1, t.state.kept.size)
        assertTrue(t.state.kept.first { it.current.kind == "wifi" }.current.favourite)

        // a vault with no marks writes the columns it always wrote; another manager's "archived", "favorite" and "tags" are what they say (2026-12-15)
        val plain = Export.csv(listOf(s.state.entry(ids.getValue("login"))!!.current))
        assertFalse(plain.contains("eusafe "))
        assertNull(Import.csv(plain).items.single().marks)
        val other = Import.csv("Title,Url,Username,Password,OTPAuth,Favorite,Archived,Tags,Notes\nOld,https://old.example.org,me,x,,true,true,work,\n").items.single()
        assertFalse("archived there is archived here, not deleted", other.deleted)
        assertEquals(Marks(favourite = true, tags = listOf("work"), archived = true), other.marks); assertEquals(emptyList<String>(), other.draft.fields.map { it.name })
    }

    // ---- search, and how things are shown ----------------------------------------------

    @Test fun searchFindsKindsTagsAndFieldNamesAndNeverAHiddenValue() {
        val s = session(Phrase.generate(), "aaaa000000000001", null)
        val ids = Kinds.ALL.associate { k -> k.id to s.save(null, full(k)) }
        s.mark(ids.getValue("card")) { it.copy(tags = listOf("Travel")) }
        fun find(q: String) = s.state.kept.filter { Kinds.matches(it.current, q.lowercase()) }.map { it.current.kind }.toSet()
        assertEquals(setOf("wifi"), find("wi-fi"))
        assertEquals(setOf("card"), find("travel"))
        assertEquals(setOf("card"), find("cardholder"))                       // a field's name
        assertEquals(setOf("card"), find("card cardholder ✓"))                // a shown value
        assertEquals(setOf("identity"), find("identity email"))
        assertEquals(setOf("server"), find("server host"))
        // hidden values: the card's number, a PIN, a private key, the password, the other secret's text. Every word typed is
        // looked for by itself (2026-12-23, Search), and these fixtures' hidden values are made of words that are also a
        // kind's or a field's NAME; so each hidden value is given a word of its own, which nothing shown holds.
        for (k in Kinds.ALL) {
            val c = s.state.entry(ids.getValue(k.id))!!.current
            val notesHidden = k.fields.any { it.slot == Kinds.Slot.NOTES && it.hidden }
            s.save(c.uid, EntryDraft.of(c).let { d -> d.copy(password = if (d.password.isEmpty()) "" else d.password + " zq7hidden",
                notes = if (notesHidden && d.notes.isNotEmpty()) d.notes + " zq7hidden" else d.notes,
                fields = d.fields.map { f -> if (f.hidden || k.field(f.name)?.hidden == true) f.copy(value = f.value + " zq7hidden") else f }) })
        }
        assertTrue("the fixtures do hold the word in hidden places", s.state.kept.count { h -> h.current.password.contains("zq7hidden") || h.current.fields.any { it.value.contains("zq7hidden") } } >= 5)
        for (q in listOf("4111", "zq7hidden", "card zq7hidden", "security code zq7hidden", "bank pin zq7hidden", "private key zq7hidden", "wifi zq7hidden", "zq7"))
            assertTrue("\"$q\" found something", find(q).let { it.isEmpty() || it == setOf("bank") && q == "4111" })
        // …even when an older eusafe unticked "hidden" on a field the table hides
        val card = s.state.entry(ids.getValue("card"))!!.current
        s.save(card.uid, EntryDraft.of(card).let { d -> d.copy(fields = d.fields.map { it.copy(hidden = false) }) })
        assertEquals("the bank's number is shown, so it is found; the card's is not", setOf("bank"), find("4111"))
        assertEquals(Kinds.ALL.map { it.id }.toSet(), find(""))
    }

    @Test fun numbersAreGroupedAndCopiedBare() {
        assertEquals("4111 1111 1111 1111", Kinds.grouped("4111111111111111"))
        assertEquals("4111 1111 1111 1111", Kinds.grouped("4111-1111 1111-1111"))
        assertEquals("3782 822463 10005", Kinds.grouped("378282246310005"))
        assertEquals("DE89 3704 0044 0532 0130 00", Kinds.grouped("DE89370400440532013000"))
        assertEquals("12-34", Kinds.grouped("12-34"))
        assertEquals("not a number!", Kinds.grouped("not a number!"))
        assertEquals("4111111111111111", Kinds.bare("4111 1111-1111 1111"))
    }

    @Test fun anExpiryIsSaidWhenNearOrPastAndNeverGuessed() {
        val today = LocalDate.of(2026, 12, 14)
        assertEquals(LocalDate.of(2031, 4, 30), Kinds.dateOf("04/31"))
        assertEquals(LocalDate.of(2028, 2, 29), Kinds.dateOf("02/2028"))
        assertEquals(LocalDate.of(2027, 1, 31), Kinds.dateOf("2027-01"))
        assertEquals(LocalDate.of(2027, 1, 17), Kinds.dateOf("2027-01-17"))
        assertEquals(LocalDate.of(2027, 1, 17), Kinds.dateOf("17.01.2027"))
        for (bad in listOf("", "soon", "13/27", "2027-02-30", "31", "1/2/3")) assertNull(bad, Kinds.dateOf(bad))

        fun card(expires: String) = EntryVersion(JSONObject().put("uid", "u").put("dev", "d").put("seq", 1).put("at", 1).put("kind", "card")
            .put("fields", JSONArray().put(JSONObject().put("name", "Expires").put("value", expires).put("hidden", false))), "t")
        assertNull("far off", Kinds.expiry(card("04/31"), today))
        assertNull("not a date", Kinds.expiry(card("next spring"), today))
        Kinds.expiry(card("01/27"), today)!!.let { assertEquals(48, it.days); assertEquals("Expires in 48 days (2027-01-31)", it.words); assertFalse(it.past) }
        Kinds.expiry(card("12/26"), today)!!.let { assertEquals(17, it.days) }
        Kinds.expiry(card("11/26"), today)!!.let { assertTrue(it.past); assertEquals("Expired 14 days ago (2026-11-30)", it.words); assertEquals("expired", it.short) }
        assertNotNull("the 60th day is near", Kinds.expiry(card("2027-02-12"), today))
        assertNull("the 61st is not", Kinds.expiry(card("2027-02-13"), today))
        // a login has no expiry, whatever its fields are called
        assertNull(Kinds.expiry(EntryVersion(JSONObject(card("01/27").json.toString()).put("kind", "login"), "t"), today))
    }

    // ---- the Wi-Fi code ---------------------------------------------------------------

    @Test fun theWifiCodeIsWrittenAsPhonesReadIt() {
        assertEquals("WIFI:T:WPA;S:Attic 5G;P:correct horse;;", WifiQr.text("Attic 5G", "correct horse", WifiQr.WPA, false))
        assertEquals("no security chosen, a password there: WPA", "WIFI:T:WPA;S:x;P:y;;", WifiQr.text("x", "y", "", false))
        assertEquals("WIFI:T:SAE;S:x;P:y;H:true;;", WifiQr.text("x", "y", WifiQr.WPA3, true))
        assertEquals("WIFI:T:WEP;S:x;P:y;;", WifiQr.text("x", "y", WifiQr.WEP, false))
        assertEquals("an open network has no P", "WIFI:T:nopass;S:Cafe;;", WifiQr.text("Cafe", "ignored", WifiQr.OPEN, false))
        assertEquals("WIFI:T:nopass;S:Cafe;;", WifiQr.text("Cafe", "", "", false))
        // \ ; , : " each get a backslash, in the name and in the password; nothing else does
        assertEquals("""WIFI:T:WPA;S:a\;b\,c\:d\"e\\f;P:\\\;\;p\:w\"\,;;""", WifiQr.text("""a;b,c:d"e\f""", """\;;p:w",""", WifiQr.WPA, false))
        assertEquals("WIFI:T:WPA;S:Zoë's café ☕ #1 (2.4GHz)!;P:pä\$\$ wörd%&/=?;;", WifiQr.text("Zoë's café ☕ #1 (2.4GHz)!", "pä\$\$ wörd%&/=?", WifiQr.WPA, false))
    }

    @Test fun aWifiCodeIsReadBackExactly() {
        val r = SecureRandom()
        val alphabet = """abcXYZ019 \;,:"'%é☕"""
        repeat(500) {
            val name = String(CharArray(1 + r.nextInt(12)) { alphabet[r.nextInt(alphabet.length)] })
            val pass = String(CharArray(r.nextInt(16)) { alphabet[r.nextInt(alphabet.length)] })
            val sec = WifiQr.SECURITIES[r.nextInt(WifiQr.SECURITIES.size)]
            val hidden = r.nextBoolean()
            val text = WifiQr.text(name, pass, sec, hidden)
            val n = WifiQr.parse(text) ?: error("not read: $text")
            assertEquals(text, name, n.name)
            assertEquals(text, hidden, n.hidden)
            if (sec == WifiQr.OPEN) { assertEquals(WifiQr.OPEN, n.security); assertEquals("", n.password) }
            else { assertEquals(text, pass, n.password); assertEquals(sec, n.security) }
        }
        // as other makers write it: the fields in another order, quotes round a name, no trailing empty part, lower case
        val n = WifiQr.parse("wifi:S:\"1234\";H:false;P:\"abcdef\";T:WPA2;")!!
        assertEquals("1234", n.name); assertEquals("abcdef", n.password); assertEquals(WifiQr.WPA, n.security); assertFalse(n.hidden)
        assertNull(WifiQr.parse("otpauth://totp/x?secret=GEZDGNBV"))
        assertNull(WifiQr.parse("WIFI:T:WPA;P:x;;"))
        assertNull(WifiQr.parse("https://example.org/WIFI:S:x;;"))

        // a scanned network becomes a Wi-Fi entry whose own code says the same
        val s = session(Phrase.generate(), "aaaa000000000001", null)
        val id = s.save(null, WifiQr.draft(WifiQr.parse("""WIFI:T:WPA;S:Attic\; 5G;P:p\:w;H:true;;""")!!))
        val v = s.state.entry(id)!!.current
        assertEquals("wifi", v.kind); assertEquals("Attic; 5G", v.title); assertEquals("p:w", v.password)
        assertEquals("""WIFI:T:WPA;S:Attic\; 5G;P:p\:w;H:true;;""", WifiQr.text(v))
        assertTrue(Kinds.extras(v).isEmpty())
    }
}
