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
}
