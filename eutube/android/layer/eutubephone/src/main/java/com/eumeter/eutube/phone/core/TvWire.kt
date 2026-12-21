package com.eumeter.eutube.phone.core

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.math.BigInteger
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey

/**
 * The words of the remote every Android TV and Google TV already answers to ("Android TV Remote",
 * version 2: what Google's own Home app speaks to a TV), so the whole TV can be controlled, not
 * only eutube on it, and nothing has to be installed there. Two conversations, both encrypted with
 * a key of this phone's own: pairing (port 6467), where the TV shows a code the person types here,
 * and the remote itself (port 6466). Each message is a protobuf with its length before it; what is
 * needed of protobuf is the few lines of [Out] and [read].
 *
 * Pure text and bytes: no network and no Android here. The conversation is core/TvLink.kt, the
 * screen ui/PhoneTvActivity. The field numbers are the protocol's own facts (docs/remote.md §23).
 */
object TvWire {
    const val REMOTE_PORT = 6466
    const val PAIR_PORT = 6467
    const val SERVICE_TYPE = "_androidtvremote2._tcp."
    const val CODE_LENGTH = 6
    /** No message a TV sends is near this; a longer one is not this protocol. */
    private const val MAX_MESSAGE = 256 * 1024

    // ── protobuf, the part of it that is used ──

    class Out {
        private val bytes = ByteArrayOutputStream()
        private fun varint(value: Long) { var v = value; while (v and 0x7FL.inv() != 0L) { bytes.write(((v and 0x7F) or 0x80).toInt()); v = v ushr 7 }; bytes.write(v.toInt()) }
        fun number(field: Int, value: Int): Out { varint((field.toLong() shl 3)); varint(value.toLong()); return this }
        fun bytes(field: Int, value: ByteArray): Out { varint((field.toLong() shl 3) or 2); varint(value.size.toLong()); bytes.write(value); return this }
        fun text(field: Int, value: String) = bytes(field, value.toByteArray(Charsets.UTF_8))
        fun inside(field: Int, fill: Out.() -> Unit) = bytes(field, Out().apply(fill).done())
        fun done(): ByteArray = bytes.toByteArray()
        /** With its length before it, as it is sent. */
        fun framed(): ByteArray { val body = done(); val all = Out(); all.varint(body.size.toLong()); all.bytes.write(body); return all.done() }
    }

    /** A message as it was read: numbers and byte strings by field. A field sent twice keeps the last, as protobuf says. */
    class In(private val numbers: Map<Int, Long>, private val parts: Map<Int, ByteArray>) {
        fun number(field: Int): Int = numbers[field]?.toInt() ?: 0
        fun flag(field: Int): Boolean = (numbers[field] ?: 0L) != 0L
        fun text(field: Int): String? = parts[field]?.let { String(it, Charsets.UTF_8) }
        /** The message inside; null when it was not sent or cannot be read. */
        fun inside(field: Int): In? = parts[field]?.let { read(it) }
        fun has(field: Int) = field in numbers || field in parts
    }

    /** Null when the bytes are not a message. */
    fun read(data: ByteArray): In? {
        val numbers = HashMap<Int, Long>(); val parts = HashMap<Int, ByteArray>()
        var at = 0
        fun varint(): Long? {
            var value = 0L; var shift = 0
            while (at < data.size && shift < 64) { val b = data[at++].toInt(); value = value or ((b and 0x7F).toLong() shl shift); if (b and 0x80 == 0) return value; shift += 7 }
            return null
        }
        while (at < data.size) {
            val tag = varint() ?: return null
            val field = (tag ushr 3).toInt()
            when ((tag and 7).toInt()) {
                0 -> numbers[field] = varint() ?: return null
                1 -> { if (data.size - at < 8) return null; at += 8 }
                2 -> { val size = varint() ?: return null; if (size < 0 || size > data.size - at) return null; parts[field] = data.copyOfRange(at, at + size.toInt()); at += size.toInt() }
                5 -> { if (data.size - at < 4) return null; at += 4 }
                else -> return null
            }
        }
        return In(numbers, parts)
    }

