package com.eumeter.keys.core

import java.security.SecureRandom

/*
 * Suggested passwords (docs/EUSAFE.md, "Suggested passwords"; Jim, 2026-12-14:
 * "hold it at once, remember per site"). One set of rules for the desktop's
 * bridge to eubrowser and the phone's autofill sheet:
 *
 *  - [Limits]     what the SITE says about its passwords (the box's maxlength,
 *                 minlength and passwordrules), read before anything is made;
 *  - [Choice]     what the PERSON set on the suggestion (length, which sets);
 *  - [Suggest]    the two together, and the password itself (SecureRandom);
 *  - [SiteMemory] the person's choice remembered for that site, in the vault;
 *  - [Made]       the password held in the vault the moment it is filled or
 *                 copied, until it becomes a login.
 *
 * Nothing here is written anywhere but the vault: a held password and a site's
 * settings are entry versions like any other (kinds "made" and "site"), sealed
 * and merged the same way.
 */

/** What the page says about the box (untrusted: it only ever shapes a password, never where one goes). */
data class SiteRules(val maxLength: Int? = null, val minLength: Int? = null, val passwordRules: String? = null)

/** What the person sets on a suggestion. */
data class Choice(val length: Int = DEFAULT_LENGTH, val upper: Boolean = true, val digits: Boolean = true, val symbols: Boolean = true) {
    companion object { const val DEFAULT_LENGTH = 20 }
}

/**
 * What the site allows. For each set: true = the site requires it, false = it
 * does not take it, null = the person's own choice.
 */
data class Limits(
    val min: Int = MIN,
    val max: Int = MAX,
    val lower: Boolean? = null,
    val upper: Boolean? = null,
    val digits: Boolean? = null,
    val symbols: Boolean? = null,
    /** The symbols this site takes (its own list where it gives one). */
    val symbolSet: String = Generator.SYMBOLS,
    /** The longest run of one character the site takes; 0 = it doesn't say. */
    val maxConsecutive: Int = 0,
) {
    /** True when the site itself shaped the suggestion. */
    val fromSite: Boolean get() = this != Limits()

    /** One plain sentence about what the site said, or null when it said nothing. */
    fun note(): String? {
        val bits = ArrayList<String>()
        if (max < MAX && min > MIN && min < max) bits += "$min to $max characters"
        else if (max < MAX) bits += if (min == max) "exactly $max characters" else "at most $max characters"
        else if (min > MIN) bits += "at least $min characters"
        val no = listOfNotNull("capitals".takeIf { upper == false }, "digits".takeIf { digits == false }, "symbols".takeIf { symbols == false })
        if (no.isNotEmpty()) bits += "no " + no.joinToString(" or ")
        if (symbols != false && symbolSet != Generator.SYMBOLS) bits += "only these symbols: $symbolSet"
        return if (bits.isEmpty()) null else "This site takes " + bits.joinToString(", ") + "."
    }

    companion object {
        const val MIN = 8
        const val MAX = 64
        /** Never longer than this, whatever a page says. */
        const val HARD_MAX = 128

        fun of(rules: SiteRules): Limits {
            val p = rules.passwordRules?.let { PasswordRules.parse(it) }
            val siteMax = listOfNotNull(rules.maxLength, p?.max).filter { it > 0 }.minOrNull()
            val siteMin = listOfNotNull(rules.minLength, p?.min).filter { it in 1..HARD_MAX }.maxOrNull()
            var max = minOf(MAX, siteMax ?: MAX)
            if (siteMin != null && siteMin > max && siteMax == null) max = siteMin
            val min = maxOf(MIN, siteMin ?: MIN).coerceAtMost(max)
            val sets = p?.sets()
            return Limits(min, max, sets?.lower, sets?.upper, sets?.digits, sets?.symbols, sets?.symbolSet ?: Generator.SYMBOLS,
                p?.consecutive?.takeIf { it > 0 } ?: 0)
        }
    }
}

