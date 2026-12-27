package com.eumeter.keys.core

import java.time.LocalDate
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale

/**
 * IDENTITIES AND CARDS IN A FORM (2026-12-15, docs/EUSAFE.md §14.7): the one
 * place that says what an identity or a payment card puts into which field of
 * a form, and what a submitted form says back. eubrowser's bridge and the
 * phone's autofill service both read it; neither has rules of its own.
 *
 * A form's fields are named as the web names them (the autofill field names
 * of the HTML standard: "given-name", "postal-code", "cc-number", …). Whoever
 * looks at the form (eubrowser with Firefox's own recognition, Android with
 * its hints, [nameOf]) says which of those names the form has; this says what
 * goes in each ([values]).
 *
 * One field can want its value in several shapes (an expiry as 04/31 or
 * 04/2031, a month as 04 or April, a country as DE or Germany), and only the
 * one looking at the box can tell which. So each value comes with its other
 * shapes ([Value.forms]); the filler takes the first that the box can hold or
 * the drop-down has. Nothing here ever sees a page.
 */
object Forms {
    const val IDENTITY = Kinds.IDENTITY
    const val CARD = Kinds.CARD

    // Identity field names added for forms (2026-12-15). Stored names: never renamed ([Kinds]).
    const val STATE = "State or region"
    const val COMPANY = "Company"
    const val CSC = "Security code"
    const val HOLDER = "Cardholder"

    /** Every form field an identity can fill. */
    val IDENTITY_NAMES: List<String> = listOf(
        "name", "given-name", "additional-name", "family-name", "organization",
        "street-address", "address-line1", "address-line2", "address-line3", "address-streetname", "address-housenumber", "address-level2", "address-level1", "postal-code",
        "country", "country-name", "tel", "tel-national", "tel-country-code", "email",
        "bday", "bday-day", "bday-month", "bday-year",
    )
    /** Every form field a card can fill. */
    val CARD_NAMES: List<String> = listOf(
        "cc-name", "cc-given-name", "cc-additional-name", "cc-family-name", "cc-number", "cc-exp", "cc-exp-month", "cc-exp-year", "cc-csc", "cc-type",
    )
    /** The two a page must be on https to be given, and that no list ever shows. */
    val CARD_SECRETS: Set<String> = setOf("cc-number", "cc-csc")

    fun namesOf(kind: String): List<String> = when (kind) { IDENTITY -> IDENTITY_NAMES; CARD -> CARD_NAMES; else -> emptyList() }
    fun kindOf(name: String): String? = when (name) { in IDENTITY_NAMES -> IDENTITY; in CARD_NAMES -> CARD; else -> null }

    /** A value and the other shapes it may be wanted in, the likeliest first. */
    class Value(val value: String, val forms: List<String> = emptyList()) {
        val all: List<String> get() = (listOf(value) + forms).filter { it.isNotEmpty() }.distinct()
        /** Never the value: what is printed must not be a card number. */
        override fun toString(): String = "Value(${forms.size + 1} shapes)"
    }

    // ---- what an entry puts into a form ---------------------------------------------

