package com.eumeter.keys.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * EVERY MANAGER'S OWN FILE (docs/EUSAFE.md §14.6), from fixtures kept as files in
 * src/test/resources/fixtures/imports. Each is the shape its maker publishes, set down by hand, with made-up
 * names and secrets, and WRITTEN by Python's own csv, json, zipfile and xml modules (make_import_fixtures.py):
 * no code is shared between what wrote the bytes and what reads them. None was written by the manager itself:
 * none of those programs is on the machine this was built on.
 *
 * What each test holds: the file is told for what it is from its own bytes (the name given is always wrong),
 * every item arrives as the kind it is with every value in place, what was secret stays hidden, folders are
 * tags, archived is archived and the bin is Deleted, the times and the older passwords are kept, and what cannot
 * come over is named.
 */
class ImportFormatsTest {
    @get:Rule val tmp = TemporaryFolder()

    private val dir = File("src/test/resources/fixtures/imports").absoluteFile
    private fun bytes(name: String) = File(dir, name).also { assertTrue("the fixture $name is there", it.isFile) }.readBytes()
    /** Read under a name that says nothing: what the file is must come from the file. */
    private fun read(name: String): Import.Batch = Import.read("export.txt") { bytes(name).inputStream() }

    private val otp = "otpauth://totp/Example:anna?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ&issuer=Example"
    private fun Import.Batch.item(title: String) = items.single { it.draft.title == title }
    private fun Import.Item.f(name: String) = draft.fields.single { it.name == name }
    private fun Import.Item.names() = draft.fields.map { it.name }

    private fun session(sync: File = tmp.newFolder(), device: String = "dev0000000000001"): VaultSession {
        var now = 1_800_000_000_000L
        return VaultSession(VaultKeys.of(ByteArray(32) { 5 }), device, FileFolder(tmp.newFolder()), FileFolder(sync), { now++ }, Hard.Seeded(7)).also { it.refresh() }
    }

    /** What every fixture must do in a vault: come in whole, be found again, and say nothing new the second time. */
    private fun comesIn(b: Import.Batch) {
        val sync = tmp.newFolder()
        val s = session(sync)
        val r = s.importItems(b.items, from = b.source, strangers = true)
        assertEquals("${b.source}: every item an entry", b.items.size, r.added)
        assertEquals(emptyList<String>(), s.state.problems)
        assertEquals("${b.source}: the bin there is Deleted here", b.items.count { it.deleted }, s.state.bin.size)
        assertEquals("${b.source}: archived there is archived here", b.items.count { it.marks?.archived == true && !it.deleted }, s.state.archived.size)
        val again = s.importItems(b.items, from = b.source, strangers = true)
        assertEquals("${b.source}: the same file again writes nothing", b.items.size, again.unchanged)
        assertNull(again.id)
        // the folder alone gives it all back on another device, with the import still known there
        val other = session(sync, "dev0000000000002")
        assertEquals(Hard.fingerprint(s.state), Hard.fingerprint(other.state))
        assertEquals(listOf(b.source to b.items.size), Imports.of(other.state).map { it.from to it.standing })
    }

