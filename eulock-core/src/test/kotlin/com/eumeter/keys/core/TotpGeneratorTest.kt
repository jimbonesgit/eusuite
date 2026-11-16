package com.eumeter.keys.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom

class TotpGeneratorTest {

    // RFC 6238 Appendix B, 8 digits.
    @Test fun rfc6238Vectors() {
        val sha1 = Totp.Spec("12345678901234567890".toByteArray(), digits = 8, algorithm = "SHA1")
        val sha256 = Totp.Spec("12345678901234567890123456789012".toByteArray(), digits = 8, algorithm = "SHA256")
        val sha512 = Totp.Spec("1234567890123456789012345678901234567890123456789012345678901234".toByteArray(), digits = 8, algorithm = "SHA512")
        val times = longArrayOf(59, 1111111109, 1111111111, 1234567890, 2000000000, 20000000000)
        val e1 = listOf("94287082", "07081804", "14050471", "89005924", "69279037", "65353130")
        val e256 = listOf("46119246", "68084774", "67062674", "91819424", "90698825", "77737706")
        val e512 = listOf("90693936", "25091201", "99943326", "93441116", "38618901", "47863826")
        times.forEachIndexed { i, t ->
            assertEquals(e1[i], Totp.code(sha1, t))
            assertEquals(e256[i], Totp.code(sha256, t))
            assertEquals(e512[i], Totp.code(sha512, t))
        }
    }

    @Test fun readsOtpauthLinks() {
        // "12345678901234567890" in base32.
        val s = Totp.parse("otpauth://totp/Example:alice%40example.org?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ&issuer=Example&digits=8")!!
        assertEquals("Example", s.issuer)
        assertEquals("alice@example.org", s.account)
        assertEquals("94287082", Totp.code(s, 59))
    }

    @Test fun readsBareSecretsLeniently() {
        val s = Totp.parse("gezd gnbv gy3t qojq gezd gnbv gy3t qojq")!!
        assertEquals("12345678901234567890", String(s.secret))
    }

    @Test fun refusesNonsense() {
        assertNull(Totp.parse(""))
        assertNull(Totp.parse("not base32 !"))
        assertNull(Totp.parse("otpauth://hotp/x?secret=GEZDGNBV"))
        assertNull(Totp.parse("otpauth://totp/x?secret=GEZDGNBV&digits=12"))
    }

    @Test fun passwordsUseEverySetAndOnlyThem() {
        val rnd = SecureRandom()
        repeat(200) {
            val p = Generator.password(16, random = rnd)
            assertEquals(16, p.length)
            assertTrue(p.any { it in Generator.LOWER } && p.any { it in Generator.UPPER } &&
                p.any { it in Generator.DIGITS } && p.any { it in Generator.SYMBOLS })
        }
        val plain = Generator.password(12, upper = false, digits = false, symbols = false, random = rnd)
        assertTrue(plain.all { it in Generator.LOWER })
    }

    @Test fun passphrasesComeFromTheList() {
        val p = Generator.passphrase(6)
        assertEquals(6, p.split('-').size)
        p.split('-').forEach { assertNotNull(Bip39.indexOf(it)) }
    }
}
