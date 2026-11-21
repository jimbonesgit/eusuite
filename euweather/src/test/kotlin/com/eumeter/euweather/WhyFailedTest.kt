package com.eumeter.euweather

import com.eumeter.euweather.core.OpenMeteo
import org.junit.Assert.assertEquals
import org.junit.Test

/** Offline says "no connection", not the same "Couldn't update" as a refusing service (2026-11-21). */
class WhyFailedTest {
    @Test fun saysWhy() {
        assertEquals("no connection", OpenMeteo.whyFailed(java.net.UnknownHostException("api.open-meteo.com")))
        assertEquals("no connection", OpenMeteo.whyFailed(java.net.ConnectException()))
        assertEquals("no answer in time", OpenMeteo.whyFailed(java.net.SocketTimeoutException()))
        assertEquals("the weather service answered 503", OpenMeteo.whyFailed(IllegalStateException("The weather service answered 503")))
        assertEquals("the connection broke off", OpenMeteo.whyFailed(java.io.EOFException()))
        assertEquals("an answer that couldn't be read", OpenMeteo.whyFailed(org.json.JSONException("x")))
    }
}