    /**
     * What [v] (an identity or a card) gives each form field, for the fields
     * in [asked] (null: every one it has something for). Fields it has
     * nothing for are absent; nothing is made up.
     *
     * What depends on which fields the form has:
     *  - with no "additional-name" box, "given-name" is all the first names;
     *    with one, the first word, and the rest go there;
     *  - with no "address-line2" box, "address-line1" (and "street-address")
     *    carry both lines; with one, only the first;
     *  - with an "address-housenumber" box the first line is split into its
     *    number and its street, where that can be told ([houseNumber]);
     *    otherwise the whole line goes into the street's box and none into
     *    the number's. An "address-line3" box gets nothing: eusafe keeps two;
     *  - with a "tel-country-code" box, "tel" is the number without it.
     */
    fun values(v: EntryVersion, asked: Collection<String>? = null): Map<String, Value> {
        val out = LinkedHashMap<String, Value>()
        fun put(name: String, value: String, forms: List<String> = emptyList()) {
            if (value.isBlank() || (asked != null && name !in asked)) return
            out[name] = Value(value.trim(), forms.map { it.trim() }.filter { it.isNotEmpty() && it != value.trim() }.distinct())
        }
        val has = { name: String -> asked == null || name in asked }
        when (v.kind) {
            IDENTITY -> {
                val first = v.field("First names").trim(); val last = v.field("Last name").trim()
                val words = first.split(Regex("\\s+")).filter { it.isNotEmpty() }
                put("name", listOf(first, last).filter { it.isNotEmpty() }.joinToString(" "))
                if (asked != null && "additional-name" in asked && words.size > 1) {
                    put("given-name", words.first(), listOf(first)); put("additional-name", words.drop(1).joinToString(" "))
                } else put("given-name", first)
                put("family-name", last)
                put("organization", v.field(COMPANY))
                val whole = v.field("Address line 1").trim()
                val split = if (asked != null && "address-housenumber" in asked) houseNumber(whole) else null
                split?.let { put("address-housenumber", it.first) }
                val l1 = split?.second ?: whole; val l2 = v.field("Address line 2").trim()
                val both = listOf(l1, l2).filter { it.isNotEmpty() }
                put("address-streetname", l1)
                if (asked != null && "address-line2" in asked) {
                    put("street-address", l1); put("address-line1", l1); put("address-line2", l2)
                } else {
                    put("street-address", both.joinToString("\n"), listOf(both.joinToString(", ")))
                    put("address-line1", both.joinToString(", "))
                }
                put("address-level2", v.field("City"))
                val country = Countries.code(v.field("Country"))
                put("address-level1", v.field(STATE), Regions.shapes(v.field(STATE), country))
                put("postal-code", v.field("Postcode"))
                val shapes = Countries.shapes(v.field("Country"))
                put("country", v.field("Country"), shapes)
                put("country-name", v.field("Country"), shapes)
                val tel = Phone.read(v.field("Phone"))
                if (tel != null) {
                    // beside a box for the country's code the number is asked for without it (the code was typed twice)
                    if (asked != null && "tel-country-code" in asked && tel.code.isNotEmpty()) put("tel", tel.national, listOf(tel.bare))
                    else put("tel", tel.typed, listOf(tel.compact, tel.national))
                    put("tel-national", tel.national, listOf(tel.bare))
                    if (tel.code.isNotEmpty()) put("tel-country-code", "+" + tel.code, listOf(tel.code, "00" + tel.code))
                }
                put("email", v.field("Email"))
                Kinds.dateOf(v.field("Birthday"))?.takeIf { Regex("\\d{4}-\\d{1,2}-\\d{1,2}|\\d{1,2}[./]\\d{1,2}[./]\\d{4}").matches(v.field("Birthday").trim()) }?.let { d ->
                    val dd = "%02d".format(d.dayOfMonth); val mm = "%02d".format(d.monthValue); val y = d.year.toString()
                    put("bday", "$y-$mm-$dd", listOf("$dd/$mm/$y", "$dd.$mm.$y", "$mm/$dd/$y"))
                    put("bday-day", dd, listOf(d.dayOfMonth.toString()))
                    put("bday-month", mm, monthShapes(d.monthValue))
                    put("bday-year", y)
                }
            }
            CARD -> {
                val holder = v.field(HOLDER).trim()
                put("cc-name", holder)
                val n = splitName(holder)
                if (has("cc-additional-name") && asked != null) {
                    val w = n.first.split(Regex("\\s+")).filter { it.isNotEmpty() }
                    put("cc-given-name", w.firstOrNull().orEmpty(), listOf(n.first)); put("cc-additional-name", w.drop(1).joinToString(" "))
                } else put("cc-given-name", n.first)
                put("cc-family-name", n.last)
                val number = Kinds.bare(v.field(Kinds.CARD_NUMBER))
                put("cc-number", number, listOf(Kinds.grouped(number)))
                expiryOf(v.field(Kinds.EXPIRES))?.let { (m, y) ->
                    val mm = "%02d".format(m); val yy = "%02d".format(y % 100); val yyyy = y.toString()
                    put("cc-exp-month", mm, monthShapes(m))
                    put("cc-exp-year", yyyy, listOf(yy))
                    put("cc-exp", "$mm/$yy", listOf("$mm/$yyyy", "$yyyy-$mm", "$mm$yy", "$mm$yyyy", "$mm-$yy", "$mm-$yyyy", "$mm / $yy", "$mm / $yyyy", "$mm.$yy", "$mm.$yyyy", "$yyyy/$mm", "$yy/$mm"))
                }
                put("cc-csc", v.field(CSC))
                Network.of(number)?.let { put("cc-type", it.id, it.names) }
            }
        }
        return out
    }

    /**
     * A street line as (house number, street), where the number is plainly at one end of it: "12 Long Lane",
     * "Bonngasse 20", "3b High Street". Null for anything else ("Flat 3, 12 Long Lane", "Rose Cottage", "5 Avenue 12").
     */
    fun houseNumber(line: String): Pair<String, String>? {
        val t = line.trim()
        val n = "\\d{1,5}(?:\\s?[a-zA-Z])?(?:\\s?[-/]\\s?\\d{1,5}[a-zA-Z]?)?"
        val before = Regex("($n)[,]?\\s+(\\D+)").matchEntire(t); val after = Regex("(\\D+?)[,]?\\s+($n)").matchEntire(t)
        return before?.let { it.groupValues[1].trim() to it.groupValues[2].trim() } ?: after?.let { it.groupValues[2].trim() to it.groupValues[1].trim() }
    }

    /** Where the house number is written before the street (as far as the country is known: the English- and French-speaking ones). */
    private val NUMBER_FIRST = setOf("US", "CA", "GB", "IE", "AU", "NZ", "ZA", "IN", "SG", "FR", "LU", "MC")

