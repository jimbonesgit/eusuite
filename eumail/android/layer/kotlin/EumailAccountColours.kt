package com.fsck.k9.mail

/**
 * eumail (layer file; docs/EUMAIL.md §24): the colours an account takes. Jim, 2026-12-23: "the colour for first
 * inbox being like identical to notif new message colour also a bad choice, very confusing". Amber means news in the
 * family and nothing else may wear it. Upstream's sixteen began with amber, orange, deep orange and red; a new account
 * took one of the least used at random. Plain Kotlin (tests/aside_test.sh); apply.py writes the app's
 * `account_colors` from [PALETTE], so the list offered in an account's settings is this one too.
 *
 * One colour serves the dark and the light side on the phone (it is kept with the account as one number), so each is
 * a middle tone: 3 : 1 or more against both of the family's grounds, far from the amber around the colour wheel.
 * The same eight hues, in the same order, as the computer's (desktop/layer/ui/EumailHomeRules.sys.mjs).
 */
object EumailAccountColours {
    val PALETTE: List<Int> = listOf(
        0xFF2E8F82.toInt(), // teal
        0xFF4A7DD6.toInt(), // blue
        0xFF9060CC.toInt(), // violet
        0xFF4F8F2B.toInt(), // green
        0xFFCC5088.toInt(), // pink
        0xFF2A8AAB.toInt(), // sky
        0xFF6A72D8.toInt(), // periwinkle
        0xFFA855BC.toInt(), // orchid
    )

    /** Upstream's own account colours that read as the family's amber: material amber 600, orange 600, deep orange 600. */
    val LIKE_AMBER: Set<Int> = setOf(0xFFFFB300.toInt(), 0xFFFB8C00.toInt(), 0xFFF4511E.toInt())

    /**
     * What each account's colour becomes, for [colours] in the accounts' own order: one that is exactly one of
     * upstream's three ([LIKE_AMBER], alpha left out of the comparison) takes the least used colour of [PALETTE], the
     * earliest of them; every other colour, upstream's or the person's own, stays as it is.
     */
    fun moved(colours: List<Int>): List<Int> {
        val out = colours.toMutableList()
        fun like(c: Int) = (c or 0xFF000000.toInt()) in LIKE_AMBER
        for (i in out.indices) {
            if (!like(out[i])) continue
            val used = out.filterIndexed { j, c -> j != i && !like(c) }.groupingBy { it or 0xFF000000.toInt() }.eachCount()
            out[i] = PALETTE.minByOrNull { used[it] ?: 0 }!!
        }
        return out
    }
}
