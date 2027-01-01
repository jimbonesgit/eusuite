package com.eumeter.app.testphone

import android.content.ContentResolver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import android.database.Cursor
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.room.DatabaseConfiguration
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.SupportSQLiteProgram
import androidx.sqlite.db.SupportSQLiteQuery
import androidx.sqlite.db.SupportSQLiteStatement
import com.eumeter.app.data.local.EumeterDatabase
import java.io.File
import java.lang.reflect.Proxy
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.util.concurrent.Executors
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * eumeter's own code without a phone: its real database (Room's generated code over a real SQLite file), its real
 * repositories, use cases and view models, each made from its own constructor. Only Android itself is a stand-in: a
 * Context with a folder and preferences in memory. [restart] is the process ending: everything in memory is new, the
 * file and the preferences stay.
 */
class TestPhone(private val dir: File) {
    private val prefs = HashMap<String, SharedPreferences>()
    private val context: Context = object : ContextWrapper(null) {
        override fun getApplicationContext(): Context = this
        override fun getFilesDir(): File = File(dir, "files").also { it.mkdirs() }
        override fun getCacheDir(): File = File(dir, "cache").also { it.mkdirs() }
        override fun getNoBackupFilesDir(): File = File(dir, "own").also { it.mkdirs() }
        override fun getPackageName(): String = "com.eumeter.app"
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = prefs.getOrPut(name) { memoryPrefs() }
        override fun getSystemService(name: String): Any? = null
        override fun sendBroadcast(intent: Intent?) {}
        override fun getContentResolver(): ContentResolver? = null
    }
    private val made = HashMap<Class<*>, Any>()
    private var db: EumeterDatabase? = null
    /** What could not be made the ordinary way (it needs more of Android than there is here) and stands empty. */
    val empty = sortedSetOf<String>()

    init { restart() }

    fun restart() {
        made.clear()
        made[Context::class.java] = context
        // (an open connection to the same file is a second process's: let go of first)
        (db?.openHelper as? SqliteHelper)?.close()
        db = open()
    }

    private fun open(): EumeterDatabase {
        val impl = Class.forName("com.eumeter.app.data.local.EumeterDatabase_Impl").getDeclaredConstructor().newInstance() as EumeterDatabase
        val pool = Executors.newFixedThreadPool(4) { Thread(it, "test-db").apply { isDaemon = true } }
        impl.init(DatabaseConfiguration(
            context, "eumeter.db", { c -> SqliteHelper(File(dir, "eumeter.db"), c.callback) }, RoomDatabase.MigrationContainer(), null,
            true, RoomDatabase.JournalMode.TRUNCATE, pool, Executors.newSingleThreadExecutor { Thread(it, "test-tx").apply { isDaemon = true } }, null,
            true, false, null, null, null, null, null, emptyList(), emptyList(),
        ))
        return impl
    }

    inline fun <reified T : Any> get(): T = make(T::class.java) as T
    /** A view model as its screen gets it: a new one each time, with what the route carries. */
    inline fun <reified T : ViewModel> screen(vararg route: Pair<String, Any?>): T = build(T::class.java, SavedStateHandle(mapOf(*route))) as T

    fun make(c: Class<*>): Any = made[c] ?: run {
        val dao = EumeterDatabase::class.java.methods.firstOrNull { it.returnType == c && it.parameterCount == 0 }
        val it = when {
            c == EumeterDatabase::class.java -> db!!
            dao != null -> dao.invoke(db)
            c.isInterface -> runCatching { build(Class.forName("com.eumeter.app.data.repository.${c.simpleName}Impl"), null) }.getOrElse { e -> nothing(c, e) }
            else -> build(c, null)
        }
        made[c] = it
        it
    }

    fun build(c: Class<*>, route: SavedStateHandle?): Any = try {
        val k = c.constructors.maxBy { it.parameterCount }
        k.newInstance(*k.parameterTypes.map { p -> if (p == SavedStateHandle::class.java) route else make(p) }.toTypedArray())
    } catch (e: Throwable) {
        if (route != null) throw e
        nothing(c, e)
    }

    private fun nothing(c: Class<*>, e: Throwable): Any {
        empty += c.simpleName + " (" + (generateSequence(e) { it.cause }.last()).toString().take(120) + ")"
        if (c.isInterface) return Proxy.newProxyInstance(c.classLoader, arrayOf(c)) { _, m, _ -> if (m.name == "toString") "nothing" else error("${c.simpleName}.${m.name} is not here") }
        return allocate.invoke(unsafe, c)
    }