    /** A month as a drop-down may have it: 4, April, Apr, and the name in a few other languages. */
    private fun monthShapes(m: Int): List<String> {
        val month = Month.of(m)
        return listOf(m.toString()) + MONTH_LOCALES.flatMap { l -> listOf(month.getDisplayName(TextStyle.FULL_STANDALONE, l), month.getDisplayName(TextStyle.SHORT_STANDALONE, l).trimEnd('.')) } +
            listOf("%02d - %s".format(m, month.getDisplayName(TextStyle.FULL_STANDALONE, Locale.ENGLISH)), "%02d (%s)".format(m, month.getDisplayName(TextStyle.SHORT_STANDALONE, Locale.ENGLISH)))
    }
    private val MONTH_LOCALES = listOf(Locale.ENGLISH, Locale.GERMAN, Locale.FRENCH, Locale("es"), Locale.ITALIAN, Locale("nl"), Locale("pt"))

    /** A card's "Expires" as (month, four-figure year); null when it is not a month eusafe reads ([Kinds.dateOf]). */
    fun expiryOf(text: String): Pair<Int, Int>? {
        val t = text.trim()
        // "0431" and "042031", as a box without a separator takes them
        Regex("(\\d{2})(\\d{2}|\\d{4})").matchEntire(t)?.let { m ->
            val month = m.groupValues[1].toInt(); val y = m.groupValues[2].toInt()
            return if (month in 1..12) month to (if (y < 100) 2000 + y else y) else null
        }
        // "2031/04", year first
        Regex("(\\d{4})\\s*[/.]\\s*(\\d{1,2})").matchEntire(t)?.let { m -> return m.groupValues[2].toInt().takeIf { it in 1..12 }?.let { it to m.groupValues[1].toInt() } }
        // "04.31", "04 . 2031"
        Regex("(\\d{1,2})\\s*[.]\\s*(\\d{2}|\\d{4})").matchEntire(t)?.let { m ->
            val y = m.groupValues[2].toInt()
            return m.groupValues[1].toInt().takeIf { it in 1..12 }?.let { it to (if (y < 100) 2000 + y else y) }
        }
        val d = Kinds.dateOf(t) ?: return null
        return d.monthValue to d.year
    }

    /** First names and last name of a full name as one box takes it. */
    class Name(val first: String, val last: String)

    /**
     * A full name in one box, split. Handled: "First Last", "First Middle
     * Last" (the middle stays with the first names), "Last, First", and a last
     * name that begins with a small word (van, von, de, del, della, di, da,
     * dos, du, la, le, ter, ten, bin, ibn, al, el, st.): "Ludwig van
     * Beethoven". One word alone is a first name. Not handled: a name with no
     * space between its parts (as written in Chinese, Japanese or Korean): it
     * is kept whole as the first names and the person corrects it in eusafe.
     */
    fun splitName(full: String): Name {
        val t = full.trim().replace(Regex("\\s+"), " ")
        if (t.isEmpty()) return Name("", "")
        if (t.count { it == ',' } == 1) return t.split(",").let { Name(it[1].trim(), it[0].trim()) }
        val w = t.split(" ")
        if (w.size == 1) return Name(t, "")
        var at = w.size - 1
        while (at > 1 && w[at - 1].lowercase() in PARTICLES) at--
        return Name(w.subList(0, at).joinToString(" "), w.subList(at, w.size).joinToString(" "))
    }
    private val PARTICLES = setOf("van", "von", "de", "der", "den", "del", "della", "di", "da", "dos", "du", "la", "le", "ter", "ten", "bin", "ibn", "al", "el", "st.", "st")

    // ---- what the lists say ---------------------------------------------------------

    /**
     * The identities or cards that may be offered: kept ones (not deleted, not archived), as the vault lists them.
     * Shared ones are among them ([EntryHistory.share]): whoever shows one says so, with whom, and nothing typed on
     * a page goes into one unless the person says that knowingly ([check], [save]; docs/EUSAFE.md §14.13).
     */
    fun offered(state: VaultState, kind: String): List<EntryHistory> = state.kept.filter { !(it.share != null && it.uid in state.unsure) && it.current.kind == kind }

    /**
     * The line under the entry's name in a list of things to fill: a card's
     * network and last four figures ("Visa ·· 1234"), an identity's city and
     * nothing else of it (the entry's name tells two in one city apart).
     * NEVER more of a card number than that, never its security code, never
     * a street, a phone number or an email address.
     */
    fun line(v: EntryVersion): String = when (v.kind) {
        CARD -> cardLine(Kinds.bare(v.field(Kinds.CARD_NUMBER)), v.field("Issuer"))
        IDENTITY -> v.field("City").trim()
        else -> ""
    }

    fun cardLine(number: String, issuer: String = ""): String {
        val who = Network.of(number)?.names?.first() ?: issuer.trim().ifEmpty { "Card" }
        return if (number.length >= 4) "$who ·· ${number.takeLast(4)}" else who
    }