    @Test fun onePassword1pux() {
        val b = read("1password.1pux")
        assertEquals("1Password", b.source)
        assertEquals(9, b.items.size)
        val mail = b.item("Example Mail")
        assertEquals(EntryVersion.KIND_LOGIN, mail.draft.kind)
        assertEquals("anna@example.org", mail.draft.user); assertEquals("c0rrect-Horse;battery", mail.draft.password)
        assertEquals(listOf("https://mail.example.org/login", "https://m.mail.example.org"), mail.draft.urls)
        assertEquals(otp, mail.draft.totp)
        assertEquals("Recovery address: second@example.org\nLine two — with an é", mail.draft.notes)
        assertTrue(mail.f("recovery code").hidden); assertEquals("RC-1111-2222", mail.f("recovery code").value)
        assertEquals("2010-01-01", mail.f("member since").value)
        assertEquals(Marks(true, listOf("daily", "work/mail", "Private"), false), mail.marks)
        assertEquals(listOf(1_600_000_000_000L to "first-password-0", 1_700_000_000_000L to "second-password-1"), mail.history)
        assertEquals(1_577_880_000_000L, mail.created); assertEquals(1_735_732_800_000L, mail.changed)

        val old = b.item("Old locker code")
        assertEquals(EntryVersion.KIND_NOTE, old.draft.kind); assertTrue(old.marks!!.archived); assertFalse(old.deleted)

        val card = b.item("Example Bank Visa")
        assertEquals(Kinds.CARD, card.draft.kind)
        assertEquals(listOf("Cardholder", Kinds.CARD_NUMBER, Kinds.EXPIRES, "Security code", "PIN", "Issuer", "type", "valid from"), card.names())
        assertEquals("4111111111111111", card.f(Kinds.CARD_NUMBER).value); assertTrue(card.f(Kinds.CARD_NUMBER).hidden)
        assertEquals("11/2027", card.f(Kinds.EXPIRES).value); assertEquals("737", card.f("Security code").value); assertTrue(card.f("Security code").hidden)
        assertEquals("4815", card.f("PIN").value); assertEquals("Example Bank", card.f("Issuer").value); assertEquals("11/2023", card.f("valid from").value)
        assertEquals("Daily limit 2000", card.draft.notes)

        val wifi = b.item("Attic router")
        assertEquals(Kinds.WIFI, wifi.draft.kind)
        assertEquals("attic;stairs:42", wifi.draft.password); assertEquals("Attic 5G", wifi.f(Kinds.WIFI_NETWORK).value); assertEquals(WifiQr.WPA, wifi.f(Kinds.WIFI_SECURITY).value)
        assertEquals("wpa2p", wifi.f("wireless security").value)
        assertTrue("the router's own password stays hidden", wifi.f("base station password").hidden)

        val me = b.item("Me")
        assertEquals(Kinds.IDENTITY, me.draft.kind)
        assertEquals(mapOf("First names" to "Anna Nora", "Last name" to "Example", "Birthday" to "1990-05-28", "Address line 1" to "12 Long Lane", "City" to "Exampleton",
            "Postcode" to "EX1 2MP", "Country" to "ie", "Phone" to "+353 1 555 0100", "Email" to "anna@example.org", "occupation" to "Gardener", "State" to "Leinster"),
            me.draft.fields.associate { it.name to it.value })

        val pass = b.item("Passport")
        assertEquals(Kinds.DOCUMENT, pass.draft.kind)
        assertEquals(mapOf("Document" to "Passport", "Number" to "PA1234567", "Name on it" to "ANNA NORA EXAMPLE", "Issuing country" to "Ireland",
            "Issuing authority" to "Passport Service", "Issued" to "2017-01-10", Kinds.EXPIRES to "2027-01-10", "type" to "P"), pass.draft.fields.associate { it.name to it.value })

        val lock = b.item("Bike lock")
        assertEquals(Kinds.PASSWORD, lock.draft.kind); assertEquals("s3cret-lock", lock.draft.password)

        // a category eusafe has no kind for: everything it holds, under its own names, the secret one hidden
        val token = b.item("Deploy token")
        assertEquals("API Credential", token.f("Kind").value); assertEquals("deploy", token.f("username").value)
        assertTrue(token.f("credential").hidden); assertEquals("tok_live_0123456789", token.f("credential").value)

        assertEquals(listOf("Shared"), b.item("Passport scan").marks!!.tags)
        // the file the archive holds comes with its item (2026-12-15: FilesTest brings it in), so nothing is warned of
        assertEquals(emptyList<String>(), b.warnings - Import.PASSKEYS_LEFT)
        assertEquals(1, b.item("Passport scan").files.size)
        comesIn(b)
    }

