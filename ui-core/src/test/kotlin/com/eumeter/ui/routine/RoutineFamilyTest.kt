package com.eumeter.ui.routine

import com.eumeter.common.FamilyTriggers
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** R2: triggers from any family app — the routine side (model, matching, wants). */
class RoutineFamilyTest {
    private fun routine(
        uid: String = "r1",
        trigger: RoutineTrigger = RoutineTrigger.Family("eumaps", "arrive", mapOf("place" to "home"), "Arrive at a place", mapOf("home" to "Home")),
        enabled: Boolean = true,
        scope: String = Routines.SCOPE_GENERAL,
    ) = Routine(uid, "Home again", enabled, scope, trigger, listOf(RoutineStep.Record("s1", "m1")), createdAt = 1L)

    private fun fire(place: String = "home", trigger: String = "arrive", app: String = "eumaps") =
        FamilyTriggers.Fire(app, trigger, mapOf("place" to place), 1_000L, "arrive:$place:1")

    @Test fun familyTriggerRoundTrips() {
        val r = routine()
        val back = Routines.fromJson(Routines.toJson(r))!!
        val t = back.trigger as RoutineTrigger.Family
        assertEquals(r.trigger, t.copy(raw = null))
    }

    @Test fun olderBuildKeepsUnknownFieldsOfAFamilyTrigger() {
        val json = JSONObject(Routines.toJson(routine()))
        json.getJSONArray("triggers").getJSONObject(0).put("radius", 250)
        val back = Routines.fromJson(json.toString())!!
        val again = JSONObject(Routines.toJson(back.copy(name = "edited")))
        assertEquals(250, again.getJSONObject("trigger").getInt("radius"))
    }

    @Test fun familyWithoutAppReadsAsUnknown() {
        val r = Routines.fromJson("""{"uid":"x","trigger":{"kind":"family","trigger":"arrive"}}""")!!
        assertTrue(r.trigger is RoutineTrigger.Unknown)
    }

    @Test fun matchesOnlyItsAppTriggerAndPlace() {
        assertTrue(Routines.matchesFire(routine(), fire()))
        assertFalse(Routines.matchesFire(routine(), fire(place = "work")))
        assertFalse(Routines.matchesFire(routine(), fire(trigger = "leave")))
        assertFalse(Routines.matchesFire(routine(), fire(app = "eutime")))
        // any place
        assertTrue(Routines.matchesFire(routine(trigger = RoutineTrigger.Family("eumaps", "arrive")), fire(place = "work")))
    }

    @Test fun offOrRoomRoutinesAndOtherKindsNeverMatch() {
        assertFalse(Routines.matchesFire(routine(enabled = false), fire()))
        assertFalse(Routines.matchesFire(routine(scope = "room-uid"), fire()))
        assertFalse(Routines.matchesFire(routine(trigger = RoutineTrigger.Time(17, 0)), fire()))
        assertFalse(Routines.matchesFire(routine(trigger = RoutineTrigger.Alarm(null)), fire()))
    }

    @Test fun routinesForKeepsStoreOrder() {
        val all = listOf(routine("a"), routine("b", RoutineTrigger.Family("eumaps", "leave")), routine("c", RoutineTrigger.Family("eumaps", "arrive")))
        assertEquals(listOf("a", "c"), Routines.routinesFor(all, fire()).map { it.uid })
    }

    @Test fun wantsAreThePerAppTriggersOfLiveRoutines() {
        val all = listOf(
            routine("a"),
            routine("b", RoutineTrigger.Family("eumaps", "arrive", mapOf("place" to "home"))),   // same want: once
            routine("c", RoutineTrigger.Family("eumaps", "leave", mapOf("place" to FamilyTriggers.ANY))),
            routine("d", RoutineTrigger.Family("eutime", "stop")),
            routine("e", RoutineTrigger.Family("eumaps", "arrive", mapOf("place" to "gym")), enabled = false),
        )
        assertEquals(
            listOf(FamilyTriggers.Want("arrive", mapOf("place" to "home")), FamilyTriggers.Want("leave")),
            Routines.wantsOf(all, "eumaps"),
        )
        assertEquals(listOf(FamilyTriggers.Want("stop")), Routines.wantsOf(all, "eutime"))
        assertTrue(Routines.wantsOf(all, "euweather").isEmpty())
    }

    /** A routine kept in the record under "euclock" (before the rename to eutime) is still eutime's: wanted, fired, and shown by today's name. */
    @Test fun aRoutineKeptUnderTheFormerNameIsTheRenamedApps() {
        val old = routine("old", RoutineTrigger.Family("euclock", "stop"))
        assertEquals(listOf(FamilyTriggers.Want("stop")), Routines.wantsOf(listOf(old), "eutime"))
        assertEquals(listOf(FamilyTriggers.Want("stop")), Routines.wantsOf(listOf(old), "euclock"))
        assertTrue(Routines.matchesFire(old, FamilyTriggers.Fire("eutime", "stop", emptyMap(), 1_000L, "stop:run1", "Stopwatch stopped")))
        assertEquals("eutime · stop", Routines.describe(old.trigger) { null })
        // the row itself still says what was written: reading never rewrites it
        assertEquals("euclock", (old.trigger as RoutineTrigger.Family).app)
    }

    @Test fun describesWithTheChosenWords() {
        assertEquals("eumaps · Arrive at a place · Home", Routines.describe(routine().trigger) { null })
        assertEquals("eutime · stop", Routines.describe(RoutineTrigger.Family("eutime", "stop")) { null })
    }

    @Test fun sameFiringSameEntryUidAcrossDevices() {
        // what R1's convergence relies on: the slot of the firing is the same wherever it is seen
        val a = com.eumeter.app.domain.sync.SyncStamp.routineFireUid("r1", "s1", FamilyTriggers.slotLabel(fire()))
        val b = com.eumeter.app.domain.sync.SyncStamp.routineFireUid("r1", "s1", FamilyTriggers.slotLabel(fire().copy(at = 9_999L)))
        assertEquals(a, b)
        assertTrue(com.eumeter.app.domain.sync.SyncStamp.isRoutineUid(a))
    }
}
