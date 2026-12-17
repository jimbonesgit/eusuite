package com.eumeter.eutube.phone.core

import com.eumeter.eutube.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JsonTest {
    @Test fun valuesOfEveryKindAreRead() {
        val value = Json.obj(Json.parse("""{"a":[1,2.5,-3e2,"x\né\"",true,false,null],"b":{"c":{}},"d":[]}"""))!!
        assertEquals(listOf(1.0, 2.5, -300.0, "x\né\"", true, false, null), value["a"])
        assertEquals(emptyMap<String, Any?>(), Json.obj(Json.obj(value["b"])!!["c"]))
        assertEquals(emptyList<Any?>(), value["d"])
    }

    @Test fun numbersReadAsTextLoseANeedlessFraction() {
        assertEquals("1610550515437", Json.text(Json.parse("1610550515437")))
        assertEquals("2.5", Json.text(2.5))
        assertEquals(12.5, Json.number("12.5")!!, 0.0)
        assertNull(Json.number("soon"))
    }

    @Test fun whatIsNotJsonIsNull() {
        assertNull(Json.parseOrNull(""))
        assertNull(Json.parseOrNull("{\"a\":"))
        assertNull(Json.parseOrNull("[1,2] trailing"))
        assertNull(Json.parseOrNull("<html>"))
        assertNull(Json.parseOrNull("\"never ends"))
    }
}