    @Test fun bitwardenJson() {
        val b = read("bitwarden.json")
        assertEquals("Bitwarden", b.source); assertEquals(6, b.items.size)
        val mail = b.item("Example Mail")
        assertEquals("bitwarden:a0000000-0000-0000-0000-000000000001", mail.sourceKey)
        assertEquals(listOf("https://mail.example.org/login", "https://m.mail.example.org"), mail.draft.urls)
        assertEquals(otp, mail.draft.totp); assertEquals("c0rrect-Horse;battery", mail.draft.password)
        assertEquals(listOf("Security question", "Answer", "Newsletter", "Same as user"), mail.names())
        assertFalse(mail.f("Security question").hidden); assertTrue(mail.f("Answer").hidden); assertEquals("true", mail.f("Newsletter").value)
        assertEquals(Marks(true, listOf("Work"), false), mail.marks)
        assertEquals(listOf(1_672_567_200_000L to "oldest-bw-0", 1_709_287_200_000L to "older-bw-1"), mail.history)
        assertEquals(1_612_325_106_000L, mail.created); assertEquals(1_748_781_000_000L, mail.changed)
        assertEquals(EntryVersion.KIND_NOTE, b.item("Locker code").draft.kind); assertEquals("4-8-15-16-23-42", b.item("Locker code").draft.notes)

        val card = b.item("Example Bank Visa")
        assertEquals(Kinds.CARD, card.draft.kind)
        assertEquals(mapOf("Cardholder" to "ANNA N EXAMPLE", Kinds.CARD_NUMBER to "4111111111111111", Kinds.EXPIRES to "11/2027", "Security code" to "737", "Issuer" to "Visa"),
            card.draft.fields.associate { it.name to it.value })
        assertEquals(listOf("Home/Bills"), card.marks!!.tags)

        val me = b.item("Me")
        assertEquals(Kinds.IDENTITY, me.draft.kind)
        assertEquals("Anna Nora", me.f("First names").value); assertEquals("EX1 2MP", me.f("Postcode").value); assertEquals("Ms", me.f("Title").value)
        assertTrue(me.f("Social security number").hidden); assertTrue(me.f("Passport number").hidden); assertEquals("anna", me.f("Username").value)

        val key = b.item("Box key")
        assertEquals(Kinds.SERVER, key.draft.kind); assertTrue(key.f("Private key").hidden); assertTrue(key.f("Private key").value.startsWith("-----BEGIN OPENSSH"))
        assertEquals("ssh-ed25519 AAAAC3Nza example", key.f("Public key").value)

        assertTrue("the passkey that cannot come is named: ${b.warnings}", (b.warnings - Import.PASSKEYS_LEFT).single().let { it.contains("Passkey site") && it.contains("Passkeys") })
        assertEquals("fallback-pw", b.item("Passkey site").draft.password)
        for (said in listOf("master password again", "matching rule", "linked", "Attached files", "tags")) assertTrue("said: $said in ${b.left}", b.left.any { it.contains(said) })
        comesIn(b)
    }

    @Test fun bitwardenEncryptedIsRefusedInWordsThatSayWhatToDo() {
        for ((name, words) in listOf("bitwarden-password-protected.json" to "protected with a password", "bitwarden-account-encrypted.json" to "only that account")) {
            val e = runCatching { read(name) }.exceptionOrNull()
            assertTrue("$name: ${e?.message}", e is IllegalArgumentException && e.message!!.contains(words) && e.message!!.contains("\".json\""))
        }
    }

    @Test fun bitwardenCsv() {
        val b = read("bitwarden.csv")
        assertEquals("Bitwarden (CSV)", b.source); assertEquals(2, b.items.size)
        val mail = b.item("Example Mail")
        // (Bitwarden runs a login's addresses together with commas, which an address may hold itself: the first is the address, the rest is kept as text and said; §14.51)
        assertEquals(listOf("https://mail.example.org/login"), mail.draft.urls)
        assertEquals(listOf(Import.MORE_ADDRESSES to "https://m.mail.example.org", "Security question" to "first pet", "Answer" to "Rex"), mail.draft.fields.map { it.name to it.value })
        assertTrue(b.left.any { it.contains("Further web addresses") })
        assertEquals(Marks(true, listOf("Work"), false), mail.marks); assertEquals(otp, mail.draft.totp)
        assertEquals(EntryVersion.KIND_NOTE, b.item("Locker code").draft.kind)
        comesIn(b)
    }

