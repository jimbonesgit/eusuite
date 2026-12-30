package com.eumeter.eumessages.signal

import java.nio.ByteBuffer
import java.util.UUID

/**
 * SIGNAL'S MESSAGES, the fields eumessages uses (SignalProtosTest).
 *
 * Field numbers follow Signal's published protocol definitions
 * (SignalService.proto, Provisioning.proto, WebSocketResources.proto in
 * Signal-Android), CHECKED against its main branch on 2026-12-16. That
 * check found that Signal's own apps now name people in 16 bytes
 * ("…AciBinary", "…ServiceIdBinary") and no longer in text: both are read
 * ([who]), and both are written.
 */
object SignalProtos {

    // ── linking: what the primary phone sends the new device ────────────────
    data class ProvisionMessage(
        val aciIdentityPublic: ByteArray?, val aciIdentityPrivate: ByteArray?,
        val pniIdentityPublic: ByteArray?, val pniIdentityPrivate: ByteArray?,
        val aci: String?, val pni: String?, val number: String?, val provisioningCode: String?,
        val profileKey: ByteArray?, val readReceipts: Boolean, val masterKey: ByteArray?, val accountEntropyPool: String?,
        /** What stands for the number's own id in a group credential, on an account whose number has none. */
        val authSalt: ByteArray? = null,
    )

    fun provisionMessage(b: ByteArray): ProvisionMessage {
        val f = ProtoReader.read(b)
        return ProvisionMessage(
            aciIdentityPublic = f.bytes(1), aciIdentityPrivate = f.bytes(2),
            pniIdentityPublic = f.bytes(11), pniIdentityPrivate = f.bytes(12),
            aci = f.str(8) ?: f.bytes(17)?.let(::uuidOf)?.toString(), pni = f.str(10) ?: f.bytes(18)?.let(::uuidOf)?.toString(),
            number = f.str(3), provisioningCode = f.str(4), profileKey = f.bytes(6), readReceipts = f.bool(7),
            masterKey = f.bytes(13), accountEntropyPool = f.str(15), authSalt = f.bytes(19),
        )
    }

    // ── what the server hands over ──────────────────────────────────────────
    object EnvelopeType { const val CIPHERTEXT = 1; const val PREKEY_BUNDLE = 3; const val RECEIPT = 5; const val UNIDENTIFIED_SENDER = 6; const val PLAINTEXT_CONTENT = 8 }

    data class Envelope(
        val type: Int, val sourceServiceId: String?, val sourceDevice: Int, val timestamp: Long, val content: ByteArray?,
        val serverGuid: String?, val serverTimestamp: Long, val destinationServiceId: String?,
        val story: Boolean = false,
    )

    fun envelope(b: ByteArray): Envelope {
        val f = ProtoReader.read(b)
        return Envelope(
            type = (f.long(1) ?: 0).toInt(), sourceServiceId = f.who(11, 19), sourceDevice = (f.long(7) ?: 0).toInt(), timestamp = f.long(5) ?: 0,
            content = f.bytes(8), serverGuid = f.str(9), serverTimestamp = f.long(10) ?: 0, destinationServiceId = f.who(13, 20),
            story = f.bool(16),
        )
    }

    // ── what a message carries ──────────────────────────────────────────────
    data class Quote(val id: Long, val authorAci: String?, val text: String?)
    data class Reaction(val emoji: String, val remove: Boolean, val targetAuthorAci: String?, val targetSentTimestamp: Long)
    data class Attachment(val contentType: String?, val fileName: String?, val size: Long, val cdnKey: String?, val key: ByteArray?, val digest: ByteArray?, val cdnNumber: Int = 0, val cdnId: Long = 0)

    data class DataMessage(
        val body: String?, val timestamp: Long, val quote: Quote?, val reaction: Reaction?, val attachments: List<Attachment>,
        val groupMasterKey: ByteArray?, val profileKey: ByteArray?, val deleteTargetTimestamp: Long?,
        /** A group's admin took someone's message away: whose, and when it was sent. */
        val adminDelete: Pair<String?, Long>? = null,
        /** The group's own count of changes when this was written: a higher one than is held here means its name or members changed. */
        val groupRevision: Int = 0,
        /** Where someone is named in the words (a stand-in character in [body]), and who. */
        val mentions: List<Pair<Int, String>> = emptyList(),
        /** It holds something beside what is read here (a sticker, a contact, a poll, a gift…, or a kind not known yet). */
        val unshown: Boolean = false,
    )

    object ReceiptType { const val DELIVERY = 0; const val READ = 1; const val VIEWED = 2 }
    data class Receipt(val type: Int, val timestamps: List<Long>)
    /** [edit] = it was an edit of an earlier message of the person's own: that message's sent time, and the new words. */
    data class SentTranscript(val destinationServiceId: String?, val timestamp: Long, val message: DataMessage?, val edit: Pair<Long, DataMessage>? = null)
    data class ReadMark(val senderAci: String?, val timestamp: Long)
    data class Sync(val sent: SentTranscript?, val read: List<ReadMark>)

