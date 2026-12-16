package com.eumeter.keys.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Random

/** What an identity or a card puts into a form's fields, and what a submitted form says back (docs/EUSAFE.md §14.7). */
class FormsTest {
    @get:Rule val tmp = TemporaryFolder()

    private var now = 1_765_800_000_000L
    private fun session(local: File = tmp.newFolder()) =
        VaultSession(VaultKeys.of(Phrase.generate()), "aaaa000000000001", FileFolder(local), null, { now++ }).also { it.refresh() }

    private fun entry(kind: String, vararg fields: Pair<String, String>, title: String = "x") = EntryVersion(JSONObject()
        .put("uid", "u1").put("dev", "d").put("seq", 1).put("at", 5).put("kind", kind).put("title", title)
        .put("fields", JSONArray(fields.map { JSONObject().put("name", it.first).put("value", it.second).put("hidden", false) })), "test")

    private val anna = entry(Kinds.IDENTITY, "First names" to "Anna Nora", "Last name" to "van Dyke", "Address line 1" to "12 Long Lane", "Address line 2" to "Flat 3",
        "City" to "Exampleton", Forms.STATE to "California", "Postcode" to "EX1 2MP", "Country" to "Deutschland", "Phone" to "+49 (0)170 123-4567", "Email" to "anna@example.org",
        Forms.COMPANY to "Dyke & Co", "Birthday" to "1988-04-07")
    private val visa = entry(Kinds.CARD, "Cardholder" to "Anna N. van Dyke", Kinds.CARD_NUMBER to "4111 1111 1111 1111", Kinds.EXPIRES to "04/31", "Security code" to "123", "Issuer" to "My bank")

    private fun v(e: EntryVersion, name: String, asked: Collection<String>? = null) = Forms.values(e, asked)[name]

    // ---- names --------------------------------------------------------------------------

    @Test fun firstNamesAreSplitOnlyWhereTheFormHasAMiddleNameBox() {
        assertEquals("Anna Nora van Dyke", v(anna, "name")!!.value)
        assertEquals("Anna Nora", v(anna, "given-name", listOf("given-name", "family-name"))!!.value)
        assertEquals("van Dyke", v(anna, "family-name")!!.value)
        val three = Forms.values(anna, listOf("given-name", "additional-name", "family-name"))
        assertEquals("Anna", three["given-name"]!!.value); assertEquals("Nora", three["additional-name"]!!.value)
        // one first name and a middle-name box: the box stays empty, nothing is invented
        assertNull(Forms.values(entry(Kinds.IDENTITY, "First names" to "Anna", "Last name" to "Dyke"), listOf("given-name", "additional-name"))["additional-name"])
    }

    @Test fun aFullNameInOneBoxIsSplit() {
        fun s(t: String) = Forms.splitName(t).let { it.first to it.last }
        assertEquals("Anna" to "Dyke", s("Anna Dyke"))
        assertEquals("Anna Nora" to "Dyke", s("  Anna   Nora Dyke "))
        assertEquals("Ludwig" to "van Beethoven", s("Ludwig van Beethoven"))
        assertEquals("Maria" to "de la Cruz", s("Maria de la Cruz"))
        assertEquals("Anna" to "Dyke", s("Dyke, Anna"))
        assertEquals("Cher" to "", s("Cher"))
        assertEquals("" to "", s("  "))
        assertEquals("山田太郎" to "", s("山田太郎"))            // stated: not split
        // a first name that is itself a particle is not swallowed into the last name
        assertEquals("Van" to "Morrison", s("Van Morrison"))
    }

    // ---- the address --------------------------------------------------------------------