    @Test fun protonPass() {
        for (name in listOf("protonpass.zip", "protonpass.json")) {
            val b = read(name)
            assertEquals("Proton Pass", b.source); assertEquals(6, b.items.size)
            val mail = b.item("Example Mail")
            assertEquals("anna@example.org", mail.draft.user); assertEquals(otp, mail.draft.totp); assertEquals(listOf("https://mail.example.org/login"), mail.draft.urls)
            assertEquals(listOf("Answer" to true, "Plan" to false), mail.draft.fields.map { it.name to it.hidden })
            assertEquals(Marks(true, listOf("Personal"), false), mail.marks)
            assertEquals(1_700_000_000_000L, mail.created); assertEquals(1_750_000_000_000L, mail.changed)
            val card = b.item("Example Bank Visa")
            assertEquals(Kinds.CARD, card.draft.kind); assertEquals("11/2027", card.f(Kinds.EXPIRES).value); assertEquals("4815", card.f("PIN").value)
            assertEquals("what the file holds beyond that keeps its own name", "1", card.f("cardType").value)
            assertTrue(b.item("Binned").deleted)
            val alias = b.item("Shopping alias")
            assertEquals("shop.abc123@passmail.example", alias.draft.user); assertTrue(alias.f("Kind").value.contains("alias"))
            val me = b.item("Me")
            assertEquals(Kinds.IDENTITY, me.draft.kind); assertEquals("1990-05-28", me.f("Birthday").value); assertEquals("Anna Nora", me.f("First names").value)
            assertEquals("Anna Nora Example", me.f("fullName").value); assertTrue(me.f("passportNumber").hidden)
            assertEquals(listOf("Family"), me.marks!!.tags)
            comesIn(b)
        }
        val csv = read("protonpass.csv")
        assertEquals("Proton Pass (CSV)", csv.source)
        val mail = csv.item("Example Mail")
        assertEquals("anna@example.org", mail.draft.user); assertEquals(emptyList<String>(), mail.names()); assertEquals(listOf("Personal"), mail.marks!!.tags)
        assertEquals(1_700_000_000_000L, mail.created)
        assertEquals(EntryVersion.KIND_NOTE, csv.item("Locker code").draft.kind)
    }

    @Test fun keepassXml() {
        val b = read("keepass.xml")
        assertEquals("KeePass (XML)", b.source); assertEquals(4, b.items.size)
        val mail = b.item("Example Mail")
        assertEquals("c0rrect-Horse;battery", mail.draft.password); assertEquals(otp, mail.draft.totp)
        assertEquals(listOf("https://mail.example.org/login", "https://m.mail.example.org"), mail.draft.urls)
        assertEquals("Recovery address: second@example.org\nLine two — with <angle> & ampersand", mail.draft.notes)
        assertEquals(listOf("Answer" to true, "Plan" to false), mail.draft.fields.map { it.name to it.hidden })
        assertEquals(Marks(false, listOf("daily", "work"), false), mail.marks)
        assertEquals(listOf(1_672_567_200_000L to "oldest-kp-0", 1_709_287_200_000L to "older-kp-1"), mail.history)
        assertEquals(1_612_325_106_000L, mail.created); assertEquals(1_748_781_000_000L, mail.changed)

        val shop = b.item("Example Shop")
        assertEquals("p,w\"q'<>&", shop.draft.password)
        val spec = Totp.parse(shop.draft.totp)
        assertNotNull("a code key with its own period, length and hash is still a code key: ${shop.draft.totp}", spec)
        assertEquals("2027-01-31", shop.f("Expires").value)
        assertEquals(listOf("Internet/Shops"), shop.marks!!.tags)
        assertEquals("a time written as KDBX 4 writes it", 1_612_325_106_000L, shop.created)

        val note = b.item("Locker code")
        assertEquals(EntryVersion.KIND_NOTE, note.draft.kind); assertEquals(listOf("Internet"), note.marks!!.tags)
        assertTrue(b.item("Binned").deleted)
        assertTrue("the attachment is named: ${b.warnings}", (b.warnings - Import.PASSKEYS_LEFT).single().contains("Example Shop"))
        for (said in listOf("2 older versions", "Auto-type", "tags")) assertTrue("said: $said in ${b.left}", b.left.any { it.contains(said) })
        comesIn(b)
    }

