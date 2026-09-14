package com.eumeter.app.domain.usecase

import com.eumeter.app.data.local.dao.MetricDao
import javax.inject.Inject

/**
 * Residue of the global name rule: metrics renamed "Name ·2" on arrival
 * because a metric of that name existed in ANOTHER record on this device.
 * Now that names are unique per record, such a suffix is only justified
 * when the base name is taken in the metric's OWN scope; otherwise it is
 * given back. A stamped rename, so the other devices adopt it too.
 *
 * Conservative: touches only the exact " ·<n>" shape the ingest wrote,
 * never a name a person typed.
 */
class RepairSuffixedNamesUseCase @Inject constructor(
    private val metricDao: MetricDao,
    private val scope: MetricNameScopeUseCase,
) {
    private val suffixed = Regex("""^(.*\S) ·(\d+)$""")

    suspend operator fun invoke() {
        val scopes = scope.snapshot()
        for (m in scopes.metrics) {
            if (m.deletedAt != null) continue
            val base = suffixed.matchEntire(m.name)?.groupValues?.get(1) ?: continue
            if (scopes.clash(base, scopes.scopeRoomId(m.id), exceptId = m.id) != null) continue
            runCatching { metricDao.rename(m.id, base) }
        }
    }
}
