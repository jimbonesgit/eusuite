package com.eumeter.keys.core

/**
 * WHO WANTS EUSAFE'S CARRY FOLDER CARRIED ON A PHONE, and how its door stands for it. The phone's door has one switch
 * for the whole folder, a narrowing to one part and a part kept out (eu-common CarryDoor). Three things of eusafe's
 * live in that folder, each with a wish of its own:
 *  - [PROTECT]: Protect's sealed backups ("Carry with eusync");
 *  - [VAULT]: the vault itself, when it is kept with eusync (docs/EUSAFE.md §14.11);
 *  - [PEOPLE]: what is shared with people through a room eusync carries (`with/`), wanted once the person has said yes
 *    to eusafe's plain question and never before.
 *
 * The door is open while any wants it, so switching one off never stops another. Wanted alone, [PEOPLE] narrows the
 * door to `with/`: backups and a vault copy left in the folder by a switch since turned off stay where they are,
 * unseen. Open for the backups or the vault while sharing through a room is off, never said, or taken off for a trip,
 * `with/` is kept out: eusync names no room there and brings no collection (it did, until 2026-12-22).
 *
 * Plain Kotlin over two small stores, so the phone (CarryWants, over its preferences) and the tests run the same rules.
 */
class CarryWishes(private val said: Said, private val door: Door) {
    /** What the person said to each wish: null when never said. */
    interface Said {
        fun get(who: String): Boolean?
        fun put(who: String, on: Boolean?)
    }

    /** The door's three switches (eu-seam EuCarry on the phone). */
    interface Door {
        var on: Boolean
        var only: String?
        var without: String?
    }

    /** Before the vault could be carried there was one wish, Protect's, and the door's own switch said it. */
    private fun firstProtect() {
        if (said.get(PROTECT) == null) said.put(PROTECT, door.on && said.get(VAULT) != true)
    }

    fun set(who: String, on: Boolean) {
        firstProtect()
        if (said.get(who) != on) said.put(who, on)
        sync()
    }

    /** [who]'s wish is off and was never said (Travel: no "no" is left behind that a person did not say). The door follows. */
    fun forget(who: String) {
        said.put(who, null)
        sync()
    }

    fun said(who: String): Boolean? = said.get(who)

    /**
     * The door as the wishes stand. Also asked each time the door answers, so an eusafe updated over an older one,
     * whose door was set before `with/` could be kept out, is right from its first answer.
     */
    fun settle() {
        firstProtect()
        sync()
    }

    private fun sync() {
        val whole = said.get(PROTECT) == true || said.get(VAULT) == true
        val people = said.get(PEOPLE) == true
        val want = whole || people
        val only = if (whole) null else ROOMS
        val without = if (whole && !people) ROOMS else null
        if (door.only != only) door.only = only
        if (door.without != without) door.without = without
        if (door.on != want) door.on = want
    }

    companion object {
        const val PROTECT = "protect"
        const val VAULT = "vault"
        const val PEOPLE = "people"
        /** The part of the folder that holds what is shared through rooms. */
        const val ROOMS = "with/"
    }
}