/**
 * The `passwordrules` attribute, as password managers read it:
 *
 *   required: upper; required: lower; required: digit; allowed: [-().&@?'#,/"+];
 *   max-consecutive: 2; minlength: 8; maxlength: 16
 *
 * Classes: upper, lower, digit, special, ascii-printable, unicode, or a
 * [list of characters]. With no `allowed`, only what is `required` is allowed;
 * with neither, everything is. Anything unreadable is skipped: a page can make
 * a suggestion narrower, never break it.
 */
internal class PasswordRules(val min: Int?, val max: Int?, val consecutive: Int?, private val required: List<String>, private val allowed: List<String>) {
    class Sets(val lower: Boolean?, val upper: Boolean?, val digits: Boolean?, val symbols: Boolean?, val symbolSet: String)

    fun sets(): Sets? {
        if (required.isEmpty() && allowed.isEmpty()) return null
        val everything = allowed.any { it == "ascii-printable" || it == "unicode" } || required.any { it == "ascii-printable" || it == "unicode" }
        fun one(name: String): Boolean? = when {
            name in required -> true
            everything || name in allowed -> null
            else -> false
        }
        fun custom(list: List<String>) = list.filter { it.startsWith("[") }.joinToString("") { it.drop(1).dropLast(1) }
            .filter { it.code in 33..126 && !it.isLetterOrDigit() }.toSet().joinToString("")
        val mustOwn = custom(required)
        val mayOwn = custom(allowed)
        val special = one("special")
        val (symbols, set) = when {
            mustOwn.isNotEmpty() -> true to mustOwn
            special == true -> true to Generator.SYMBOLS
            special == null -> null to Generator.SYMBOLS
            mayOwn.isNotEmpty() -> null to mayOwn
            else -> false to ""
        }
        val s = Sets(one("lower"), one("upper"), one("digit"), symbols, set)
        // rules that allow nothing we can make are not rules
        return s.takeIf { it.lower != false || it.upper != false || it.digits != false || it.symbols != false }
    }

    companion object {
        fun parse(text: String): PasswordRules {
            var min: Int? = null; var max: Int? = null; var consecutive: Int? = null
            val required = ArrayList<String>(); val allowed = ArrayList<String>()
            for (rule in split(text.take(1000), ';')) {
                val name = rule.substringBefore(':').trim().lowercase()
                val value = rule.substringAfter(':', "").trim()
                when (name) {
                    "minlength" -> value.toIntOrNull()?.let { min = maxOf(min ?: it, it) }
                    "maxlength" -> value.toIntOrNull()?.let { max = minOf(max ?: it, it) }
                    "max-consecutive" -> value.toIntOrNull()?.let { consecutive = minOf(consecutive ?: it, it) }
                    "required" -> required += classes(value)
                    "allowed" -> allowed += classes(value)
                }
            }
            return PasswordRules(min, max, consecutive, required, allowed)
        }

        private fun classes(value: String): List<String> =
            split(value, ',').map { it.trim() }.filter { it.isNotEmpty() }.map { if (it.startsWith("[")) it else it.lowercase() }

        /** Split at [sep], but never inside a [list of characters] (which may hold commas and semicolons). */
        private fun split(text: String, sep: Char): List<String> {
            val out = ArrayList<String>()
            val now = StringBuilder()
            var open = -1
            for ((i, c) in text.withIndex()) {
                when {
                    open < 0 && c == '[' -> { open = i; now.append(c) }
                    open >= 0 && c == ']' && i > open + 1 -> { open = -1; now.append(c) }
                    open < 0 && c == sep -> { out += now.toString(); now.clear() }
                    else -> now.append(c)
                }
            }
            out += now.toString()
            return out
        }
    }
}

/** How one password is made: the person's [Choice] inside the site's [Limits]. */
data class Recipe(
    val length: Int,
    val lower: Boolean,
    val upper: Boolean,
    val digits: Boolean,
    val symbols: Boolean,
    val symbolSet: String,
    val maxConsecutive: Int,
    val limits: Limits,
) {
    /** What the controls show, and what is remembered for the site. */
    val choice: Choice get() = Choice(length, upper, digits, symbols)
}