    @Test fun aKdbxDatabaseIsRefusedWithTheWayRound() {
        val kdbx = byteArrayOf(0x03, 0xd9.toByte(), 0xa2.toByte(), 0x9a.toByte(), 0x67, 0xfb.toByte(), 0x4b, 0xb5.toByte(), 0, 0, 4, 0) + ByteArray(200)
        val e = runCatching { Import.read("passwords.kdbx") { kdbx.inputStream() } }.exceptionOrNull()
        assertTrue(e?.message, e is IllegalArgumentException && e.message!!.contains("KeePass XML") && e.message!!.contains("CSV"))
    }

    @Test fun theBrowsersAndKeepassxcCsv() {
        val chrome = read("chrome.csv")
        assertEquals(Import.Csv.CHROME.label, chrome.source); assertEquals(2, chrome.items.size)
        assertEquals("Recovery address: second@example.org", chrome.item("mail.example.org").draft.notes); assertEquals("p,w\"q", chrome.item("shop.example.com").draft.password)
        assertNull("a file that says nothing of stars or folders leaves them alone", chrome.items[0].marks)
        assertEquals(Import.Csv.CHROME.label, read("edge.csv").source)

        val fx = read("firefox.csv")
        assertEquals("Firefox (CSV)", fx.source)
        val mail = fx.item("mail.example.org")
        assertEquals("firefox:{11111111-2222-3333-4444-555555555555}", mail.sourceKey)
        assertEquals(1_612_325_106_000L, mail.created); assertEquals(1_748_781_000_000L, mail.changed); assertEquals(emptyList<String>(), mail.names())
        assertEquals("Router login", fx.item("router.example.net").f("httpRealm").value)
        assertTrue(fx.left.any { it.contains("last used") })

        val safari = read("safari.csv")
        assertEquals("Safari (CSV)", safari.source); assertEquals(otp, safari.items.single().draft.totp); assertEquals("Recovery address: second@example.org", safari.items.single().draft.notes)

        val kx = read("keepassxc.csv")
        assertEquals("KeePassXC (CSV)", kx.source)
        assertEquals(otp, kx.item("Example Mail").draft.totp); assertEquals(emptyList<String>(), kx.item("Example Mail").marks!!.tags)
        assertEquals(1_612_325_106_000L, kx.item("Example Mail").created); assertEquals(1_748_781_000_000L, kx.item("Example Mail").changed)
        assertEquals(listOf("Internet/Shops"), kx.item("Example Shop").marks!!.tags); assertEquals("p,w\"q", kx.item("Example Shop").draft.password)
        assertEquals(emptyList<String>(), kx.item("Example Shop").names())

        val op = read("1password.csv")
        assertEquals("1Password (CSV)", op.source)
        assertEquals(Marks(true, listOf("daily", "work/mail"), false), op.item("Example Mail").marks); assertTrue(op.item("Old shop").marks!!.archived)
        for (b in listOf(chrome, fx, safari, kx, op)) comesIn(b)
    }