    /** Whose card a number is, by its first figures (the networks' published ranges). */
    class Network(val id: String, val names: List<String>) {
        companion object {
            private val VISA = Network("visa", listOf("Visa", "VI"))
            private val MASTERCARD = Network("mastercard", listOf("Mastercard", "MasterCard", "Master Card", "MC"))
            private val AMEX = Network("amex", listOf("American Express", "Amex", "AMERICAN_EXPRESS", "AX"))
            private val DISCOVER = Network("discover", listOf("Discover", "DI"))
            private val DINERS = Network("diners", listOf("Diners Club", "Diners", "DC"))
            private val JCB = Network("jcb", listOf("JCB"))
            private val UNIONPAY = Network("unionpay", listOf("UnionPay", "China UnionPay", "CUP"))
            private val MAESTRO = Network("maestro", listOf("Maestro"))

            fun of(number: String): Network? {
                val n = number.filter { it in '0'..'9' }
                if (n.length < 6) return null
                val p2 = n.take(2).toInt(); val p3 = n.take(3).toInt(); val p4 = n.take(4).toInt()
                return when {
                    p2 == 34 || p2 == 37 -> AMEX
                    p4 in 3528..3589 -> JCB
                    p3 in 300..305 || p2 == 36 || p2 == 38 || p2 == 39 -> DINERS
                    n[0] == '4' -> VISA
                    p2 in 51..55 || p4 in 2221..2720 -> MASTERCARD
                    p4 == 6011 || p2 == 65 || p3 in 644..649 -> DISCOVER
                    p2 == 62 -> UNIONPAY
                    p2 == 50 || p2 in 56..58 || n[0] == '6' -> MAESTRO
                    else -> null
                }
            }
        }
    }

    /** A card number's check figure (Luhn), over 12 to 19 figures: what tells a card number from any other long number. */
    fun isCardNumber(text: String): Boolean {
        val n = Kinds.bare(text)
        // (the figures 0 to 9 only: other scripts' figures are figures to Kotlin, and are no card number)
        if (n.length !in 12..19 || !n.all { it in '0'..'9' }) return false
        var sum = 0
        for ((i, c) in n.reversed().withIndex()) { var d = c - '0'; if (i % 2 == 1) { d *= 2; if (d > 9) d -= 9 }; sum += d }
        return sum % 10 == 0
    }

    // ---- what a submitted form says ---------------------------------------------------

    /** The most a form may say of one field, and the most fields: more is not read. */
    const val MAX_VALUE = 400
    const val MAX_FIELDS = 40

    /**
     * What a form held when it was sent, as the fields of an entry of [kind]
     * (stored field name to value; empty ones absent). Null when it is not
     * enough to be one: a card needs a number that is a card number; an
     * identity a name and either a street line or a postcode with a city.
     * [code]: the card's security code is read only when the person asked
     * for it to be kept.
     */
    fun read(kind: String, form: Map<String, String>, code: Boolean = false): Map<String, String>? {
        val f = HashMap<String, String>()
        for ((k, v) in form.entries.take(MAX_FIELDS)) if (k in namesOf(kind)) Shown.kept(v, MAX_VALUE, lines = true).takeIf { it.isNotEmpty() }?.let { f[k] = it }
        val out = LinkedHashMap<String, String>()
        fun put(name: String, value: String?) { value?.let { Shown.kept(it, MAX_VALUE, lines = true) }?.takeIf { it.isNotEmpty() }?.let { out[name] = it } }
        when (kind) {
            CARD -> {
                val number = Kinds.bare(f["cc-number"].orEmpty())
                if (!isCardNumber(number)) return null
                put(HOLDER, f["cc-name"] ?: listOfNotNull(f["cc-given-name"], f["cc-additional-name"], f["cc-family-name"]).joinToString(" "))
                put(Kinds.CARD_NUMBER, number)
                val exp = f["cc-exp"]?.let(::expiryOf) ?: run {
                    val m = f["cc-exp-month"]?.let(::monthOf); val y = f["cc-exp-year"]?.filter { it in '0'..'9' }?.toIntOrNull()?.let { if (it < 100) 2000 + it else it }
                    if (m != null && y != null && y in 2000..2999) m to y else null
                }
                exp?.let { (m, y) -> put(Kinds.EXPIRES, "%02d/%02d".format(m, y % 100)) }
                if (code) put(CSC, f["cc-csc"]?.takeIf { c -> c.length in 3..4 && c.all { it in '0'..'9' } })
            }
            IDENTITY -> {
                val split = f["name"]?.let(::splitName)
                put("First names", listOfNotNull(f["given-name"], f["additional-name"]).joinToString(" ").ifEmpty { split?.first.orEmpty() })
                put("Last name", f["family-name"] ?: split?.last)
                put(COMPANY, f["organization"])
                // a form's own number for an option ("57", "21") is no state and no country
                fun word(x: String?) = x?.takeIf { w -> w.any { it.isLetter() } }
                val land = word(f["country-name"]) ?: word(f["country"])
                val street = f["street-address"]?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
                val line1 = f["address-line1"] ?: street.firstOrNull() ?: f["address-streetname"]
                val number = f["address-housenumber"]
                put("Address line 1", when {
                    number == null || line1 == null -> line1
                    Regex("(^|\\s|,)" + Regex.escape(number) + "($|\\s|,)").containsMatchIn(line1) -> line1      // the street's box already says it
                    Countries.code(land.orEmpty()) in NUMBER_FIRST -> "$number $line1"
                    else -> "$line1 $number"
                })
                put("Address line 2", listOfNotNull(f["address-line2"] ?: street.drop(1).joinToString(", ").ifEmpty { null }, f["address-line3"]).joinToString(", "))
                put("City", f["address-level2"])
                put(STATE, word(f["address-level1"]))
                put("Postcode", f["postal-code"])
                put("Country", land?.let { c -> if (c.length <= 3 && c.all { it.isLetter() }) Countries.name(Countries.code(c)) ?: c else c })
                put("Phone", phoneOf(f["tel"] ?: f["tel-national"], f["tel-country-code"]))
                put("Email", f["email"])
                put("Birthday", (f["bday"]?.let { Kinds.dateOf(it) } ?: run {
                    val d = f["bday-day"]?.toIntOrNull(); val m = f["bday-month"]?.let(::monthOf); val y = f["bday-year"]?.toIntOrNull()?.takeIf { it in 1850..2999 }
                    if (d != null && m != null && y != null) runCatching { LocalDate.of(y, m, d) }.getOrNull() else null
                })?.toString())
                val named = out.containsKey("First names") || out.containsKey("Last name")
                val placed = out.containsKey("Address line 1") || (out.containsKey("Postcode") && out.containsKey("City"))
                if (!named || !placed) return null
            }
            else -> return null
        }
        return out
    }

