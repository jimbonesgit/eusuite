package com.eumeter.eumessages.wabackup

import com.eumeter.eumessages.signal.ProtoWriter
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.sql.DriverManager
import java.util.zip.DeflaterOutputStream
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.random.Random

/**
 * MSG-3: a WhatsApp crypt15 backup, built HERE from synthetic data (never a real backup) the way the format is
 * documented (wa-crypt-tools), encrypted with the JVM's own AES-GCM, then opened by [Crypt15] (which does GCM from
 * its parts, streaming) and read by [WaRead] from a real SQLite file through JDBC.
 */
class WaBackupTest {
    private val rootHex = "0123456789abcdef".repeat(4)
    private val root = Crypt15.parseKey(rootHex)!!

    /** The key derivation written out independently: HKDF-SHA256, zero salt, info "backup encryption", one block. */
    private fun hkdf(root: ByteArray): ByteArray {
        fun mac(k: ByteArray, d: ByteArray) = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(k, "HmacSHA256")) }.doFinal(d)
        return mac(mac(ByteArray(32), root), "backup encryption".toByteArray() + byteArrayOf(1))
    }

    /** A crypt15 file as WhatsApp lays it out: varint length, BackupPrefix, AES-GCM(zlib(db)), tag, md5 (unless multi-file). */
    private fun crypt15(plain: ByteArray, root: ByteArray, multifile: Boolean = false, padHeader: Int = 0, crypt14: Boolean = false, compress: Boolean = true): ByteArray {
        val iv = Random(7).nextBytes(16)
        val prefix = ProtoWriter().long(1, 3)
        if (crypt14) prefix.msg(2, ProtoWriter().bytes(1, ByteArray(32)).bytes(3, iv)) else prefix.msg(3, ProtoWriter().bytes(1, iv))
        if (padHeader > 0) prefix.bytes(4, ByteArray(padHeader) { 5 })
        val header = prefix.toBytes()
        val head = ByteArrayOutputStream().apply {
            var n = header.size
            while (true) { if (n < 0x80) { write(n); break }; write((n and 0x7f) or 0x80); n = n ushr 7 }
            write(header)
        }.toByteArray()
        val z = if (!compress) plain else ByteArrayOutputStream().also { o -> DeflaterOutputStream(o).use { it.write(plain) } }.toByteArray()
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(hkdf(root), "AES"), GCMParameterSpec(128, iv)) }
        val sealed = c.doFinal(z)      // ciphertext ‖ tag
        val body = head + sealed
        return if (multifile) body else body + MessageDigest.getInstance("MD5").digest(body)
    }

    private fun open(file: ByteArray, key: ByteArray = root): ByteArray =
        ByteArrayOutputStream().also { Crypt15.decrypt(ByteArrayInputStream(file), key, it) }.toByteArray()

    @Test fun keyIsTheSixtyFourDigitsAndItsHkdf() {
        assertNotNull(Crypt15.parseKey("0123 4567 89ab cdef ".repeat(4)))
        assertNotNull(Crypt15.parseKey(rootHex.uppercase()))
        assertNull(Crypt15.parseKey(rootHex.dropLast(1)))
        assertNull(Crypt15.parseKey(rootHex.dropLast(1) + "g"))
        assertArrayEquals(hkdf(root), Crypt15.backupKey(root))
    }

    @Test fun opensWhatTheJvmsGcmSealed_atEverySize() {
        val r = Random(1)
        // across block edges, the 64 KB read size, and the last 32 bytes that are decided at the end
        for (n in listOf(0, 1, 15, 16, 17, 31, 32, 33, 100, 65_519, 65_536, 65_537, 200_003)) {
            val plain = Crypt15.SQLITE_MAGIC + r.nextBytes(n)
            assertArrayEquals("size $n", plain, open(crypt15(plain, root)))
            assertArrayEquals("size $n, multi-file", plain, open(crypt15(plain, root, multifile = true)))
        }
    }

    @Test fun incompressibleSizesCrossTheChunkEdgesToo() {
        // random bytes do not compress: the ciphertext is as long as the database, so its length varies byte by byte
        val r = Random(3)
        for (n in 65_500..65_560 step 7) { val plain = r.nextBytes(n); assertArrayEquals(plain, open(crypt15(plain, root))) }
    }

    @Test fun aLongHeaderTakesTwoLengthBytes() {
        val plain = Crypt15.SQLITE_MAGIC + ByteArray(5000) { (it % 251).toByte() }
        assertArrayEquals(plain, open(crypt15(plain, root, padHeader = 150)))
    }

    @Test fun aWrongKeyOrADamagedFileIsSaidSo() {
        val file = crypt15(Crypt15.SQLITE_MAGIC + ByteArray(3000) { it.toByte() }, root)
        try { open(file, Crypt15.parseKey("f".repeat(64))!!); fail() } catch (_: Crypt15.WrongKey) {}
        val damaged = file.copyOf().also { it[it.size / 2] = (it[it.size / 2].toInt() xor 1).toByte() }
        try { open(damaged); fail() } catch (_: Crypt15.WrongKey) {}
    }

    @Test fun crypt14AndOtherFilesAreRefused() {
        try { open(crypt15(ByteArray(100), root, crypt14 = true)); fail() } catch (e: Crypt15.NotABackup) { assertTrue(e.message!!.contains("crypt14")) }
        try { open("not a backup at all".toByteArray()); fail() } catch (_: Crypt15.NotABackup) {}
        try { open(ByteArray(0)); fail() } catch (_: Crypt15.NotABackup) {}
    }

    @Test fun mergeKnowsAMessageANotificationBrought() {
        val m = BackupMerge()
        m.held(1, "see you at 6", 1_000_000, out = false)        // from a notification
        m.held(2, "↩ “where?”\nthe station", 2_000_000, out = true)   // from an earlier backup, a reply
        m.held(3, "[picture: IMG-1.jpg]\nlook", 3_000_000, out = false)
        assertEquals(1L, m.find("see you at 6", 1_000_000 + 40_000, false))
        assertNull(m.find("see you at 6", 1_000_000 + 40_000, true))          // the other side
        assertNull(m.find("see you at 6", 1_000_000 + 200_000, false))        // too far apart
        assertEquals(2L, m.find("the station", 2_000_000, true))
        assertEquals(3L, m.find("look", 3_000_000, false))
        val again = BackupMerge().apply { held(3, "[picture: IMG-1.jpg]\nlook", 3_000_000, out = false) }
        assertEquals(3L, again.find("[picture: IMG-1.jpg]\nlook", 3_000_000, false))
    }

    /** "ok", "ok" a minute apart are two messages: one row held answers for one of them, never for both (2026-12-13). */
    @Test fun oneRowAnswersForOneMessage() {
        val m = BackupMerge()
        m.held(1, "ok", 1_000_000, out = false)
        assertEquals(1L, m.find("ok", 1_000_000, false))
        assertNull(m.find("ok", 1_000_000 + 60_000, false))       // the second "ok" is new
        // a file imported a second time: each message finds its own row, the nearest
        val twice = BackupMerge().apply { held(1, "ok", 1_000_000, false); held(2, "ok", 1_060_000, false) }
        assertEquals(1L, twice.find("ok", 1_000_000, false)); assertEquals(2L, twice.find("ok", 1_060_000, false))
        assertNull(twice.find("ok", 1_030_000, false))
        // the history files' rule, the same (an exported chat's clock is to the minute)
        val h = HeldOnce()
        h.held(7, "haha", 10 * 60_000L + 40_000, out = true)     // a notification brought it, to the second
        assertEquals(7L, h.find("haha", 10 * 60_000L, true)); assertNull(h.find("haha", 11 * 60_000L, true)); assertNull(h.find("haha", 10 * 60_000L, false))
    }

    // ── the database inside ─────────────────────────────────────────────────

    private class JdbcSql(private val c: java.sql.Connection) : WaSql {
        override fun tables() = c.createStatement().use { s -> s.executeQuery("SELECT name FROM sqlite_master WHERE type='table'").use { r -> buildSet { while (r.next()) add(r.getString(1)) } } }
        override fun columns(table: String) = c.createStatement().use { s -> s.executeQuery("PRAGMA table_info($table)").use { r -> buildSet { while (r.next()) add(r.getString("name")) } } }
        override fun each(sql: String, args: Array<String>, row: (WaRow) -> Unit) {
            c.prepareStatement(sql).use { p ->
                args.forEachIndexed { i, a -> p.setString(i + 1, a) }
                p.executeQuery().use { r ->
                    val w = object : WaRow {
                        override fun long(i: Int): Long? = r.getLong(i + 1).let { if (r.wasNull()) null else it }
                        override fun str(i: Int): String? = r.getString(i + 1)
                    }
                    while (r.next()) row(w)
                }
            }
        }
    }

    /** A small msgstore.db in the current schema's shape (only the columns read), with invented people and words. */
    private fun syntheticMsgstore(file: File) {
        DriverManager.getConnection("jdbc:sqlite:${file.path}").use { c ->
            c.createStatement().use { s ->
                for (q in listOf(
                    "CREATE TABLE jid(_id INTEGER PRIMARY KEY, user TEXT, server TEXT, raw_string TEXT)",
                    "CREATE TABLE chat(_id INTEGER PRIMARY KEY, jid_row_id INTEGER, subject TEXT)",
                    "CREATE TABLE message(_id INTEGER PRIMARY KEY, chat_row_id INTEGER, from_me INTEGER, key_id TEXT, sender_jid_row_id INTEGER, timestamp INTEGER, text_data TEXT, message_type INTEGER)",
                    "CREATE TABLE message_quoted(message_row_id INTEGER PRIMARY KEY, key_id TEXT, text_data TEXT, from_me INTEGER)",
                    "CREATE TABLE message_media(message_row_id INTEGER PRIMARY KEY, file_path TEXT, mime_type TEXT)",
                    "CREATE TABLE message_add_on(_id INTEGER PRIMARY KEY, chat_row_id INTEGER, from_me INTEGER, sender_jid_row_id INTEGER, parent_message_row_id INTEGER, timestamp INTEGER)",
                    "CREATE TABLE message_add_on_reaction(message_add_on_row_id INTEGER PRIMARY KEY, reaction TEXT, sender_timestamp INTEGER)",
                    "INSERT INTO jid VALUES(1, '15550001111', 's.whatsapp.net', '15550001111@s.whatsapp.net')",
                    "INSERT INTO jid VALUES(2, '120363000000000001', 'g.us', '120363000000000001@g.us')",
                    "INSERT INTO jid VALUES(3, '15550002222', 's.whatsapp.net', '15550002222@s.whatsapp.net')",
                    "INSERT INTO jid VALUES(4, 'status', 'broadcast', 'status@broadcast')",
                    "INSERT INTO chat VALUES(10, 1, NULL)",
                    "INSERT INTO chat VALUES(11, 2, 'Allotment group')",
                    "INSERT INTO chat VALUES(12, 4, NULL)",
                    // one-to-one: theirs, mine (a reply to theirs), a picture with words, a WhatsApp line without words
                    "INSERT INTO message VALUES(100, 10, 0, 'a', NULL, 1700000000000, 'Are the beans up yet?', 0)",
                    "INSERT INTO message VALUES(101, 10, 1, 'b', NULL, 1700000060000, 'Two rows so far', 0)",
                    "INSERT INTO message VALUES(102, 10, 0, 'c', NULL, 1700000120000, 'look', 1)",
                    "INSERT INTO message VALUES(103, 10, 0, 'd', NULL, 1700000180000, NULL, 7)",
                    "INSERT INTO message_quoted VALUES(101, 'a', 'Are the beans up yet?', 0)",
                    "INSERT INTO message_media VALUES(102, 'Media/WhatsApp Images/IMG-20231114-WA0001.jpg', 'image/jpeg')",
                    // the group: someone else's message, and a reaction to it from me and one from them
                    "INSERT INTO message VALUES(200, 11, 0, 'e', 3, 1700000300000, 'Water on Sunday?', 0)",
                    "INSERT INTO message_add_on VALUES(1, 11, 1, NULL, 200, 1700000360000)",
                    "INSERT INTO message_add_on_reaction VALUES(1, '👍', 1700000360000)",
                    "INSERT INTO message_add_on VALUES(2, 11, 0, 3, 200, 1700000370000)",
                    "INSERT INTO message_add_on_reaction VALUES(2, '', 1700000370000)",
                    // the status list is not a chat
                    "INSERT INTO message VALUES(300, 12, 0, 'f', 1, 1700000400000, 'my holiday', 0)",
                )) s.execute(q)
            }
        }
    }

    @Test fun aSyntheticBackupIsReadEndToEnd() {
        val dir = createTempDir("wabackup")
        try {
            val db = File(dir, "msgstore.db"); syntheticMsgstore(db)
            val file = crypt15(db.readBytes(), root)
            val back = File(dir, "opened.db")
            back.outputStream().use { Crypt15.decrypt(ByteArrayInputStream(file), root, it) }
            assertArrayEquals(db.readBytes(), back.readBytes())
            DriverManager.getConnection("jdbc:sqlite:${back.path}").use { c ->
                val sql = JdbcSql(c)
                WaRead.check(sql)
                val chats = WaRead.chats(sql)
                assertEquals(listOf("120363000000000001@g.us", "15550001111@s.whatsapp.net"), chats.map { it.jid })   // newest first, no status
                val one = chats.first { !it.group }
                assertEquals("+15550001111", one.number)
                val names = mapOf("15550001111@s.whatsapp.net" to "Sam", "15550002222@s.whatsapp.net" to "Kim")
                val items = WaBackup.items(WaRead.messages(sql, one.row), WaRead.reactions(sql, one.row), one) { names[it] ?: "?" }
                assertEquals(listOf("Are the beans up yet?", "↩ “Are the beans up yet?”\nTwo rows so far", "[picture: IMG-20231114-WA0001.jpg]\nlook"), items.map { it.text })
                assertEquals(listOf("Sam", "", "Sam"), items.map { it.sender })
                assertEquals(listOf("Are the beans up yet?", "Two rows so far", "look"), items.map { it.match })
                val group = chats.first { it.group }
                assertEquals("Allotment group", group.subject)
                val g = WaBackup.items(WaRead.messages(sql, group.row), WaRead.reactions(sql, group.row), group) { names[it] ?: "?" }
                assertEquals("Kim", g[0].sender)
                val reacts = g.filter { it.react != null }
                assertEquals(1, reacts.size)            // the taken-back one is not landed
                assertEquals("👍", reacts[0].react); assertEquals(200L, reacts[0].reactTo); assertTrue(reacts[0].out)
                assertEquals("Reacted 👍 to “Water on Sunday?”", reacts[0].text)
                // the line reads back as the reaction it is, with the detector notifications go through
                assertEquals("👍", com.eumeter.common.Reactions.detect(reacts[0].text)?.emoji)
            }
        } finally { dir.deleteRecursively() }
    }

    @Test fun aFileShownInlineLosesOnlyItsNamedLine() {
        assertEquals(WaMedia.Kind.PICTURE, WaRead.fileKind("Media/WhatsApp Images/IMG-1.JPG"))
        assertEquals(WaMedia.Kind.VIDEO, WaRead.fileKind("Media/WhatsApp Video/VID-1.mp4"))
        assertEquals(WaMedia.Kind.AUDIO, WaRead.fileKind("Media/WhatsApp Voice Notes/202346/PTT-1.opus"))
        assertEquals(WaMedia.Kind.OTHER, WaRead.fileKind("Media/WhatsApp Documents/a.pdf"))
        assertEquals("↩ “where?”\nlook", WaRead.withoutFileLine("↩ “where?”\n[picture: IMG-1.jpg]\nlook"))
        assertEquals("", WaRead.withoutFileLine("[audio: PTT-1.opus]"))
        assertEquals("plain [words]", WaRead.withoutFileLine("plain [words]"))
    }

    @Test fun aBackupsFileIsCarriedWithItsMessage() {
        val chat = WaRead.Chat(1, "15550001111@s.whatsapp.net", null)
        val m = WaRead.Msg(5, false, 1L, null, 1, null, null, "Media/WhatsApp Images/IMG-2.jpg", "image/jpeg")
        assertEquals("Media/WhatsApp Images/IMG-2.jpg", WaBackup.items(listOf(m), emptyList(), chat) { "Sam" }.single().file)
    }

    @Test fun aDatabaseOfAnotherShapeIsRefusedPlainly() {
        val dir = createTempDir("wabackup")
        try {
            val db = File(dir, "x.db")
            DriverManager.getConnection("jdbc:sqlite:${db.path}").use { c -> c.createStatement().use { it.execute("CREATE TABLE messages(_id INTEGER)") } }
            DriverManager.getConnection("jdbc:sqlite:${db.path}").use { c ->
                try { WaRead.check(JdbcSql(c)); fail() } catch (_: WaRead.Unreadable) {}
            }
        } finally { dir.deleteRecursively() }
    }
}
