package com.eumeter.eubooks.core

import java.io.ByteArrayOutputStream

/**
 * A made-up Kindle KFX book, WRITTEN here from the public Ion specification and the
 * public accounts of the container, with none of the reader's code, so that a slip
 * in the reader shows. No real KFX file is used anywhere (none may be fetched, and
 * the person's own are never read): what the reader is proven on is this.
 */
object KfxFiles {
    /** A symbol: Amazon's by number ("$260"), or a name of the file's own. */
    class S(val n: String)
    /** Ion bytes written by hand (for files that lie). */
    class Raw(val bytes: ByteArray)
    /** [bare]: written without the piece's own header. */
    class Frag(val type: String, val id: String, val value: Any?, val bare: Boolean = false)

    private const val MAX_ID = 842
    private val SYSTEM = listOf("\$ion", "\$ion_1_0", "\$ion_symbol_table", "name", "version", "imports", "symbols", "max_id", "\$ion_shared_symbol_table")
    private val BVM = byteArrayOf(0xE0.toByte(), 1, 0, 0xEA.toByte())

    class Table { val locals = ArrayList<String>()
        fun sid(n: String): Int = when {
            n in SYSTEM -> SYSTEM.indexOf(n) + 1
            n.length > 1 && n[0] == '$' && n.drop(1).all { it.isDigit() } -> n.drop(1).toInt()
            else -> { if (n !in locals) locals += n; 10 + MAX_ID + locals.indexOf(n) }
        } }

    fun varUInt(v: Long): ByteArray { val p = ArrayList<Int>(); var x = v; do { p.add(0, (x and 0x7f).toInt()); x = x ushr 7 } while (x > 0); p[p.size - 1] = p.last() or 0x80; return p.map { it.toByte() }.toByteArray() }
    private fun mag(v: Long): ByteArray { var x = v; val p = ArrayList<Byte>(); while (x > 0) { p.add(0, (x and 0xff).toByte()); x = x ushr 8 }; return p.toByteArray() }
    fun td(type: Int, body: ByteArray): ByteArray = (if (body.size < 14) byteArrayOf(((type shl 4) or body.size).toByte()) else byteArrayOf(((type shl 4) or 14).toByte()) + varUInt(body.size.toLong())) + body

    fun ion(v: Any?, t: Table): ByteArray = when (v) {
        null -> byteArrayOf(0x0f)
        is Boolean -> byteArrayOf(if (v) 0x11 else 0x10)
        is Int -> ion(v.toLong(), t)
        is Long -> if (v < 0) td(3, mag(-v)) else td(2, mag(v))
        is Double -> td(4, ByteArray(8) { i -> (java.lang.Double.doubleToLongBits(v) ushr (56 - 8 * i)).toByte() })
        is String -> td(8, v.toByteArray())
        is S -> td(7, mag(t.sid(v.n).toLong()))
        is ByteArray -> td(10, v)
        is List<*> -> td(11, v.fold(ByteArray(0)) { a, x -> a + ion(x, t) })
        is Map<*, *> -> td(13, v.entries.fold(ByteArray(0)) { a, (k, x) -> a + varUInt(t.sid(k as String).toLong()) + ion(x, t) })
        is Raw -> v.bytes
        else -> error("no Ion for $v")
    }

    private fun le16(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte())
    private fun le32(v: Long) = ByteArray(4) { (v shr (8 * it)).toByte() }
    private fun le64(v: Long) = ByteArray(8) { (v shr (8 * it)).toByte() }

    class Built(val bytes: ByteArray, val indexAt: Int, val headerLen: Int)

