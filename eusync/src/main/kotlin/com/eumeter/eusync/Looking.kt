package com.eumeter.eusync

/**
 * OPENING EUSYNC MUST NOT CHANGE THE STATUS. Jim opens eusync to read
 * how the last carry went — and every time, the line said "starting",
 * because leaving eumeter had just sent an ask (its on-close push; after
 * an hour a full backup's ask) and the run it started overwrote the result
 * he came to read (Jim, 2026-10-09, "dozens of prompts on this"). The
 * screen itself was fine; the run was the problem.
 *
 * So while this screen is up, nothing starts on its account: a worker for
 * one of eumeter's automatic asks holds before it touches the record, the
 * network or the live line, and the timers' own ticks step aside — the
 * status stays what it was. By the launcher the ask lands BEFORE the
 * screen is up, so those runs also wait a short grace before they may
 * start. A run already going carries on and shows its live line (that IS
 * the status). The buttons still do exactly what they say.
 */
object Looking {
    /** True between MainActivity.onStart and onStop. */
    @Volatile var shown: Boolean = false
}