    @Test fun theSecondLineIsNeverLost() {
        val one = Forms.values(anna, listOf("address-line1", "postal-code"))
        assertEquals("12 Long Lane, Flat 3", one["address-line1"]!!.value)
        val two = Forms.values(anna, listOf("address-line1", "address-line2"))
        assertEquals("12 Long Lane", two["address-line1"]!!.value); assertEquals("Flat 3", two["address-line2"]!!.value)
        val street = Forms.values(anna, listOf("street-address"))["street-address"]!!
        assertEquals("12 Long Lane\nFlat 3", street.value); assertEquals(listOf("12 Long Lane, Flat 3"), street.forms)
        assertEquals("12 Long Lane", Forms.values(anna, listOf("street-address", "address-line2"))["street-address"]!!.value)
        assertEquals("Exampleton", v(anna, "address-level2")!!.value); assertEquals("EX1 2MP", v(anna, "postal-code")!!.value)
        assertEquals("Dyke & Co", v(anna, "organization")!!.value)
    }

    @Test fun aCountryIsACodeOrANameInSeveralLanguages() {
        val c = v(anna, "country")!!
        assertEquals("Deutschland", c.value)                       // as the person wrote it, for a box that takes text
        assertTrue(c.forms.toString(), c.forms.containsAll(listOf("DE", "Germany", "DEU", "Allemagne")))
        assertEquals("DE", Countries.code("germany")); assertEquals("DE", Countries.code(" de ")); assertEquals("DE", Countries.code("DEU")); assertEquals("DE", Countries.code("Allemagne"))
        assertEquals("US", Countries.code("USA")); assertEquals("US", Countries.code("U.S.A.")); assertEquals("US", Countries.code("United States")); assertEquals("GB", Countries.code("UK"))
        assertEquals("NL", Countries.code("Nederland")); assertEquals("IE", Countries.code("Ireland")); assertEquals("JP", Countries.code("日本"))
        assertNull(Countries.code("Atlantis")); assertNull(Countries.code(""))
        // a country eusafe cannot place is passed on as written, with no other shapes
        val odd = v(entry(Kinds.IDENTITY, "First names" to "A", "Country" to "Atlantis"), "country")!!
        assertEquals("Atlantis", odd.value); assertEquals(emptyList<String>(), odd.forms)
    }

    @Test fun aStateIsItsNameOrItsLettersInTheUnitedStatesAndCanada() {
        assertEquals(listOf("CA"), Regions.shapes("California", "US")); assertEquals(listOf("California"), Regions.shapes("ca", "US"))
        assertEquals(listOf("Ontario"), Regions.shapes("ON", "CA")); assertEquals(listOf("QC"), Regions.shapes("Quebec", null))
        assertEquals(emptyList<String>(), Regions.shapes("Bayern", "DE")); assertEquals(emptyList<String>(), Regions.shapes("California", "DE"))
        // Anna's country is Germany: "California" is passed on as written
        assertEquals(emptyList<String>(), v(anna, "address-level1")!!.forms)
        assertEquals(listOf("CA"), v(entry(Kinds.IDENTITY, "First names" to "A", Forms.STATE to "California", "Country" to "USA"), "address-level1")!!.forms)
    }

    // ---- the phone ----------------------------------------------------------------------

    @Test fun aPhoneNumberInItsShapes() {
        val t = Forms.values(anna)
        assertEquals("+49 (0)170 123-4567", t["tel"]!!.value)
        assertEquals(listOf("+491701234567", "01701234567"), t["tel"]!!.forms)
        assertEquals("01701234567", t["tel-national"]!!.value); assertEquals(listOf("1701234567"), t["tel-national"]!!.forms)
        assertEquals("+49", t["tel-country-code"]!!.value); assertEquals(listOf("49", "0049"), t["tel-country-code"]!!.forms)
        fun p(s: String) = Phone.read(s)!!.let { listOf(it.code, it.compact, it.national) }
        assertEquals(listOf("1", "+12125550100", "2125550100"), p("+1 (212) 555-0100"))           // no 0 in North America
        assertEquals(listOf("353", "+35315550100", "015550100"), p("00353 1 555 0100"))             // 00 is +
        assertEquals(listOf("44", "+442079460000", "02079460000"), p("+44 20 7946 0000"))
        assertEquals(listOf("34", "+34912345678", "912345678"), p("+34 912 345 678"))               // Spain: nothing added
        assertEquals(listOf("", "02079460000", "02079460000"), p("020 7946 0000"))                  // no code written: its figures
        assertNull(Phone.read("12")); assertNull(Phone.read("call me"))
        // every code is found whole: none begins another
        for (code in Phone.TRUNK_ZERO) assertEquals(code, Phone.read("+$code 555 123456")!!.code)
    }

