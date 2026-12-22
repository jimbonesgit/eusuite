package com.eumeter.keys

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.eumeter.common.CarryDoor
import com.eumeter.seam.EuCarry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * THE PHONE'S OWN WIRING OF ITS DOOR, run as the phone's code ([CarryWants], eu-seam's EuCarry and [FamilyOffers]'s
 * hello), on a computer (docs/EUSAFE.md §14.31). What the phone gives them is a Context; here it is the smallest one
 * that holds preferences in memory and a files folder on disk, and nothing else of Android is touched. The answers
 * themselves are packed into a Bundle on the phone, which a test on a computer cannot make: what goes in it is asked of
 * the same door ([EuCarry.door]) the answer asks.
 */
class CarryWantsTest {
    @get:Rule val tmp = TemporaryFolder()

    private class Prefs : SharedPreferences {
        val map = HashMap<String, Any?>()
        override fun getAll(): MutableMap<String, *> = HashMap(map)
        override fun getString(key: String?, defValue: String?): String? = map[key] as String? ?: defValue
        @Suppress("UNCHECKED_CAST") override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = map[key] as MutableSet<String>? ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = map[key] as Int? ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = map[key] as Long? ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = map[key] as Float? ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = map[key] as Boolean? ?: defValue
        override fun contains(key: String?): Boolean = map.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val todo = ArrayList<() -> Unit>()
            private fun put(key: String?, v: Any?): SharedPreferences.Editor { todo += { map[key!!] = v }; return this }
            override fun putString(key: String?, value: String?) = put(key, value)
            override fun putStringSet(key: String?, values: MutableSet<String>?) = put(key, values)
            override fun putInt(key: String?, value: Int) = put(key, value)
            override fun putLong(key: String?, value: Long) = put(key, value)
            override fun putFloat(key: String?, value: Float) = put(key, value)
            override fun putBoolean(key: String?, value: Boolean) = put(key, value)
            override fun remove(key: String?): SharedPreferences.Editor { todo += { map.remove(key) }; return this }
            override fun clear(): SharedPreferences.Editor { todo += { map.clear() }; return this }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() { todo.forEach { it() }; todo.clear() }
        }
    }

    private class Phone(private val files: File) : ContextWrapper(null) {
        val prefs = HashMap<String, Prefs>()
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = prefs.getOrPut(name) { Prefs() }
        override fun getFilesDir(): File = files
        override fun getApplicationContext(): Context = this
        override fun getPackageName(): String = "com.eumeter.keys"
    }

    private val room = "with/0123456789abcdef01234567"
    private fun phone() = Phone(tmp.newFolder()).also { p ->
        for (f in listOf("eulock.json", "vault/a.eulock", "backups/one.eubak", "$room/room.json", "$room/${"c".repeat(32)}/d.eushare"))
            File(EuCarry.root(p), f).apply { parentFile.mkdirs() }.writeText("made-up $f")
    }
    /** What eusync is told in eusafe's hello, less the switches eumeter asks about. */
    private fun hello(p: Phone) = FamilyOffers().offers(p) - com.eumeter.seam.EuSwitches.OPS.toSet()
    private fun shown(p: Phone) = EuCarry.door(p).list()?.let { CarryDoor.parse(it.files, it.lent).keys }

    @Test fun `a phone new to all of it offers eusync nothing`() {
        val p = phone()
        assertEquals(emptyList<String>(), hello(p)); assertNull(shown(p)); assertNull(EuCarry.door(p).read("eulock.json"))
        assertNull(CarryWants.said(p, CarryWants.PEOPLE))
    }

    @Test fun `the door through a trip, as eusafe's own calls set it`() {
        val p = phone()
        // the vault kept with eusync (AndroidPlatform.saveDevice): the rooms' folder is kept out until yes
        CarryWants.set(p, CarryWants.VAULT, true)
        assertEquals(CarryDoor.METHODS + "carryNot:with/", hello(p))
        assertEquals(setOf("eulock.json", "vault/a.eulock", "backups/one.eubak"), shown(p))
        assertFalse("eusync cannot name a room there", EuCarry.door(p).write("with/new/room.json", "{}".toByteArray()))
        assertFalse(File(EuCarry.root(p), "with/new").exists())
        // yes to sharing through a room (AndroidPlatform.setPeopleCarry): whole
        CarryWants.set(p, CarryWants.PEOPLE, true)
        assertEquals(CarryDoor.METHODS, hello(p)); assertEquals(true, CarryWants.said(p, CarryWants.PEOPLE))
        assertTrue(shown(p)!!.contains("$room/room.json"))
        assertTrue(EuCarry.door(p).write("$room/${"c".repeat(32)}/e.eushare", "a line".toByteArray()))
        // Travel (AndroidPlatform.forgetPeopleCarry): kept out again from this moment, and no "no" is left behind
        CarryWants.forget(p, CarryWants.PEOPLE)
        assertNull(CarryWants.said(p, CarryWants.PEOPLE))
        assertEquals(CarryDoor.METHODS + "carryNot:with/", hello(p))
        assertNull(EuCarry.door(p).read("$room/room.json")); assertFalse(EuCarry.door(p).delete("$room/room.json"))
        // the vault leaves (saveDevice with no folder): closed
        CarryWants.set(p, CarryWants.VAULT, false)
        assertEquals(emptyList<String>(), hello(p)); assertFalse(EuCarry.enabled(p))
        // home: the vault again, then the one press
        CarryWants.set(p, CarryWants.VAULT, true); assertEquals(CarryDoor.METHODS + "carryNot:with/", hello(p))
        CarryWants.set(p, CarryWants.PEOPLE, true); assertEquals(CarryDoor.METHODS, hello(p))
    }

    @Test fun `sharing through a room alone shows eusync the rooms and nothing else`() {
        val p = phone()
        CarryWants.set(p, CarryWants.PEOPLE, true)
        assertEquals(CarryDoor.METHODS + "carryOnly:with/", hello(p))
        assertEquals(setOf("$room/room.json", "$room/${"c".repeat(32)}/d.eushare"), shown(p))
        assertNull(EuCarry.door(p).read("vault/a.eulock"))
    }

    @Test fun `an eusafe updated over one whose door was on for the backups is right from its first hello`() {
        val p = phone()
        EuCarry.setEnabled(p, true)   // as the older eusafe left it: on, nothing kept out, no wish written down
        assertEquals(CarryDoor.METHODS, EuCarry.offers(p))
        assertEquals("the hello settles the door first", CarryDoor.METHODS + "carryNot:with/", hello(p))
        assertEquals(true, CarryWants.said(p, CarryWants.PROTECT))
        assertEquals(setOf("eulock.json", "vault/a.eulock", "backups/one.eubak"), shown(p))
    }
}
