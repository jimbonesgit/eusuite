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
}