    /** A number and, from a box of its own, its country's code ("+353", "353", "0049", "Ireland (+353)"): put together only when the number does not carry one itself. */
    private fun phoneOf(number: String?, code: String?): String? {
        val n = number?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (n.startsWith("+") || n.startsWith("00")) return n
        val c = code?.trim().orEmpty().let { t -> Regex("\\+\\s?(\\d{1,3})").find(t)?.groupValues?.get(1) ?: Regex("(?:00)?([1-9]\\d{0,2})").matchEntire(t)?.groupValues?.get(1) }
        return if (c == null) n else "+$c $n"
    }

    /** A month as a form gives it: 4, 04, April, Apr, "04 - April" (the names in the languages of [monthShapes]). */
    fun monthOf(text: String): Int? {
        val t = text.trim()
        Regex("^(\\d{1,2})(\\D.*)?$").find(t)?.let { m -> return m.groupValues[1].toInt().takeIf { it in 1..12 } }
        val key = t.lowercase().trimEnd('.')
        for (m in 1..12) if (monthShapes(m).any { it.lowercase() == key }) return m
        return null
    }

    /** What a submitted form is against what the vault holds. */
    sealed interface Check {
        /** Too little to be an identity or a card. */
        data object Nothing : Check
        /** An entry already says all of it. */
        class Known(val entry: EntryHistory) : Check
        /**
         * This entry OF THE PERSON'S OWN is the same card (its number) or the same person (their name), and
         * [changes] of its fields would differ. [moved]: the street or the postcode it holds is another one than the
         * form's, which is as likely a second address as a change of this one: "Save as new" is then the first answer.
         */
        class Update(val entry: EntryHistory, val changes: List<String>, val moved: Boolean = false) : Check
        /**
         * Only an entry SHARED with other people is that card or that person (2026-12-15, docs/EUSAFE.md §14.13): what
         * was typed would reach them. Said as that, with whom; "Save as my own" first; [save] wants it named in `intoShared`.
         */
        class Shared(val entry: EntryHistory, val changes: List<String>) : Check
        data object New : Check
    }