    @Test fun lastPassWithItsTypedNotes() {
        val b = read("lastpass.csv")
        assertEquals("LastPass (CSV)", b.source); assertEquals(5, b.items.size)
        val mail = b.item("Example Mail")
        assertEquals("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ", mail.draft.totp); assertEquals("Recovery address: second@example.org", mail.draft.notes)
        assertEquals(Marks(true, listOf("Work\\Mail"), false), mail.marks)
        val note = b.item("Locker code")
        assertEquals(EntryVersion.KIND_NOTE, note.draft.kind); assertEquals(emptyList<String>(), note.draft.urls); assertEquals("4-8-15-16-23-42", note.draft.notes)
        val card = b.item("Example Bank Visa")
        assertEquals(Kinds.CARD, card.draft.kind)
        assertEquals(mapOf("Cardholder" to "ANNA N EXAMPLE", Kinds.CARD_NUMBER to "4111111111111111", Kinds.EXPIRES to "11/2027", "Security code" to "737", "Type" to "Visa",
            "Start Date" to "November,2023"), card.draft.fields.associate { it.name to it.value })
        assertTrue(card.f(Kinds.CARD_NUMBER).hidden); assertEquals("Daily limit 2000\nsecond line: with a colon", card.draft.notes); assertEquals(listOf("Money"), card.marks!!.tags)
        val wifi = b.item("Attic")
        assertEquals(Kinds.WIFI, wifi.draft.kind); assertEquals("attic;stairs:42", wifi.draft.password); assertEquals("Attic 5G", wifi.f(Kinds.WIFI_NETWORK).value)
        assertEquals(WifiQr.WPA, wifi.f(Kinds.WIFI_SECURITY).value); assertEquals("WPA2 Personal", wifi.f("Connection Type").value)
        val other = b.item("Insurance")
        assertEquals(EntryVersion.KIND_NOTE, other.draft.kind)
        assertEquals(listOf("Kind" to "Health Insurance", "Company" to "Example Health", "Policy Number" to "HX-99"), other.draft.fields.map { it.name to it.value })
        assertTrue(b.left.any { it.contains("Language") })
        comesIn(b)
    }

    @Test fun nordPass() {
        val b = read("nordpass.csv")
        assertEquals("NordPass (CSV)", b.source); assertEquals("the row that only names a folder is no entry", 4, b.items.size)
        val mail = b.item("Example Mail")
        assertEquals(listOf("https://mail.example.org/login", "https://m.mail.example.org"), mail.draft.urls); assertEquals(listOf("Work"), mail.marks!!.tags)
        assertEquals(emptyList<String>(), mail.names())
        assertEquals(EntryVersion.KIND_NOTE, b.item("Locker code").draft.kind)
        val card = b.item("Example Bank Visa")
        assertEquals(Kinds.CARD, card.draft.kind)
        assertEquals(mapOf("Cardholder" to "ANNA N EXAMPLE", Kinds.CARD_NUMBER to "4111111111111111", Kinds.EXPIRES to "11/27", "Security code" to "737", "PIN" to "4815", "zipcode" to "EX1 2MP"),
            card.draft.fields.associate { it.name to it.value })
        val me = b.item("Me")
        assertEquals(Kinds.IDENTITY, me.draft.kind)
        assertEquals(mapOf("Address line 1" to "12 Long Lane", "City" to "Exampleton", "Postcode" to "EX1 2MP", "Country" to "Ireland", "Phone" to "+353 1 555 0100",
            "Email" to "anna@example.org", "full_name" to "Anna Nora Example", "state" to "Leinster"), me.draft.fields.associate { it.name to it.value })
        comesIn(b)
    }