    @Test fun aBirthdayIsADayAMonthAndAYear() {
        val b = Forms.values(anna)
        assertEquals("1988-04-07", b["bday"]!!.value); assertTrue(b["bday"]!!.forms.containsAll(listOf("07/04/1988", "07.04.1988")))
        assertEquals("07", b["bday-day"]!!.value); assertEquals("04", b["bday-month"]!!.value); assertEquals("1988", b["bday-year"]!!.value)
        // a month alone is no birthday
        assertNull(v(entry(Kinds.IDENTITY, "First names" to "A", "Birthday" to "04/88"), "bday"))
    }

    // ---- the card -----------------------------------------------------------------------

    @Test fun anExpiryInEveryShapeABoxOrTwoDropDownsWant() {
        val c = Forms.values(visa)
        assertEquals("04/31", c["cc-exp"]!!.value)
        assertTrue(c["cc-exp"]!!.forms.toString(), c["cc-exp"]!!.forms.containsAll(listOf("04/2031", "2031-04", "0431", "042031", "04-31", "04 / 31", "04 / 2031")))
        assertEquals("04", c["cc-exp-month"]!!.value)
        assertTrue(c["cc-exp-month"]!!.forms.toString(), c["cc-exp-month"]!!.forms.containsAll(listOf("4", "April", "Apr", "avril", "04 - April")))
        assertEquals("2031", c["cc-exp-year"]!!.value); assertEquals(listOf("31"), c["cc-exp-year"]!!.forms)
        // however the person wrote it in eusafe
        for (typed in listOf("04/31", "4/31", "04/2031", "04 / 31", "04-31", "2031-04", "0431", "042031", "04.31", "2031/04", "30/04/2031", "2031-04-30"))
            assertEquals(typed, 4 to 2031, Forms.expiryOf(typed))
        for (typed in listOf("", "13/31", "soon", "0031", "4", "2031"))
            assertNull(typed, Forms.expiryOf(typed))
        // an expiry eusafe cannot read fills no expiry box: nothing is guessed
        assertNull(v(entry(Kinds.CARD, Kinds.CARD_NUMBER to "4111111111111111", Kinds.EXPIRES to "next spring"), "cc-exp"))
    }

    @Test fun theNumberTheNameTheCodeAndTheNetwork() {
        val c = Forms.values(visa)
        assertEquals("4111111111111111", c["cc-number"]!!.value); assertEquals(listOf("4111 1111 1111 1111"), c["cc-number"]!!.forms)
        assertEquals("Anna N. van Dyke", c["cc-name"]!!.value); assertEquals("Anna N.", c["cc-given-name"]!!.value); assertEquals("van Dyke", c["cc-family-name"]!!.value)
        assertEquals("123", c["cc-csc"]!!.value)
        assertEquals("visa", c["cc-type"]!!.value); assertTrue(c["cc-type"]!!.forms.contains("Visa"))
        for ((n, id) in listOf("4111111111111111" to "visa", "5555555555554444" to "mastercard", "2223003122003222" to "mastercard", "378282246310005" to "amex",
            "6011111111111117" to "discover", "30569309025904" to "diners", "3530111333300000" to "jcb", "6200000000000005" to "unionpay", "6759649826438453" to "maestro"))
            assertEquals(n, id, Forms.Network.of(n)!!.id)
        assertNull(Forms.Network.of("9999999999999995")); assertNull(Forms.Network.of("41"))
        // only what is asked for is answered
        assertEquals(setOf("cc-exp-month", "cc-exp-year"), Forms.values(visa, listOf("cc-exp-month", "cc-exp-year", "tel", "password")).keys)
        // a card gives nothing to an address form and an identity nothing to a card form
        assertEquals(emptySet<String>(), Forms.values(visa, Forms.IDENTITY_NAMES).keys)
        assertEquals(emptySet<String>(), Forms.values(anna, Forms.CARD_NAMES).keys)
        // a login, a note, a Wi-Fi network fill no form at all
        assertEquals(emptySet<String>(), Forms.values(entry(EntryVersion.KIND_LOGIN, "First names" to "A", Kinds.CARD_NUMBER to "4111111111111111")).keys)
    }

