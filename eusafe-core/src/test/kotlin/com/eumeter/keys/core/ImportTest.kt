package com.eumeter.keys.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ImportTest {
    @get:Rule val tmp = TemporaryFolder()

    /** A .1pux in the shape 1Password documents (support.1password.com/1pux-format). */
    private val exportData = """
    {"accounts":[{"attrs":{"accountName":"Me","uuid":"ACC1"},
      "vaults":[
        {"attrs":{"uuid":"V1","name":"Private","type":"P"},"items":[
          {"uuid":"I1","favIndex":1,"createdAt":1600000000,"updatedAt":1700000000,"state":"active","categoryUuid":"001",
           "overview":{"title":"Bank","url":"https://bank.example.com/login","urls":[{"label":"","url":"https://bank.example.com/login"},{"label":"app","url":"https://m.bank.example.com"}],"tags":["money","home"]},
           "details":{"loginFields":[
               {"value":"me@example.org","id":"","name":"username","fieldType":"T","designation":"username"},
               {"value":"Current-1","id":"","name":"password","fieldType":"P","designation":"password"},
               {"value":"branch 42","id":"","name":"branch","fieldType":"T"}],
             "notesPlain":"call **before** noon",
             "sections":[{"title":"Security","name":"sec","fields":[
               {"title":"PIN","id":"pin","value":{"concealed":"1234"}},
               {"title":"one-time","id":"otp","value":{"totp":"otpauth://totp/Bank:me?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ&issuer=Bank"}},
               {"title":"Since","id":"d","value":{"date":1262304000}},
               {"title":"Odd","id":"o","value":{"somethingNew":{"a":1}}}]}],
             "passwordHistory":[{"value":"Older-0","time":1650000000},{"value":"Old-1","time":1690000000}]}},
          {"uuid":"I2","createdAt":1,"updatedAt":2,"state":"archived","categoryUuid":"003",
           "overview":{"title":"Locker code"},"details":{"notesPlain":"4-8-15-16"}},
          {"uuid":"I3","createdAt":1,"updatedAt":2,"state":"active","categoryUuid":"002",
           "overview":{"title":"Visa"},"details":{"sections":[{"title":"","name":"","fields":[
             {"title":"number","id":"ccnum","value":{"creditCardNumber":"4111111111111111"}},
             {"title":"expiry date","id":"expiry","value":{"monthYear":202711}},
             {"title":"cardholder name","id":"cardholder","value":{"string":"A Person"}}]}]}}
        ]},
        {"attrs":{"uuid":"V2","name":"Shared","type":"E"},"items":[
          {"uuid":"I1","createdAt":1,"updatedAt":2,"state":"active","categoryUuid":"006",
           "overview":{"title":"Passport scan"},"details":{"documentAttributes":{"fileName":"p.png","documentId":"doc1","decryptedSize":10}}}
        ]}
      ]}]}
    """.trimIndent()

    private fun pux(): ByteArray = ByteArrayOutputStream().also { bytes ->
        ZipOutputStream(bytes).use { z ->
            z.putNextEntry(ZipEntry("export.attributes")); z.write("""{"version":3}""".toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("export.data")); z.write(exportData.toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("files/doc1__p.png")); z.write(ByteArray(10)); z.closeEntry()
        }
    }.toByteArray()

    private fun session(): VaultSession {
        var now = 1_731_700_000_000L
        return VaultSession(VaultKeys.of(Phrase.generate()), "dev0000000000001", FileFolder(tmp.newFolder()),
            FileFolder(tmp.newFolder()), { now++ }).also { it.refresh() }
    }

    @Test fun readsA1puxCompletely() {
        val b = Import.read("export.1pux") { ByteArrayInputStream(pux()) }
        assertEquals("1Password", b.source)
        assertEquals(4, b.items.size)
        val bank = b.items.first { it.draft.title == "Bank" }
        assertEquals("me@example.org", bank.draft.user)
        assertEquals("Current-1", bank.draft.password)
        assertEquals(listOf("https://bank.example.com/login", "https://m.bank.example.com"), bank.draft.urls)
        assertTrue(bank.draft.totp.startsWith("otpauth://"))
        assertEquals("call **before** noon", bank.draft.notes)
        val f = bank.draft.fields.associateBy { it.name }
        assertEquals("1234", f["PIN"]!!.value); assertTrue(f["PIN"]!!.hidden)
        assertEquals("branch 42", f["branch"]!!.value)
        assertEquals("2010-01-01", f["Since"]!!.value)
        assertTrue(f["Odd"]!!.value.contains("\"a\":1"))           // unknown kinds come over as text
        // tags are tags, and with more than one vault in the export the vault's name is one too
        assertEquals(Marks(favourite = true, tags = listOf("money", "home", "Private"), archived = false), bank.marks)
        assertEquals(1_600_000_000_000L, bank.created); assertEquals(1_700_000_000_000L, bank.changed)
        assertEquals(listOf("Older-0", "Old-1"), bank.history.map { it.second })

        val note = b.items.first { it.draft.title == "Locker code" }
        assertTrue(note.marks!!.archived); assertFalse("archived is not deleted", note.deleted)
        assertEquals(EntryVersion.KIND_NOTE, note.draft.kind)

        val card = b.items.first { it.draft.title == "Visa" }
        val cf = card.draft.fields.associateBy { it.name }
        assertEquals("a card is a card", Kinds.CARD, card.draft.kind)
        assertTrue(cf[Kinds.CARD_NUMBER]!!.hidden); assertEquals("4111111111111111", cf[Kinds.CARD_NUMBER]!!.value)
        assertEquals("11/2027", cf[Kinds.EXPIRES]!!.value); assertEquals("A Person", cf["Cardholder"]!!.value)
        assertEquals(listOf("Cardholder", Kinds.CARD_NUMBER, Kinds.EXPIRES), card.draft.fields.map { it.name })

        // Same item uuid in two vaults = two items.
        assertEquals(2, b.items.map { it.sourceKey }.count { it.endsWith("/I1") })
        // the file the archive holds for an item comes with it (2026-12-15), so nothing is warned of
        assertEquals(emptyList<String>(), b.warnings - Import.PASSKEYS_LEFT)
        assertEquals(1, b.fileCount); assertEquals(1, b.items.single { it.files.isNotEmpty() }.files.size)
    }

    @Test fun importsIntoTheVaultWithHistoryAndArchiveAndIsIdempotent() {
        val s = session()
        val b = Import.read("export.1pux") { ByteArrayInputStream(pux()) }
        val r = s.importItems(b.items)
        assertEquals(4, r.added)
        val bank = s.state.live.first { it.current.title == "Bank" }
        assertEquals(listOf("Older-0", "Old-1", "Current-1"), bank.versions.map { it.password })
        assertTrue("archived there, archived here", s.state.archived.any { it.current.title == "Locker code" })
        assertEquals(0, s.state.bin.size); assertEquals(3, s.state.kept.size)

        val again = s.importItems(Import.read("export.1pux") { ByteArrayInputStream(pux()) }.items)
        assertEquals(0, again.added); assertEquals(0, again.updated); assertEquals(4, again.unchanged)
        assertEquals(3, bank.versions.size)
        assertEquals(4, s.state.entries.size)
    }

    @Test fun aChangedItemBecomesANewVersionNotADuplicate() {
        val s = session()
        s.importItems(Import.read("e.1pux") { ByteArrayInputStream(pux()) }.items)
        val changed = Import.onePuxData(org.json.JSONObject(exportData.replace("Current-1", "Current-2")))
        val r = s.importItems(changed.items)
        assertEquals(1, r.updated); assertEquals(0, r.added)
        assertEquals("Current-2", s.state.live.first { it.current.title == "Bank" }.current.password)
    }

    @Test fun onePassword8Csv() {
        val csv = "Title,Url,Username,Password,OTPAuth,Favorite,Archived,Tags,Notes\n" +
            "Mail,https://mail.example.org,me,\"p,w\"\"q\",,true,false,work,\"two\nlines\"\n" +
            "Old,https://old.example.org,me,x,,false,true,,\n"
        val b = Import.csv(csv)
        assertEquals("1Password (CSV)", b.source)
        val mail = b.items.first()
        assertEquals("p,w\"q", mail.draft.password)
        assertEquals("two\nlines", mail.draft.notes)
        assertEquals(emptyList<String>(), mail.draft.fields.map { it.name })
        assertEquals(Marks(favourite = true, tags = listOf("work"), archived = false), mail.marks)
        assertTrue(b.items[1].marks!!.archived); assertFalse(b.items[1].deleted)
        assertFalse(b.items[1].draft.fields.any { it.name == "Favorite" })
    }

    @Test fun otherManagersCsv() {
        val bitwarden = Import.csv("folder,favorite,type,name,notes,fields,reprompt,login_uri,login_username,login_password,login_totp\n" +
            ",,login,Shop,,\"pin: 9\",0,https://shop.example,me,secret,JBSWY3DPEHPK3PXP\n" +
            ",,note,Wifi,the code is 7,,0,,,,\n")
        assertEquals("Shop", bitwarden.items[0].draft.title)
        assertEquals("secret", bitwarden.items[0].draft.password)
        assertEquals("JBSWY3DPEHPK3PXP", bitwarden.items[0].draft.totp)
        assertEquals(EntryVersion.KIND_NOTE, bitwarden.items[1].draft.kind)

        val chrome = Import.csv("name,url,username,password,note\nsite,https://a.example.com/,u,p,\n")
        assertEquals("p", chrome.items[0].draft.password)

        val firefox = Import.csv("\"url\",\"username\",\"password\",\"httpRealm\",\"formActionOrigin\",\"guid\",\"timeCreated\",\"timeLastUsed\",\"timePasswordChanged\"\n" +
            "\"https://www.example.net\",\"u\",\"p\",,\"https://www.example.net\",\"{abc}\",\"1\",\"2\",\"3\"\n")
        assertEquals("example.net", firefox.items[0].draft.title)    // no title column: named by its site
    }

    @Test fun identicalCsvRowsStayTwoAndReorderingDoesNotDouble() {
        val s = session()
        val a = "name,url,username,password\nx,https://x.example,u,1\nx,https://x.example,u,1\ny,https://y.example,v,2\n"
        assertEquals(3, s.importItems(Import.csv(a).items).added)
        val reordered = "name,url,username,password\ny,https://y.example,v,2\nx,https://x.example,u,1\nx,https://x.example,u,1\n"
        val r = s.importItems(Import.csv(reordered).items)
        assertEquals(0, r.added); assertEquals(3, r.unchanged)
    }

    @Test fun refusesWhatIsNotAnExport() {
        assertTrue(runCatching { Import.csv("a,b\n1,2\n") }.isFailure)
        assertTrue(runCatching { Import.read("x.1pux") { ByteArrayInputStream(ByteArray(0)) } }.isFailure)
    }

    @Test fun hosts() {
        assertEquals("login.example.com", Import.hostOf("https://login.example.com/a?b"))
        assertEquals("example.com", Import.hostOf("www.example.com"))
        assertEquals(null, Import.hostOf("androidapp://com.example"))
        assertEquals(null, Import.hostOf("localhost"))
    }
}
