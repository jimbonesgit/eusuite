package com.eumeter.eureferences

import java.io.File
import java.sql.Connection
import java.sql.DriverManager

/**
 * A MADE-UP ZOTERO DATA FOLDER, in the shape a real one has, for the tests and for trying the window: nobody's library
 * is ever read to make it (rule: Jim's Zotero is never opened by a test or a helper). `zotero.sqlite` with the tables
 * and columns of Zotero 6/7 as they are known from Zotero's own schema files, written down from memory; `storage/<key>/`
 * with small made-up PDFs; a profile whose `prefs.js` names a base folder for linked files.
 *
 * What stands in it by name (the tests ask for these):
 * - "My Library": Thesis › Chapter 2, Thesis › Chapter 10 › Methods › Sediment cores (four deep), archive (lower case, to
 *   see Zotero's order), Empty shelf, Zebra crossings; "Old drafts" in the trash.
 * - Okafor 2019 (in two collections; a stored PDF, a snapshot, a note, a manual and an automatic tag, a highlight,
 *   related to Tanaka), Tanaka 2018 (a book; two linked files, one by the base folder, one absolute), Brandt 2021 (a
 *   chapter whose stored PDF is not on this computer; a link to a page), an unfiled conference paper by an institution,
 *   a note standing alone, a PDF standing alone, an article in the trash, a thesis, a report, a web page, a preprint.
 * - A group library "Estuary reading group" with a collection and a work; a feed, which is nobody's library.
 * - A saved search, tag colours.
 * - With [extra], that many more journal articles spread over [extraFolders] more collections, [extraFiles] of them
 *   with a stored PDF.
 */
class MadeUpZotero(val home: File, val dir: File = File(home, "Zotero"), val userId: String = "1234567") {
    val database = File(dir, "zotero.sqlite")
    val base = File(home, "Papers")
    private var nextItem = 1; private var nextValue = 1; private var nextCreator = 1; private var nextTag = 1; private var nextColl = 1
    private val fields = LinkedHashMap<String, Int>(); private val types = LinkedHashMap<String, Int>(); private val roles = LinkedHashMap<String, Int>()
    private val values = HashMap<String, Int>(); private val tagIds = HashMap<String, Int>(); private val creatorIds = HashMap<String, Int>()
    val itemId = HashMap<String, Int>(); val collId = HashMap<String, Int>()

    fun open(): Connection { Class.forName("org.sqlite.JDBC"); return DriverManager.getConnection("jdbc:sqlite:" + database.path) }

