package com.eumeter.keys.core

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/**
 * WHAT EUSAFE HOLDS, KIND BY KIND (2026-12-14): the one table the editor, an
 * entry's page, the lists, search, export and import all read. There is no
 * screen written for a kind: a kind is its row here.
 *
 * A kind is a named set of fields over the SAME sealed entry line. Each field
 * sits either in one of the line's fixed slots (user, password, websites,
 * notes, the one-time-code key) or in the line's "fields" array under the
 * field's own name ([Field.name], which is also what is shown). So nothing
 * about the format changes, and an eusafe from before a kind existed shows
 * the entry with every value in place (as a login with extra fields) and
 * carries all of it through an edit.
 *
 * The names are STORED: changing one orphans what was saved under it (it
 * would then show among the entry's other fields, never be lost). Add fields;
 * do not rename them.
 */
object Kinds {
    /** What a field's value is, for the keyboard, the placeholder and how it is shown. */
    enum class Input {
        TEXT, NUMBER, PHONE, EMAIL,
        /** A day: 2031-04-30. */
        DATE,
        /** A month: 04/31, as a card prints it (a full date is read too). */
        MONTH,
        /** Several lines (a private key). */
        LINES,
        /** One of [Field.options]. */
        CHOICE,
        /** "yes" or nothing. */
        YESNO,
        /** Digits in groups of four on the page (a card number, an IBAN); stored as typed. */
        GROUPED,
    }

    /** Where in the entry line a field's value sits. */
    enum class Slot { FIELD, USER, PASSWORD, URLS, NOTES, TOTP }

    class Field(
        /** Shown, and (for [Slot.FIELD]) the name it is stored under. */
        val name: String,
        /** Drawn as dots until asked for; never searched. */
        val hidden: Boolean = false,
        val input: Input = Input.TEXT,
        val slot: Slot = Slot.FIELD,
        val options: List<String> = emptyList(),
        /** The shape expected, shown in the empty box ("MM/YY"). */
        val example: String = "",
        /** True for the date an entry runs out on: said on its page when near or past ([expiry]). */
        val expires: Boolean = false,
    )

    class Kind(
        val id: String,
        /** "Wi-Fi network": one of them, in a sentence and as the new entry's page title. */
        val one: String,
        /** "Wi-Fi": the head of its list on home. */
        val many: String,
        /** One line under its door: what goes in. */
        val about: String,
        val fields: List<Field>,
        /** The field a new entry is named after when its name is left empty. */
        val nameFrom: String? = null,
        /** The fields shown under the name on a list row, the first that has a value (never a hidden one). */
        val rowFields: List<String> = emptyList(),
    ) {
        val fieldNames: Set<String> = fields.filter { it.slot == Slot.FIELD }.map { it.name }.toSet()
        fun field(name: String): Field? = fields.firstOrNull { it.name == name }
        fun has(slot: Slot): Boolean = fields.any { it.slot == slot }
    }

    const val WIFI = "wifi"
    const val CARD = "card"
    const val IDENTITY = "identity"
    const val BANK = "bank"
    const val DOCUMENT = "document"
    const val SERVER = "server"
    const val LICENCE = "licence"
    const val MEMBERSHIP = "membership"
    const val PASSWORD = "password"

    // Field names used outside this table (the Wi-Fi code, the tests).
    const val WIFI_NETWORK = "Network name"
    const val WIFI_SECURITY = "Security"
    const val WIFI_HIDDEN = "Hidden network"
    const val CARD_NUMBER = "Card number"
    const val EXPIRES = "Expires"

    private val NOTES = Field("Notes", input = Input.LINES, slot = Slot.NOTES)

