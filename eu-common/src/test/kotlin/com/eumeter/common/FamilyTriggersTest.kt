package com.eumeter.common

import com.eumeter.common.FamilyTriggers.Fire
import com.eumeter.common.FamilyTriggers.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FamilyTriggersTest {
    private val now = 1_800_000_000_000L
    private fun fire(app: String = "eumaps", trigger: String = "arrive", params: Map<String, String> = mapOf("place" to "home"), at: Long = now, id: String = "arrive:home:1") =
        Fire(app, trigger, params, at, id, "Arrived at Home")

    // ── shapes ────────────────────────────────────────────────────────────

    @Test fun offersRoundTrip() {
        val o = FamilyTriggers.Offers("eumaps", listOf(
            FamilyTriggers.Offer("arrive", "Arrive at a place", listOf(
                FamilyTriggers.Param("place", "Place", listOf(FamilyTriggers.Choice("home", "Home"), FamilyTriggers.Choice("k2", "Café")), "Any saved place"),
            ), "Fires while the map follows you."),
            FamilyTriggers.Offer("leave", "Leave a place"),
        ), "note")
        assertEquals(o, FamilyTriggers.parseOffers(FamilyTriggers.toJson(o).toString()))
    }

    @Test fun offersDropNamelessAndAnyChoices() {
        val back = FamilyTriggers.parseOffers("""{"app":"x","triggers":[{"label":"no id"},{"id":"t","params":[{"label":"no key"},{"key":"p","choices":[{"value":"*"},{"value":"a"}]}]}]}""")!!
        assertEquals(1, back.triggers.size)
        assertEquals(listOf(FamilyTriggers.Choice("a", "a")), back.triggers[0].params.single().choices)
        assertNull(FamilyTriggers.parseOffers("""{"triggers":[]}"""))
        assertNull(FamilyTriggers.parseOffers("not json"))
    }

    @Test fun fireAndWantsRoundTrip() {
        val f = fire()
        assertEquals(f, FamilyTriggers.parseFire(FamilyTriggers.toJson(f).toString()))
        val w = listOf(FamilyTriggers.Want("arrive", mapOf("place" to "home")), FamilyTriggers.Want("leave"))
        assertEquals(w, FamilyTriggers.parseWants(FamilyTriggers.toJson(w).toString()))
        assertEquals(emptyList<FamilyTriggers.Want>(), FamilyTriggers.parseWants("{"))
    }

    // ── matching ──────────────────────────────────────────────────────────

    @Test fun matchesAppTriggerAndNamedParams() {
        assertTrue(FamilyTriggers.matches("eumaps", "arrive", mapOf("place" to "home"), fire()))
        assertFalse(FamilyTriggers.matches("eumaps", "arrive", mapOf("place" to "work"), fire()))
        assertFalse(FamilyTriggers.matches("eumaps", "leave", mapOf("place" to "home"), fire()))
        assertFalse(FamilyTriggers.matches("eutime", "arrive", mapOf("place" to "home"), fire()))
        assertFalse(FamilyTriggers.matches("", "", emptyMap(), fire(app = "", trigger = "")))
    }

    /** A routine kept in the record under "euclock" still fires when eutime says so; a firing from an older euclock still runs a routine written today. */
    @Test fun aRoutineUnderAFormerNameStillFires() {
        val stop = fire(app = "eutime", trigger = "stop", params = emptyMap(), id = "stop:run1")
        assertTrue(FamilyTriggers.matches("euclock", "stop", emptyMap(), stop))
        assertTrue(FamilyTriggers.matches("eutime", "stop", emptyMap(), stop))
        assertTrue(FamilyTriggers.matches("eutime", "stop", emptyMap(), fire(app = "euclock", trigger = "stop", params = emptyMap())))
        assertFalse(FamilyTriggers.matches("eulock", "stop", emptyMap(), stop))
        // read off the wire, the old name is the app of today, and it is its own
        val read = FamilyTriggers.parseFire(FamilyTriggers.toJson(fire(app = "euclock", trigger = "stop", params = emptyMap())).toString())!!
        assertEquals("eutime", read.app)
        assertEquals(Verdict.OK, FamilyTriggers.vet(read, EuApps.EUTIME, EuApps.EUMETER, now))
        assertEquals(Verdict.OK, FamilyTriggers.vet(fire(app = "euclock", trigger = "stop"), EuApps.EUTIME, EuApps.EUMETER, now))
        assertEquals("eutime", FamilyTriggers.parseOffers("""{"app":"euclock","triggers":[{"id":"stop"}]}""")!!.app)
    }

    @Test fun anyOrUnnamedParamTakesEveryValue() {
        assertTrue(FamilyTriggers.matches("eumaps", "arrive", emptyMap(), fire()))
        assertTrue(FamilyTriggers.matches("eumaps", "arrive", mapOf("place" to FamilyTriggers.ANY), fire()))
        assertTrue(FamilyTriggers.matches("eumaps", "arrive", mapOf("place" to ""), fire()))
        // a parameter the routine names but the firing lacks does not hold
        assertFalse(FamilyTriggers.matches("eumaps", "arrive", mapOf("mode" to "walk"), fire()))
    }

    @Test fun appSendsOnlyWantedFirings() {
        val wants = listOf(FamilyTriggers.Want("arrive", mapOf("place" to "work")))
        assertFalse(FamilyTriggers.wanted(wants, fire()))
        assertTrue(FamilyTriggers.wanted(wants + FamilyTriggers.Want("arrive"), fire()))
        assertFalse(FamilyTriggers.wanted(emptyList(), fire()))
    }

    // ── caller checks ─────────────────────────────────────────────────────

    @Test fun acceptsOnlyFromTheAppItClaims() {
        assertEquals(Verdict.OK, FamilyTriggers.vet(fire(), EuApps.EUMAPS, EuApps.EUMETER, now))
        // eutime can't fire eumaps' trigger: the caller is named by the system, not the firing
        assertEquals(Verdict.NOT_ITS_OWN, FamilyTriggers.vet(fire(), EuApps.EUTIME, EuApps.EUMETER, now))
        assertEquals(Verdict.NOT_FAMILY, FamilyTriggers.vet(fire(), null, EuApps.EUMETER, now))
        assertEquals(Verdict.FROM_SELF, FamilyTriggers.vet(fire(app = "eumeter"), EuApps.EUMETER, EuApps.EUMETER, now))
    }

    @Test fun refusesBrokenLateAndFutureFirings() {
        assertEquals(Verdict.MALFORMED, FamilyTriggers.vet(null, EuApps.EUMAPS, EuApps.EUMETER, now))
        assertEquals(Verdict.MALFORMED, FamilyTriggers.vet(fire(id = ""), EuApps.EUMAPS, EuApps.EUMETER, now))
        assertEquals(Verdict.MALFORMED, FamilyTriggers.vet(fire(trigger = ""), EuApps.EUMAPS, EuApps.EUMETER, now))
        assertEquals(Verdict.TOO_LATE, FamilyTriggers.vet(fire(at = now - FamilyTriggers.LATE_LIMIT_MS - 1), EuApps.EUMAPS, EuApps.EUMETER, now))
        assertEquals(Verdict.AHEAD, FamilyTriggers.vet(fire(at = now + FamilyTriggers.AHEAD_LIMIT_MS + 1), EuApps.EUMAPS, EuApps.EUMETER, now))
        assertEquals(Verdict.OK, FamilyTriggers.vet(fire(at = now - 60_000), EuApps.EUMAPS, EuApps.EUMETER, now))
    }

    // ── convergence ───────────────────────────────────────────────────────

    @Test fun sameFiringSameSlotEverywhere() {
        // two devices (or a re-delivery) seeing the same event: same slot → same derived entry uid
        assertEquals(FamilyTriggers.slotLabel(fire(at = now)), FamilyTriggers.slotLabel(fire(at = now + 5_000)))
        assertNotEquals(FamilyTriggers.slotLabel(fire(id = "a")), FamilyTriggers.slotLabel(fire(id = "b")))
        assertNotEquals(FamilyTriggers.slotLabel(fire(app = "eutime")), FamilyTriggers.slotLabel(fire()))
    }

    @Test fun ledgerDropsRepeatsAndForgetsOldOnes() {
        val l = FamilyTriggers.Ledger(keepMs = 1000L)
        assertTrue(l.first("k", 0L))
        assertFalse(l.first("k", 10L))
        val copy = FamilyTriggers.Ledger(keepMs = 1000L).apply { load(l.toJson()) }
        assertFalse(copy.first("k", 20L))
        assertTrue(copy.first("k", 2000L))   // forgotten after keepMs
    }

    @Test fun ledgerIsBounded() {
        val l = FamilyTriggers.Ledger(max = 3)
        (1..5).forEach { assertTrue(l.first("k$it", it.toLong())) }
        assertTrue(l.first("k1", 6L))   // the oldest fell out
        assertFalse(l.first("k5", 7L))
    }
}