    fun build(extra: Int = 0, extraFolders: Int = 0, extraFiles: Int = 0, profile: Boolean = true): MadeUpZotero {
        dir.mkdirs(); database.delete()
        if (profile) {
            File(home, ".zotero/zotero/abc123.default").mkdirs()
            File(home, ".zotero/zotero/profiles.ini").writeText("[General]\nStartWithLastProfile=1\n\n[Profile0]\nName=default\nIsRelative=1\nPath=abc123.default\nDefault=1\n")
            File(home, ".zotero/zotero/abc123.default/prefs.js").writeText("// Mozilla User Preferences\nuser_pref(\"extensions.zotero.baseAttachmentPath\", \"${base.path}\");\nuser_pref(\"extensions.zotero.useDataDir\", ${dir != File(home, "Zotero")});\nuser_pref(\"extensions.zotero.dataDir\", \"${dir.path}\");\n")
        }
        open().use { c ->
            c.autoCommit = false
            c.createStatement().use { s -> for (q in SCHEMA.split(";").map { it.trim() }.filter { it.isNotEmpty() }) s.executeUpdate(q) }
            for ((i, t) in TYPES.withIndex()) { types[t] = i + 1; exec(c, "INSERT INTO itemTypes VALUES (?, ?, NULL, 1)", i + 1, t); exec(c, "INSERT INTO itemTypesCombined VALUES (?, ?, 1, 0)", i + 1, t) }
            for ((i, f) in FIELDS.withIndex()) { fields[f] = i + 1; exec(c, "INSERT INTO fields VALUES (?, ?, NULL)", i + 1, f); exec(c, "INSERT INTO fieldsCombined VALUES (?, ?, NULL, NULL, 0)", i + 1, f) }
            for ((i, r) in ROLES.withIndex()) { roles[r] = i + 1; exec(c, "INSERT INTO creatorTypes VALUES (?, ?)", i + 1, r) }
            exec(c, "INSERT INTO version VALUES ('userdata', 122)"); exec(c, "INSERT INTO version VALUES ('system', 32)")
            exec(c, "INSERT INTO libraries VALUES (1, 'user', 1, 1, 10, 0, 0, 0)"); exec(c, "INSERT INTO libraries VALUES (2, 'group', 1, 1, 4, 0, 0, 0)"); exec(c, "INSERT INTO libraries VALUES (3, 'feed', 0, 0, 0, 0, 0, 0)")
            exec(c, "INSERT INTO groups VALUES (4711, 2, 'Estuary reading group', 'made up', 3)")
            exec(c, "INSERT INTO settings VALUES ('account', 'userID', ?)", userId); exec(c, "INSERT INTO settings VALUES ('account', 'localUserKey', 'aB3dE9fG')"); exec(c, "INSERT INTO settings VALUES ('account', 'username', 'made-up')")
            exec(c, "INSERT INTO syncedSettings VALUES ('tagColors', 1, ?, 1, 1)", """[{"name":"sediment","color":"#FF6666"},{"name":"to read","color":"#5fb236"}]""")
            exec(c, "INSERT INTO relationPredicates VALUES (1, 'dc:relation')"); exec(c, "INSERT INTO relationPredicates VALUES (2, 'owl:sameAs')")
            exec(c, "INSERT INTO savedSearches VALUES (1, 'Unread 2024', '2024-01-01 00:00:00', 1, 'SRCH0001', 1, 1)")

            // collections
            coll(c, "THESIS01", "Thesis", null); coll(c, "CHAP0010", "Chapter 10", "THESIS01"); coll(c, "CHAP0002", "Chapter 2", "THESIS01")
            coll(c, "METH0001", "Methods", "CHAP0010"); coll(c, "CORE0001", "Sediment cores", "METH0001")
            coll(c, "ZEBR0001", "Zebra crossings", null); coll(c, "ARCH0001", "archive", null); coll(c, "EMPT0001", "Empty shelf", null)
            coll(c, "OLDD0001", "Old drafts", null); exec(c, "INSERT INTO deletedCollections VALUES (?, '2026-11-01 00:00:00')", collId.getValue("OLDD0001"))
            coll(c, "GRPC0001", "Shared readings", null, 2); coll(c, "GRPC0002", "Week 1", "GRPC0001", 2)

            // works
            item(c, "OKAFOR19", "journalArticle", mapOf("title" to "Tidal memory in estuarine sediments", "publicationTitle" to "Journal of Coastal Studies", "volume" to "12", "issue" to "3", "pages" to "45-67",
                "date" to "2019-03-04 4 March 2019", "DOI" to "10.5555/jcs.2019.0345", "url" to "https://example.org/okafor2019", "accessDate" to "2026-01-05 10:00:00", "abstractNote" to "A made-up abstract.", "extra" to "PMID: 99999999", "journalAbbreviation" to "J. Coast. Stud."),
                listOf(Triple("author", "Okafor", "Jane A."), Triple("author", "Lindqvist", "Bo"), Triple("author", "Marchetti", "Carla")), added = "2024-02-01 09:00:00", modified = "2025-05-05 12:00:00")
            item(c, "TANAKA18", "book", mapOf("title" to "The slow archive: Notes on keeping", "publisher" to "Harbour Lane Press", "place" to "Leeds", "edition" to "2", "date" to "2018-00-00 2018", "ISBN" to "978-0-306-40615-7", "numPages" to "312"),
                listOf(Triple("author", "Tanaka", "Hiro")), added = "2024-02-02 09:00:00")
            item(c, "BRANDT21", "bookSection", mapOf("title" to "Ledgers of the shore", "bookTitle" to "Keeping accounts of water", "publisher" to "Quay Books", "place" to "Hull", "pages" to "201-230", "date" to "2021-00-00 2021"),
                listOf(Triple("author", "Brandt", "Mila"), Triple("editor", "Ferreira", "Luís"), Triple("bookAuthor", "Nowak", "Ewa")), added = "2024-02-03 09:00:00")
            item(c, "MARCH20A", "conferencePaper", mapOf("title" to "Counting gulls by ear", "proceedingsTitle" to "Proceedings of the Made-up Shore Meeting", "conferenceName" to "Made-up Shore Meeting", "date" to "2020-06-00 June 2020", "place" to "Oban"),
                listOf(Triple("author", "Northern Rivers Health Organization", "")), single = setOf(0), added = "2024-02-04 09:00:00")
            item(c, "THESIS22", "thesis", mapOf("title" to "Silt and memory", "university" to "University of Somewhere", "thesisType" to "PhD thesis", "date" to "2022-00-00 2022"), listOf(Triple("author", "Lindqvist", "Bo")), added = "2024-02-05 09:00:00")
            item(c, "REPORT23", "report", mapOf("title" to "The state of the made-up estuary", "institution" to "Shore Trust", "reportNumber" to "17", "date" to "2023-11-02 2 November 2023"), listOf(Triple("author", "Marchetti", "Carla")), added = "2024-02-06 09:00:00")
            item(c, "WEBPAGE1", "webpage", mapOf("title" to "Tide tables explained", "websiteTitle" to "Made-up Tides", "url" to "https://example.org/tides", "accessDate" to "2025-12-01 08:00:00"), emptyList(), added = "2024-02-07 09:00:00")
            item(c, "PREPRNT1", "preprint", mapOf("title" to "Tidal memory in estuarine sediments: a preprint", "repository" to "MadeUpRxiv", "date" to "2018-11-00 November 2018", "DOI" to "10.5555/rxiv.2018.11"), listOf(Triple("author", "Okafor", "Jane A.")), added = "2024-02-08 09:00:00")
            item(c, "TRASHED1", "journalArticle", mapOf("title" to "A paper thrown away", "date" to "2010-00-00 2010"), listOf(Triple("author", "Gone", "Ada")), added = "2024-02-09 09:00:00")
            exec(c, "INSERT INTO deletedItems VALUES (?, '2026-10-10 00:00:00')", itemId.getValue("TRASHED1"))
            item(c, "GRPITEM1", "journalArticle", mapOf("title" to "A paper the group reads", "publicationTitle" to "Shared Journal", "date" to "2024-00-00 2024"), listOf(Triple("author", "Ferreira", "Luís")), lib = 2, added = "2024-03-01 09:00:00")
            item(c, "FEEDITM1", "journalArticle", mapOf("title" to "From a feed, nobody's"), emptyList(), lib = 3)

            put(c, "OKAFOR19", "CHAP0002"); put(c, "OKAFOR19", "CORE0001"); put(c, "TANAKA18", "THESIS01"); put(c, "BRANDT21", "CHAP0010"); put(c, "THESIS22", "METH0001"); put(c, "REPORT23", "ZEBR0001")
            put(c, "PREPRNT1", "CHAP0002"); put(c, "TRASHED1", "THESIS01"); put(c, "GRPITEM1", "GRPC0002"); put(c, "WEBPAGE1", "OLDD0001")
            tag(c, "OKAFOR19", "sediment", 0); tag(c, "OKAFOR19", "tides", 1); tag(c, "TANAKA18", "to read", 0); tag(c, "BRANDT21", "sediment", 0)
            exec(c, "INSERT INTO itemRelations VALUES (?, 1, ?)", itemId.getValue("OKAFOR19"), "http://zotero.org/users/$userId/items/TANAKA18"); exec(c, "INSERT INTO itemRelations VALUES (?, 1, ?)", itemId.getValue("TANAKA18"), "http://zotero.org/users/$userId/items/OKAFOR19")

            // files: a stored PDF, a snapshot, linked files by the base folder and by a whole path, one not on this computer, a link to a page
            attach(c, "ATTPDF01", "OKAFOR19", 0, "application/pdf", "storage:Okafor et al. - 2019 - Tidal memory.pdf", "Full Text PDF"); stored("ATTPDF01", "Okafor et al. - 2019 - Tidal memory.pdf", pdf("Tidal memory in estuarine sediments"))
            attach(c, "ATTSNAP1", "OKAFOR19", 1, "text/html", "storage:okafor2019.html", "Snapshot", url = "https://example.org/okafor2019"); stored("ATTSNAP1", "okafor2019.html", "<html><body><h1>Tidal memory</h1><p>made up</p></body></html>".toByteArray())
            File(base, "papers").mkdirs(); File(base, "papers/Tanaka 2018.pdf").writeBytes(pdf("The slow archive")); File(home, "Elsewhere").mkdirs(); File(home, "Elsewhere/Tanaka notes.pdf").writeBytes(pdf("Notes on Tanaka"))
            attach(c, "ATTBASE1", "TANAKA18", 2, "application/pdf", "attachments:papers/Tanaka 2018.pdf", "Tanaka 2018.pdf")
            attach(c, "ATTLINK1", "TANAKA18", 2, "application/pdf", File(home, "Elsewhere/Tanaka notes.pdf").path, "Tanaka notes.pdf")
            attach(c, "ATTMISS1", "BRANDT21", 0, "application/pdf", "storage:Brandt - 2021 - Ledgers of the shore.pdf", "Full Text PDF", sync = 0)
            attach(c, "ATTURL01", "BRANDT21", 3, "text/html", null, "The publisher's page", url = "https://example.org/brandt2021")
            attach(c, "ATTTRASH", "TRASHED1", 0, "application/pdf", "storage:gone.pdf", "PDF"); stored("ATTTRASH", "gone.pdf", pdf("gone"))
            attach(c, "ATTGRP01", "GRPITEM1", 0, "application/pdf", "storage:Ferreira - 2024.pdf", "PDF"); stored("ATTGRP01", "Ferreira - 2024.pdf", pdf("A paper the group reads"))
            attach(c, "SOLOPDF1", null, 0, "application/pdf", "storage:Scanned field notes.pdf", "Scanned field notes.pdf"); stored("SOLOPDF1", "Scanned field notes.pdf", pdf("Field notes")); put(c, "SOLOPDF1", "ARCH0001")

            // notes
            note(c, "NOTE0001", "OKAFOR19", "<div data-schema-version=\"8\"><p>The <strong>second</strong> core is the clear one.</p><ul><li>check depth</li></ul></div>")
            note(c, "NOTESOLO", null, "<p>Reading list for the spring</p><p>Start with Tanaka.</p>"); put(c, "NOTESOLO", "THESIS01"); tag(c, "NOTESOLO", "to read", 0)
            note(c, "NOTEEMPT", "TANAKA18", "")
            // a highlight in the stored PDF
            val a = item(c, "ANNOT001", "annotation", emptyMap(), emptyList())
            exec(c, "INSERT INTO itemAnnotations VALUES (?, ?, 1, NULL, ?, ?, '#ffd400', '3', '00002|000100|00200', ?, 0)", a, itemId.getValue("ATTPDF01"), "sediment remembers", "why?", """{"pageIndex":2,"rects":[[100,500,300,512]]}""")

            // many more, to see how fast it is
            val folders = ArrayList<String>()
            for (n in 0 until extraFolders) { val k = "X" + n.toString().padStart(7, '0'); val parent = if (n < 12) null else folders[(n * 7) % minOf(folders.size, n / 3 + 1)]; coll(c, k, "${TOPICS[n % TOPICS.size]} ${n / TOPICS.size + 1}", parent); folders += k }
            for (n in 0 until extra) {
                val k = "W" + n.toString().padStart(7, '0'); val y = 1975 + n % 50; val fam = FAMILIES[n % FAMILIES.size]; val fam2 = FAMILIES[(n * 13 + 5) % FAMILIES.size]
                // (a book has the fields Zotero gives a book: a publisher and a place, and no journal, volume or pages. Until 2026-12-25 every
                // ninth work was a "book" with a journal's fields, which Zotero cannot hold, and its entry came out in the form of a chapter:
                // "In Journal of Shorelines (Vol. 46, pp. 186-197)", the oddity a walk saw on "part 585".)
                val book = n % 9 == 0
                item(c, k, if (book) "book" else "journalArticle", mapOf("title" to "${ADJ[n % ADJ.size]} ${NOUNS[(n / 7) % NOUNS.size]} of the ${NOUNS[(n * 3) % NOUNS.size]}, part $n") +
                    (if (book) mapOf("publisher" to "${TOPICS[n % TOPICS.size]} Press", "place" to "Hull") else mapOf("publicationTitle" to "Journal of ${TOPICS[n % TOPICS.size]}", "volume" to "${n % 90 + 1}", "pages" to "${n % 400 + 1}-${n % 400 + 12}")) + mapOf("date" to "$y-${(n % 12 + 1).toString().padStart(2, '0')}-00 $y", "DOI" to "10.5555/made.up.$n", "abstractNote" to "Made-up abstract number $n about ${NOUNS[n % NOUNS.size]} and ${NOUNS[(n + 4) % NOUNS.size]}."),
                    listOf(Triple("author", fam, GIVEN[n % GIVEN.size]), Triple("author", fam2, GIVEN[(n + 3) % GIVEN.size])), added = "2025-${(n % 12 + 1).toString().padStart(2, '0')}-${(n % 28 + 1).toString().padStart(2, '0')} 10:${(n % 60).toString().padStart(2, '0')}:00")
                if (folders.isNotEmpty() && n % 5 != 0) { put(c, k, folders[n % folders.size]); if (n % 11 == 0) put(c, k, folders[(n * 3 + 1) % folders.size]) }
                if (n % 4 == 0) tag(c, k, TOPICS[n % TOPICS.size].lowercase(), n % 3 % 2)
                if (n < extraFiles) { val f = "$fam - $y - part $n.pdf"; attach(c, "F" + n.toString().padStart(7, '0'), k, 0, "application/pdf", "storage:$f", "Full Text PDF"); stored("F" + n.toString().padStart(7, '0'), f, pdf("Part $n")) }
            }
            c.commit()
        }
        return this
    }

