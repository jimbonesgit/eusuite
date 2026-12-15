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
        "street-address", "address-line1", "address-line2", "address-level2", "address-level1", "postal-code",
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
     *    carry both lines; with one, only the first.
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
                val l1 = v.field("Address line 1").trim(); val l2 = v.field("Address line 2").trim()
                val both = listOf(l1, l2).filter { it.isNotEmpty() }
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
                    put("tel", tel.typed, listOf(tel.compact, tel.national))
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

    /** The identities or cards that may be offered: kept ones (not deleted, not archived), as the vault lists them. */
    fun offered(state: VaultState, kind: String): List<EntryHistory> = state.kept.filter { it.current.kind == kind }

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
        for ((k, v) in form.entries.take(MAX_FIELDS)) if (k in namesOf(kind)) v.trim().take(MAX_VALUE).takeIf { it.isNotEmpty() }?.let { f[k] = it }
        val out = LinkedHashMap<String, String>()
        fun put(name: String, value: String?) { value?.trim()?.take(MAX_VALUE)?.trim()?.takeIf { it.isNotEmpty() }?.let { out[name] = it } }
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
                val street = f["street-address"]?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
                put("Address line 1", f["address-line1"] ?: street.firstOrNull())
                put("Address line 2", f["address-line2"] ?: street.drop(1).joinToString(", "))
                put("City", f["address-level2"])
                put(STATE, f["address-level1"])
                put("Postcode", f["postal-code"])
                put("Country", (f["country-name"] ?: f["country"])?.let { c -> if (c.length <= 3 && c.all { it.isLetter() }) Countries.name(Countries.code(c)) ?: c else c })
                put("Phone", f["tel"] ?: listOfNotNull(f["tel-country-code"], f["tel-national"]).joinToString(" "))
                put("Email", f["email"])
                put("Birthday", f["bday"]?.let { Kinds.dateOf(it) }?.toString())
                val named = out.containsKey("First names") || out.containsKey("Last name")
                val placed = out.containsKey("Address line 1") || (out.containsKey("Postcode") && out.containsKey("City"))
                if (!named || !placed) return null
            }
            else -> return null
        }
        return out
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
        /** This entry is the same card (its number) or the same person (their name), and [changes] of its fields would differ. */
        class Update(val entry: EntryHistory, val changes: List<String>) : Check
        data object New : Check
    }

    /**
     * A card is the same card by its number. An identity is the same one when
     * it says everything the form says (then it is known); it is the one to
     * update when it has the same name, and of several the one that agrees
     * with the form in the most fields. A form never empties a field: only
     * fields it has a value for are compared and written.
     */
    fun check(state: VaultState, kind: String, form: Map<String, String>, code: Boolean = false): Check {
        val read = read(kind, form, code) ?: return Check.Nothing
        val all = offered(state, kind)
        fun differs(v: EntryVersion): List<String> = read.keys.filter { !same(it, v.field(it), read.getValue(it)) }
        return when (kind) {
            CARD -> {
                val e = all.firstOrNull { Kinds.bare(it.current.field(Kinds.CARD_NUMBER)) == read[Kinds.CARD_NUMBER] } ?: return Check.New
                differs(e.current).let { if (it.isEmpty()) Check.Known(e) else Check.Update(e, it) }
            }
            else -> {
                all.firstOrNull { differs(it.current).isEmpty() }?.let { return Check.Known(it) }
                val named = all.filter { e -> listOf("First names", "Last name").all { n -> read[n] == null || same(n, e.current.field(n), read.getValue(n)) } &&
                    (read["First names"] != null || read["Last name"] != null) }
                val best = named.minByOrNull { differs(it.current).size } ?: return Check.New
                Check.Update(best, differs(best.current))
            }
        }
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
     * The person's yes to "Save this address / card in eusafe?". With [into]
     * (an entry's uid, which must be of [kind] and kept) that entry gets the
     * form's values; with [fresh] a new one is made whatever is there;
     * otherwise as [check] reads it. The security code only with [code].
     */
    fun save(s: VaultSession, kind: String, form: Map<String, String>, into: String? = null, fresh: Boolean = false, code: Boolean = false): Saved {
        val read = read(kind, form, code) ?: return Saved.NOTHING
        val k = Kinds.of(kind) ?: return Saved.NOTHING
        val target: EntryHistory? = when {
            fresh -> null
            into != null -> offered(s.state, kind).firstOrNull { it.uid == into } ?: return Saved.NOTHING
            else -> when (val c = check(s.state, kind, form, code)) {
                is Check.Known -> return Saved.KNOWN
                is Check.Update -> c.entry
                else -> null
            }
        }
        var d = target?.let { EntryDraft.of(it.current) } ?: EntryDraft(kind = kind, title = titleOf(kind, read))
        var changed = target == null
        for ((name, value) in read) {
            val f = k.field(name) ?: continue
            if (target != null && same(name, Kinds.value(d, f), value)) continue
            d = Kinds.with(d, k, f, value); changed = true
        }
        if (!changed) return Saved.KNOWN
        s.save(target?.uid, Kinds.finished(d))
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
