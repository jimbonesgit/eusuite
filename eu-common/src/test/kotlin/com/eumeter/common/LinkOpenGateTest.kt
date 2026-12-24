package com.eumeter.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The `open` channel's one gate: only a web address with a host, or a well-formed family link, whatever is sent. */
class LinkOpenGateTest {
    @Test fun webAddressesAndFamilyLinksPass() {
        for (u in listOf(
            "https://example.org", "http://example.org/a/b?c=d#e", "HTTPS://Example.ORG/x", "https://example.org:8443/x",
            "https://[2001:db8::1]:8080/x", "https://bücher.example/straße", "http://192.0.2.7/", "https://example.org/a@b",
            "eu://euweather/place/home", "eu://eumeter/note/abc?label=A%20note",
        )) assertEquals(u, u, LinkFrames.openTarget(u))
        assertEquals("what is opened is what was checked, trimmed", "https://example.org/x", LinkFrames.openTarget("  https://example.org/x \n"))
    }

    @Test fun everyOtherSchemeIsRefused() {
        for (u in listOf(
            "file:///etc/passwd", "file://localhost/etc/passwd", "javascript:alert(1)", "data:text/html,<script>1</script>",
            "intent://example.org#Intent;scheme=https;end", "content://com.example/x", "ftp://example.org/x", "smb://server/share",
            "mailto:a@example.org", "tel:112", "sms:112", "ssh://host", "vnc://host", "about:blank", "chrome://settings", "view-source:https://example.org",
            "x-custom://do/something", "eumeter://join#abc", "market://details?id=x", "example.org", "//example.org/x", "/etc/passwd", "~/x", "-o", "--help",
        )) assertNull(u, LinkFrames.openTarget(u))
    }

    @Test fun addressesMadeToMisleadAreRefused() {
        for (u in listOf(
            "https://", "http:///x", "https:///etc/passwd", "https://?x", "https://#x", "https://:443/x", "https://.example.org",
            "https://bank.example@elsewhere.example/x", "https://user:pass@example.org/", "https://example.org:80a/x",
            "https://bank.example\\@elsewhere.example", "https://example.org/a b", "https://example.org/a\tb", "https://exa\u0000mple.org",
            "https://example.org/\u2028x", "https://example.org\nfile:///etc/passwd", "https://exam ple.org", "https://example.org%2f@elsewhere.example",
            "https://a_b.example/", "eu://", "eu:///x", "eu://euweather", "eu://../etc/place/x", "eu://eu weather/place/home", "eu://notanapp/place/home",
            "https://example.org/" + "a".repeat(8_000), "",
        )) assertNull(u.take(60), LinkFrames.openTarget(u))
        assertNull(LinkFrames.openTarget(null))
    }

    @Test fun openableSaysTheSame() {
        assertEquals(true, LinkFrames.openable("https://example.org"))
        assertEquals(false, LinkFrames.openable("javascript:alert(1)"))
    }
}