    fun exec(c: Connection, sql: String, vararg v: Any?) = c.prepareStatement(sql).use { s -> for ((i, x) in v.withIndex()) s.setObject(i + 1, x); s.executeUpdate() }

    fun coll(c: Connection, key: String, name: String, parent: String?, lib: Int = 1) { val id = nextColl++; collId[key] = id; exec(c, "INSERT INTO collections VALUES (?, ?, ?, '2024-01-01 00:00:00', ?, ?, 1, 1)", id, name, parent?.let { collId.getValue(it) }, lib, key) }
    fun put(c: Connection, item: String, coll: String) = exec(c, "INSERT INTO collectionItems VALUES (?, ?, 0)", collId.getValue(coll), itemId.getValue(item))
    fun tag(c: Connection, item: String, name: String, type: Int) { val id = tagIds.getOrPut(name) { val n = nextTag++; exec(c, "INSERT INTO tags VALUES (?, ?)", n, name); n }; exec(c, "INSERT OR IGNORE INTO itemTags VALUES (?, ?, ?)", itemId.getValue(item), id, type) }

    fun item(c: Connection, key: String, type: String, f: Map<String, String>, creators: List<Triple<String, String, String>>, lib: Int = 1, single: Set<Int> = emptySet(), added: String = "2024-01-01 00:00:00", modified: String = added): Int {
        val id = nextItem++; itemId[key] = id
        exec(c, "INSERT INTO items VALUES (?, ?, ?, ?, ?, ?, ?, 1, 1)", id, types.getValue(type), added, modified, modified, lib, key)
        for ((k, v) in f) field(c, id, k, v)
        for ((n, x) in creators.withIndex()) { val (role, last, first) = x; val mode = if (n in single) 1 else 0
            val cid = creatorIds.getOrPut("$last\t$first\t$mode") { val i = nextCreator++; exec(c, "INSERT INTO creators VALUES (?, ?, ?, ?)", i, first, last, mode); i }
            exec(c, "INSERT INTO itemCreators VALUES (?, ?, ?, ?)", id, cid, roles.getValue(role), n) }
        return id
    }
    fun field(c: Connection, item: Int, name: String, value: String) {
        val v = values.getOrPut(value) { val n = nextValue++; exec(c, "INSERT INTO itemDataValues VALUES (?, ?)", n, value); n }
        exec(c, "INSERT OR REPLACE INTO itemData VALUES (?, ?, ?)", item, fields.getValue(name), v)
    }
    fun attach(c: Connection, key: String, parent: String?, mode: Int, type: String, path: String?, title: String, url: String? = null, sync: Int = 2, added: String = "2024-02-10 09:00:00") {
        val id = item(c, key, "attachment", listOfNotNull("title" to title, url?.let { "url" to it }).toMap(), emptyList(), lib = parent?.let { p -> if (p.startsWith("GRP")) 2 else 1 } ?: 1, added = added)
        exec(c, "INSERT INTO itemAttachments VALUES (?, ?, ?, ?, NULL, ?, ?, NULL, NULL, NULL)", id, parent?.let { itemId.getValue(it) }, mode, type, path, sync)
    }
    fun note(c: Connection, key: String, parent: String?, html: String) { val id = item(c, key, "note", emptyMap(), emptyList()); exec(c, "INSERT INTO itemNotes VALUES (?, ?, ?, ?)", id, parent?.let { itemId.getValue(it) }, html, NoteText.plain(html).lineSequence().firstOrNull().orEmpty()) }
    fun stored(key: String, name: String, bytes: ByteArray) { File(dir, "storage/$key").mkdirs(); File(dir, "storage/$key/$name").writeBytes(bytes) }