    /**
     * A card is the same card by its number. An identity is the same one when
     * it says everything the form says (then it is known); it is the one to
     * update when it has the same name ([samePerson]), and of several the one
     * that agrees with the form in the most fields. A form never empties a
     * field: only fields it has a value for are compared and written.
     *
     * THE PERSON'S OWN ENTRY ALWAYS WINS over one that is shared, wherever the two stand in the vault; a shared
     * one that differs is its own answer ([Check.Shared]), never an update offered like any other.
     */
    fun check(state: VaultState, kind: String, form: Map<String, String>, code: Boolean = false): Check {
        val read = read(kind, form, code) ?: return Check.Nothing
        val (own, shared) = offered(state, kind).partition { it.share == null }
        fun differs(v: EntryVersion): List<String> = read.keys.filter { !same(it, v.field(it), read.getValue(it)) }
        if (kind == CARD) {
            fun that(list: List<EntryHistory>) = list.filter { Kinds.bare(it.current.field(Kinds.CARD_NUMBER)) == read[Kinds.CARD_NUMBER] }.minByOrNull { differs(it.current).size }
            that(own)?.let { e -> return differs(e.current).let { if (it.isEmpty()) Check.Known(e) else Check.Update(e, it) } }
            that(shared)?.let { e -> return differs(e.current).let { if (it.isEmpty()) Check.Known(e) else Check.Shared(e, it) } }
            return Check.New
        }
        (own + shared).firstOrNull { differs(it.current).isEmpty() }?.let { return Check.Known(it) }
        fun best(list: List<EntryHistory>) = list.filter { samePerson(it.current, read) }.minByOrNull { differs(it.current).size }
        best(own)?.let { e ->
            val d = differs(e.current)
            return Check.Update(e, d, moved = listOf("Address line 1", "Postcode").any { it in d && e.current.field(it).isNotBlank() })
        }
        best(shared)?.let { return Check.Shared(it, differs(it.current)) }
        return Check.New
    }

    /**
     * Whether the identity [v] is the person a form names. Both names, where the form says both. One name alone is a
     * whole family (or every Anna), so then something that is one person's must agree too: the email, the phone, or
     * the street with the postcode.
     */
    private fun samePerson(v: EntryVersion, read: Map<String, String>): Boolean {
        fun says(n: String) = read[n]?.let { same(n, v.field(n), it) } == true
        val names = listOf("First names", "Last name")
        if (names.any { read[it] != null && !says(it) }) return false
        return names.all { read[it] != null } || says("Email") || says("Phone") || (says("Address line 1") && says("Postcode"))
    }

    /** Whether two values of one field say the same: case and spacing aside; a phone by its figures, a country by which country, an expiry by its month. */
    fun same(field: String, held: String, said: String): Boolean {
        fun plain(s: String) = s.trim().lowercase().replace(Regex("\\s+"), " ")
        return when (field) {
            "Phone" -> Phone.read(held)?.let { a -> Phone.read(said)?.let { b -> a.compact == b.compact || a.national == b.national || a.bare == b.bare } } ?: (plain(held) == plain(said))
            "Country" -> (Countries.code(held) ?: plain(held)) == (Countries.code(said) ?: plain(said))
            Kinds.EXPIRES -> (expiryOf(held) ?: plain(held)) == (expiryOf(said) ?: plain(said))
            Kinds.CARD_NUMBER -> Kinds.bare(held) == Kinds.bare(said)
            "First names" -> plain(held) == plain(said) || plain(held).split(" ").first() == plain(said)
            else -> plain(held) == plain(said)
        }
    }

    enum class Saved { NOTHING, KNOWN, ADDED, UPDATED }

    /**
     * The person's yes to "Save this address / card in eusafe?". WITHOUT a target an entry is only ever ADDED (or
     * known already): "save" is not "update", whatever the vault holds (until 2026-12-15 a save with no target
     * became an update of the entry of that name, and a person's home and work addresses became one). With [into]
     * (the uid of an entry of the person's OWN, of [kind] and kept) that entry gets the form's values. With
     * [intoShared] (the uid of a SHARED one) that one does: the person was told with whom it is shared and said so
     * ([Check.Shared]); a shared entry named in [into] is refused. [fresh]: a new one whatever is there. The
     * security code only with [code].
     */
    fun save(s: VaultSession, kind: String, form: Map<String, String>, into: String? = null, fresh: Boolean = false, code: Boolean = false, intoShared: String? = null): Saved {
        val read = read(kind, form, code) ?: return Saved.NOTHING
        val k = Kinds.of(kind) ?: return Saved.NOTHING
        val target: EntryHistory? = when {
            fresh -> null
            into != null -> offered(s.state, kind).firstOrNull { it.uid == into && it.share == null } ?: return Saved.NOTHING
            intoShared != null -> offered(s.state, kind).firstOrNull { it.uid == intoShared && it.share != null } ?: return Saved.NOTHING
            check(s.state, kind, form, code) is Check.Known -> return Saved.KNOWN
            else -> null
        }
        var d = target?.let { EntryDraft.of(it.current) } ?: EntryDraft(kind = kind, title = titleOf(kind, read))
        var changed = target == null
        for ((name, value) in read) {
            val f = k.field(name) ?: continue
            if (target != null && same(name, Kinds.value(d, f), value)) continue
            d = Kinds.with(d, k, f, value); changed = true
        }
        if (!changed) return Saved.KNOWN
        s.save(target?.uid, Kinds.finished(d), openedIn = target?.place)
        return if (target == null) Saved.ADDED else Saved.UPDATED
    }

    /** What a new entry is called: the person's name; a card's network and last four figures. */
    fun titleOf(kind: String, read: Map<String, String>): String = when (kind) {
        CARD -> cardLine(read[Kinds.CARD_NUMBER].orEmpty())
        else -> listOfNotNull(read["First names"], read["Last name"]).joinToString(" ")
    }