object Suggest {
    /** [choice] as far as [limits] let it be. Always something that can be made. */
    fun recipe(choice: Choice, limits: Limits): Recipe {
        val lower = limits.lower != false
        var upper = limits.upper ?: choice.upper
        var digits = limits.digits ?: choice.digits
        val symbols = (limits.symbols ?: choice.symbols) && limits.symbolSet.isNotEmpty()
        if (!lower && !upper && !digits && !symbols) { if (limits.digits != false) digits = true else upper = true }
        return Recipe(choice.length.coerceIn(limits.min, limits.max), lower, upper, digits, symbols, limits.symbolSet, limits.maxConsecutive, limits)
    }

    /** The first suggestion at a box: what the person last set for this site, else the default, inside the site's limits. */
    fun first(remembered: Choice?, rules: SiteRules): Recipe = recipe(remembered ?: Choice(), Limits.of(rules))

    /**
     * A password to [r]: every draw is SecureRandom.nextInt(bound) (no modulo
     * bias), at least one character of each set where the length allows, and
     * no run longer than the site takes.
     */
    fun make(r: Recipe, random: SecureRandom = SecureRandom()): String {
        val sets = listOfNotNull(Generator.LOWER.takeIf { r.lower }, Generator.UPPER.takeIf { r.upper }, Generator.DIGITS.takeIf { r.digits },
            r.symbolSet.takeIf { r.symbols && it.isNotEmpty() })
        require(sets.isNotEmpty() && r.length in 1..Limits.HARD_MAX)
        val all = sets.joinToString("")
        val wanted = sets.take(r.length)
        var chars = CharArray(0)
        repeat(400) {
            chars = CharArray(r.length) { all[random.nextInt(all.length)] }
            val places = (0 until r.length).shuffled(random).take(wanted.size)
            wanted.forEachIndexed { i, set -> chars[places[i]] = set[random.nextInt(set.length)] }
            if (r.maxConsecutive > 0 && all.toSet().size > 1) {
                var run = 1
                for (i in 1 until chars.size) {
                    run = if (chars[i] == chars[i - 1]) run + 1 else 1
                    while (run > r.maxConsecutive) {
                        chars[i] = all[random.nextInt(all.length)]
                        if (chars[i] != chars[i - 1]) run = 1
                    }
                }
            }
            if (wanted.all { set -> chars.any { it in set } }) return String(chars)
        }
        return String(chars)
    }
}

/**
 * The person's own settings for one site's passwords, kept in the vault as an
 * entry of kind "site" (its extra fields carry the settings; no secret in it).
 * Found the way logins are: by the site's host, a subdomain counting as the
 * site. Never the default for anywhere else.
 */
object SiteMemory {
    private const val LENGTH = "length"
    private const val CAPITALS = "capitals"
    private const val DIGITS = "digits"
    private const val SYMBOLS = "symbols"

    /** The same site gets the same entry on every device, so two devices' settings merge as one entry's versions. */
    fun uid(here: String): String = "site-" + sha256(here.lowercase().toByteArray(Charsets.UTF_8)).toHex().take(32)

    fun entry(state: VaultState, webDomain: String?, packageName: String?): EntryHistory? =
        state.sites.filter { Matching.matches(it.current, webDomain, packageName) }
            .maxWithOrNull { a, b -> EntryVersion.ORDER.compare(a.current, b.current) }

    fun choice(state: VaultState, webDomain: String?, packageName: String?): Choice? = entry(state, webDomain, packageName)?.current?.let(::read)

    fun read(v: EntryVersion): Choice? {
        val f = v.fields.associate { it.name to it.value }
        val length = f[LENGTH]?.toIntOrNull()?.takeIf { it in 1..Limits.HARD_MAX } ?: return null
        return Choice(length, f[CAPITALS] != "no", f[DIGITS] != "no", f[SYMBOLS] != "no")
    }