    @Test fun aListSaysTheLastFourFiguresAndNothingMore() {
        assertEquals("Visa ·· 1111", Forms.line(visa))
        assertEquals("Exampleton", Forms.line(anna))
        assertEquals("Card ·· 9995", Forms.cardLine("9999999999999995"))
        assertEquals("My bank", Forms.cardLine("", "My bank"))
        assertFalse(Forms.line(visa).contains("4111")); assertFalse(Forms.line(visa).contains("123"))
        assertFalse(Forms.Value("4111111111111111").toString().contains("4111"))
    }

    @Test fun onlyACardNumberIsACardNumber() {
        for (n in listOf("4111111111111111", "4111 1111 1111 1111", "4111-1111-1111-1111", "378282246310005", "30569309025904"))
            assertTrue(n, Forms.isCardNumber(n))
        for (n in listOf("4111111111111112", "", "411111111111", "41111111111111111111", "4111x11111111111", "1234567890123456", "４１１１１１１１１１１１１１１１", "٤١١١١١١١١١١١١١١١"))
            assertFalse(n, Forms.isCardNumber(n))
    }

    // ---- what a submitted form says ------------------------------------------------------------

    @Test fun aSubmittedAddressIsReadBack() {
        val r = Forms.read(Forms.IDENTITY, mapOf("name" to "Ludwig van Beethoven", "street-address" to "Bonngasse 20\nHinterhaus", "address-level2" to "Bonn",
            "postal-code" to "53111", "country" to "DE", "tel-country-code" to "+49", "tel-national" to "0228 9817525", "email" to "l@example.org", "password" to "x"))!!
        assertEquals(mapOf("First names" to "Ludwig", "Last name" to "van Beethoven", "Address line 1" to "Bonngasse 20", "Address line 2" to "Hinterhaus", "City" to "Bonn",
            "Postcode" to "53111", "Country" to "Germany", "Phone" to "+49 0228 9817525", "Email" to "l@example.org"), r)
        // too little: a name alone, an address with no name, a postcode with no city
        assertNull(Forms.read(Forms.IDENTITY, mapOf("name" to "Anna Dyke", "email" to "a@example.org")))
        assertNull(Forms.read(Forms.IDENTITY, mapOf("address-line1" to "12 Long Lane", "postal-code" to "EX1")))
        assertNull(Forms.read(Forms.IDENTITY, mapOf("given-name" to "Anna", "postal-code" to "EX1")))
        assertEquals(setOf("First names", "Postcode", "City"), Forms.read(Forms.IDENTITY, mapOf("given-name" to "Anna", "postal-code" to "EX1", "address-level2" to "X"))!!.keys)
    }

