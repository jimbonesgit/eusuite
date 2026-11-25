package com.eumeter.ui.tracked

/**
 * Rows of "What is recorded" that the phone and the computer draw alike from
 * an app's own named switches (docs/TRACKED.md §4): each host reads the
 * switches over its family door and hands them here.
 */
object TrackedShared {
    /**
     * eusafe's sealed backups: one switch per app it can back up, then
     * carrying with eusync — or, while eusafe doesn't answer ([named] null),
     * the one row that opens it.
     */
    fun eusafe(named: List<Tracked.Named>?, phone: Boolean, set: (id: String, on: Boolean) -> Unit, open: () -> Unit): List<TrackedRow> {
        if (named == null) return listOf(TrackedRow(
            "eusafe.backups", TrackedGroup.SYNC, "Sealed backups of the family's apps",
            "eusafe · sealed copies of the apps you chose there, in the folder you chose. In eusafe: Settings › Protect.",
            TrackedControl.Elsewhere(null, "Open eusafe", open),
        ))
        val device = if (phone) "phone" else "computer"
        val apps = named.filter { it.id != CARRY }
        return Tracked.eachNamed("eusafe.app.", TrackedGroup.SYNC, apps,
            name = { "${it.name}, in sealed backups" },
            line = { "eusafe · a sealed copy each day, where you chose in eusafe. Turned on only once eusafe has been unlocked on this $device with backups in use." },
            set = set,
        ) + named.filter { it.id == CARRY }.map { c ->
            TrackedRow("eusafe.carry", TrackedGroup.SYNC, "Sealed backups, carried by eusync",
                "eusafe · the sealed copies also go to eusync's folder, which it carries to your other devices.",
                TrackedControl.Switch(c.on) { on -> set(CARRY, on) })
        }
    }

    /** eusafe's id for carrying (ProtectSwitches.CARRY). */
    const val CARRY = "carry"
}