    @Test fun dashlane() {
        val b = read("dashlane.zip")
        assertEquals("Dashlane (ZIP of CSV files)", b.source); assertEquals(4, b.items.size)
        val mail = b.item("Example Mail")
        assertEquals("anna@example.org", mail.draft.user); assertEquals("anna", mail.f("Username 2").value); assertEquals("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ", mail.draft.totp)
        assertEquals(listOf("Work"), mail.marks!!.tags)
        assertEquals(EntryVersion.KIND_NOTE, b.item("Locker code").draft.kind)
        // a file of Dashlane's whose columns eusafe will not guess at: nothing lost, nothing made up, and it is said
        val pay = b.item("payments 1")
        assertEquals(mapOf("type" to "payment_card", "account_name" to "Example Bank Visa", "account_holder" to "ANNA N EXAMPLE", "cc_number" to "4111111111111111", "code" to "737",
            "expiration_month" to "11", "expiration_year" to "2027"), pay.draft.fields.associate { it.name to it.value })
        assertTrue(b.left.any { it.contains("payments.csv") && it.contains("1 row ") })
        comesIn(b)
        assertEquals("Dashlane (CSV)", read("dashlane-credentials.csv").source)
    }

    /** A byte-order mark, Windows line ends, a spreadsheet's UTF-16: the same entries. */
    @Test fun marksAndLineEndsChangeNothing() {
        fun shape(b: Import.Batch) = b.items.map { listOf(it.sourceKey, it.draft.kind, it.draft.title, it.draft.user, it.draft.password, it.draft.urls, it.draft.notes, it.draft.totp, it.draft.fields.map { f -> f.name to f.value }, it.marks) }
        for (name in listOf("chrome.csv", "bitwarden.csv", "lastpass.csv", "nordpass.csv", "firefox.csv", "keepassxc.csv", "bitwarden.json", "keepass.xml", "protonpass.json")) {
            val text = String(bytes(name), Charsets.UTF_8)
            val plain = shape(Import.read("x") { text.toByteArray().inputStream() })
            val bom = shape(Import.read("x") { ("﻿$text").toByteArray().inputStream() })
            assertEquals("$name with a byte-order mark", plain, bom)
            val utf16 = shape(Import.read("x") { (byteArrayOf(0xff.toByte(), 0xfe.toByte()) + text.toByteArray(Charsets.UTF_16LE)).inputStream() })
            assertEquals("$name as UTF-16", plain, utf16)
            if (name.endsWith(".csv") && !text.contains("\r\n") && name != "lastpass.csv") {
                // (the line ends BETWEEN rows; LastPass's typed notes have line breaks inside a cell, which are the cell's own)
                val crlf = shape(Import.read("x") { text.replace("\n", "\r\n").toByteArray().inputStream() })
                assertEquals("$name with Windows line ends: the same rows", plain.map { it[2] }, crlf.map { it[2] })
                assertEquals(plain.size, crlf.size)
            }
        }
    }

    /** The same entry twice in one file is one entry, the later one; two rows of a CSV that say the same stay two (a CSV row has no id). */
    @Test fun duplicatesInOneFile() {
        val root = org.json.JSONObject(String(bytes("bitwarden.json")))
        val items = root.getJSONArray("items")
        items.put(org.json.JSONObject(items.getJSONObject(1).toString()))                                   // the note again, the same
        items.put(org.json.JSONObject(items.getJSONObject(0).toString()).put("name", "Example Mail, renamed"))   // the login again, changed
        val b = Import.read("x") { root.toString().toByteArray().inputStream() }
        assertEquals(8, b.items.size)
        val s = session()
        val plan = s.planImport(b.items)
        assertEquals(listOf(VaultSession.Doing.SAME, VaultSession.Doing.NEWER), plan.takeLast(2).map { it.doing })
        val r = s.importItems(b.items, from = b.source, strangers = true)
        assertEquals(6, r.added); assertEquals(1, r.updated); assertEquals(1, r.unchanged)
        assertEquals(6, s.state.entries.size)
        assertEquals("Example Mail, renamed", s.state.entries.first { it.current.user == "anna@example.org" && it.current.kind == "login" && it.current.totp.isNotEmpty() }.current.title)

        val twice = Import.csv("name,url,username,password\nx,https://x.example,u,1\nx,https://x.example,u,1\n")
        val t = session()
        assertEquals(2, t.importItems(twice.items, from = "CSV", strangers = true).added)
        assertEquals(2, t.importItems(twice.items, from = "CSV", strangers = true).unchanged)
    }
}