    /** Remember [choice] for this site (nothing is written when it is what the site already has). */
    fun remember(s: VaultSession, webDomain: String?, packageName: String?, choice: Choice) {
        val here = Matching.here(webDomain, packageName) ?: return
        val e = entry(s.state, webDomain, packageName)
        if (e != null && read(e.current) == choice) return
        fun yn(b: Boolean) = if (b) "yes" else "no"
        s.save(e?.uid ?: uid(here), EntryDraft(
            kind = EntryVersion.KIND_SITE,
            title = "Passwords for " + Matching.label(webDomain, packageName),
            urls = e?.current?.urls?.takeIf { it.isNotEmpty() } ?: listOf(here),
            fields = listOf(
                EntryVersion.Field(LENGTH, choice.length.toString(), false), EntryVersion.Field(CAPITALS, yn(choice.upper), false),
                EntryVersion.Field(DIGITS, yn(choice.digits), false), EntryVersion.Field(SYMBOLS, yn(choice.symbols), false),
            ),
        ))
    }
}

/**
 * A suggested password, HELD the moment it is filled or copied: an entry of
 * kind "made" for the site, with no asking. It is not a login and is never
 * offered as one; it stays until the person says "save as a login" (the same
 * entry then becomes the login, so its history carries every password made on
 * the way), or until a sign-in with it updates a login that was already there.
 *
 * One held entry per HOST: making another there adds a version, so the one
 * before stays in the entry's history (the site may have taken it). A
 * password made at another host of the same site is an entry of its own
 * (2026-12-24, docs/EUSAFE.md §14.35): until then a page at
 * evil.example.com that had one made put it, as the current version, into
 * the entry held for example.com, where it was then announced, handed out
 * unasked and kept into example.com's login.
 */
object Made {
    /** What is held for this site or app, newest first. */
    fun held(state: VaultState, webDomain: String?, packageName: String?): List<EntryHistory> =
        state.made.filter { Matching.matches(it.current, webDomain, packageName) }

    /** Hold [password] for this site now; returns the held entry's uid (null where there is no site or app to hold it for). */
    fun hold(s: VaultSession, webDomain: String?, packageName: String?, password: String): String? {
        val here = Matching.here(webDomain, packageName) ?: return null
        require(password.isNotEmpty())
        // (exactly this host, or this very app: [Matching.exact] is true for every held entry of an app)
        val now = held(s.state, webDomain, packageName).firstOrNull { Matching.exact(it.current, webDomain) }
        if (now != null && now.current.password == password) return now.uid
        return s.save(now?.uid, EntryDraft(
            kind = EntryVersion.KIND_MADE,
            title = now?.current?.title?.takeIf { it.isNotBlank() } ?: Matching.label(webDomain, packageName),
            password = password,
            urls = now?.current?.urls?.takeIf { it.isNotEmpty() } ?: listOf(here),
        ))
    }

    /** The passwords this held entry had before its current one, newest first. */
    fun earlier(h: EntryHistory): List<EntryVersion> =
        h.versions.dropLast(1).filter { !it.deleted && it.password.isNotEmpty() && it.password != h.current.password }
            .asReversed().distinctBy { it.password }

    /** What a sign-in (a submitted username and password) is, against what the vault holds for the site. */
    sealed interface Submit {
        /** The entry that gets the new version (null: a new entry). */
        val into: EntryHistory? get() = null
        /** The held entry that is done with once this is saved. */
        val spent: EntryHistory? get() = null

        /** The vault has exactly this login. */
        data object Known : Submit
        /** Nothing like it: a new login. */
        data object New : Submit
        /** A login that is there gets this password; [spent] is the held entry it came from, if it did. */
        class Update(val login: EntryHistory, override val spent: EntryHistory?) : Submit { override val into get() = login }
        /** The password is the one held for this site: the held entry becomes the login. */
        class FromHeld(val held: EntryHistory) : Submit { override val into get() = held }
        /** A held password the person already said yes to, saved before the username was typed: it takes the username now. */
        class Complete(val login: EntryHistory) : Submit { override val into get() = login }
        /**
         * The only login here for this site and name is in a SHARED collection ([login]), and holds another
         * password. What was typed is the person's own and is never written there by a plain yes: saved, it is
         * a login of their own ([into] is null). Only their word for exactly that entry ([save]'s `intoShared`)
         * puts it where the collection's other members read it.
         */
        class Shared(val login: EntryHistory, override val spent: EntryHistory?) : Submit
    }