    @Test fun aSubmittedCardIsReadBackAndItsCodeOnlyWhenAsked() {
        val form = mapOf("cc-name" to "Anna Dyke", "cc-number" to "5555 5555 5555 4444", "cc-exp-month" to "April", "cc-exp-year" to "31", "cc-csc" to "987")
        assertEquals(mapOf("Cardholder" to "Anna Dyke", Kinds.CARD_NUMBER to "5555555555554444", Kinds.EXPIRES to "04/31"), Forms.read(Forms.CARD, form))
        assertEquals("987", Forms.read(Forms.CARD, form, code = true)!!["Security code"])
        assertEquals("12/30", Forms.read(Forms.CARD, mapOf("cc-number" to "4111111111111111", "cc-exp" to "12 / 2030"))!![Kinds.EXPIRES])
        assertEquals("04/31", Forms.read(Forms.CARD, mapOf("cc-number" to "4111111111111111", "cc-exp-month" to "04 - April", "cc-exp-year" to "2031"))!![Kinds.EXPIRES])
        // not a card number: nothing to save; a code that is not three or four figures is not kept
        assertNull(Forms.read(Forms.CARD, mapOf("cc-number" to "1234567890123456", "cc-exp" to "04/31")))
        assertNull(Forms.read(Forms.CARD, mapOf("cc-name" to "Anna")))
        assertNull(Forms.read(Forms.CARD, mapOf("cc-number" to "4111111111111111", "cc-csc" to "12345"), code = true)!!["Security code"])
        for (m in 1..12) for (shape in Forms.values(entry(Kinds.CARD, Kinds.CARD_NUMBER to "4111111111111111", Kinds.EXPIRES to "%02d/31".format(m)))["cc-exp-month"]!!.all)
            assertEquals(shape, m, Forms.monthOf(shape))
        assertNull(Forms.monthOf("13")); assertNull(Forms.monthOf("Smarch"))
    }

    @Test fun newKnownAndUpdate() {
        val s = session()
        val card = mapOf("cc-name" to "Anna Dyke", "cc-number" to "4111111111111111", "cc-exp" to "04/31", "cc-csc" to "123")
        assertTrue(Forms.check(s.state, Forms.CARD, card) is Forms.Check.New)
        assertEquals(Forms.Saved.ADDED, Forms.save(s, Forms.CARD, card))
        val saved = s.state.kept.single().current
        assertEquals("Visa ·· 1111", saved.title); assertEquals("card", saved.kind)
        assertEquals("", saved.field("Security code"))                      // never unless asked
        assertTrue(saved.fields.first { it.name == Kinds.CARD_NUMBER }.hidden)
        assertTrue(Forms.check(s.state, Forms.CARD, card) is Forms.Check.Known)
        assertEquals(Forms.Saved.KNOWN, Forms.save(s, Forms.CARD, card))
        assertTrue(Forms.check(s.state, Forms.CARD, card + ("cc-exp" to "0431")) is Forms.Check.Known)       // the same month, written otherwise
        // the same number with a later expiry: that card, updated; its old expiry stays in its history
        val later = card + ("cc-exp" to "04/2034")
        assertEquals(listOf(Kinds.EXPIRES), (Forms.check(s.state, Forms.CARD, later) as Forms.Check.Update).changes)
        assertEquals(Forms.Saved.UPDATED, Forms.save(s, Forms.CARD, later, into = s.state.kept.single().uid, code = true))
        val e = s.state.kept.single()
        assertEquals(listOf("04/31", "04/34"), e.versions.map { it.field(Kinds.EXPIRES) })
        assertEquals("123", e.current.field("Security code")); assertTrue(e.current.fields.first { it.name == "Security code" }.hidden)
        // another number: another card
        assertEquals(Forms.Saved.ADDED, Forms.save(s, Forms.CARD, card + ("cc-number" to "5555555555554444")))
        assertEquals(2, s.state.kept.size)
        // nothing to save changes nothing
        assertEquals(Forms.Saved.NOTHING, Forms.save(s, Forms.CARD, mapOf("cc-number" to "17")))
        assertEquals(2, s.state.kept.size)
    }