    // ---- what a screen calls a field (Android's hints, the web's names) --------------------

    /**
     * The form field a hint names: Android's autofill hints (View.AUTOFILL_HINT_*
     * and androidx's HintConstants) and the web's own names, which browsers
     * pass through. Null for anything else, a login's hints among them.
     */
    fun nameOf(hint: String): String? {
        val h = hint.trim()
        // the web's tokens may come with a section or "shipping"/"billing" before them: the last word is the field
        val last = h.lowercase().split(Regex("\\s+")).lastOrNull().orEmpty()
        if (last in IDENTITY_NAMES || last in CARD_NAMES) return last
        return HINTS[h.lowercase()]
    }
    private val HINTS: Map<String, String> = mapOf(
        "name" to "name", "personName" to "name", "personGivenName" to "given-name", "personMiddleName" to "additional-name",
        "personMiddleInitial" to "additional-name", "personFamilyName" to "family-name",
        "postalAddress" to "street-address", "streetAddress" to "street-address", "extendedAddress" to "address-line2",
        "addressLocality" to "address-level2", "addressRegion" to "address-level1", "addressCountry" to "country",
        "postalCode" to "postal-code", "extendedPostalCode" to "postal-code",
        "phone" to "tel", "phoneNumber" to "tel", "phoneNational" to "tel-national", "phoneCountryCode" to "tel-country-code",
        "emailAddress" to "email",
        "birthDateFull" to "bday", "birthDateDay" to "bday-day", "birthDateMonth" to "bday-month", "birthDateYear" to "bday-year",
        "creditCardNumber" to "cc-number", "creditCardSecurityCode" to "cc-csc", "creditCardExpirationDate" to "cc-exp",
        "creditCardExpirationMonth" to "cc-exp-month", "creditCardExpirationYear" to "cc-exp-year",
    ).mapKeys { it.key.lowercase() }
}

/** A phone number as typed, and the shapes a form may want it in. */
class Phone private constructor(
    /** As the person wrote it. */
    val typed: String,
    /** The country's calling code without the plus ("49"), or "" when the number was not written with one. */
    val code: String,
    /** "+491701234567": the plus and figures only (figures only when there is no code). */
    val compact: String,
    /** As dialled inside the country: with the leading 0 where the country uses one ([TRUNK_ZERO]). */
    val national: String,
    /** The figures after the code, nothing added. */
    val bare: String,
) {
    companion object {
        /**
         * Handled: a number written with + or 00 and its country's code (every
         * code of one, two or three figures: they never begin one another), with
         * spaces, dots, dashes, brackets and a "(0)" in it; and a number
         * written without a code, which is passed on as its figures. The
         * national shape gets a leading 0 for the countries listed here, and
         * nothing added for all others (North America, Spain, Italy, Poland,
         * the Nordic countries without one, …). Not handled: extensions, and
         * boxes that split a number into area code and parts.
         */
        fun read(text: String): Phone? {
            val t = text.trim()
            if (t.count { it in '0'..'9' } < 5) return null
            val international = t.startsWith("+") || t.startsWith("00")
            val digits = t.replace("(0)", "").filter { it in '0'..'9' }.let { if (!t.startsWith("+") && t.startsWith("00")) it.drop(2) else it }
            if (!international) return Phone(t, "", digits, digits, digits)
            val code = when {
                digits.startsWith("1") || digits.startsWith("7") -> digits.take(1)
                digits.take(2) in TWO -> digits.take(2)
                else -> digits.take(3)
            }
            val rest = digits.drop(code.length).let { if (code in TRUNK_ZERO) it.trimStart('0') else it }
            return Phone(t, code, "+$code$rest", if (code in TRUNK_ZERO) "0$rest" else rest, rest)
        }
        private val TWO = setOf("20", "27", "30", "31", "32", "33", "34", "36", "39", "40", "41", "43", "44", "45", "46", "47", "48", "49", "51", "52", "53", "54", "55",
            "56", "57", "58", "60", "61", "62", "63", "64", "65", "66", "81", "82", "84", "86", "90", "91", "92", "93", "94", "95", "98")
        /** Calling codes of countries whose numbers are dialled at home with a 0 in front. */
        val TRUNK_ZERO = setOf("20", "27", "31", "32", "33", "40", "41", "43", "44", "46", "49", "58", "60", "61", "62", "63", "64", "66", "81", "82", "84", "90",
            "92", "94", "95", "98", "212", "213", "234", "254", "353", "358", "380", "381", "385", "386", "966", "971", "972")
    }
}