    /** One container. [drm] / [pieceDrm]: what its lock fields say (0: none). */
    fun build(frags: List<Frag>, drm: Int = 0, pieceDrm: Int = 0, version: Int = 2, packing: Int = 0): Built {
        val t = Table()
        val payload = ByteArrayOutputStream(); val index = ByteArrayOutputStream()
        for (f in frags) {
            val info = BVM + ion(mapOf("$410" to 0, "$411" to pieceDrm), t)
            val data = if (f.type == "$417" || f.type == "$418") f.value as ByteArray else BVM + ion(f.value, t)
            val piece = if (f.bare) data else "ENTY".toByteArray() + le16(1) + le32(10L + info.size) + info + data
            index.write(le32(t.sid(f.id).toLong())); index.write(le32(t.sid(f.type).toLong())); index.write(le64(payload.size().toLong())); index.write(le64(piece.size.toLong()))
            payload.write(piece)
        }
        // the file's own names: after Amazon's table, which is only named
        val symbols = BVM + td(14, varUInt(1) + varUInt(3) + ion(mapOf("imports" to listOf(mapOf("name" to "YJ_symbols", "version" to 10, "max_id" to MAX_ID)), "symbols" to t.locals.toList()), Table()))
        val indexAt = 18; val symAt = indexAt + index.size(); val infoAt = symAt + symbols.size
        val info = BVM + ion(mapOf("$409" to "CR!MADEUPMADEUPMADEUPMADEUP", "$410" to packing, "$411" to drm, "$412" to 4096, "$413" to indexAt, "$414" to index.size(), "$415" to symAt, "$416" to symbols.size), Table())
        val gen = "[{key:kfxgen_package_version,value:made-up},{key:kfxgen_application_version,value:eubooks-test}]".toByteArray()
        val headerLen = infoAt + info.size + gen.size
        val head = "CONT".toByteArray() + le16(version) + le32(headerLen.toLong()) + le32(infoAt.toLong()) + le32(info.size.toLong())
        return Built(head + index.toByteArray() + symbols + info + gen + payload.toByteArray(), indexAt, headerLen)
    }
    fun container(frags: List<Frag>, drm: Int = 0, pieceDrm: Int = 0) = build(frags, drm, pieceDrm).bytes

    // ── the made-up book ────────────────────────────────────────────────────

    private fun sentences(seed: Int, n: Int, with: String): String {
        val a = listOf("harbour", "lantern", "tide", "gull", "rope", "anchor", "pier", "fog", "bell", "keel", "sail", "stone")
        val b = listOf("slept", "turned", "waited", "rose", "fell", "shone", "creaked", "drifted", "held", "broke", "answered", "faded")
        return (0 until n).joinToString(" ") { i -> if (i == n / 2) with else "The ${a[(i * 7 + seed) % 12]} ${b[(i * 5 + seed * 3) % 12]} under number ${seed * 1000 + i} of the ${a[(i + seed + 3) % 12]}s." }
    }
    const val REPEATED = "The keeper waited by the window."
    const val PIECE = "A piece kept apart \uD83D\uDE00 and slanted after."
    val words = listOf("First Light", "The lamp was lit, and the caf\u00e9 closed. See the note.", sentences(1, 90, REPEATED), PIECE,
        "Second Light", sentences(2, 90, REPEATED), "1. The lamp is made up.", "Two lines\nof a song.")

    private fun text(eid: Int, i: Int, more: Map<String, Any?> = emptyMap()) = mapOf("$155" to eid, "$159" to S("$269"), "$145" to mapOf("name" to S("c1"), "$403" to i)) + more

    /** Where each Kindle location begins: content id and letter (a "location" is some 110 of Kindle's own places). */
    val locations: List<Pair<Int, Int>> = buildList {
        add(101 to 0); add(102 to 0)
        for (o in 0 until words[2].length step 110) add(106 to o)
        add(103 to 0); add(105 to 0); add(201 to 0)
        for (o in 0 until words[5].length step 110) add(202 to o)
        add(203 to 0)
    }
    /** The words that begin at content [eid], or null for the picture. */
    fun wordsOf(eid: Int): String? = mapOf(101 to 0, 102 to 1, 106 to 2, 105 to 3, 201 to 4, 202 to 5, 203 to 6)[eid]?.let { words[it] }

