package com.eumeter.app.domain.usecase

import com.eumeter.app.domain.usecase.RecordFileWrite.Mend
import org.junit.Assert.assertEquals
import org.junit.Test

/** What a killed record write leaves in the folder, and what the next listing does about it. */
class RecordFileWriteTest {
    private val now = 1_800_000_000_000L

    @Test fun `nothing left over, nothing done`() {
        assertEquals(emptyList<Mend>(), RecordFileWrite.plan(mapOf("data.json" to now, "data.conflict-1.json" to now), now))
    }

    @Test fun `killed after the old file went - the whole new one takes its name`() {
        assertEquals(
            listOf<Mend>(Mend.Name("data.json.whole.part", "data.json")),
            RecordFileWrite.plan(mapOf("data.json.whole.part" to now), now),
        )
    }

    @Test fun `killed before the old file went - the old one stands, the spare goes`() {
        assertEquals(
            listOf<Mend>(Mend.Remove("data.json.whole.part")),
            RecordFileWrite.plan(mapOf("data.json" to now - 5_000, "data.json.whole.part" to now), now),
        )
    }

    @Test fun `a write cut short is never given the name, and goes once it is plainly not under way`() {
        assertEquals(emptyList<Mend>(), RecordFileWrite.plan(mapOf("data.json.part" to now - 60_000), now))
        assertEquals(
            listOf<Mend>(Mend.Remove("data.json.part")),
            RecordFileWrite.plan(mapOf("data.json.part" to now - RecordFileWrite.STALE_MS - 1), now),
        )
    }

    @Test fun `another program's leftovers are not ours to touch`() {
        assertEquals(emptyList<Mend>(), RecordFileWrite.plan(mapOf("notes.md.whole.part" to 0L, "photo.jpg.part" to 0L), now))
    }

    @Test fun `eusync never carries any of these names`() {
        // MirrorSync.isInFlight is `path.endsWith(".part")`: the names used here must stay under it.
        for (n in listOf("data.json" + RecordFileWrite.PART, "data.json" + RecordFileWrite.WHOLE)) {
            assert(n.endsWith(".part")) { n }
        }
    }
}
