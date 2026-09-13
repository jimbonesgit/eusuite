package com.eumeter.eusync.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CompleteEmailTest {
    @Test fun bareNameIsGmail() = assertEquals("sam@gmail.com", InviteCodec.completeEmail("  sam "))
    @Test fun fullAddressKept() = assertEquals("sam@work.example", InviteCodec.completeEmail("sam@work.example"))
    @Test fun domainLowercased() = assertEquals("Sam@work.example", InviteCodec.completeEmail("Sam@WORK.EXAMPLE"))
    @Test fun emptyIsNothing() { assertNull(InviteCodec.completeEmail("")); assertNull(InviteCodec.completeEmail("   ")) }
    @Test fun spacesInsideRefused() = assertNull(InviteCodec.completeEmail("sam jones"))
    @Test fun brokenDomainRefused() { assertNull(InviteCodec.completeEmail("sam@")); assertNull(InviteCodec.completeEmail("sam@nodot")) }
}