    private val main: List<Frag> get() {
        val note = words[1].indexOf("note")
        val story1 = listOf(
            text(101, 0, mapOf("$790" to 1)),
            text(102, 1, mapOf("$142" to listOf(mapOf("$143" to 4, "$144" to 4, "$157" to S("slant")), mapOf("$143" to note, "$144" to 4, "$179" to S("note1")), mapOf("$143" to 0, "$144" to 3, "$179" to S("out"))))),
            text(106, 2),
            mapOf("$155" to 103, "$159" to S("$271"), "$175" to S("pic1"), "$584" to "A lamp"),
            mapOf("$155" to 104, "$159" to S("$270"), "$146" to listOf(S("st1"))),
        )
        val story2 = listOf(
            // this heading is not called one: the contents point at it by its name
            text(201, 4), text(202, 5), text(203, 6, mapOf("$157" to S("middle"))),
            text(204, 7), mapOf("$155" to 205, "$159" to S("$596")),
        )
        fun unit(label: String, eid: Int, inner: List<Any?> = emptyList()) = mapOf("$241" to mapOf("$244" to label), "$246" to mapOf("$155" to eid, "$143" to 0)) + if (inner.isEmpty()) emptyMap() else mapOf("$247" to inner)
        return listOf(
            Frag("$538", "$348", mapOf("$169" to listOf(mapOf("$178" to S("other"), "$170" to listOf(S("sec2"))), mapOf("$178" to S("$351"), "$170" to listOf(S("sec1"), S("sec2")))))),
            Frag("$260", "sec1", mapOf("$174" to S("sec1"), "$141" to listOf(mapOf("$155" to 100, "$159" to S("$270"), "$176" to S("story1"))))),
            Frag("$260", "sec2", mapOf("$174" to S("sec2"), "$141" to listOf(mapOf("$155" to 200, "$159" to S("$270"), "$176" to S("story2"))))),
            Frag("$259", "story1", mapOf("$176" to S("story1"), "$146" to story1)),
            Frag("$259", "story2", mapOf("$176" to S("story2"), "$146" to story2)),
            // a newer book keeps each paragraph as a piece of its own, named where it stands
            Frag("$608", "st1", text(105, 3, mapOf("$142" to listOf(mapOf("$143" to PIECE.codePointCount(0, PIECE.indexOf("slanted")), "$144" to 7, "$157" to S("slant")))))),
            Frag("$145", "c1", mapOf("name" to S("c1"), "$146" to words)),
            Frag("$157", "slant", mapOf("$173" to S("slant"), "$12" to S("$382")), bare = true),
            Frag("$157", "middle", mapOf("$173" to S("middle"), "$34" to S("$320"), "$13" to S("$361"))),
            Frag("$266", "note1", mapOf("$180" to S("note1"), "$183" to mapOf("$155" to 203, "$143" to 0))),
            Frag("$266", "out", mapOf("$180" to S("out"), "$186" to "https://example.org/lamp")),
            Frag("$389", "$348", listOf(mapOf("$178" to S("$351"), "$392" to listOf(
                mapOf("$235" to S("$212"), "$247" to listOf(unit("First Light", 101), unit("Second Light", 201, listOf(unit("A note", 203))))),
                mapOf("$235" to S("$237"), "$247" to listOf(unit("i", 101), unit("1", 201))),
            )))),
            Frag("$550", "$348", listOf(mapOf("$178" to S("$351"), "$182" to locations.map { (e, o) -> mapOf("$155" to e, "$143" to o) }))),
            Frag("$270", "$348", mapOf("$161" to "KFX main", "$587" to "made-up")),      // a piece the reader has no use for
        )
    }
    private val names = listOf(Frag("$490", "$348", mapOf("$491" to listOf(mapOf("$495" to "kindle_title_metadata", "$258" to listOf(
        mapOf("$492" to "title", "$307" to "The Keeper's Book"), mapOf("$492" to "author", "$307" to "Ada Example"), mapOf("$492" to "language", "$307" to "en"),
        mapOf("$492" to "cover_image", "$307" to S("cover")), mapOf("$492" to "ASIN", "$307" to "B00MADEUP0")))))))
    private val pictures = listOf(
        Frag("$164", "pic1", mapOf("$175" to S("pic1"), "$165" to "res/pic1", "$161" to S("$284"))), Frag("$417", "resource/res/pic1", KindleFiles.png),
        Frag("$164", "cover", mapOf("$175" to S("cover"), "$165" to "res/cover", "$161" to S("$284"))), Frag("$417", "res/cover", KindleFiles.png),
    )

    /** The whole book in one file, as an e-reader's sideloaded .kfx. */
    fun book(drm: Int = 0, pieceDrm: Int = 0): ByteArray = container(main + names + pictures, drm, pieceDrm)
    fun built(): Built = build(main + names + pictures)
    /** The same book as Kindle for PC keeps it: the .azw, the .azw.res, the .azw.md. */
    fun parts(): Triple<ByteArray, ByteArray, ByteArray> = Triple(container(main), container(pictures), container(names))
    /** A book around [extra] pieces (for the ones that lie). */
    fun with(vararg extra: Frag): ByteArray = container(extra.toList() + main + names)
    val locked: ByteArray = byteArrayOf(0xEA.toByte()) + "DRMION".toByteArray() + byteArrayOf(0xEE.toByte()) + ByteArray(64) { it.toByte() }
}