    @Test fun anIdentityIsKnownUpdatedOrNewAndAFormNeverEmptiesAField() {
        val s = session()
        val home = mapOf("given-name" to "Anna", "family-name" to "Dyke", "address-line1" to "12 Long Lane", "address-level2" to "Exampleton", "postal-code" to "EX1 2MP",
            "country" to "IE", "tel" to "+353 1 555 0100", "email" to "anna@example.org")
        assertEquals(Forms.Saved.ADDED, Forms.save(s, Forms.IDENTITY, home))
        val uid = s.state.kept.single().uid
        assertEquals("Anna Dyke", s.state.kept.single().current.title); assertEquals("Ireland", s.state.kept.single().current.field("Country"))
        // the same again, written otherwise: known
        assertTrue(Forms.check(s.state, Forms.IDENTITY, home + ("tel" to "01 555 0100") + ("country" to "Ireland") + ("address-level2" to " exampleton ")) is Forms.Check.Known)
        // a form with fewer fields that all agree: known
        assertTrue(Forms.check(s.state, Forms.IDENTITY, mapOf("name" to "Anna Dyke", "address-line1" to "12 Long Lane")) is Forms.Check.Known)
        // the same person at a new address: an update of that entry is offered, naming what differs
        val moved = home + ("address-line1" to "3 New Road") + ("postal-code" to "NW1 1AA")
        val up = Forms.check(s.state, Forms.IDENTITY, moved) as Forms.Check.Update
        assertEquals(uid, up.entry.uid); assertEquals(listOf("Address line 1", "Postcode"), up.changes); assertTrue("as likely a second address", up.moved)
        // …and may be saved beside it instead
        assertEquals(Forms.Saved.ADDED, Forms.save(s, Forms.IDENTITY, moved, fresh = true))
        assertEquals(2, s.state.kept.size)
        // an update writes only what the form said: the email it did not have stays
        assertEquals(Forms.Saved.UPDATED, Forms.save(s, Forms.IDENTITY, mapOf("name" to "Anna Dyke", "address-line1" to "12 Long Lane", "tel" to "+353 86 000 0000"), into = uid))
        val e = s.state.entry(uid)!!.current
        assertEquals("+353 86 000 0000", e.field("Phone")); assertEquals("anna@example.org", e.field("Email")); assertEquals("EX1 2MP", e.field("Postcode"))
        // someone else: new
        assertTrue(Forms.check(s.state, Forms.IDENTITY, home + ("given-name" to "Brian")) is Forms.Check.New)
        // "into" must be a kept identity: a login's uid, a deleted entry, an unknown one are refused
        val login = s.save(null, EntryDraft(title = "Bank", user = "me", password = "pw"))
        assertEquals(Forms.Saved.NOTHING, Forms.save(s, Forms.IDENTITY, moved, into = login))
        assertEquals(Forms.Saved.NOTHING, Forms.save(s, Forms.IDENTITY, moved, into = "no-such"))
        s.delete(uid)
        assertEquals(Forms.Saved.NOTHING, Forms.save(s, Forms.IDENTITY, moved, into = uid))
        assertEquals("pw", s.state.entry(login)!!.current.password)
        // archived identities and cards are neither offered nor matched
        val other = s.state.kept.single { it.current.kind == Kinds.IDENTITY }.uid
        s.mark(other) { it.copy(archived = true) }
        assertEquals(emptyList<EntryHistory>(), Forms.offered(s.state, Forms.IDENTITY))
        assertTrue(Forms.check(s.state, Forms.IDENTITY, moved) is Forms.Check.New)
    }

    // ---- a fresh reader's finds (docs/EUSAFE.md §14.13) ------------------------------------------

    /** "Home" and "Work" under one name, brought over from the browser one after the other, are two (a save with no target used to become an update). */
    @Test fun aSaveWithoutATargetNeverWritesIntoAnEntryThatIsThere() {
        val s = session()
        val home = mapOf("name" to "Anna Dyke", "address-line1" to "12 Long Lane", "postal-code" to "EX1 2MP", "address-level2" to "Exampleton")
        val work = mapOf("name" to "Anna Dyke", "address-line1" to "1 Office Park", "postal-code" to "EX9 9ZZ", "address-level2" to "Exampleton", "organization" to "Dyke & Co")
        assertEquals(Forms.Saved.ADDED, Forms.save(s, Forms.IDENTITY, home))
        assertEquals(Forms.Saved.ADDED, Forms.save(s, Forms.IDENTITY, work))
        assertEquals(Forms.Saved.KNOWN, Forms.save(s, Forms.IDENTITY, home))
        assertEquals(setOf("12 Long Lane", "1 Office Park"), s.state.kept.map { it.current.field("Address line 1") }.toSet())
        assertTrue(s.state.kept.all { it.versions.size == 1 })
        val card = mapOf("cc-number" to "4111111111111111", "cc-exp" to "04/31")
        assertEquals(Forms.Saved.ADDED, Forms.save(s, Forms.CARD, card))
        assertEquals(Forms.Saved.ADDED, Forms.save(s, Forms.CARD, card + ("cc-exp" to "05/35")))
    }