    /**
     * Every kind, IN THE ORDER HOME SHOWS THEM: what is reached for most
     * first (logins, the Wi-Fi password, a card at a checkout), then who and
     * what the person is on paper, then the rarer ones. Never by name.
     */
    val ALL: List<Kind> = listOf(
        Kind(EntryVersion.KIND_LOGIN, "Login", "Logins", "A username and password for a site or an app, with its one-time code.", listOf(
            Field("Username", slot = Slot.USER), Field("Password", hidden = true, slot = Slot.PASSWORD),
            Field("Website", slot = Slot.URLS), Field("Authenticator code", hidden = true, slot = Slot.TOTP), NOTES,
        )),
        Kind(WIFI, "Wi-Fi network", "Wi-Fi", "A network's name and password, with a code a guest's phone can scan to join.", listOf(
            Field(WIFI_NETWORK), Field("Password", hidden = true, slot = Slot.PASSWORD),
            Field(WIFI_SECURITY, input = Input.CHOICE, options = WifiQr.SECURITIES), Field(WIFI_HIDDEN, input = Input.YESNO), NOTES,
        ), nameFrom = WIFI_NETWORK, rowFields = listOf(WIFI_NETWORK)),
        Kind(CARD, "Payment card", "Payment cards", "The number, expiry and security code of a credit or debit card.", listOf(
            Field("Cardholder"), Field(CARD_NUMBER, hidden = true, input = Input.GROUPED),
            Field(EXPIRES, input = Input.MONTH, example = "MM/YY", expires = true),
            Field("Security code", hidden = true, input = Input.NUMBER), Field("PIN", hidden = true, input = Input.NUMBER), Field("Issuer"), NOTES,
        ), nameFrom = "Issuer", rowFields = listOf("Issuer", "Cardholder")),
        Kind(BANK, "Bank account", "Bank accounts", "The bank, the account's number and the codes that go with it.", listOf(
            Field("Bank"), Field("Account holder"), Field("IBAN or account number", input = Input.GROUPED), Field("BIC or sort code"),
            Field("PIN", hidden = true, input = Input.NUMBER), NOTES,
        ), nameFrom = "Bank", rowFields = listOf("Bank", "Account holder")),
        // "State or region" and "Company" came with form filling (2026-12-15, [Forms]); an identity saved before has neither and is as it was.
        Kind(IDENTITY, "Identity", "Identities", "A person's names, birthday, address, phone and email, filled into forms or copied.", listOf(
            Field("First names"), Field("Last name"), Field("Birthday", input = Input.DATE, example = "YYYY-MM-DD"),
            Field("Address line 1"), Field("Address line 2"), Field("City"), Field(Forms.STATE), Field("Postcode"), Field("Country"),
            Field("Phone", input = Input.PHONE), Field("Email", input = Input.EMAIL), Field(Forms.COMPANY), NOTES,
        ), nameFrom = "First names", rowFields = listOf("Email", "Phone", "City")),
        Kind(DOCUMENT, "Document or ID", "Documents and IDs", "A passport, driving licence or ID card: its number, who issued it, when it runs out.", listOf(
            Field("Document", input = Input.CHOICE, options = listOf("Passport", "Driving licence", "ID card", "Other")),
            Field("Number"), Field("Name on it"), Field("Issuing country"), Field("Issuing authority"),
            Field("Issued", input = Input.DATE, example = "YYYY-MM-DD"), Field(EXPIRES, input = Input.DATE, example = "YYYY-MM-DD", expires = true), NOTES,
        ), nameFrom = "Document", rowFields = listOf("Document", "Issuing country")),
        Kind(SERVER, "Server", "Servers", "A host, its port, the user and password or a private key.", listOf(
            Field("Host"), Field("Port", input = Input.NUMBER), Field("User", slot = Slot.USER), Field("Password", hidden = true, slot = Slot.PASSWORD),
            Field("Private key", hidden = true, input = Input.LINES), NOTES,
        ), nameFrom = "Host", rowFields = listOf("Host")),
        Kind(LICENCE, "Software licence", "Software licences", "A product, its licence key, who it is registered to and when it was bought.", listOf(
            Field("Product"), Field("Licence key", hidden = true), Field("Registered to"), Field("Bought", input = Input.DATE, example = "YYYY-MM-DD"), NOTES,
        ), nameFrom = "Product", rowFields = listOf("Product", "Registered to")),
        Kind(MEMBERSHIP, "Membership", "Memberships", "An organisation, the member number, its PIN and when it runs out.", listOf(
            Field("Organisation"), Field("Member number"), Field("PIN", hidden = true, input = Input.NUMBER),
            Field(EXPIRES, input = Input.DATE, example = "YYYY-MM-DD", expires = true), NOTES,
        ), nameFrom = "Organisation", rowFields = listOf("Organisation", "Member number")),
        Kind(PASSWORD, "Password", "Passwords", "One secret with a name: a door code, a disk's passphrase, an account with no username.", listOf(
            Field("Password", hidden = true, slot = Slot.PASSWORD), NOTES,
        )),
        Kind(EntryVersion.KIND_NOTE, "Other secret", "Other things kept safe", "A recovery code, a PIN, a key: any text, hidden until asked for.", listOf(
            Field("Secret", hidden = true, input = Input.LINES, slot = Slot.NOTES),
        )),
    )

