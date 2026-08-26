package com.eumeter.app.domain.sync

import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicLong

/**
 * Row identity and versioning stamps for the sync engine
 * (docs/SYNC_ENGINE_SPEC.md §3–§4). Pure Kotlin — same portability constraint
 * as [MergeCore]: no Android imports, ever.
 *
 * Wiring: EumeterApplication seeds [writerId] (the install id) and calls
 * [observe] with the database's max(updatedAt) at startup; ingestion (stage 2)
 * calls [observe] for every foreign stamp it applies.
 */
object SyncStamp {

    private val rng = SecureRandom()

    /**
     * New row identity: 32 lowercase hex chars, 128 random bits. Matches the
     * migration backfill's `lower(hex(randomblob(16)))`. Opaque — no ordering
     * or timestamp semantics.
     */
    fun newUid(): String {
        val b = ByteArray(16)
        rng.nextBytes(b)
        return buildString(32) { b.forEach { append("%02x".format(it)) } }
    }

    /**
     * This install's writer id. Seeded once at app start from
     * SettingsDataStore.getOrCreateInstallId(); the empty string means
     * "stamped before seeding" and is treated like a legacy row (§3's
     * identity-key fallback), so a first-instant capture is never wrong,
     * merely anonymous.
     */
    @Volatile
    var writerId: String = ""

    private val lastStamp = AtomicLong(0L)

    /**
     * HLC-lite clock (§4): wall-clock ms, but never ≤ any stamp this device
     * has produced or observed — a clock that jumps backwards cannot make a
     * newer edit lose LWW to an older one. Within-process monotonicity is
     * strict; across restarts it is restored by the startup [observe] seed
     * (max(updatedAt) over the database).
     */
    fun now(): Long = lastStamp.updateAndGet { prev ->
        maxOf(System.currentTimeMillis(), prev + 1)
    }

    /** Feed an observed stamp (own DB max at startup; ingested rows later). */
    fun observe(stamp: Long) {
        lastStamp.updateAndGet { prev -> maxOf(prev, stamp) }
    }
}