    @Test fun aFormsOwnNumberForAnOptionIsNoStateAndNoCountry() {
        val form = mapOf("name" to "Anna Dyke", "address-line1" to "12 Long Lane", "address-level1" to "57", "country" to "21")
        val read = Forms.read(Forms.IDENTITY, form)!!
        assertNull(read[Forms.STATE]); assertNull(read["Country"])
        assertEquals("Ireland", Forms.read(Forms.IDENTITY, form + ("country" to "IE"))!!["Country"])
        // the name beats the number, whichever box has it
        assertEquals("Ireland", Forms.read(Forms.IDENTITY, form + ("country-name" to "Ireland"))!!["Country"])
    }

    @Test fun aFormWithOnlyALastNameIsNotTheWholeFamily() {
        val s = session()
        Forms.save(s, Forms.IDENTITY, mapOf("given-name" to "Anna", "family-name" to "Dyke", "address-line1" to "12 Long Lane", "postal-code" to "EX1 2MP", "email" to "anna@example.org"))
        val other = mapOf("family-name" to "Dyke", "address-line1" to "3 New Road", "postal-code" to "NW1 1AA")
        assertTrue(Forms.check(s.state, Forms.IDENTITY, other) is Forms.Check.New)
        // with something that is hers it is her
        assertTrue(Forms.check(s.state, Forms.IDENTITY, other + ("email" to "anna@example.org")) is Forms.Check.Update)
    }

    @Test fun aHouseNumberAThirdLineAndACountrysCodeInBoxesOfTheirOwn() {
        assertEquals("12" to "Long Lane", Forms.houseNumber("12 Long Lane")); assertEquals("20a" to "Bonngasse", Forms.houseNumber("Bonngasse 20a"))
        for (no in listOf("Flat 3, 12 Long Lane", "Rose Cottage", "5 Avenue 12", "", "12")) assertNull(no, Forms.houseNumber(no))
        val v = Forms.values(anna, listOf("address-line1", "address-housenumber", "address-line2", "tel", "tel-country-code"))
        assertEquals("Long Lane", v["address-line1"]!!.value); assertEquals("12", v["address-housenumber"]!!.value); assertEquals("Flat 3", v["address-line2"]!!.value)
        // the code is in its own box: the number beside it does not say it again
        assertEquals("+49", v["tel-country-code"]!!.value); assertEquals("01701234567", v["tel"]!!.value)
        val said = mapOf("name" to "Anna Dyke", "address-line1" to "Bonngasse", "address-housenumber" to "20", "address-line3" to "Hof", "country" to "DE", "tel" to "0170 1234567", "tel-country-code" to "+49")
        val read = Forms.read(Forms.IDENTITY, said)!!
        assertEquals("Bonngasse 20", read["Address line 1"]); assertEquals("Hof", read["Address line 2"])
        assertTrue(Forms.same("Phone", "+49 170 1234567", read["Phone"]!!))
        assertEquals("20 Bonngasse", Forms.read(Forms.IDENTITY, said + ("country" to "IE"))!!["Address line 1"])
        assertEquals("Bonngasse 20", Forms.read(Forms.IDENTITY, said + ("address-line1" to "Bonngasse 20"))!!["Address line 1"])
    }

    @Test fun aBirthdayInThreeBoxes() {
        val form = mapOf("name" to "Anna Dyke", "address-line1" to "12 Long Lane", "bday-day" to "7", "bday-month" to "April", "bday-year" to "1988")
        assertEquals("1988-04-07", Forms.read(Forms.IDENTITY, form)!!["Birthday"])
        assertNull(Forms.read(Forms.IDENTITY, form + ("bday-day" to "31"))!!["Birthday"])
        assertNull(Forms.read(Forms.IDENTITY, form - "bday-year")!!["Birthday"])
    }