    private val BY_ID = ALL.associateBy { it.id }

    /** The kind's row, or null for one this eusafe does not know (it is then shown with all it holds, as extra fields). */
    fun of(id: String): Kind? = BY_ID[id]

    /** The kinds a person can add from the list of kinds (every one of them). */
    val ADDABLE: List<Kind> get() = ALL

    /** The kinds added in 2026-12-14, whose editor and page are drawn from the table alone. */
    fun isTabled(id: String): Boolean = id != EntryVersion.KIND_LOGIN && id != EntryVersion.KIND_NOTE && BY_ID.containsKey(id)

    /**
     * Where an entry is listed on home: its kind's id, or [OTHER] for a kind
     * this eusafe does not know (written by a newer one). Never among the
     * logins: only a login is a login.
     */
    fun groupOf(v: EntryVersion): String = if (BY_ID.containsKey(v.kind)) v.kind else OTHER
    const val OTHER = "other"

    /** A field's value in [v] (websites one per line). */
    fun value(v: EntryVersion, f: Field): String = when (f.slot) {
        Slot.FIELD -> v.field(f.name)
        Slot.USER -> v.user
        Slot.PASSWORD -> v.password
        Slot.URLS -> v.urls.joinToString("\n")
        Slot.NOTES -> v.notes
        Slot.TOTP -> v.totp
    }

    fun value(d: EntryDraft, f: Field): String = when (f.slot) {
        Slot.FIELD -> d.fields.firstOrNull { it.name == f.name }?.value.orEmpty()
        Slot.USER -> d.user
        Slot.PASSWORD -> d.password
        Slot.URLS -> d.urls.joinToString("\n")
        Slot.NOTES -> d.notes
        Slot.TOTP -> d.totp
    }

    /** [d] with [f] set to [value]. An emptied field leaves the "fields" array; a new one is added in the table's order. */
    fun with(d: EntryDraft, kind: Kind, f: Field, value: String): EntryDraft = when (f.slot) {
        Slot.USER -> d.copy(user = value)
        Slot.PASSWORD -> d.copy(password = value)
        Slot.URLS -> d.copy(urls = value.lines())
        Slot.NOTES -> d.copy(notes = value)
        Slot.TOTP -> d.copy(totp = value)
        Slot.FIELD -> d.copy(fields = withField(d.fields, kind, f, value))
    }

    fun withField(fields: List<EntryVersion.Field>, kind: Kind, f: Field, value: String): List<EntryVersion.Field> {
        val at = fields.indexOfFirst { it.name == f.name }
        return when {
            value.isEmpty() -> if (at < 0) fields else fields.filterIndexed { i, _ -> i != at }
            at >= 0 -> fields.toMutableList().also { it[at] = EntryVersion.Field(f.name, value, f.hidden) }
            else -> {
                // before the first field that comes later in the table (or is no field of the kind at all)
                val order = kind.fields.map { it.name }
                val mine = order.indexOf(f.name)
                val before = fields.indexOfFirst { x -> order.indexOf(x.name).let { it < 0 || it > mine } }
                fields.toMutableList().also { it.add(if (before < 0) it.size else before, EntryVersion.Field(f.name, value, f.hidden)) }
            }
        }
    }