    private companion object {
val unsafeClass: Class<*> = Class.forName("sun.misc.Unsafe")
        val unsafe: Any = unsafeClass.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
        val allocate: java.lang.reflect.Method = unsafeClass.getMethod("allocateInstance", Class::class.java)
    }
}

private fun memoryPrefs(): SharedPreferences {
    val kept = java.util.concurrent.ConcurrentHashMap<String, Any>()
    lateinit var editor: SharedPreferences.Editor
    editor = Proxy.newProxyInstance(SharedPreferences::class.java.classLoader, arrayOf(SharedPreferences.Editor::class.java)) { _, m, a ->
        when (m.name) {
            "apply" -> null
            "commit" -> true
            "remove" -> { kept.remove(a[0] as String); editor }
            "clear" -> { kept.clear(); editor }
            else -> { if (a[1] == null) kept.remove(a[0] as String) else kept[a[0] as String] = a[1]; editor }
        }
    } as SharedPreferences.Editor
    return Proxy.newProxyInstance(SharedPreferences::class.java.classLoader, arrayOf(SharedPreferences::class.java)) { _, m, a ->
        when (m.name) {
            "edit" -> editor
            "contains" -> kept.containsKey(a[0] as String)
            "getAll" -> HashMap(kept)
            "registerOnSharedPreferenceChangeListener", "unregisterOnSharedPreferenceChangeListener" -> null
            else -> kept[a[0] as String] ?: a[1]
        }
    } as SharedPreferences
}

// ── Room's database interfaces over sqlite-jdbc ──────────────────────────

private class SqliteHelper(private val file: File, private val callback: SupportSQLiteOpenHelper.Callback) : SupportSQLiteOpenHelper {
    private var open: Sqlite? = null
    override val databaseName: String get() = file.name
    override fun setWriteAheadLoggingEnabled(enabled: Boolean) {}
    override val readableDatabase: SupportSQLiteDatabase get() = writableDatabase
    override val writableDatabase: SupportSQLiteDatabase
        @Synchronized get() = open?.support ?: Sqlite(file).also { s ->
            open = s
            callback.onConfigure(s.support)
            if (s.version == 0) { callback.onCreate(s.support); s.version = callback.version }
            callback.onOpen(s.support)
        }.support
    @Synchronized override fun close() { open?.c?.close(); open = null }
}

/** One connection, one user at a time: a transaction holds the lock until it ends, as SQLite itself would. */
private class Sqlite(file: File) {
    val c: Connection = DriverManager.getConnection("jdbc:sqlite:${file.path}")
    private val lock = ReentrantLock()
    private var depth = 0
    private var good = true
    private val marked = ArrayDeque<Boolean>()

    var version: Int
        get() = lock.withLock { c.createStatement().use { s -> s.executeQuery("PRAGMA user_version").use { it.next(); it.getInt(1) } } }
        set(v) { lock.withLock { c.createStatement().use { it.execute("PRAGMA user_version = $v") } } }

    private fun bind(p: PreparedStatement, i: Int, v: Any?) = when (v) {
        null -> p.setNull(i, java.sql.Types.NULL)
        is Long -> p.setLong(i, v); is Int -> p.setLong(i, v.toLong()); is Double -> p.setDouble(i, v); is ByteArray -> p.setBytes(i, v)
        else -> p.setString(i, v.toString())
    }
    private fun <T> run(sql: String, args: Map<Int, Any?>, f: (PreparedStatement) -> T): T = lock.withLock {
        c.prepareStatement(sql).use { p -> args.forEach { (i, v) -> bind(p, i, v) }; f(p) }
    }
    private fun begin() { lock.lock(); if (depth++ == 0) { good = true; c.createStatement().use { it.execute("BEGIN IMMEDIATE") } }; marked.addLast(false) }
    private fun end() {
        if (!marked.removeLast()) good = false
        try { if (--depth == 0) c.createStatement().use { it.execute(if (good) "COMMIT" else "ROLLBACK") } } finally { lock.unlock() }
    }
    private fun query(sql: String, args: Map<Int, Any?>): Cursor = run(sql, args) { p ->
        p.executeQuery().use { rs ->
            val n = rs.metaData.columnCount
            val names = (1..n).map { rs.metaData.getColumnLabel(it) }
            cursor(names, buildList { while (rs.next()) add((1..n).map { rs.getObject(it) }) })
        }
    }