/** Which country a word names, and how forms spell it. No table of our own: the platform's (java.util.Locale). */
object Countries {
    private val LANGS = listOf(Locale.ENGLISH, Locale.GERMAN, Locale.FRENCH, Locale("es"), Locale.ITALIAN, Locale("nl"), Locale("pt"), Locale("pl"), Locale("sv"), Locale("da"), Locale("nb"), Locale("fi"), Locale.JAPANESE)
    private fun key(s: String) = s.trim().lowercase().replace(".", "").replace(Regex("\\s+"), " ")
    private val BY_WORD: Map<String, String> by lazy {
        val m = HashMap<String, String>()
        for (c in Locale.getISOCountries()) {
            val l = Locale("", c)
            for (lang in LANGS) l.getDisplayCountry(lang).takeIf { it.isNotBlank() && it != c }?.let { m.putIfAbsent(key(it), c) }
            runCatching { l.isO3Country }.getOrNull()?.takeIf { it.isNotBlank() }?.let { m.putIfAbsent(key(it), c) }
        }
        for (c in Locale.getISOCountries()) m[key(c)] = c
        for ((w, c) in listOf("usa" to "US", "united states of america" to "US", "america" to "US", "uk" to "GB", "great britain" to "GB", "britain" to "GB",
            "england" to "GB", "scotland" to "GB", "wales" to "GB", "holland" to "NL", "the netherlands" to "NL", "czech republic" to "CZ", "russia" to "RU",
            "south korea" to "KR", "korea" to "KR", "turkey" to "TR", "vietnam" to "VN", "ivory coast" to "CI")) m.putIfAbsent(w, c)
        m
    }

    /** The two-letter code of the country [text] names (a code, a three-letter code, or its name in one of a dozen languages); null when it names none. */
    fun code(text: String): String? = BY_WORD[key(text)]

    /** The country's name in English. */
    fun name(code: String?): String? = code?.let { Locale("", it).getDisplayCountry(Locale.ENGLISH) }?.takeIf { it.isNotBlank() }

    /** How else a drop-down may have it: the code, the English name, the three-letter code, the names in the other languages. */
    fun shapes(text: String): List<String> {
        val c = code(text) ?: return emptyList()
        val l = Locale("", c)
        return listOfNotNull(c, name(c), runCatching { l.isO3Country }.getOrNull()) + LANGS.map { l.getDisplayCountry(it) } +
            (if (c == "US") listOf("United States of America", "USA") else if (c == "GB") listOf("UK", "Great Britain") else emptyList())
    }
}

/** States and provinces a drop-down may list by their letters or by name: the United States and Canada only. */
object Regions {
    private val US = mapOf("AL" to "Alabama", "AK" to "Alaska", "AZ" to "Arizona", "AR" to "Arkansas", "CA" to "California", "CO" to "Colorado", "CT" to "Connecticut",
        "DE" to "Delaware", "DC" to "District of Columbia", "FL" to "Florida", "GA" to "Georgia", "HI" to "Hawaii", "ID" to "Idaho", "IL" to "Illinois", "IN" to "Indiana",
        "IA" to "Iowa", "KS" to "Kansas", "KY" to "Kentucky", "LA" to "Louisiana", "ME" to "Maine", "MD" to "Maryland", "MA" to "Massachusetts", "MI" to "Michigan",
        "MN" to "Minnesota", "MS" to "Mississippi", "MO" to "Missouri", "MT" to "Montana", "NE" to "Nebraska", "NV" to "Nevada", "NH" to "New Hampshire", "NJ" to "New Jersey",
        "NM" to "New Mexico", "NY" to "New York", "NC" to "North Carolina", "ND" to "North Dakota", "OH" to "Ohio", "OK" to "Oklahoma", "OR" to "Oregon", "PA" to "Pennsylvania",
        "RI" to "Rhode Island", "SC" to "South Carolina", "SD" to "South Dakota", "TN" to "Tennessee", "TX" to "Texas", "UT" to "Utah", "VT" to "Vermont", "VA" to "Virginia",
        "WA" to "Washington", "WV" to "West Virginia", "WI" to "Wisconsin", "WY" to "Wyoming")
    private val CA = mapOf("AB" to "Alberta", "BC" to "British Columbia", "MB" to "Manitoba", "NB" to "New Brunswick", "NL" to "Newfoundland and Labrador", "NS" to "Nova Scotia",
        "NT" to "Northwest Territories", "NU" to "Nunavut", "ON" to "Ontario", "PE" to "Prince Edward Island", "QC" to "Quebec", "SK" to "Saskatchewan", "YT" to "Yukon")

    /** The other spelling of [text] (letters for a name, the name for letters) in [country] (null: either of the two, the United States first). */
    fun shapes(text: String, country: String?): List<String> {
        val t = text.trim()
        if (t.isEmpty()) return emptyList()
        val tables = when (country) { "US" -> listOf(US); "CA" -> listOf(CA); null -> listOf(US, CA); else -> emptyList() }
        for (table in tables) {
            table[t.uppercase()]?.let { return listOf(it) }
            table.entries.firstOrNull { it.value.equals(t, ignoreCase = true) }?.let { return listOf(it.key) }
        }
        return emptyList()
    }
}