    /** The next whole message of a connection. */
    fun next(input: InputStream): In {
        var size = 0; var shift = 0
        while (true) {
            val b = input.read(); if (b < 0) throw EOFException()
            size = size or ((b and 0x7F) shl shift)
            if (b and 0x80 == 0) break
            shift += 7; if (shift > 21) throw IOException("not the remote's words")
        }
        if (size > MAX_MESSAGE) throw IOException("too long")
        val data = ByteArray(size); var at = 0
        while (at < size) { val n = input.read(data, at, size - at); if (n < 0) throw EOFException(); at += n }
        return read(data) ?: throw IOException("not the remote's words")
    }

    // ── pairing ──

    const val PAIR_OK = 200
    const val PAIR_BAD_CODE = 402
    const val PAIR_STATUS = 2
    const val PAIR_REQUEST_ACK = 11
    const val PAIR_OPTIONS = 20
    const val PAIR_CONFIGURATION_ACK = 31
    const val PAIR_SECRET_ACK = 41

    private fun pairing(field: Int, fill: Out.() -> Unit) = Out().number(1, 2).number(2, PAIR_OK).inside(field, fill).framed()
    fun pairRequest(phone: String) = pairing(10) { text(1, "atvremote"); text(2, phone) }
    /** Six hexadecimal signs, shown by the TV and typed here. */
    fun pairOptions() = pairing(PAIR_OPTIONS) { inside(1) { number(1, 3); number(2, CODE_LENGTH) }; number(3, 1) }
    fun pairConfiguration() = pairing(30) { inside(1) { number(1, 3); number(2, CODE_LENGTH) }; number(2, 1) }
    fun pairSecret(secret: ByteArray) = pairing(40) { bytes(1, secret) }

    /** The code as typed: its six signs in capitals, or null while it cannot be one. */
    fun code(typed: String): String? = typed.filterNot { it.isWhitespace() || it == '-' }.uppercase().takeIf { it.length == CODE_LENGTH && it.all { c -> c in '0'..'9' || c in 'A'..'F' } }

    /**
     * What proves to the TV that the person typed its code here: a digest of both ends' keys and
     * the code's last four signs. Its first byte is the code's first two signs, so a slip of the
     * finger is seen here before the TV is told; null then.
     */
    fun secret(code: String, phone: RSAPublicKey, tv: RSAPublicKey): ByteArray? {
        val hash = digest(code.substring(2), phone, tv)
        return hash.takeIf { it[0] == code.substring(0, 2).toInt(16).toByte() }
    }

    fun digest(end: String, phone: RSAPublicKey, tv: RSAPublicKey): ByteArray = MessageDigest.getInstance("SHA-256").run {
        for (key in listOf(phone, tv)) { update(plain(key.modulus)); update(plain(key.publicExponent)) }
        update(ByteArray(end.length / 2) { end.substring(it * 2, it * 2 + 2).toInt(16).toByte() })
        digest()
    }

    private fun plain(number: BigInteger): ByteArray = number.toByteArray().let { if (it.size > 1 && it[0] == 0.toByte()) it.copyOfRange(1, it.size) else it }

    // ── the remote ──

    const val CONFIGURE = 1
    const val SET_ACTIVE = 2
    const val PING = 8
    const val IME_KEY = 20
    const val IME_EDIT = 21
    const val IME_SHOW = 22
    const val START = 40
    const val VOLUME = 50

    /** What this remote does of what a TV may offer: ping, keys, typing, power, volume, opening apps. Not the voice: there is no microphone here. */
    const val FEATURES = 1 or 2 or 4 or 32 or 64 or 512

    fun configure(active: Int) = Out().inside(CONFIGURE) { number(1, active); inside(2) { number(3, 1); text(4, "1"); text(5, "atvremote"); text(6, "1.0.0") } }.framed()
    fun setActive(active: Int) = Out().inside(SET_ACTIVE) { number(1, active) }.framed()
    fun pong(value: Int) = Out().inside(9) { number(1, value) }.framed()
    fun key(code: Int, press: Press) = Out().inside(10) { number(1, code); number(2, press.number) }.framed()
    /** Text put into the field the TV has open; the two counters are the ones it last named. */
    fun type(text: String, ime: Int, field: Int) = Out().inside(IME_EDIT) {
        number(1, ime); number(2, field)
        inside(3) { number(1, 1); inside(2) { number(1, text.length - 1); number(2, text.length - 1); text(3, text) } }
    }.framed()
    fun open(address: String) = Out().inside(90) { text(1, address) }.framed()