    companion object {
        /** A PDF of one page that says [words]: whole and readable, and a few hundred bytes. */
        fun pdf(words: String): ByteArray {
            val text = words.filter { it.code in 32..126 && it !in "()\\" }
            val stream = "BT /F1 18 Tf 72 720 Td ($text) Tj ET"
            val parts = listOf("<< /Type /Catalog /Pages 2 0 R >>", "<< /Type /Pages /Kids [3 0 R] /Count 1 >>", "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Contents 4 0 R /Resources << /Font << /F1 5 0 R >> >> >>",
                "<< /Length ${stream.length} >>\nstream\n$stream\nendstream", "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>")
            val sb = StringBuilder("%PDF-1.4\n"); val at = ArrayList<Int>()
            for ((i, p) in parts.withIndex()) { at += sb.length; sb.append("${i + 1} 0 obj\n$p\nendobj\n") }
            val x = sb.length; sb.append("xref\n0 ${parts.size + 1}\n0000000000 65535 f \n"); for (o in at) sb.append(o.toString().padStart(10, '0')).append(" 00000 n \n")
            sb.append("trailer\n<< /Size ${parts.size + 1} /Root 1 0 R /Info << /Title ($text) >> >>\nstartxref\n$x\n%%EOF\n")
            return sb.toString().toByteArray(Charsets.ISO_8859_1)
        }

        private val TYPES = listOf("annotation", "artwork", "attachment", "audioRecording", "bill", "blogPost", "book", "bookSection", "case", "computerProgram", "conferencePaper", "dataset", "dictionaryEntry", "document", "email",
            "encyclopediaArticle", "film", "forumPost", "hearing", "instantMessage", "interview", "journalArticle", "letter", "magazineArticle", "manuscript", "map", "newspaperArticle", "note", "patent", "podcast", "preprint",
            "presentation", "radioBroadcast", "report", "standard", "statute", "thesis", "tvBroadcast", "videoRecording", "webpage")
        private val FIELDS = listOf("title", "abstractNote", "publicationTitle", "bookTitle", "proceedingsTitle", "websiteTitle", "journalAbbreviation", "volume", "issue", "pages", "numPages", "date", "DOI", "ISBN", "ISSN", "url",
            "accessDate", "publisher", "place", "edition", "series", "seriesNumber", "language", "extra", "shortTitle", "libraryCatalog", "callNumber", "rights", "university", "thesisType", "institution", "reportNumber", "reportType",
            "conferenceName", "repository", "archiveID", "archive", "archiveLocation", "citationKey")
        private val ROLES = listOf("author", "editor", "translator", "contributor", "bookAuthor", "seriesEditor", "director", "interviewee")
        private val TOPICS = listOf("Sediment", "Tides", "Archives", "Memory", "Estuaries", "Ledgers", "Gulls", "Harbours", "Silt", "Shorelines", "Cores", "Currents")
        private val ADJ = listOf("Slow", "Tidal", "Hidden", "Quiet", "Shifting", "Buried", "Drifting", "Measured", "Borrowed", "Uncounted")
        private val NOUNS = listOf("memory", "sediment", "archive", "ledger", "shore", "estuary", "record", "current", "core", "harbour", "gull", "tide", "silt")
        private val FAMILIES = listOf("Okafor", "Tanaka", "Brandt", "Lindqvist", "Marchetti", "Ferreira", "Nowak", "García Márquez", "de Vries", "Ōta", "Müller", "O'Brien", "Haddad", "Kowalczyk", "Nguyen", "Ibekwe", "Sørensen")
        private val GIVEN = listOf("Jane A.", "Hiro", "Mila", "Bo", "Carla", "Luís", "Ewa", "Ada", "Tomás", "Yuki", "Signe")

        /**
         * Zotero's tables, as its `userdata.sql` and `system.sql` make them (Zotero 6/7), with the columns in their order.
         * Written from memory of those files: see docs/EUREFERENCES.md, "Zotero's folder", for what is sure and what is not.
         */
        val SCHEMA = """
            CREATE TABLE version (schema TEXT PRIMARY KEY, version INT NOT NULL);
            CREATE TABLE settings (setting TEXT, key TEXT, value, PRIMARY KEY (setting, key));
            CREATE TABLE syncedSettings (setting TEXT NOT NULL, libraryID INT NOT NULL, value NOT NULL, version INT NOT NULL DEFAULT 0, synced INT NOT NULL DEFAULT 0, PRIMARY KEY (setting, libraryID));
            CREATE TABLE libraries (libraryID INTEGER PRIMARY KEY, type TEXT NOT NULL, editable INT NOT NULL, filesEditable INT NOT NULL, version INT NOT NULL DEFAULT 0, storageVersion INT NOT NULL DEFAULT 0, lastSync INT NOT NULL DEFAULT 0, archived INT NOT NULL DEFAULT 0);
            CREATE TABLE groups (groupID INTEGER PRIMARY KEY, libraryID INT NOT NULL UNIQUE, name TEXT NOT NULL, description TEXT NOT NULL, version INT NOT NULL);
            CREATE TABLE itemTypes (itemTypeID INTEGER PRIMARY KEY, typeName TEXT, templateItemTypeID INT, display INT DEFAULT 1);
            CREATE TABLE itemTypesCombined (itemTypeID INT NOT NULL, typeName TEXT NOT NULL, display INT DEFAULT 1 NOT NULL, custom INT NOT NULL, PRIMARY KEY (itemTypeID));
            CREATE TABLE fields (fieldID INTEGER PRIMARY KEY, fieldName TEXT, fieldFormatID INT);
            CREATE TABLE fieldsCombined (fieldID INT NOT NULL, fieldName TEXT NOT NULL, label TEXT, fieldFormatID INT, custom INT NOT NULL, PRIMARY KEY (fieldID));
            CREATE TABLE items (itemID INTEGER PRIMARY KEY, itemTypeID INT NOT NULL, dateAdded TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, dateModified TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, clientDateModified TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, libraryID INT NOT NULL, key TEXT NOT NULL, version INT NOT NULL DEFAULT 0, synced INT NOT NULL DEFAULT 0, UNIQUE (libraryID, key));
            CREATE TABLE itemDataValues (valueID INTEGER PRIMARY KEY, value UNIQUE);
            CREATE TABLE itemData (itemID INT, fieldID INT, valueID, PRIMARY KEY (itemID, fieldID));
            CREATE TABLE itemNotes (itemID INTEGER PRIMARY KEY, parentItemID INT, note TEXT, title TEXT);
            CREATE TABLE itemAttachments (itemID INTEGER PRIMARY KEY, parentItemID INT, linkMode INT, contentType TEXT, charsetID INT, path TEXT, syncState INT DEFAULT 0, storageModTime INT, storageHash TEXT, lastProcessedModificationTime INT);
            CREATE TABLE itemAnnotations (itemID INTEGER PRIMARY KEY, parentItemID INT NOT NULL, type INTEGER NOT NULL, authorName TEXT, text TEXT, comment TEXT, color TEXT, pageLabel TEXT, sortIndex TEXT NOT NULL, position TEXT NOT NULL, isExternal INT NOT NULL);
            CREATE TABLE tags (tagID INTEGER PRIMARY KEY, name TEXT NOT NULL UNIQUE);
            CREATE TABLE itemTags (itemID INT NOT NULL, tagID INT NOT NULL, type INT NOT NULL, PRIMARY KEY (itemID, tagID));
            CREATE TABLE creatorTypes (creatorTypeID INTEGER PRIMARY KEY, creatorType TEXT);
            CREATE TABLE creators (creatorID INTEGER PRIMARY KEY, firstName TEXT, lastName TEXT, fieldMode INT, UNIQUE (lastName, firstName, fieldMode));
            CREATE TABLE itemCreators (itemID INT NOT NULL, creatorID INT NOT NULL, creatorTypeID INT NOT NULL DEFAULT 1, orderIndex INT NOT NULL DEFAULT 0, PRIMARY KEY (itemID, creatorID, creatorTypeID, orderIndex));
            CREATE TABLE collections (collectionID INTEGER PRIMARY KEY, collectionName TEXT NOT NULL, parentCollectionID INT DEFAULT NULL, clientDateModified TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, libraryID INT NOT NULL, key TEXT NOT NULL, version INT NOT NULL DEFAULT 0, synced INT NOT NULL DEFAULT 0, UNIQUE (libraryID, key));
            CREATE TABLE collectionItems (collectionID INT NOT NULL, itemID INT NOT NULL, orderIndex INT NOT NULL DEFAULT 0, PRIMARY KEY (collectionID, itemID));
            CREATE TABLE relationPredicates (predicateID INTEGER PRIMARY KEY, predicate TEXT UNIQUE);
            CREATE TABLE itemRelations (itemID INT NOT NULL, predicateID INT NOT NULL, object TEXT NOT NULL, PRIMARY KEY (itemID, predicateID, object));
            CREATE TABLE deletedItems (itemID INTEGER PRIMARY KEY, dateDeleted DEFAULT CURRENT_TIMESTAMP NOT NULL);
            CREATE TABLE deletedCollections (collectionID INTEGER PRIMARY KEY, dateDeleted DEFAULT CURRENT_TIMESTAMP NOT NULL);
            CREATE TABLE savedSearches (savedSearchID INTEGER PRIMARY KEY, savedSearchName TEXT NOT NULL, clientDateModified TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, libraryID INT NOT NULL, key TEXT NOT NULL, version INT NOT NULL DEFAULT 0, synced INT NOT NULL DEFAULT 0, UNIQUE (libraryID, key));
            CREATE TABLE feeds (libraryID INTEGER PRIMARY KEY, name TEXT NOT NULL, url TEXT NOT NULL UNIQUE);
            CREATE TABLE publicationsItems (itemID INTEGER PRIMARY KEY)
        """.trimIndent()

        /** `MadeUpZoteroKt` run by hand: a made-up home with a large library in it. Arguments: the home to make, how many works. */
        @JvmStatic fun main(args: Array<String>) {
            val home = File(args[0]); val n = args.getOrNull(1)?.toInt() ?: 5000
            MadeUpZotero(home).build(extra = n, extraFolders = 300, extraFiles = 3000)
            println("a made-up Zotero in ${File(home, "Zotero").path}: $n works more, 300 collections, 3000 PDFs")
        }
    }
}
