// eumail: says, for made-up accounts, what EumailUnified (layer/kotlin/EumailUnified.kt) asks of each account for
// each kind, as the SQL Thunderbird's own SqlWhereClause makes of it, and the plain rules beside it. unified_test.py
// runs that SQL against made-up mail stores and judges all of it. Run by unified_test.sh; no Gradle, no phone.
import java.io.File
import net.thunderbird.feature.search.legacy.EumailAccountFolders
import net.thunderbird.feature.search.legacy.EumailUnified
import net.thunderbird.feature.search.legacy.EumailUnifiedKind
import net.thunderbird.feature.search.legacy.LocalMessageSearch
import net.thunderbird.feature.search.legacy.sql.SqlWhereClause

private fun sql(search: LocalMessageSearch): String {
    val where = SqlWhereClause.Builder().withConditions(search.conditions).build()
    return where.selection + "\t" + where.selectionArgs.joinToString("|")
}

fun main(args: Array<String>) {
    // each line: uuid drafts sent archive spam trash ("-" = the account names none)
    val accounts = File(args[0]).readLines().filter { it.isNotBlank() }.map { line ->
        val p = line.split(" ")
        fun id(i: Int) = p[i].takeIf { it != "-" }?.toLong()
        p[0] to EumailAccountFolders(drafts = id(1), sent = id(2), archive = id(3), spam = id(4), trash = id(5))
    }
    println("ORDER\t" + EumailUnified.order.joinToString(",") { it.name })
    for (n in 0..3) println("SHOWN\t$n\t${EumailUnified.shown(n)}")
    println("GROUP\t${EumailUnified.GROUP_ID}")
    println("THEIRS\t${EumailUnified.kindOf("unified_folders")}\t${EumailUnified.kindOf(null)}\t${EumailUnified.kindOf("")}")
    for (kind in EumailUnifiedKind.entries) {
        val handed = EumailUnified.search(kind)
        println("KIND\t${kind.name}\t${kind.id}\t${EumailUnified.kindOf(handed.id)?.name}\t${EumailUnified.counted(kind)}\t${EumailUnified.rowNumber(kind)}")
        println("HANDED\t${kind.name}\t${handed.searchAllAccounts()}\t${handed.isManualSearch}\t${sql(handed)}")
        for ((uuid, folders) in accounts) {
            val one = EumailUnified.forAccount(kind, uuid, folders)
            println("ASK\t${kind.name}\t$uuid\t${one.accountUuids.joinToString(",")}\t${sql(one)}")
        }
    }
}