    data class Content(
        val data: DataMessage?, val sync: Sync?, val receipt: Receipt?, val edit: Pair<Long, DataMessage>?,
        /** The key a sender's group messages are sealed with, as they hand it to each member (libsignal reads it). */
        val senderKeyDistribution: ByteArray? = null,
    )

    fun content(b: ByteArray): Content {
        val f = ProtoReader.read(b)
        return Content(
            data = f.bytes(1)?.let(::dataMessage),
            sync = f.bytes(2)?.let { s ->
                val g = ProtoReader.read(s)
                Sync(
                    sent = g.bytes(1)?.let { t -> val h = ProtoReader.read(t); SentTranscript(h.who(7, 12), h.long(2) ?: 0, h.bytes(3)?.let(::dataMessage), h.bytes(10)?.let(::editOf)) },
                    read = g.all(5).map { r -> val h = ProtoReader.read(r); ReadMark(h.who(3, 4), h.long(2) ?: 0) },
                )
            },
            receipt = f.bytes(5)?.let { r -> val g = ProtoReader.read(r); Receipt((g.long(1) ?: 0).toInt(), g.longs(2)) },
            // an edit: the message it replaces (by its sent time) and the new message
            edit = f.bytes(11)?.let(::editOf),
            senderKeyDistribution = f.bytes(7),
        )
    }

    private fun editOf(b: ByteArray): Pair<Long, DataMessage>? {
        val g = ProtoReader.read(b)
        return g.bytes(2)?.let(::dataMessage)?.let { (g.long(1) ?: 0) to it }
    }

    /**
     * The parts of a message that are read here, or that say nothing to a reader: its words, files, times, keys and
     * versions, its group (3 and 15: also how a change to the group comes), a reaction, a taking back; and Signal's own
     * housekeeping: a group call's state (19), the end of a poll and votes in it (25, 26), a message pinned or not (27, 28).
     * The reply to a story (21) comes with its words, and a sticker (11) is said as "[sticker]": as a thing only Signal
     * shows, one sent during an outage kept every message of that outage standing twice (audit, 2026-12-30).
     */
    private val READ_HERE = setOf(1, 2, 3, 4, 5, 6, 7, 8, 10, 11, 12, 13, 15, 16, 17, 18, 19, 21, 23, 25, 26, 27, 28, 29)

    fun dataMessage(b: ByteArray): DataMessage {
        val f = ProtoReader.read(b)
        return DataMessage(
            body = f.str(1) ?: if (11 in f) "[sticker]" else null, timestamp = f.long(7) ?: 0,
            quote = f.bytes(8)?.let { q -> val g = ProtoReader.read(q); Quote(g.long(1) ?: 0, g.who(5, 8), g.str(3)) },
            reaction = f.bytes(16)?.let { r -> val g = ProtoReader.read(r); Reaction(g.str(1).orEmpty(), g.bool(2), g.who(4, 6), g.long(5) ?: 0) },
            attachments = f.all(2).map { a ->
                val g = ProtoReader.read(a)
                Attachment(g.str(2), g.str(7), g.long(4) ?: 0, g.str(15), g.bytes(3), g.bytes(6), (g.long(14) ?: 0).toInt(), g.long(1) ?: 0)
            },
            groupMasterKey = f.bytes(15)?.let { g -> ProtoReader.read(g).bytes(1) },
            profileKey = f.bytes(6),
            deleteTargetTimestamp = f.bytes(17)?.let { d -> ProtoReader.read(d).long(1) },
            adminDelete = f.bytes(29)?.let { d -> val g = ProtoReader.read(d); g.who(0, 1) to (g.long(2) ?: 0) },
            groupRevision = f.bytes(15)?.let { g -> ProtoReader.read(g).long(2) }?.toInt() ?: 0,
            unshown = (f.long(4) ?: 0) == 0L && f.keys.any { it !in READ_HERE },
            mentions = f.all(18).mapNotNull { r -> val g = ProtoReader.read(r); g.who(3, 5)?.let { (g.long(1) ?: 0).toInt() to it } },
        )
    }