    /**
     * THE PERSON'S OWN LOGIN WINS (docs/EUSAFE.md §14.12): a sign-in is matched against the vault's own logins
     * first, and a shared one is never updated by it unasked. A member of a collection can put a login for any
     * site and name there; were it matched like the person's own, "Update …?" would write the password they
     * typed where that member reads it.
     */
    /**
     * [exact]: only a login saved for exactly this host is UPDATED by a sign-in ([Matching.exact]); one saved for its
     * parent or a subdomain is known where it is the same, and otherwise the sign-in is a new login. The phone asks
     * so (2026-12-24, docs/EUSAFE.md §14.41): a page at evil.example.com took "Update the password?" for example.com's.
     */
    fun onSubmit(state: VaultState, webDomain: String?, packageName: String?, user: String, password: String, exact: Boolean = false): Submit {
        val all = state.logins.filter { Matching.matches(it.current, webDomain, packageName) }
        val near = all.filter { it.share == null }
        val logins = if (exact) near.filter { Matching.exact(it.current, webDomain) } else near
        val shared = all.filter { it.share != null && it.current.user == user }
        val held = held(state, webDomain, packageName).firstOrNull { h -> h.versions.any { !it.deleted && it.password == password } }
        // THE VERY PASSWORD OF A LOGIN THIS PAGE MAY BE FILLED WITH, on a form that shows no user name (the second page of a
        // sign-in in two steps): nothing new was typed, and nothing is offered (2026-12-26: eusafe's own fill of a saved
        // login was offered to be saved, as a second login with no name)
        if (user.isBlank() && password.isNotEmpty() && all.any { it.current.password == password }) return Submit.Known
        val same = logins.firstOrNull { it.current.user == user }
        if (same != null) return if (same.current.password == password) Submit.Known else Submit.Update(same, held)
        // (the very login, kept for the site's parent or a subdomain: known, and nothing is written)
        // (and the very login where the page wrote its user name its own way, in capitals say: nothing new was typed)
        if (near.any { it.current.user.trim().equals(user.trim(), ignoreCase = true) && it.current.password == password }) return Submit.Known
        if (shared.any { it.current.password == password }) return Submit.Known
        if (held != null) {
            // a change-password form has no username box: the one login this site has is the one being changed
            val only = logins.singleOrNull()
            if (user.isBlank() && only != null) return if (only.current.password == password) Submit.Known else Submit.Update(only, held)
            return Submit.FromHeld(held)
        }
        if (user.isNotBlank()) logins.firstOrNull { l ->
            l.current.user.isBlank() && l.current.password == password && l.versions.any { it.kind == EntryVersion.KIND_MADE }
        }?.let { return Submit.Complete(it) }
        shared.firstOrNull()?.let { return Submit.Shared(it, null) }
        return Submit.New
    }

    enum class Saved { KNOWN, ADDED, UPDATED }

    /**
     * Save a sign-in as [onSubmit] reads it. A held password becomes or updates the login; it never makes a second one.
     * [intoShared]: the person's word that the shared login of that id is to get the password ([Submit.Shared]);
     * without it, what was typed is saved as a login of their own.
     * [exact]: as [onSubmit]'s, and it must be given here whenever it was given there: the question the person
     * answered ("Save this login?") is then the one that is carried out. Without it, a sign-in "checked" as new at
     * evil.example.com was SAVED into example.com's login of the same name (found 2026-12-24, docs/EUSAFE.md §14.43).
     */
    fun save(s: VaultSession, webDomain: String?, packageName: String?, user: String, password: String, title: String? = null, intoShared: String? = null, exact: Boolean = false): Saved {
        fun fresh(): Saved {
            val here = requireNotNull(Matching.here(webDomain, packageName)) { "no site" }
            s.save(null, EntryDraft(title = title?.takeIf { it.isNotBlank() } ?: Matching.label(webDomain, packageName),
                user = user, password = password, urls = listOf(here)))
            return Saved.ADDED
        }
        return when (val x = onSubmit(s.state, webDomain, packageName, user, password, exact)) {
            Submit.Known -> Saved.KNOWN
            is Submit.Update -> {
                s.save(x.login.uid, EntryDraft.of(x.login.current).copy(password = password), openedIn = x.login.place)
                x.spent?.let { s.delete(it.uid) }
                Saved.UPDATED
            }
            is Submit.FromHeld -> { s.save(x.held.uid, loginOf(x.held.current, user, password, title), openedIn = x.held.place); Saved.ADDED }
            is Submit.Complete -> { s.save(x.login.uid, EntryDraft.of(x.login.current).copy(user = user), openedIn = x.login.place); Saved.UPDATED }
            is Submit.Shared ->
                if (intoShared != null && intoShared == x.login.uid) { s.save(x.login.uid, EntryDraft.of(x.login.current).copy(password = password), openedIn = x.login.place); Saved.UPDATED }
                else fresh()
            Submit.New -> fresh()
        }
    }