    /** What opens an app by its package on the TV, whatever it is. */
    fun app(pack: String) = "market://launch?id=$pack"
    fun isPackage(text: String) = text.matches(Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+"))

    enum class Press(val number: Int) { DOWN(1), UP(2), SHORT(3) }

    /** The keys, by Android's own numbers for them. */
    object Keys {
        const val HOME = 3; const val BACK = 4
        const val UP = 19; const val DOWN = 20; const val LEFT = 21; const val RIGHT = 22; const val OK = 23
        const val LOUDER = 24; const val QUIETER = 25; const val POWER = 26; const val ENTER = 66; const val DELETE = 67
        const val MENU = 82; const val PLAY_PAUSE = 85; const val REWIND = 89; const val FORWARD = 90; const val MUTE = 164; const val SETTINGS = 176
    }
}

/**
 * This phone's key as a remote and the certificate that carries it. TLS wants a certificate; nobody
 * vouches for this one and nobody has to, the pairing code does. Android has no public way to make
 * one, so its few fields are written here by hand.
 */
class PhoneKey(val pair: KeyPair, val certificate: X509Certificate) {
    companion object {
        fun make(name: String): PhoneKey {
            val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            return PhoneKey(pair, certificate(pair, name))
        }

        /** [privateKey] as PKCS#8 and the certificate, as [parts] gave them. */
        fun of(privateKey: ByteArray, certificate: ByteArray): PhoneKey {
            val cert = CertificateFactory.getInstance("X.509").generateCertificate(certificate.inputStream()) as X509Certificate
            val key = java.security.KeyFactory.getInstance("RSA").generatePrivate(java.security.spec.PKCS8EncodedKeySpec(privateKey))
            return PhoneKey(KeyPair(cert.publicKey, key), cert)
        }

        private fun der(tag: Int, vararg parts: ByteArray): ByteArray {
            val body = parts.fold(ByteArray(0)) { all, part -> all + part }
            val size = when {
                body.size < 0x80 -> byteArrayOf(body.size.toByte())
                body.size < 0x100 -> byteArrayOf(0x81.toByte(), body.size.toByte())
                else -> byteArrayOf(0x82.toByte(), (body.size shr 8).toByte(), body.size.toByte())
            }
            return byteArrayOf(tag.toByte()) + size + body
        }
        private fun hex(text: String) = ByteArray(text.length / 2) { text.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

        private fun certificate(pair: KeyPair, name: String): X509Certificate {
            val signs = der(0x30, der(0x06, hex("2A864886F70D01010B")), der(0x05))                                 // sha256WithRSAEncryption
            val who = der(0x30, der(0x31, der(0x30, der(0x06, hex("550403")), der(0x0C, name.take(60).toByteArray(Charsets.UTF_8)))))   // CN
            val valid = der(0x30, der(0x17, "200101000000Z".toByteArray()), der(0x17, "491231235959Z".toByteArray()))
            val serial = BigInteger(63, SecureRandom()).add(BigInteger.ONE)
            val basic = der(0x30, der(0x06, hex("551D13")), der(0x01, hex("FF")), der(0x04, der(0x30, der(0x01, hex("FF")), der(0x02, hex("00")))))
            val body = der(0x30, der(0xA0, der(0x02, hex("02"))), der(0x02, serial.toByteArray()), signs, who, valid, who, pair.public.encoded, der(0xA3, der(0x30, basic)))
            val signature = Signature.getInstance("SHA256withRSA").run { initSign(pair.private); update(body); sign() }
            val all = der(0x30, body, signs, der(0x03, byteArrayOf(0), signature))
            return CertificateFactory.getInstance("X.509").generateCertificate(all.inputStream()) as X509Certificate
        }
    }
}
