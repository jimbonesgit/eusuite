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

    @Test fun scannedCodesAreTakenOrRefusedInWords() {
        val ok = OtpScan.read("  otpauth://totp/Example:alice%40example.org?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ&issuer=Example&period=30\n")
        ok as OtpScan.Result.Key
        assertEquals("Example", ok.title)
        assertEquals("alice@example.org", ok.account)
        assertTrue(ok.text.startsWith("otpauth://totp/") && ok.text == ok.text.trim())
        // What is stored reads back as the same key.
        assertEquals(Totp.code(ok.spec, 59), Totp.code(Totp.parse(ok.text)!!, 59))

        // No issuer anywhere: the account names it. Scheme and type in any case.
        val bare = OtpScan.read("OTPAUTH://TOTP/bob?secret=GEZDGNBVGY3TQOJQ") as OtpScan.Result.Key
        assertEquals("bob", bare.title)
        // The issuer only in the label.
        assertEquals("Site", (OtpScan.read("otpauth://totp/Site:bob?secret=GEZDGNBVGY3TQOJQ") as OtpScan.Result.Key).title)

        fun no(s: String) = (OtpScan.read(s) as OtpScan.Result.No).why
        assertTrue(no("otpauth://hotp/Example:alice?secret=GEZDGNBVGY3TQOJQ&counter=1").contains("counter"))
        assertTrue(no("otpauth-migration://offline?data=CjEKCkhlbGxv").contains("export"))
        assertTrue(no("otpauth://totp/Example:alice?issuer=Example").contains("damaged"))
        assertTrue(no("otpauth://totp/Example?secret=not!base32").contains("damaged"))
        assertTrue(no("otpauth://totp/Example?secret=GEZDGNBVGY3TQOJQ&digits=12").contains("damaged"))
        assertTrue(no("https://example.org/").contains("isn't"))
        assertTrue(no("GEZDGNBVGY3TQOJQ").contains("isn't"))   // a scan is a link; bare keys are typed
        assertTrue(no("   ").contains("empty"))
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
