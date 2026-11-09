package com.eumeter.desktop

import com.eumeter.desktop.store.DesktopNotifs
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Manual probe — pops a real notification; runs only with EUMETER_NOTIF_PROBE set. */
class NotifBusProbe {
    @Test fun postsAndHearsClose() {
        assumeTrue(System.getenv("EUMETER_NOTIF_PROBE") != null)
        DesktopNotifs.fired(424242L, "probe")
        DesktopNotifs.post("eumeter test", "Closing itself in a moment — ignore", "appointment-soon")
        val id = DesktopNotifs.shown[424242L]?.notifId
        println("PROBE id=$id")
        check(id != null)
        Thread.sleep(1500)
        DesktopNotifs.withdraw(424242L)
        repeat(30) { if (DesktopNotifs.shown[424242L] == null) { println("PROBE closed heard"); return }; Thread.sleep(100) }
        error("close not heard")
    }
}