    /**
     * The person's yes to "Save as a login?": the held entry [heldUid] becomes
     * a login with [user] (which may still be blank: a sign-in fills it in,
     * [Submit.Complete]), or, with [into], gives its password to that login of
     * the same site (whose old password stays in its history) and is put away.
     * Null when there is no such held entry for this site, and when [into] is a SHARED login and [intoShared]
     * does not say the person chose it as that (what eusafe made for them is not handed to others by a plain yes).
     * [exact]: [into] must be a login saved for exactly this host ([mayUpdate]); the phone asks so.
     */
    fun keep(s: VaultSession, heldUid: String, webDomain: String?, packageName: String?, user: String, into: String? = null, intoShared: Boolean = false, exact: Boolean = false): Saved? {
        val h = s.state.entry(heldUid)?.takeIf { !it.deleted && it.current.kind == EntryVersion.KIND_MADE && Matching.matches(it.current, webDomain, packageName) }
            ?: return null
        if (into == null) { s.save(h.uid, loginOf(h.current, user, h.current.password, null), openedIn = h.place); return Saved.ADDED }
        val login = s.state.entry(into)?.takeIf { !it.deleted && !it.current.archived && it.current.kind == EntryVersion.KIND_LOGIN && Matching.matches(it.current, webDomain, packageName) }
            ?.takeIf { it.share == null || intoShared }?.takeIf { !exact || mayUpdate(it, webDomain, packageName, shared = intoShared) } ?: return null
        if (login.current.password != h.current.password) s.save(login.uid, EntryDraft.of(login.current).copy(password = h.current.password), openedIn = login.place)
        s.delete(h.uid)
        return Saved.UPDATED
    }

    /**
     * THE ONE RULE FOR WRITING A PASSWORD INTO A LOGIN THAT IS ALREADY THERE, from a page or an app
     * (2026-12-24, docs/EUSAFE.md §14.45): a login, not deleted or archived, the person's own (a shared one only by
     * their word for it, [shared]), saved for EXACTLY this host ([Matching.exact]) or for this very app. With no
     * place at all (both null: a page eusafe cannot vouch for has none) nothing may be updated. Until this date
     * "Update" after a suggested password took its login from the whole site ([Matching.split]), so a page at
     * evil.example.com could have example.com's password replaced by one it had just been handed.
     */
    fun mayUpdate(login: EntryHistory, webDomain: String?, packageName: String?, shared: Boolean = false): Boolean {
        if (webDomain.isNullOrBlank() && packageName.isNullOrBlank()) return false
        if (login.deleted || login.current.archived || login.current.kind != EntryVersion.KIND_LOGIN) return false
        if (login.share != null && !shared) return false
        return Matching.matches(login.current, webDomain, packageName) && Matching.exact(login.current, webDomain)
    }

    /** The hosts a held password was made for, as words ("" for an app's). */
    fun madeFor(h: EntryHistory): String =
        h.current.urls.mapNotNull { u -> if (u.trim().startsWith(Matching.APP_SCHEME, true)) null else Import.hostOf(u) }.distinct().joinToString()

    /** A held version as the login it becomes. */
    fun loginOf(v: EntryVersion, user: String, password: String, title: String?): EntryDraft =
        EntryDraft.of(v).copy(kind = EntryVersion.KIND_LOGIN, title = title?.takeIf { it.isNotBlank() } ?: v.title, user = user, password = password)
}