    /** The entry's fields that are no field of its kind: shown and edited as "More fields", as on a login. */
    fun extras(v: EntryVersion): List<EntryVersion.Field> = of(v.kind).let { k -> if (k == null) v.fields else v.fields.filter { it.name !in k.fieldNames } }

    /**
     * [d] as it is saved: a name taken from the kind's naming field where none was typed; the kind's own fields in
     * the table's order with its hidden marks, the entry's other fields after them as they stood.
     */
    fun finished(d: EntryDraft): EntryDraft {
        val k = of(d.kind) ?: return d
        if (!isTabled(k.id)) return d
        val named = if (d.title.isNotBlank()) d else d.copy(title = k.nameFrom?.let { n -> d.fields.firstOrNull { it.name == n }?.value?.trim() }.orEmpty())
        val order = k.fields.filter { it.slot == Slot.FIELD }
        // the first field of each name is the kind's; a second one of the same name stays with the others
        val own = order.mapNotNull { f -> named.fields.firstOrNull { it.name == f.name }?.let { it to f } }
        val taken = own.map { it.first }
        val rest = named.fields.filter { x -> taken.none { it === x } }
        return named.copy(fields = own.map { (x, f) -> x.copy(hidden = f.hidden) } + rest)
    }

    /** The line under an entry's name on a list: the first of its kind's row fields that has a value. Never a hidden value. */
    fun rowLine(v: EntryVersion): String {
        val k = of(v.kind) ?: return ""
        if (k.id == SERVER) return listOf(v.user, v.field("Host")).filter { it.isNotBlank() }.joinToString("@")
        val first = k.rowFields.firstNotNullOfOrNull { n -> v.field(n).takeIf { it.isNotBlank() && k.field(n)?.hidden != true } }.orEmpty()
        // A row named after that very field says nothing by repeating it: the next one, then.
        return if (first.equals(v.title, ignoreCase = true))
            k.rowFields.firstNotNullOfOrNull { n -> v.field(n).takeIf { it.isNotBlank() && !it.equals(v.title, ignoreCase = true) && k.field(n)?.hidden != true } }.orEmpty()
        else first
    }

    // ---- search ------------------------------------------------------------------

    /**
     * Whether [q] (lower case, trimmed) is anywhere in what the entry holds
     * that may be looked for: its name, its kind's name ("wifi", "card"), its
     * tags, username, websites, notes of a kind whose notes are not the secret,
     * and every field's NAME and SHOWN value. Never a password or a hidden
     * field's value: a row appearing as a secret is typed would say what the
     * secret is.
     */
    fun matches(v: EntryVersion, q: String): Boolean {
        if (q.isEmpty()) return true
        val k = of(v.kind)
        val notesHidden = k?.fields?.any { it.slot == Slot.NOTES && it.hidden } == true
        return v.title.lowercase().contains(q) || v.user.lowercase().contains(q) || v.urls.any { it.lowercase().contains(q) } ||
            (!notesHidden && v.notes.lowercase().contains(q)) ||
            v.tags.any { it.lowercase().contains(q) } ||
            (k != null && (k.one.lowercase().contains(q) || k.many.lowercase().contains(q) || k.id == q)) ||
            v.fields.any { f ->
                // hidden by the entry's own mark, or by the table whatever the line says (an older eusafe may have unticked it)
                val hidden = f.hidden || k?.field(f.name)?.hidden == true
                f.name.lowercase().contains(q) || (!hidden && f.value.lowercase().contains(q))
            }
    }

    // ---- how values are shown -------------------------------------------------------

