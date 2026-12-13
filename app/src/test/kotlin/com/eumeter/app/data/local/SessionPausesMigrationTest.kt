package com.eumeter.app.data.local

import androidx.sqlite.db.SupportSQLiteDatabase
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy
import java.sql.Connection
import java.sql.DriverManager

/**
 * v41 → v42 (a session's pauses with their times) against a real SQLite:
 * the database is built from the exported v41 schema, a session is put in,
 * the migration's own statements run, and the result is held against the
 * exported v42 schema, column for column. Room refuses to open a database
 * whose columns differ from its entities, so a migration that drifts from
 * the entity is a phone that cannot start.
 */
class SessionPausesMigrationTest {

    private fun schema(v: Int) = JSONObject(
        File("schemas/com.eumeter.app.data.local.EumeterDatabase/$v.json").readText(),
    ).getJSONObject("database")

    private fun tableOf(v: Int, name: String): JSONObject {
        val entities = schema(v).getJSONArray("entities")
        return (0 until entities.length()).map { entities.getJSONObject(it) }.first { it.getString("tableName") == name }
    }

    /** name → "AFFINITY notnull" as SQLite reports the live table. */
    private fun liveColumns(c: Connection, table: String): Map<String, String> = buildMap {
        c.createStatement().use { st ->
            st.executeQuery("PRAGMA table_info(`$table`)").use { rs ->
                while (rs.next()) put(rs.getString("name"), "${rs.getString("type")} ${rs.getInt("notnull") == 1}")
            }
        }
    }

    private fun schemaColumns(t: JSONObject): Map<String, String> {
        val f = t.getJSONArray("fields")
        return (0 until f.length()).map { f.getJSONObject(it) }
            .associate { it.getString("columnName") to "${it.getString("affinity")} ${it.getBoolean("notNull")}" }
    }

    /** The migration sees a SupportSQLiteDatabase; only execSQL is its business here. */
    private fun asSupport(c: Connection): SupportSQLiteDatabase = Proxy.newProxyInstance(
        javaClass.classLoader, arrayOf(SupportSQLiteDatabase::class.java),
    ) { _, method, args ->
        check(method.name == "execSQL" && args.size == 1) { "the migration called ${method.name}" }
        c.createStatement().use { it.execute(args[0] as String) }
        null
    } as SupportSQLiteDatabase

    @Test fun `v41 to v42 adds the pauses column and keeps every session as it was`() {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { c ->
            val old = tableOf(41, "room_sessions")
            c.createStatement().use { it.execute(old.getString("createSql").replace("\${TABLE_NAME}", "room_sessions")) }
            assertEquals("the test starts from the exported v41 table", schemaColumns(old), liveColumns(c, "room_sessions"))
            c.createStatement().use {
                it.execute(
                    "INSERT INTO room_sessions (id, roomId, startedAt, endedAt, pausedAccumMs, uid, updatedAt, writerId) " +
                        "VALUES (7, 2, 1000, 9000, 4321, 'u7', 9000, 'w')",
                )
            }

            MIGRATION_41_42.migrate(asSupport(c))

            assertEquals(schemaColumns(tableOf(42, "room_sessions")), liveColumns(c, "room_sessions"))
            c.createStatement().use { st ->
                st.executeQuery("SELECT * FROM room_sessions").use { rs ->
                    rs.next()
                    assertEquals(7L, rs.getLong("id"))
                    assertEquals(9000L, rs.getLong("endedAt"))
                    assertEquals("the total it had is all an old session knows", 4321L, rs.getLong("pausedAccumMs"))
                    assertNull(rs.getString("pauses"))
                    assertEquals("u7", rs.getString("uid"))
                }
            }
        }
    }

    @Test fun `no other table differs between the two versions`() {
        // The migration touches one table; the entities must not have moved anywhere else.
        val a = schema(41).getJSONArray("entities")
        val b = schema(42).getJSONArray("entities")
        val before = (0 until a.length()).map { a.getJSONObject(it) }.associate { it.getString("tableName") to schemaColumns(it) }
        val after = (0 until b.length()).map { b.getJSONObject(it) }.associate { it.getString("tableName") to schemaColumns(it) }
        assertEquals(before - "room_sessions", after - "room_sessions")
    }
}
