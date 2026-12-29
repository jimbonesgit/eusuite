package com.eumeter.eumusic.core

/**
 * THE WIDGET'S LAYOUT FOR THE ROOM IT HAS (Jim, 2026-12-27: "eumusic widgets don't work with resizing properly. just
 * stretched smaller size version"). In dp and plain Kotlin, so it is tested without a phone. The buttons are the same
 * size in every layout; more room shows more:
 *
 *  1. one cell: play or pause the first player ([Shape.CELL]);
 *  2. narrow and tall: a button and a name per player ([Shape.COLUMN]);
 *  3. a line per player, as many as fit;
 *  4. once every player has its line, the first is a card with all the height that is left ([Card]).
 */
data class WidgetPlan(
    val shape: Shape,
    /** Players shown; the card's is one of them. */
    val players: Int,
    val card: Card = Card.NONE,
    val art: Boolean = false,
    /** Previous and next on a line too, where they leave room for the title; a card always has them. */
    val skip: Boolean = false,
) {
    enum class Shape { CELL, COLUMN, LINES }
    /** STACKED: the buttons under the title. BESIDE: the picture at the left of both. TALL: a large picture above both. */
    enum class Card { NONE, STACKED, BESIDE, TALL }

    companion object {
        /** A player's line, and so every button's height: Android's own least touch size. */
        const val LINE = 48
        /** A cell of the narrow column: the button and the app's name under it. */
        const val CELL = 60
        /** The least height of each card. */
        const val STACKED = 96
        const val BESIDE = 84
        const val TALL = 176
        /** On a wide face the picture stands beside until this height. */
        const val TALL_WIDE = 220
        /** Narrower than this three buttons do not fit under a title. */
        const val CARD_FROM = 152
        const val SKIP_FROM = 180
        const val BESIDE_FROM = 264

        /** The dp of height inside the family face's edges: 8 above and below, 3 on a strip. */
        fun inside(h: Int): Int = (h - if (h < 70) 6 else 16).coerceAtLeast(0)

        /**
         * @param w, h the room in dp, as the home screen reports it
         * @param cell the family face's own word for "one cell or so" (eu-widget-kit `WidgetSize.tile`)
         * @param players how many have a tile in eumusic
         */
        fun of(w: Int, h: Int, cell: Boolean, players: Int): WidgetPlan {
            if (cell) return WidgetPlan(Shape.CELL, 1)
            val room = inside(h)
            if (w < CARD_FROM && h >= 120) return WidgetPlan(Shape.COLUMN, players.coerceIn(1, (room / CELL).coerceAtLeast(1)))
            val left = room - (players - 1) * LINE   // the first player's height once every other has its line
            val card = when {
                w < CARD_FROM -> Card.NONE
                w >= BESIDE_FROM -> if (left >= TALL_WIDE) Card.TALL else if (left >= BESIDE) Card.BESIDE else Card.NONE
                else -> if (left >= TALL) Card.TALL else if (left >= STACKED) Card.STACKED else Card.NONE
            }
            return WidgetPlan(Shape.LINES, players.coerceIn(1, (room / LINE).coerceAtLeast(1)), card,
                art = w >= CARD_FROM, skip = w >= SKIP_FROM)
        }
    }
}