    /** A card number or IBAN in groups of four (an American Express number 4-6-5); anything else as it is. */
    fun grouped(value: String): String {
        val bare = value.filter { !it.isWhitespace() && it != '-' }
        if (bare.length < 8 || !bare.all { it.isLetterOrDigit() }) return value
        if (bare.length == 15 && bare.all { it.isDigit() } && (bare.startsWith("34") || bare.startsWith("37")))
            return bare.substring(0, 4) + " " + bare.substring(4, 10) + " " + bare.substring(10)
        return bare.chunked(4).joinToString(" ")
    }

    /** What is copied for a grouped value: without the spaces a site's box may refuse. */
    fun bare(value: String): String = value.filter { !it.isWhitespace() && it != '-' }

    /** How a value is drawn on the entry's page. */
    fun shown(f: Field, value: String): String = if (f.input == Input.GROUPED) grouped(value) else value

    /** What Copy gives for it. */
    fun copied(f: Field, value: String): String = if (f.input == Input.GROUPED) bare(value) else value

    // ---- running out -----------------------------------------------------------------

    /** How near an entry's "Expires" is. [days] < 0: it is past by that many days. */
    class Expiry(val on: LocalDate, val days: Long) {
        val past: Boolean get() = days < 0
        /** Said plainly, with its figures: "Expired 12 days ago (2026-12-02)" / "Expires in 34 days (2027-01-17)". */
        val words: String get() = when {
            days < -1 -> "Expired ${-days} days ago ($on)"
            days == -1L -> "Expired yesterday ($on)"
            days == 0L -> "Expires today ($on)"
            days == 1L -> "Expires tomorrow ($on)"
            else -> "Expires in $days days ($on)"
        }
        /** For a list row. */
        val short: String get() = when {
            past -> "expired"
            days == 0L -> "expires today"
            else -> "expires in $days d"
        }
    }

    /** Within this many days an expiry is said on the entry. */
    const val NEAR_DAYS = 60L

    /**
     * The entry's expiry when it is past or within [NEAR_DAYS]; null when it
     * is further off, absent, or not a date eusafe reads ([dateOf]).
     */
    fun expiry(v: EntryVersion, today: LocalDate): Expiry? {
        val k = of(v.kind) ?: return null
        val f = k.fields.firstOrNull { it.expires } ?: return null
        val on = dateOf(value(v, f)) ?: return null
        val days = ChronoUnit.DAYS.between(today, on)
        return if (days <= NEAR_DAYS) Expiry(on, days) else null
    }

    /**
     * The last day a typed date covers: "2031-04-30", "30.04.2031",
     * "30/04/2031" (day first), or a month ("04/31", "04/2031", "2031-04"),
     * which runs to its last day as a card's does. Null for anything else:
     * nothing is guessed.
     */
    fun dateOf(text: String): LocalDate? {
        val t = text.trim()
        fun year(y: Int) = if (y < 100) 2000 + y else y
        return runCatching {
            Regex("(\\d{4})-(\\d{1,2})-(\\d{1,2})").matchEntire(t)?.let { m -> return@runCatching LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()) }
            Regex("(\\d{1,2})[./](\\d{1,2})[./](\\d{4})").matchEntire(t)?.let { m -> return@runCatching LocalDate.of(m.groupValues[3].toInt(), m.groupValues[2].toInt(), m.groupValues[1].toInt()) }
            Regex("(\\d{4})-(\\d{1,2})").matchEntire(t)?.let { m -> return@runCatching YearMonth.of(m.groupValues[1].toInt(), m.groupValues[2].toInt()).atEndOfMonth() }
            Regex("(\\d{1,2})\\s*[/-]\\s*(\\d{2}|\\d{4})").matchEntire(t)?.let { m -> return@runCatching YearMonth.of(year(m.groupValues[2].toInt()), m.groupValues[1].toInt()).atEndOfMonth() }
            null
        }.getOrNull()
    }
}