    // ── what eumessages sends ───────────────────────────────────────────────
    fun dataMessageBytes(
        body: String?, timestamp: Long, quote: Quote? = null, reaction: Reaction? = null, groupMasterKey: ByteArray? = null, profileKey: ByteArray? = null,
        /** The message taken back, by its sent time. */
        unsend: Long? = null,
        groupRevision: Int = 0,
        /** Disappearing messages, in seconds: a group's messages carry the group's own setting. */
        timer: Int = 0,
    ): ByteArray = ProtoWriter()
        .str(1, body)
        .long(5, timer.takeIf { it > 0 }?.toLong())
        .bytes(6, profileKey)
        .long(7, timestamp)
        .msg(8, quote?.let { ProtoWriter().long(1, it.id).str(5, it.authorAci).str(3, it.text).bytes(8, idBytes(it.authorAci)) })
        // "a client that knows reactions": what Signal's apps ask of the reader of one
        .long(12, if (reaction != null) 4 else null)
        .msg(15, groupMasterKey?.let { ProtoWriter().bytes(1, it).long(2, groupRevision.toLong()) })
        .msg(16, reaction?.let { ProtoWriter().str(1, it.emoji).bool(2, it.remove).str(4, it.targetAuthorAci).long(5, it.targetSentTimestamp).bytes(6, idBytes(it.targetAuthorAci)) })
        .msg(17, unsend?.let { ProtoWriter().long(1, it) })
        .toBytes()

    fun contentWithData(data: ByteArray): ByteArray = ProtoWriter().bytes(1, data).toBytes()
    fun contentWithReceipt(type: Int, timestamps: List<Long>): ByteArray =
        ProtoWriter().msg(5, ProtoWriter().long(1, type.toLong()).also { w -> timestamps.forEach { w.long(2, it) } }).toBytes()
    fun contentWithSentTranscript(destination: String, timestamp: Long, data: ByteArray): ByteArray =
        ProtoWriter().msg(2, ProtoWriter().msg(1, ProtoWriter().long(2, timestamp).bytes(3, data).str(7, destination).bytes(12, idBytes(destination)))).toBytes()

    private fun editMsg(target: Long, data: ByteArray) = ProtoWriter().long(1, target).bytes(2, data)
    /** New words for the message sent at [target]. */
    fun contentWithEdit(target: Long, data: ByteArray): ByteArray = ProtoWriter().msg(11, editMsg(target, data)).toBytes()
    fun contentWithSentEdit(destination: String, timestamp: Long, target: Long, data: ByteArray): ByteArray =
        ProtoWriter().msg(2, ProtoWriter().msg(1, ProtoWriter().long(2, timestamp).str(7, destination).msg(10, editMsg(target, data)).bytes(12, idBytes(destination)))).toBytes()
    /** What the person wrote to a group, told to their own other devices: who it went to in place of whom; [edit] = the sent time of the message it rewords. */
    fun contentWithGroupTranscript(members: List<String>, timestamp: Long, data: ByteArray, edit: Long? = null): ByteArray =
        ProtoWriter().msg(2, ProtoWriter().msg(1, ProtoWriter().long(2, timestamp).bytes(3, data.takeIf { edit == null }).also { w ->
            members.forEach { m -> w.msg(5, ProtoWriter().bool(2, false).str(3, m).bytes(6, idBytes(m))) }
        }.msg(10, edit?.let { editMsg(it, data) }))).toBytes()
    fun contentWithReadSync(marks: List<ReadMark>): ByteArray =
        ProtoWriter().msg(2, ProtoWriter().also { w -> marks.forEach { m -> w.msg(5, ProtoWriter().long(2, m.timestamp).str(3, m.senderAci).bytes(4, idBytes(m.senderAci))) } }).toBytes()

    // ── padding: Signal pads every message to a multiple of 160 bytes, ended by 0x80 ──
    fun pad(content: ByteArray): ByteArray {
        // as Signal's clients do: room for the body and its end mark, rounded up to whole 160-byte blocks, less one
        val total = ((content.size + 2 + 159) / 160) * 160
        return ByteArray(total - 1).also { content.copyInto(it); it[content.size] = 0x80.toByte() }
    }

    fun unpad(padded: ByteArray): ByteArray {
        var i = padded.size - 1
        while (i >= 0 && padded[i] == 0.toByte()) i--
        if (i < 0 || padded[i] != 0x80.toByte()) return padded       // not padded as expected: taken as it is
        return padded.copyOfRange(0, i)
    }

    /** A person, as a message names them: in text (field [text]) or in bytes ([binary]; 16 = the account, a leading 1 = by their number). */
    private fun Map<Int, List<Any>>.who(text: Int, binary: Int): String? = str(text)?.takeIf { it.isNotEmpty() } ?: bytes(binary)?.let { b ->
        when (b.size) { 16 -> uuidOf(b)?.toString(); 17 -> uuidOf(b.copyOfRange(1, 17))?.let { (if (b[0] == 1.toByte()) "PNI:" else "") + it }; else -> null }
    }

    /** The bytes of a person's id; null for what is not a plain account id. */
    fun idBytes(aci: String?): ByteArray? = aci?.let { runCatching { UUID.fromString(it) }.getOrNull() }
        ?.let { ByteBuffer.allocate(16).putLong(it.mostSignificantBits).putLong(it.leastSignificantBits).array() }

    fun uuidOf(b: ByteArray): UUID? = if (b.size != 16) null else ByteBuffer.wrap(b).let { UUID(it.long, it.long) }
}
