package com.eumeter.eumessages.signal

import java.nio.ByteBuffer
import java.util.UUID

/**
 * SIGNAL'S MESSAGES, the fields eumessages uses (SignalProtosTest).
 *
 * Field numbers follow Signal's published protocol definitions
 * (SignalService.proto, Provisioning.proto, WebSocketResources.proto in
 * Signal-Android). They were written from those definitions as known, NOT
 * copied from the files; before the first real link they must be checked
 * against the current Signal-Android source (docs/EUMESSAGES_CLIENTS.md §S,
 * "check before first run").
 */
object SignalProtos {

    // ── linking: what the primary phone sends the new device ────────────────
    data class ProvisionMessage(
        val aciIdentityPublic: ByteArray?, val aciIdentityPrivate: ByteArray?,
        val pniIdentityPublic: ByteArray?, val pniIdentityPrivate: ByteArray?,
        val aci: String?, val pni: String?, val number: String?, val provisioningCode: String?,
        val profileKey: ByteArray?, val readReceipts: Boolean, val masterKey: ByteArray?, val accountEntropyPool: String?,
    )

    fun provisionMessage(b: ByteArray): ProvisionMessage {
        val f = ProtoReader.read(b)
        return ProvisionMessage(
            aciIdentityPublic = f.bytes(1), aciIdentityPrivate = f.bytes(2),
            pniIdentityPublic = f.bytes(11), pniIdentityPrivate = f.bytes(12),
            aci = f.str(8) ?: f.bytes(17)?.let(::uuidOf)?.toString(), pni = f.str(10) ?: f.bytes(18)?.let(::uuidOf)?.toString(),
            number = f.str(3), provisioningCode = f.str(4), profileKey = f.bytes(6), readReceipts = f.bool(7),
            masterKey = f.bytes(13), accountEntropyPool = f.str(15),
        )
    }

    // ── what the server hands over ──────────────────────────────────────────
    object EnvelopeType { const val CIPHERTEXT = 1; const val PREKEY_BUNDLE = 3; const val RECEIPT = 5; const val UNIDENTIFIED_SENDER = 6; const val PLAINTEXT_CONTENT = 8 }

    data class Envelope(
        val type: Int, val sourceServiceId: String?, val sourceDevice: Int, val timestamp: Long, val content: ByteArray?,
        val serverGuid: String?, val serverTimestamp: Long, val destinationServiceId: String?,
    )

    fun envelope(b: ByteArray): Envelope {
        val f = ProtoReader.read(b)
        return Envelope(
            type = (f.long(1) ?: 0).toInt(), sourceServiceId = f.str(11), sourceDevice = (f.long(7) ?: 0).toInt(), timestamp = f.long(5) ?: 0,
            content = f.bytes(8), serverGuid = f.str(9), serverTimestamp = f.long(10) ?: 0, destinationServiceId = f.str(13),
        )
    }

    // ── what a message carries ──────────────────────────────────────────────
    data class Quote(val id: Long, val authorAci: String?, val text: String?)
    data class Reaction(val emoji: String, val remove: Boolean, val targetAuthorAci: String?, val targetSentTimestamp: Long)
    data class Attachment(val contentType: String?, val fileName: String?, val size: Long, val cdnKey: String?, val key: ByteArray?, val digest: ByteArray?)

    data class DataMessage(
        val body: String?, val timestamp: Long, val quote: Quote?, val reaction: Reaction?, val attachments: List<Attachment>,
        val groupMasterKey: ByteArray?, val profileKey: ByteArray?, val deleteTargetTimestamp: Long?,
    )

    object ReceiptType { const val DELIVERY = 0; const val READ = 1; const val VIEWED = 2 }
    data class Receipt(val type: Int, val timestamps: List<Long>)
    data class SentTranscript(val destinationServiceId: String?, val timestamp: Long, val message: DataMessage?)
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
                    sent = g.bytes(1)?.let { t -> val h = ProtoReader.read(t); SentTranscript(h.str(7), h.long(2) ?: 0, h.bytes(3)?.let(::dataMessage)) },
                    read = g.all(5).map { r -> val h = ProtoReader.read(r); ReadMark(h.str(3), h.long(2) ?: 0) },
                )
            },
            receipt = f.bytes(5)?.let { r -> val g = ProtoReader.read(r); Receipt((g.long(1) ?: 0).toInt(), g.longs(2)) },
            // an edit: the message it replaces (by its sent time) and the new message
            edit = f.bytes(11)?.let { e -> val g = ProtoReader.read(e); val d = g.bytes(2)?.let(::dataMessage); if (d == null) null else (g.long(1) ?: 0) to d },
            senderKeyDistribution = f.bytes(7),
        )
    }

    fun dataMessage(b: ByteArray): DataMessage {
        val f = ProtoReader.read(b)
        return DataMessage(
            body = f.str(1), timestamp = f.long(7) ?: 0,
            quote = f.bytes(8)?.let { q -> val g = ProtoReader.read(q); Quote(g.long(1) ?: 0, g.str(2), g.str(3)) },
            reaction = f.bytes(16)?.let { r -> val g = ProtoReader.read(r); Reaction(g.str(1).orEmpty(), g.bool(2), g.str(4), g.long(5) ?: 0) },
            attachments = f.all(2).map { a ->
                val g = ProtoReader.read(a)
                Attachment(g.str(2), g.str(7), g.long(9) ?: 0, g.str(15), g.bytes(3), g.bytes(6))
            },
            groupMasterKey = f.bytes(15)?.let { g -> ProtoReader.read(g).bytes(1) },
            profileKey = f.bytes(6),
            deleteTargetTimestamp = f.bytes(17)?.let { d -> ProtoReader.read(d).long(1) },
        )
    }

    // ── what eumessages sends ───────────────────────────────────────────────
    fun dataMessageBytes(
        body: String?, timestamp: Long, quote: Quote? = null, reaction: Reaction? = null, groupMasterKey: ByteArray? = null, profileKey: ByteArray? = null,
    ): ByteArray = ProtoWriter()
        .str(1, body)
        .bytes(6, profileKey)
        .long(7, timestamp)
        .msg(8, quote?.let { ProtoWriter().long(1, it.id).str(2, it.authorAci).str(3, it.text) })
        .msg(15, groupMasterKey?.let { ProtoWriter().bytes(1, it) })
        .msg(16, reaction?.let { ProtoWriter().str(1, it.emoji).bool(2, it.remove).str(4, it.targetAuthorAci).long(5, it.targetSentTimestamp) })
        .toBytes()

    fun contentWithData(data: ByteArray): ByteArray = ProtoWriter().bytes(1, data).toBytes()
    fun contentWithReceipt(type: Int, timestamps: List<Long>): ByteArray =
        ProtoWriter().msg(5, ProtoWriter().long(1, type.toLong()).also { w -> timestamps.forEach { w.long(2, it) } }).toBytes()
    fun contentWithSentTranscript(destination: String, timestamp: Long, data: ByteArray): ByteArray =
        ProtoWriter().msg(2, ProtoWriter().msg(1, ProtoWriter().long(2, timestamp).bytes(3, data).str(7, destination))).toBytes()
    fun contentWithReadSync(marks: List<ReadMark>): ByteArray =
        ProtoWriter().msg(2, ProtoWriter().also { w -> marks.forEach { m -> w.msg(5, ProtoWriter().long(2, m.timestamp).str(3, m.senderAci)) } }).toBytes()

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

    fun uuidOf(b: ByteArray): UUID? = if (b.size != 16) null else ByteBuffer.wrap(b).let { UUID(it.long, it.long) }
}