/**
 * The text of the QR code a phone scans to join a Wi-Fi network, as phones
 * read it (the scheme ZXing published and Android and iOS follow):
 *
 *   WIFI:T:WPA;S:<name>;P:<password>;H:true;;
 *
 * In a name or password the characters \ ; , : " are written with a backslash
 * before them. T is WPA (WPA and WPA2, and WPA3 where the network also takes
 * WPA2), SAE (WPA3 only), WEP, or nopass with no P at all. H is written only
 * for a hidden network.
 */
object WifiQr {
    const val WPA = "WPA"
    const val WPA3 = "WPA3 only"
    const val WEP = "WEP"
    const val OPEN = "Open"
    /** As offered in the editor, the usual one first. An empty choice is read as [WPA] when there is a password. */
    val SECURITIES = listOf(WPA, WPA3, WEP, OPEN)

    class Network(val name: String, val password: String, val security: String, val hidden: Boolean)

    fun escape(s: String): String = buildString { for (c in s) { if (c in "\\;,:\"") append('\\'); append(c) } }

    fun text(name: String, password: String, security: String, hidden: Boolean): String {
        val open = security == OPEN || (security.isBlank() && password.isEmpty())
        val t = when { open -> "nopass"; security == WEP -> "WEP"; security == WPA3 -> "SAE"; else -> "WPA" }
        return "WIFI:T:$t;S:${escape(name)};" + (if (open) "" else "P:${escape(password)};") + (if (hidden) "H:true;" else "") + ";"
    }

    fun text(v: EntryVersion): String? {
        val name = v.field(Kinds.WIFI_NETWORK).ifBlank { v.title }
        if (name.isBlank()) return null
        return text(name, v.password, v.field(Kinds.WIFI_SECURITY), v.field(Kinds.WIFI_HIDDEN) == "yes")
    }

    /** What a scanned Wi-Fi code says; null for anything that is not one, or has no network name. */
    fun parse(scanned: String): Network? {
        val t = scanned.trim()
        if (!t.startsWith("WIFI:", ignoreCase = true)) return null
        val parts = HashMap<String, String>()
        val now = StringBuilder()
        var i = 5
        fun end() {
            val s = now.toString(); now.clear()
            val colon = s.indexOf(':')
            if (colon > 0) parts.putIfAbsent(s.substring(0, colon).uppercase(), s.substring(colon + 1))
        }
        // split at the semicolons that have no backslash before them; the backslashes stay for [unescape]
        while (i < t.length) {
            val c = t[i]
            if (c == '\\' && i + 1 < t.length) { now.append(c).append(t[i + 1]); i += 2; continue }
            if (c == ';') end() else now.append(c)
            i++
        }
        end()
        fun unescape(s: String): String = buildString {
            var j = 0
            while (j < s.length) { if (s[j] == '\\' && j + 1 < s.length) j++; append(s[j]); j++ }
        }
        /** A value in double quotes says "this is text, not hex": the quotes are not part of it. */
        fun unquote(s: String) = if (s.length >= 2 && s.startsWith("\"") && s.endsWith("\"")) s.substring(1, s.length - 1) else s
        val name = unescape(unquote(parts["S"].orEmpty()))
        if (name.isEmpty()) return null
        val type = parts["T"].orEmpty().uppercase()
        val password = unescape(unquote(parts["P"].orEmpty()))
        val security = when {
            type == "WEP" -> WEP
            type == "SAE" -> WPA3
            type == "NOPASS" || (type.isEmpty() && password.isEmpty()) -> OPEN
            else -> WPA
        }
        return Network(name, if (security == OPEN) "" else password, security, parts["H"].orEmpty().equals("true", ignoreCase = true))
    }

    /** A scanned network as a new Wi-Fi entry, ready for its editor. */
    fun draft(n: Network): EntryDraft = EntryDraft(
        kind = Kinds.WIFI, title = n.name, password = n.password,
        fields = listOfNotNull(
            EntryVersion.Field(Kinds.WIFI_NETWORK, n.name, false), EntryVersion.Field(Kinds.WIFI_SECURITY, n.security, false),
            if (n.hidden) EntryVersion.Field(Kinds.WIFI_HIDDEN, "yes", false) else null,
        ),
    )
}