    private class Args : SupportSQLiteProgram {
        val of = HashMap<Int, Any?>()
        override fun bindNull(index: Int) { of[index] = null }
        override fun bindLong(index: Int, value: Long) { of[index] = value }
        override fun bindDouble(index: Int, value: Double) { of[index] = value }
        override fun bindString(index: Int, value: String) { of[index] = value }
        override fun bindBlob(index: Int, value: ByteArray) { of[index] = value }
        override fun clearBindings() { of.clear() }
        override fun close() {}
    }
    private fun statement(sql: String): SupportSQLiteStatement { val a = Args(); return object : SupportSQLiteStatement, SupportSQLiteProgram by a {
        override fun execute() { run(sql, a.of) { it.execute() } }
        override fun executeUpdateDelete(): Int = run(sql, a.of) { it.executeUpdate() }
        override fun executeInsert(): Long = lock.withLock { run(sql, a.of) { it.executeUpdate() }; simpleQueryForLong("SELECT last_insert_rowid()") }
        override fun simpleQueryForLong(): Long = run(sql, a.of) { p -> p.executeQuery().use { it.next(); it.getLong(1) } }
        override fun simpleQueryForString(): String? = run(sql, a.of) { p -> p.executeQuery().use { it.next(); it.getString(1) } }
    } }
    private fun simpleQueryForLong(sql: String): Long = run(sql, emptyMap()) { p -> p.executeQuery().use { it.next(); it.getLong(1) } }

    val support: SupportSQLiteDatabase = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SupportSQLiteDatabase::class.java)) { _, m, a ->
        when (m.name) {
            "execSQL" -> {
                val args = (a.getOrNull(1) as? Array<*>).orEmpty().withIndex().associate { it.index + 1 to it.value }
                run(a[0] as String, args) { it.execute() }; null
            }
            "query" -> when (val q = a[0]) {
                is SupportSQLiteQuery -> Args().let { x -> q.bindTo(x); query(q.sql, x.of) }
                else -> query(q as String, (a.getOrNull(1) as? Array<*>).orEmpty().withIndex().associate { it.index + 1 to it.value })
            }
            "compileStatement" -> statement(a[0] as String)
            "beginTransaction", "beginTransactionNonExclusive", "beginTransactionWithListener", "beginTransactionWithListenerNonExclusive" -> { begin(); null }
            "setTransactionSuccessful" -> { marked[marked.lastIndex] = true; null }
            "endTransaction" -> { end(); null }
            "inTransaction" -> lock.isHeldByCurrentThread && depth > 0
            "isOpen" -> !c.isClosed
            "isWriteAheadLoggingEnabled", "isReadOnly", "isDbLockedByCurrentThread", "enableWriteAheadLogging" -> false
            "getVersion" -> version
            "getPath" -> "test"
            "close" -> { c.close(); null }
            "hashCode" -> System.identityHashCode(this); "equals" -> a[0] === this; "toString" -> "test database"
            else -> if (m.returnType == Void.TYPE) null else error("not in the test's SQLite: ${m.name}")
        }
    } as SupportSQLiteDatabase
}

private fun cursor(names: List<String>, rows: List<List<Any?>>): Cursor {
    var at = -1
    return Proxy.newProxyInstance(Cursor::class.java.classLoader, arrayOf(Cursor::class.java)) { _, m, a ->
        fun v(): Any? = rows[at][a[0] as Int]
        when (m.name) {
            "getCount" -> rows.size; "getColumnCount" -> names.size; "getColumnNames" -> names.toTypedArray()
            "getColumnName" -> names[a[0] as Int]
            "getColumnIndex" -> names.indexOf(a[0]); "getColumnIndexOrThrow" -> names.indexOf(a[0]).also { require(it >= 0) { "no column ${a[0]}" } }
            "getPosition" -> at
            "moveToFirst" -> { at = 0; rows.isNotEmpty() }
            "moveToNext" -> { at++; at < rows.size }
            "moveToPosition" -> { at = a[0] as Int; at in rows.indices }
            "isNull" -> v() == null
            "getLong" -> (v() as? Number)?.toLong() ?: 0L; "getInt" -> (v() as? Number)?.toInt() ?: 0
            "getDouble" -> (v() as? Number)?.toDouble() ?: 0.0; "getFloat" -> (v() as? Number)?.toFloat() ?: 0f
            "getString" -> v()?.toString(); "getBlob" -> v() as ByteArray?
            "isClosed" -> false
            else -> if (m.returnType == Void.TYPE) null else error("not in the test's cursor: ${m.name}")
        }
    } as Cursor
}