    // ---- hints -------------------------------------------------------------------------------

    @Test fun androidsHintsAndTheWebsNamesAreOneSetOfFields() {
        for ((hint, name) in listOf("postalAddress" to "street-address", "postalCode" to "postal-code", "creditCardNumber" to "cc-number", "creditCardSecurityCode" to "cc-csc",
            "creditCardExpirationDate" to "cc-exp", "creditCardExpirationMonth" to "cc-exp-month", "creditCardExpirationYear" to "cc-exp-year", "name" to "name", "phone" to "tel",
            "emailAddress" to "email", "personGivenName" to "given-name", "personFamilyName" to "family-name", "addressLocality" to "address-level2", "addressRegion" to "address-level1",
            "addressCountry" to "country", "phoneNational" to "tel-national", "cc-number" to "cc-number", "CC-EXP" to "cc-exp", "shipping street-address" to "street-address",
            "section-pay billing postal-code" to "postal-code", "given-name" to "given-name", " tel " to "tel"))
            assertEquals(hint, name, Forms.nameOf(hint))
        for (hint in listOf("password", "username", "newPassword", "current-password", "one-time-code", "", "off", "creditCardExpirationDay", "smsOTPCode", "cc-foo"))
            assertNull(hint, Forms.nameOf(hint))
        // every name belongs to exactly one kind
        for (n in Forms.IDENTITY_NAMES) assertEquals(Forms.IDENTITY, Forms.kindOf(n))
        for (n in Forms.CARD_NAMES) assertEquals(Forms.CARD, Forms.kindOf(n))
        assertNull(Forms.kindOf("password"))
    }

    // ---- anything at all -----------------------------------------------------------------------

    @Test fun whateverAnEntryOrAFormHoldsNothingThrowsAndNothingGrows() {
        val r = Random(20261215)
        val scraps = listOf("", " ", "\n", "0", "00", "+", "+0", "++49", "00000000", "4111111111111111", "13/13", "99/9999", "\u0000", "a".repeat(5000), "١٢٣٤", "１２/３４", "💳", "//", "--", "..",
            "2031-13-45", "+999999999999999999999", "(0)", "van", "van der", ",", ",,", "Dyke,", ", Anna")
        fun scrap() = if (r.nextInt(4) == 0) String(CharArray(r.nextInt(30)) { r.nextInt(0x3000).toChar() }) else scraps[r.nextInt(scraps.size)]
        val s = session()
        repeat(3000) {
            val kind = if (r.nextBoolean()) Kinds.CARD else Kinds.IDENTITY
            val k = Kinds.of(kind)!!
            val e = entry(kind, *k.fields.filter { it.slot == Kinds.Slot.FIELD && r.nextInt(3) > 0 }.map { it.name to scrap() }.toTypedArray())
            val out = Forms.values(e, if (r.nextBoolean()) null else Forms.namesOf(kind).filter { r.nextBoolean() })
            assertTrue(out.keys.all { it in Forms.namesOf(kind) })
            assertTrue(out.values.all { it.value.isNotBlank() })
            Forms.line(e)
            val form = (Forms.namesOf(kind) + listOf("password", "x")).filter { r.nextInt(3) > 0 }.associateWith { scrap() }
            val read = Forms.read(kind, form, r.nextBoolean())
            if (read != null) assertTrue(read.values.all { it.length <= Forms.MAX_VALUE && it.isNotBlank() })
            Forms.check(s.state, kind, form)
        }
        // what is read can be saved, and is then known
        val form = mapOf("cc-number" to "4111111111111111", "cc-name" to "a".repeat(5000), "cc-exp" to "04/31")
        assertEquals(Forms.Saved.ADDED, Forms.save(s, Forms.CARD, form))
        assertEquals(Forms.MAX_VALUE, s.state.kept.single().current.field("Cardholder").length)
        assertTrue(Forms.check(s.state, Forms.CARD, form) is Forms.Check.Known)
    }
}
