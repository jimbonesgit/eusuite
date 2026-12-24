package com.eumeter.keys.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * A LOGIN THAT WAS IN 1PASSWORD IS IN EUSAFE AFTER THE IMPORT, OR THE IMPORT SAYS BY NAME THAT IT IS NOT, AND WHY
 * (2026-12-23, Jim, after his own full export: "dont see the github entry"). Made-up .1pux files, built here to
 * 1Password's published layout (accounts, vaults, items; overview, details, loginFields, sections), one for every
 * shape in which an item could be dropped or put out of sight without a word: a login with a password AND a
 * one-time code in a section, a passkey's mark, several websites and tags; a second vault and a second account;
 * archived and trashed items; two logins of one site; one name twice; a field of a kind nobody knows; an item
 * with no id; an entry of the list that is no item at all. Never tried on a real 1Password export: nobody here has one.
 */
class OnePuxShapesTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun login(uuid: String?, title: String, user: String = "jim-made-up", password: String = "made-up-pw-$title", urls: List<String> = emptyList(),
                      tags: List<String> = emptyList(), sections: JSONArray = JSONArray(), state: String? = "active", category: String = "001",
                      more: (JSONObject) -> Unit = {}): JSONObject = JSONObject().apply {
        if (uuid != null) put("uuid", uuid)
        put("favIndex", 0).put("createdAt", 1_700_000_000).put("updatedAt", 1_760_000_000).put("categoryUuid", category)
        if (state != null) put("state", state)
        put("overview", JSONObject().put("title", title).put("subtitle", user).put("url", urls.firstOrNull().orEmpty())
            .put("urls", JSONArray(urls.map { JSONObject().put("label", "website").put("url", it) })).put("tags", JSONArray(tags)))
        put("details", JSONObject().put("notesPlain", "").put("sections", sections).put("passwordHistory", JSONArray())
            .put("loginFields", JSONArray().put(JSONObject().put("value", user).put("id", "").put("name", "username").put("fieldType", "T").put("designation", "username"))
                .put(JSONObject().put("value", password).put("id", "").put("name", "password").put("fieldType", "P").put("designation", "password"))))
        more(this)
    }
    private fun section(title: String, vararg fields: JSONObject) = JSONObject().put("title", title).put("name", "Section_made_up").put("fields", JSONArray(fields.toList()))
    private fun field(title: String, kind: String, value: Any?) = JSONObject().put("title", title).put("id", "made_up_" + title.lowercase().replace(' ', '_')).put("value", JSONObject().put(kind, value))
        .put("guarded", false).put("multiline", false)
    private fun vault(uuid: String, name: String, vararg items: Any) = JSONObject().put("attrs", JSONObject().put("uuid", uuid).put("name", name).put("type", "U")).put("items", JSONArray(items.toList()))
    private fun export(vararg accounts: List<JSONObject>) = JSONObject().put("accounts", JSONArray(accounts.mapIndexed { i, vaults ->
        JSONObject().put("attrs", JSONObject().put("accountName", "Made-up account ${i + 1}").put("uuid", "ACCT$i")).put("vaults", JSONArray(vaults)) }))
    private fun pux(data: JSONObject): ByteArray = ByteArrayOutputStream().also { b -> ZipOutputStream(b).use { z ->
        z.putNextEntry(ZipEntry("export.attributes")); z.write("""{"version":3,"description":"1Password Unencrypted Export","createdAt":1760000000}""".toByteArray()); z.closeEntry()
        z.putNextEntry(ZipEntry("export.data")); z.write(data.toString().toByteArray()); z.closeEntry() } }.toByteArray()
    private fun read(data: JSONObject) = Import.read("Made-up export.1pux") { pux(data).inputStream() }

    private var clock = 1_800_000_000_000L
    private fun session(): VaultSession = VaultSession(VaultKeys.of(ByteArray(32) { (it * 5 + 2).toByte() }), "dev000000000000a",
        FileFolder(File(tmp.newFolder(), "local").also { it.mkdirs() }), null, { clock += 1000; clock }, Hard.Seeded(7)).also { it.refresh() }

    /** GitHub as 1Password keeps it: a Login with a password, a one-time code in a section, a passkey's mark, two websites and tags. */
    private val github = login("GH000000000000000000000001", "GitHub", urls = listOf("https://github.com/login", "https://gist.github.com"), tags = listOf("Code", "Work"),
        sections = JSONArray().put(section("", field("one-time password", "totp", "otpauth://totp/GitHub:jim-made-up?secret=JBSWY3DPEHPK3PXP&issuer=GitHub"),
            field("recovery codes", "concealed", "made-up-recovery-1 made-up-recovery-2"), field("saved on", "string", "the made-up laptop"))),
        more = { it.getJSONObject("details").put("passkey", JSONObject().put("createdAt", 1_750_000_000).put("rpId", "github.com").put("userHandle", "bWFkZS11cA")) })

    @Test fun aLoginWithAPasswordAOneTimeCodeAPasskeyMarkTwoSitesAndTagsComesInWhole() {
        val b = read(export(listOf(vault("V1", "Personal", github))))
        val it = b.items.single()
        assertEquals(EntryVersion.KIND_LOGIN, it.draft.kind)
        assertEquals("GitHub", it.draft.title); assertEquals("jim-made-up", it.draft.user); assertEquals("made-up-pw-GitHub", it.draft.password)
        assertEquals(listOf("https://github.com/login", "https://gist.github.com"), it.draft.urls)
        assertNotNull("the one-time code is the login's own code", Totp.parse(it.draft.totp))
        assertEquals(listOf("Code", "Work"), it.marks!!.tags)
        assertFalse(it.deleted); assertFalse(it.marks!!.archived)
        assertEquals("what the section held is kept, the secret hidden", listOf("recovery codes" to true, "saved on" to false), it.draft.fields.map { f -> f.name to f.hidden })
        assertTrue(b.missed.isEmpty())
        // the passkey itself is not in the file: said, and said by name
        assertTrue(b.warnings.any { w -> w.contains("had a passkey") && w.contains("GitHub") })
        assertTrue(Import.PASSKEYS_LEFT in b.warnings)
        // nothing of the passkey's mark became a field
        assertTrue(it.draft.fields.none { f -> f.value.contains("bWFkZS11cA") || f.name.contains("passkey", ignoreCase = true) })
        // and it is in the vault, live, among the logins, and found by its name
        val s = session(); s.importItems(b.items, from = b.source, strangers = true)
        assertEquals(listOf("GitHub"), s.state.logins.map { h -> h.current.title })
        assertTrue(Kinds.matches(s.state.kept.single().current, "github"))
    }

    @Test fun everyVaultOfEveryAccountIsReadAndSaysWhichItWas() {
        val b = read(export(
            listOf(vault("V1", "Personal", login("A1", "Made-up Mail")), vault("V2", "Work", github)),
            listOf(vault("V3", "Family", login("C1", "Made-up Shop"))),
        ))
        assertEquals(setOf("Made-up Mail", "GitHub", "Made-up Shop"), b.items.map { it.draft.title }.toSet())
        assertEquals("each is tagged with the vault it was in", listOf("Code", "Work", "Work"), b.items.single { it.draft.title == "GitHub" }.marks!!.tags)
        assertTrue(b.left.single().contains("3"))
        val s = session(); val r = s.importItems(b.items, from = b.source, strangers = true)
        assertEquals(3, r.added); assertEquals(3, s.state.logins.size)
    }

    @Test fun archivedAndTrashedArriveOutOfTheListsAndEverythingElseStaysInThem() {
        val b = read(export(listOf(vault("V1", "Personal",
            login("L1", "Live one"), login("L2", "No state said", state = null), login("L3", "A state nobody knows", state = "somethingNew"),
            login("AR", "Put away", state = "archived"), login("T1", "Binned the old way", more = { it.put("trashed", true) }), login("T2", "Binned by state", state = "trashed")))))
        val s = session(); s.importItems(b.items, from = b.source, strangers = true)
        assertEquals("only what 1Password says is archived or binned leaves the lists: a state nobody knows is a live entry",
            setOf("Live one", "No state said", "A state nobody knows"), s.state.logins.map { it.current.title }.toSet())
        assertEquals(listOf("Put away"), s.state.archived.map { it.current.title })
        assertEquals(setOf("Binned the old way", "Binned by state"), s.state.binShown.map { it.versions.last { v -> !v.deleted || v.title.isNotEmpty() }.title }.toSet())
        // looked at afterwards: every one of the six is named with where it is
        val id = Imports.of(s.state).single().id
        val after = Imports.brought(s.state, id)
        assertEquals(6, after.size)
        assertEquals(mapOf(Imports.Stands.HERE to 3, Imports.Stands.ARCHIVED to 1, Imports.Stands.DELETED to 2), after.groupingBy { it.stands }.eachCount())
    }

    @Test fun twoLoginsOfOneSiteAndOneNameTwiceAreAllKept() {
        val b = read(export(listOf(vault("V1", "Personal",
            login("G1", "GitHub", user = "jim-made-up", urls = listOf("https://github.com")),
            login("G2", "GitHub", user = "jim-made-up-work", urls = listOf("https://github.com")),
            login("G3", "GitHub", user = "jim-made-up", urls = listOf("https://github.com")),          // the very same name, user and site, twice
            login("G4", "github.com", user = "jim-made-up", password = "made-up-other", urls = listOf("https://github.com"))))))
        val s = session()
        // one of them was typed here before, and one more made by a passkey's sign-up: the file's are still all brought in
        s.save(null, EntryDraft(title = "GitHub", user = "jim-made-up", password = "typed-here-before", urls = listOf("https://github.com")))
        val plan = s.planImport(b.items)
        assertTrue("none is dropped as a double of another", plan.none { it.doing == VaultSession.Doing.TWIN || it.doing == VaultSession.Doing.SAME || it.doing == VaultSession.Doing.NOT_TAKEN })
        val r = s.importItems(b.items, from = b.source, strangers = true)
        assertEquals(4, r.added)
        assertEquals(5, s.state.logins.size)
        // the same file again: nothing twice
        val again = s.importItems(read(export(listOf(vault("V1", "Personal",
            login("G1", "GitHub", user = "jim-made-up", urls = listOf("https://github.com")),
            login("G2", "GitHub", user = "jim-made-up-work", urls = listOf("https://github.com")),
            login("G3", "GitHub", user = "jim-made-up", urls = listOf("https://github.com")),
            login("G4", "github.com", user = "jim-made-up", password = "made-up-other", urls = listOf("https://github.com")))))).items, from = "1Password", strangers = true)
        assertEquals(0, again.added); assertEquals(4, again.unchanged); assertEquals(5, s.state.logins.size)
    }

    @Test fun anEntryExactlyLikeOneAlreadyHereIsSkippedAndSaidByName() {
        val one = login("G1", "GitHub", urls = listOf("https://github.com"))
        val b = read(export(listOf(vault("V1", "Personal", one))))
        val s = session()
        s.save(null, b.items.single().draft)                     // typed here before, letter for letter what the file says
        val plan = s.planImport(b.items)
        assertEquals(VaultSession.Doing.TWIN, plan.single().doing)
        assertEquals("the look names it: it is here already", "GitHub", plan.single().here!!.title)
        assertEquals(1, s.importItems(b.items, from = b.source, strangers = true).twins)
        assertEquals(1, s.state.logins.size)
    }

    @Test fun whatThisReaderDoesNotKnowIsKeptAsItIsOrNamedNeverDropped() {
        val odd = login("O1", "Odd fields", sections = JSONArray()
            .put(section("extras", field("colour", "menu", "amber"), field("linked", "reference", "SOMEOTHERITEMUUID"), field("made-up kind", "somethingNew", "kept as text"),
                JSONObject().put("title", "bare value").put("id", "bare").put("value", "not wrapped in a kind"),
                JSONObject().put("title", "no value at all").put("id", "none"))))
        val unknownCategory = login("O2", "A kind 1Password adds next year", category = "999")
        val noId = login(null, "No id A", urls = listOf("https://a.example.org")); val noId2 = login(null, "No id B", urls = listOf("https://b.example.org"))
        val noId3 = login(null, "No id A", urls = listOf("https://a.example.org"))        // even the same name, site and user again
        val b = read(export(listOf(vault("V1", "Personal", odd, unknownCategory, noId, noId2, noId3, "not an item", JSONObject().put("uuid", "E1").put("overview", "not an overview")))))
        assertEquals(listOf("Odd fields", "A kind 1Password adds next year", "No id A", "No id B", "No id A", ""), b.items.map { it.draft.title })
        assertEquals(listOf("colour" to "amber", "linked" to "SOMEOTHERITEMUUID", "made-up kind" to "kept as text", "bare value" to "not wrapped in a kind"),
            b.items[0].draft.fields.map { it.name to it.value })
        assertEquals("a category nobody knows with a username and password is a login", EntryVersion.KIND_LOGIN, b.items[1].draft.kind)
        // the one entry of the list that is no item is named, with why: not passed over
        assertEquals(listOf("Entry 6"), b.missed.map { it.name })
        assertTrue(b.missed.single().why.contains("not an item"))
        // items without an id are each their own entry, the first time and every time after
        val s = session(); val r = s.importItems(b.items, from = b.source, strangers = true)
        assertEquals(6, r.added); assertEquals(6, s.state.live.size)
        assertEquals(0, s.importItems(read(export(listOf(vault("V1", "Personal", odd, unknownCategory, noId, noId2, noId3, "not an item", JSONObject().put("uuid", "E1").put("overview", "not an overview"))))).items,
            from = "1Password", strangers = true).added)
        assertEquals(6, s.state.live.size)
    }

    /** The fresh hostile read of 2026-12-23: what could still go unsaid, or come in where a search reads it. */
    @Test fun aSecondPasswordAValueOfTwoKindsAndAKeyWrittenAsTextAreKeptAndHidden() {
        val two = login("H1", "Two passwords", password = "made-up-first", sections = JSONArray().put(section("more",
            field("made-up kind", "somethingNew", "nobody says this is not a secret"),
            field("code as text", "string", "otpauth://totp/Made-up?secret=MADEUPMADEUPMADE"),
            JSONObject().put("title", "both").put("id", "both").put("value", JSONObject().put("string", "the shown half").put("concealed", "the hidden half"))))) {
            it.getJSONObject("details").put("password", "made-up-second")
        }
        val binned = login("H2", "Binned by a one", state = null) { it.put("trashed", 1) }
        val b = read(export(listOf(vault("V1", "Personal", two, binned))))
        val f = b.items[0].draft.fields.associate { it.name to (it.value to it.hidden) }
        assertEquals("made-up-first", b.items[0].draft.password)
        assertEquals("the item's own password, where it differs from the login field's, is kept", "made-up-second" to true, f["Password (the item's own)"])
        assertEquals("a kind nobody knows is hidden", "nobody says this is not a secret" to true, f["made-up kind"])
        assertEquals("a code's key written as text is hidden", true, f["code as text"]?.second)
        assertEquals("the shown half" to false, f["both"]); assertEquals("the hidden half" to true, f["both (concealed)"])
        assertTrue(b.items[1].deleted)
        // and the search finds none of the hidden ones
        val v = EntryVersion(JSONObject().put("uid", "u-two").put("kind", b.items[0].draft.kind).put("title", "Two passwords").put("user", "jim-made-up")
            .put("fields", JSONArray(b.items[0].draft.fields.map { JSONObject().put("name", it.name).put("value", it.value).put("hidden", it.hidden) })), "")
        for (w in listOf("made-up-second", "nobody", "MADEUPMADEUPMADE", "hidden half")) assertFalse(w, Kinds.matches(v, w))
        assertTrue(Kinds.matches(v, "shown half"))
    }

    @Test fun itemsWithNoIdAreCountedInTheirOwnVaultSoTheVaultsOrderChangesNothing() {
        fun same() = login(null, "No id twin", urls = listOf("https://a.example.org"))
        val ab = read(export(listOf(vault("VA", "First", same()), vault("VB", "Second", same()))))
        val ba = read(export(listOf(vault("VB", "Second", same()), vault("VA", "First", same()))))
        assertEquals(ab.items.map { it.sourceKey }.toSet(), ba.items.map { it.sourceKey }.toSet())
        assertEquals(2, ab.items.map { it.sourceKey }.toSet().size)
    }

    @Test fun aFileThatIsNotWholeIsRefusedWithoutAWordOfWhatItHolds() {
        val e = runCatching { Import.read("export.data") { "{\"accounts\": [{\"vaults\": [{\"items\": [{\"made-up-secret-in-the-file\": ".toByteArray().inputStream() } }.exceptionOrNull()
        assertNotNull(e); assertFalse(e!!.message.orEmpty(), e.message.orEmpty().contains("made-up-secret"))
    }

    @Test fun anItemThatCannotBeReadIsNamedAndTheRestComeIn() {
        // (a list where an object is expected, deep inside one item: whatever the reader makes of it, the others are not lost with it)
        val broken = login("B1", "Broken inside", more = { it.getJSONObject("details").put("sections", JSONArray().put(JSONObject().put("fields", JSONArray().put(JSONObject().put("value", JSONObject().put("address", 7)))))) })
        val b = read(export(listOf(vault("V1", "Personal", login("A1", "Before it"), broken, login("A2", "After it")))))
        assertEquals(3, b.items.size + b.missed.size)
        assertTrue(b.items.map { it.draft.title }.containsAll(listOf("Before it", "After it")))
        assertTrue("it came in, or it is named", b.items.any { it.draft.title == "Broken inside" } || b.missed.any { it.name == "Broken inside" })
    }
}
