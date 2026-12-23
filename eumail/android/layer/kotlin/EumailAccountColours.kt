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

    /** The family's grounds, light and dark, as the computer's rules have them (GROUNDS). */
    const val GROUND_LIGHT: Int = 0xFFEDE5D8.toInt()
    const val GROUND_DARK: Int = 0xFF0D0A08.toInt()

    private fun channels(c: Int) = doubleArrayOf(((c shr 16) and 0xFF) / 255.0, ((c shr 8) and 0xFF) / 255.0, (c and 0xFF) / 255.0)
    private fun lum(c: Int): Double {
        val (r, g, b) = channels(c).map { if (it <= 0.03928) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    /** WCAG contrast of two colours (alpha left out). */
    fun contrast(a: Int, b: Int): Double {
        val x = lum(a); val y = lum(b)
        return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05)
    }

    /**
     * [colour] as it is DRAWN on [ground] (Jim's decision by default, 2026/12/23): itself when it stands out
     * (contrast [least] or better), otherwise the same colour brought towards white on a dark ground or towards black
     * on a light one, only as far as it takes. The account keeps the colour the person chose: nothing is written.
     * The computer's `readable` (EumailHomeRules.sys.mjs), step for step.
     */
    fun drawn(colour: Int, ground: Int, least: Double = 3.0): Int {
        val opaque = colour or 0xFF000000.toInt()
        if (contrast(opaque, ground) >= least) return opaque
        val to = if (lum(ground) < 0.18) 1.0 else 0.0
        val from = channels(opaque)
        var t = 0.02
        while (t < 1.0) {
            val (r, g, b) = from.map { Math.round((it + (to - it) * t) * 255).toInt() }
            val mixed = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            if (contrast(mixed, ground) >= least) return mixed
            t += 0.02
        }
        return if (to == 1.0) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
    }
}
