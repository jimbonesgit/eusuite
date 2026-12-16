package com.eumeter.eutube.tv

import com.eumeter.eutube.tv.HomeRows.Row.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeRowsTest {
    @Test fun nothingStoredIsTheSuggestionAndTheSuggestionStoresNothing() {
        assertEquals(HomeRows.SUGGESTED, HomeRows.read(null))
        assertNull(HomeRows.write(HomeRows.SUGGESTED))
    }

    @Test fun whatIsStoredComesBack() {
        for (rows in listOf(listOf(CREATORS, PLAYLISTS), listOf(MORE), HomeRows.Row.values().toList().reversed()))
            assertEquals(rows, HomeRows.read(HomeRows.write(rows)))
    }

    @Test fun everyRowTakenOffStaysOff() = assertEquals(emptyList<HomeRows.Row>(), HomeRows.read(HomeRows.write(emptyList())))

    @Test fun aDamagedStoreKeepsWhatItCan() = assertEquals(listOf(HISTORY, MORE), HomeRows.read("history,what,more, history"))

    @Test fun aRowGoesToItsPlaceAndTheOthersKeepTheirOrder() {
        assertEquals(listOf(CREATORS, RECOMMENDED, FOLLOWING, HISTORY, MORE), HomeRows.put(HomeRows.SUGGESTED, CREATORS, 0))
        assertEquals(listOf(FOLLOWING, CREATORS, HISTORY, MORE, RECOMMENDED), HomeRows.put(HomeRows.SUGGESTED, RECOMMENDED, 99))
        assertEquals(HomeRows.SUGGESTED, HomeRows.put(HomeRows.SUGGESTED, HISTORY, 3))
    }

    @Test fun aRowTakenOffAndPutBack() {
        val off = HomeRows.put(HomeRows.SUGGESTED, FOLLOWING, null)
        assertEquals(listOf(RECOMMENDED, CREATORS, HISTORY, MORE), off)
        assertEquals(5, HomeRows.places(off, FOLLOWING))
        assertEquals(5, HomeRows.places(HomeRows.SUGGESTED, FOLLOWING))
        assertEquals(HomeRows.SUGGESTED, HomeRows.put(off, FOLLOWING, 1))
    }
}
