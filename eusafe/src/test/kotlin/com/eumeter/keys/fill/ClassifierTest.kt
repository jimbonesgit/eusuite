package com.eumeter.keys.fill

import com.eumeter.keys.fill.Classifier.Role
import org.junit.Assert.assertEquals
import org.junit.Test

class ClassifierTest {
    private fun c(hints: List<String> = emptyList(), input: Int = 0x01, words: String = "", type: String? = null, ac: String? = null) =
        Classifier.classify(hints, input, words, type, ac)

    @Test fun hintsWin() {
        assertEquals(Role.PASSWORD, c(hints = listOf("password")))
        assertEquals(Role.USERNAME, c(hints = listOf("emailAddress")))
        assertEquals(Role.PASSWORD, c(ac = "current-password"))
        assertEquals(Role.USERNAME, c(ac = "username"))
    }

    @Test fun inputTypes() {
        assertEquals(Role.PASSWORD, c(input = 0x81))        // TEXT | PASSWORD
        assertEquals(Role.PASSWORD, c(input = 0xe1))        // TEXT | WEB_PASSWORD
        assertEquals(Role.USERNAME, c(input = 0x21))        // TEXT | EMAIL_ADDRESS
        assertEquals(null, c(input = 0x12))                 // a number PIN pad is not guessed
    }

    @Test fun htmlAndWords() {
        assertEquals(Role.PASSWORD, c(type = "password"))
        assertEquals(Role.USERNAME, c(type = "email"))
        assertEquals(Role.PASSWORD, c(words = "login_pwd"))
        assertEquals(Role.USERNAME, c(words = "userName field"))
        assertEquals(null, c(words = "passport number"))
        assertEquals(null, c(words = "search"))
        assertEquals(null, c(type = "search", words = "user"))
    }

    // ---- which password boxes ask for a NEW password (where eusafe may suggest one) ----

    private fun pw(new: Boolean? = null, words: String = "") = Classifier.Pw(new, words)

    @Test fun saysNewOrCurrent() {
        assertEquals(true, Classifier.saysNew(listOf("newPassword"), null))
        assertEquals(true, Classifier.saysNew(emptyList(), "new-password"))
        assertEquals(false, Classifier.saysNew(emptyList(), "current-password"))
        assertEquals(null, Classifier.saysNew(listOf("password"), null))
        assertEquals(null, Classifier.saysNew(emptyList(), null))
    }

    @Test fun aSignInIsNeverANewPasswordBox() {
        assertEquals(emptyList<Int>(), Classifier.fresh(listOf(pw())))
        assertEquals(emptyList<Int>(), Classifier.fresh(listOf(pw(new = false))))
        assertEquals(emptyList<Int>(), Classifier.fresh(emptyList()))
    }

    @Test fun signUpAndChangeForms() {
        assertEquals(listOf(0), Classifier.fresh(listOf(pw(new = true))))                              // the screen says so
        assertEquals(listOf(0, 1), Classifier.fresh(listOf(pw(), pw())))                               // password + again
        assertEquals(listOf(1, 2), Classifier.fresh(listOf(pw(), pw(), pw())))                         // current, new, again
        assertEquals(listOf(1), Classifier.fresh(listOf(pw(new = false), pw())))                       // current said, new not
        assertEquals(listOf(1), Classifier.fresh(listOf(pw(words = "old_password"), pw(words = "password"))))
        assertEquals(listOf(1, 2), Classifier.fresh(listOf(pw(new = false), pw(new = true), pw(new = true))))
        assertEquals(listOf(1), Classifier.fresh(listOf(pw(), pw(new = true), pw())))                  // only what is said, when anything is
    }

    // ── identities and cards (docs/EUSAFE.md §14.7) ──

    private fun box(name: String, origin: String? = null, https: Boolean = false, focused: Boolean = false, seen: Boolean = true) =
        FormRules.Box(name, origin, https, focused, seen)

    @Test fun aBoxIsAnAddressOrACardOnlyWhenItSaysSo() {
        assertEquals("street-address", FormRules.name(listOf("postalAddress"), null))
        assertEquals("cc-number", FormRules.name(listOf("creditCardNumber"), null))
        assertEquals("postal-code", FormRules.name(listOf("postalCode"), null))
        assertEquals("cc-csc", FormRules.name(emptyList(), "cc-csc"))
        assertEquals("address-level2", FormRules.name(emptyList(), "section-a shipping address-level2"))
        assertEquals("the hint before the page's word", "cc-number", FormRules.name(listOf("creditCardNumber"), "name"))
        for (nothing in listOf("off", "on", "", "current-password", "username", "one-time-code")) assertEquals(nothing, null, FormRules.name(emptyList(), nothing))
        assertEquals(null, FormRules.name(listOf("password"), null))
        assertEquals(null, FormRules.name(emptyList(), null))
    }

