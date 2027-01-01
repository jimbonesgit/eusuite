package com.eumeter.app.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy
import java.sql.Connection
import java.sql.DriverManager

/**
 * A phone that has not been updated for a long time: a record from EVERY
 * version whose schema was exported, filled with made-up rows, is carried to
 * today's by the very migrations the app registers, and held to what Room
 * checks before it opens a database (columns, types, NOT NULL, keys,
 * indices). A difference there is an app that cannot start; a lost row is
 * somebody's entry.
 */
class EveryOldRecordMigrationTest {

    private val dir = File("schemas/com.eumeter.app.data.local.EumeterDatabase")
    private val versions = dir.listFiles()!!.mapNotNull { it.name.removeSuffix(".json").toIntOrNull() }.sorted()
    private val newest = versions.last()

    private fun tables(v: Int): List<JSONObject> {
        val e = JSONObject(File(dir, "$v.json").readText()).getJSONObject("database").getJSONArray("entities")
        return (0 until e.length()).map { e.getJSONObject(it) }
    }
    private fun JSONObject.list(k: String) = optJSONArray(k)?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.orEmpty()
    private fun JSONObject.strings(k: String) = getJSONArray(k).let { a -> (0 until a.length()).map { a.getString(it) } }

    /** Every migration in the file, found by its name as the app's own list names them. */
    private val steps: Map<Int, Migration> = Class.forName("com.eumeter.app.data.local.EumeterDatabaseKt").methods
        .filter { it.name.startsWith("getMIGRATION_") }.map { it.invoke(null) as Migration }.associateBy { it.startVersion }

    private fun asSupport(c: Connection): SupportSQLiteDatabase = Proxy.newProxyInstance(
        javaClass.classLoader, arrayOf(SupportSQLiteDatabase::class.java),
    ) { _, m, a ->
        check(m.name == "execSQL") { "a migration called ${m.name}" }
        if (a.size == 1) c.createStatement().use { it.execute(a[0] as String) }
        else c.prepareStatement(a[0] as String).use { p -> (a[1] as Array<*>).forEachIndexed { i, x -> p.setObject(i + 1, x) }; p.execute() }
        null
    } as SupportSQLiteDatabase

    private fun <T> Connection.rows(sql: String, read: (java.sql.ResultSet) -> T): List<T> =
        createStatement().use { st -> st.executeQuery(sql).use { rs -> buildList { while (rs.next()) add(read(rs)) } } }

    private fun wanted(t: JSONObject): Set<String> {
        val key = t.getJSONObject("primaryKey").strings("columnNames")
        return t.list("fields").map { f ->
            val n = f.getString("columnName"); "$n ${f.getString("affinity")} notNull=${f.optBoolean("notNull")} key=${key.indexOf(n) + 1}"
        }.toSet() + t.list("indices").map { "index ${it.getString("name")} unique=${it.getBoolean("unique")} ${it.strings("columnNames")}" } +
            t.list("foreignKeys").map { "foreign ${it.getString("table")} ${it.strings("columns")} ${it.strings("referencedColumns")} ${it.getString("onDelete")}" }
    }

    private fun found(c: Connection, n: String): Set<String> =
        c.rows("PRAGMA table_info(`$n`)") { "${it.getString("name")} ${it.getString("type")} notNull=${it.getInt("notnull") == 1} key=${it.getInt("pk")}" }.toSet() +
            c.rows("PRAGMA index_list(`$n`)") { it.getString("name") to (it.getInt("unique") == 1) }.filter { !it.first.startsWith("sqlite_autoindex") }
                .map { (i, u) -> "index $i unique=$u ${c.rows("PRAGMA index_info(`$i`)") { it.getString("name") }}" } +
            c.rows("PRAGMA foreign_key_list(`$n`)") { "foreign ${it.getString("table")} [${it.getString("from")}] [${it.getString("to")}] ${it.getString("on_delete")}" }

    private fun fill(c: Connection, t: JSONObject) {
        val f = t.list("fields")
        for (i in 1..3) c.prepareStatement(
            "INSERT INTO `${t.getString("tableName")}` (${f.joinToString { "`${it.getString("columnName")}`" }}) VALUES (${f.joinToString { "?" }})",
        ).use { p ->
            f.forEachIndexed { k, x ->
                p.setObject(k + 1, when (x.getString("affinity")) { "INTEGER" -> i; "REAL" -> i + 0.5; "TEXT" -> "made up $i"; else -> byteArrayOf(i.toByte()) })
            }
            p.execute()
        }
    }

    @Test fun `there is a step from every version to the next, and the app registers each`() {
        assertEquals((1 until newest).toList(), steps.keys.sorted())
        steps.values.forEach { assertEquals(it.startVersion + 1, it.endVersion) }
        val module = File("src/main/kotlin/com/eumeter/app/di/AppModule.kt").readText()
        steps.keys.forEach { assertTrue("step $it is registered", Regex("MIGRATION_${it}_${it + 1}\\b").containsMatchIn(module)) }
    }

    @Test fun `a record from any old version opens today with every row`() {
        val wrong = mutableListOf<String>()
        for (v in versions.filter { it < newest }) DriverManager.getConnection("jdbc:sqlite::memory:").use { c ->
            for (t in tables(v)) {
                val n = t.getString("tableName")
                c.createStatement().use { st ->
                    st.execute(t.getString("createSql").replace("\${TABLE_NAME}", n))
                    t.list("indices").forEach { st.execute(it.getString("createSql").replace("\${TABLE_NAME}", n)) }
                }
                fill(c, t)
            }
            try { for (s in v until newest) steps.getValue(s).migrate(asSupport(c)) } catch (e: Exception) { wrong += "from $v: ${e.message}"; return@use }
            val now = tables(newest).associateBy { it.getString("tableName") }
            for ((n, t) in now) {
                val w = wanted(t); val f = found(c, n)
                if (w != f) wrong += "from $v, $n: missing ${w - f}, unexpected ${f - w}"
            }
            for (t in tables(v)) {
                val n = t.getString("tableName")
                if (n !in now) { wrong += "from $v: $n is gone"; continue }
                val rows = c.rows("SELECT COUNT(*) FROM `$n`") { it.getInt(1) }.single()
                if (rows < 3) wrong += "from $v: $n kept $rows of 3 rows"
            }
        }
        assertEquals(wrong.joinToString("\n"), 0, wrong.size)
    }
}
