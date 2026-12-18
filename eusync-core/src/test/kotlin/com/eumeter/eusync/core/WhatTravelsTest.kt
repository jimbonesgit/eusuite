package com.eumeter.eusync.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The "What gets synced" list says where every switch is, and only where it applies. */
class WhatTravelsTest {
    @Test fun `every built way names its switch, and not-yet names none`() {
        for (i in WhatTravels.ITEMS) {
            if (i.way == WhatTravels.Way.NOT_YET) assertTrue(i.id, i.switchAt == null)
            else assertTrue(i.id, !i.switchAt.isNullOrBlank())
        }
    }

    @Test fun `phone and computer each see only their own rows`() {
        val phone = WhatTravels.forDevice(phone = true).map { it.id }
        val computer = WhatTravels.forDevice(phone = false).map { it.id }
        assertTrue("phone-use" in phone); assertFalse("phone-use" in computer)
        assertTrue("browser-use" in computer); assertFalse("browser-use" in phone)
        assertTrue("euweather.places" in phone && "euweather.places" in computer)
    }

    @Test fun `the phone's chats travel sealed, carried for eumessages`() {
        val t = WhatTravels.ITEMS.single { it.id == "eumessages.threads" }
        assertTrue(t.way == WhatTravels.Way.CARRIED)
        assertTrue(t.switchAt!!.contains("Carry with eusync") && t.switchAt!!.contains("Through eusync"))
    }

    @Test fun `ids are unique`() {
        assertTrue(WhatTravels.ITEMS.map { it.id }.toSet().size == WhatTravels.ITEMS.size)
    }
}