    @Test fun anIdentityIsOfferedForAnAddressNotForALoneEmail() {
        assertEquals(emptyList<Int>(), FormRules.pick(listOf(box("email")), false).identity)
        assertEquals(emptyList<Int>(), FormRules.pick(listOf(box("email"), box("email")), false).identity)
        assertEquals("one telling thing is not a form", emptyList<Int>(), FormRules.pick(listOf(box("email"), box("tel")), false).identity)
        assertEquals(listOf(0, 1, 2), FormRules.pick(listOf(box("email"), box("tel"), box("given-name")), false).identity)
        assertEquals("a part of an address is enough", listOf(0, 1), FormRules.pick(listOf(box("email"), box("postal-code")), false).identity)
    }

    @Test fun onlyBoxesInViewAreFilled() {
        val p = FormRules.pick(listOf(box("given-name"), box("family-name"), box("tel", seen = false), box("street-address"), box("cc-number", seen = false)), false)
        assertEquals(listOf(0, 1, 3), p.identity)
        assertEquals(emptyList<Int>(), p.card)
        // an address form whose only telling boxes are out of view is no form
        assertEquals(true, FormRules.pick(listOf(box("email"), box("street-address", seen = false), box("postal-code", seen = false)), false).isEmpty)
    }

    @Test fun aCardInABrowserOnlyOverHttps() {
        val shop = "https://shop.example"
        assertEquals(listOf(0, 1), FormRules.pick(listOf(box("cc-number", shop, https = true), box("cc-csc", shop, https = true)), true).card)
        assertEquals(emptyList<Int>(), FormRules.pick(listOf(box("cc-number", "http://shop.example"), box("cc-csc", "http://shop.example")), true).card)
        assertEquals("a browser that does not say is not https", emptyList<Int>(), FormRules.pick(listOf(box("cc-number")), true).card)
        // an app's own screen has no address to be https or not: its hinted card boxes are filled
        assertEquals(listOf(0), FormRules.pick(listOf(box("cc-number")), false).card)
        // an identity goes to http as well
        assertEquals(listOf(0, 1), FormRules.pick(listOf(box("given-name", "http://shop.example"), box("street-address", "http://shop.example")), true).identity)
    }

    @Test fun onlyThePageOrFrameThePersonIsIn() {
        val shop = "https://shop.example"; val pay = "https://pay.example"
        val boxes = listOf(box("cc-number", shop, https = true), box("cc-csc", shop, https = true), box("cc-number", pay, https = true, focused = true), box("cc-exp", pay, https = true))
        assertEquals("the frame with the focus, not the page around it", listOf(2, 3), FormRules.pick(boxes, true).card)
        assertEquals("the page, not the frame in it", listOf(0, 1), FormRules.pick(boxes.mapIndexed { i, b -> FormRules.Box(b.name, b.origin, b.https, i == 0, b.seen) }, true).card)
        assertEquals("no focus to tell which: neither", emptyList<Int>(), FormRules.pick(boxes.map { FormRules.Box(it.name, it.origin, it.https, false, it.seen) }, true).card)
        // the focus in a box that is not in view tells nothing
        assertEquals(emptyList<Int>(), FormRules.pick(boxes.map { FormRules.Box(it.name, it.origin, it.https, it.focused, seen = !it.focused) }, true).card)
    }

    @Test fun aValueGoesInOnlyInAShapeTheBoxTakes() {
        val exp = com.eumeter.keys.core.Forms.Value("04/31", listOf("04/2031", "0431"))
        assertEquals("04/31", FormRules.text(exp, null)); assertEquals("04/31", FormRules.text(exp, 5)); assertEquals("0431", FormRules.text(exp, 4))
        assertEquals("never cut to fit", null, FormRules.text(exp, 3))
        val month = com.eumeter.keys.core.Forms.Value("04", listOf("4", "April", "Apr"))
        assertEquals(3, FormRules.option(month, listOf("January", "February", "March", " april ")))
        assertEquals(4, FormRules.option(month, listOf("Month", "01", "02", "03", "04")))
        assertEquals("nothing is chosen by guess", null, FormRules.option(month, listOf("Q1", "Q2")))
        assertEquals(null, FormRules.option(month, emptyList()))
    }
}
