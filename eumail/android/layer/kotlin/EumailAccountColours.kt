package com.fsck.k9.mail

/**
 * eumail (layer file; docs/EUMAIL.md §24): the colours a NEW account is offered. Jim, 2026-12-23: "the colour for
 * first inbox being like identical to notif new message colour also a bad choice, very confusing". Amber means news
 * in the family; upstream's sixteen began with amber, orange and deep orange. apply.py writes the app's
 * `account_colors` from [PALETTE], so a new account takes one of these and an account's settings offer them.
 *
 * That is all (Jim, 2026-12-28: "just leave the colours where they are"): an account keeps the colour it has, drawn
 * as that colour. Nothing here moves, reassigns or redraws one. Plain Kotlin (tests/aside_test.sh).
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

    /**
     * The colour a NEW account takes: by its address (trimmed, lower case), each letter folded in turn. The same rule
     * and the same eight as on the computer (EumailHomeRules.sys.mjs `colourOf`; Jim, 2026-12-28: "if its
     * deterministic theres 0 reason phone and desktop shouldnt use same"); both tests hold the same table.
     */
    fun of(address: String?): Int {
        var h = 0
        for (ch in address.orEmpty().trim().lowercase()) h = (h * 31 + ch.code) % 65536
        return PALETTE[h % 8]
    }
}
