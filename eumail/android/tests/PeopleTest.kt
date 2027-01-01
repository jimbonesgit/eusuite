// eumail: who To, Cc and Bcc suggest on the phone (layer/kotlin/EumailPeopleCore.kt). Run by people_test.sh; everyone is invented.
import com.fsck.k9.activity.compose.EumailPeopleCore
import com.fsck.k9.activity.compose.EumailSearchCore
import com.fsck.k9.activity.compose.EumailSearchCore.Mail
import com.fsck.k9.activity.compose.EumailSearchCore.Who
import kotlin.system.exitProcess

fun main() {
    var bad = 0
    fun check(name: String, got: Any?, want: Any?) { if (got == want) println("  ok    $name") else { bad++; println("  FAIL  $name\n        got  $got\n        want $want") } }
    val day = 86_400_000L; val now = 2_000L * day
    val d = EumailPeopleCore.Directory(setOf("robin@hale.invalid"))
    fun mails(n: Int, address: String, name: String?, newest: Int, every: Int = 1) = repeat(n) { d.met(address, name, now - (newest + it * every) * day) }
    mails(1, "wquill@work.invalid", null, 900)                        // first seen bare
    mails(12, "WQuill@work.invalid", "Quill, Wanda", 3, 6)            // since then, surname first
    mails(40, "wanda.quill@oldmail.invalid", "Wanda Quill", 1500)
    mails(30, "wanda.r@club.invalid", "Wanda Regular", 5, 7)
    mails(2, "ztern@uni.invalid", "Zoë Tern", 9)
    repeat(200) { d.met("noreply@bookings.invalid", if (it % 2 == 1) "Hotel Wanda $it" else "Pension Alder $it", now - it * day / 2) }
    mails(5, "robin@hale.invalid", "Robin Hale", 1)
    fun ask(q: String, contacts: Map<String, String> = emptyMap()) = d.find(q, contacts, now)
    for (q in listOf("wanda", "wan", "WANDA")) check("'$q': in use and regular first, the dead one last", ask(q).map { it.first }.let { it.take(2).toSet() to it.drop(2) },
        setOf("wquill@work.invalid", "wanda.r@club.invalid") to listOf("wanda.quill@oldmail.invalid", "noreply@bookings.invalid"))
    for (q in listOf("wanda quill", "quill, wanda", "quill")) check("'$q': in use, then dead", ask(q).map { it.first }, listOf("wquill@work.invalid", "wanda.quill@oldmail.invalid"))
    check("the name its mails give", ask("wquill").first(), "wquill@work.invalid" to "Quill, Wanda")
    check("accents", ask("zoe") to ask("zoë"), listOf("ztern@uni.invalid" to "Zoë Tern").let { it to it })
    check("never yourself", ask("robin"), emptyList<Any>())
    check("a contact under another name is ranked with the rest", ask("wendy", mapOf("wquill@work.invalid" to "Wendy")), listOf("wquill@work.invalid" to "Wendy"))
    check("a noreply address shows the name asked for", ask("pension alder 42"), listOf("noreply@bookings.invalid" to "Pension Alder 42"))
    check("which addresses are noreply", listOf("no-reply@a.b", "messages-noreply@a.b", "notifications@a.b", "noah.reply@a.b", "info@a.b").map(EumailPeopleCore::noReply), listOf(true, true, true, false, false))
    check("no one", ask("xyz") to ask(" "), emptyList<Any>() to emptyList<Any>())
    val big = EumailPeopleCore.Directory(emptySet()); repeat(20_000) { big.met("p$it@x.invalid", "Person Number$it", now - it * 1000L) }
    big.find("per", now = now); val t = System.nanoTime(); repeat(10) { big.find("number1", now = now) }; val ms = (System.nanoTime() - t) / 10_000_000
    check("20,000 people in under 100 ms a letter here ($ms ms)", ms < 100, true)
    check("from the first letter", ask("w").first().first in setOf("wquill@work.invalid", "wanda.r@club.invalid"), true)
    // learnt from the server earlier: suggested though no mail of hers is on the phone, and never counted twice
    d.known("ines@far.invalid", mapOf("Ines Farrow" to now - 40 * day), 22, now - 40 * day); d.known("ztern@uni.invalid", mapOf("Zoë Tern" to now), 2, now)
    check("learnt from the server", ask("ines"), listOf("ines@far.invalid" to "Ines Farrow"))
    check("the same mails are not counted twice", d.mailsWith("ztern@uni.invalid"), 2)
    // ---- search
    fun mail(uid: String, from: String, name: String?, to: String, subject: String, text: String, days: Int, here: Boolean = true, folder: Long = 1) =
        Mail("a", folder, uid, listOf(Who(from, name)), listOf(Who(to, null)), subject, text, now - days * day, true, here)
    val box = listOf(
        mail("1", "wquill@work.invalid", "Quill, Wanda", "robin@hale.invalid", "Saturday", "shall we walk", 3),
        mail("2", "news@paper.invalid", "The Paper", "robin@hale.invalid", "Wanda Regular wins again", "wanda wanda wanda", 2),
        mail("3", "robin@hale.invalid", "Robin Hale", "wanda.r@club.invalid", "Keys", "they are under the pot", 30),
        mail("4", "wquill@work.invalid", "Quill, Wanda", "robin@hale.invalid", "Re: Saturday", "ten is fine", 1),
        mail("5", "shop@x.invalid", "Shop", "robin@hale.invalid", "Invoice", "nothing to do with it", 1))
    fun look(q: String, more: List<Mail> = emptyList(), people: Set<String> = emptySet()) =
        EumailSearchCore.together(EumailSearchCore.here(q, box, people), more).map { it.uid }
    check("every mail that answers, the newest first", look("wanda"), listOf("4", "2", "1", "3"))
    check("a mail to someone by an address with no name in it", look("regular", people = setOf("wanda.r@club.invalid")), listOf("2", "3"))
    check("words spread over the mail", look("quill saturday"), listOf("4", "1"))
    check("every word, or not at all", look("quill invoice"), emptyList<String>())
    fun there(uid: String, days: Int, folder: Long) = mail(uid, "robin@hale.invalid", "Robin Hale", "wanda.r@club.invalid", "Keys", "", days, here = false, folder = folder)
    check("what the server finds stands among them by its date", look("wanda", listOf(there("9", 2, 9), there("8", 0, 9))), listOf("8", "4", "2", "9", "1", "3"))
    check("the copy on the phone stands for the server's", look("keys", listOf(there("77", 30, 9))), listOf("3"))
    check("and is itself there once when the server finds it too", look("keys", listOf(there("3", 30, 1))), listOf("3"))
    check("two alike in one folder are two", EumailSearchCore.together(emptyList(), listOf(there("7", 1, 9), there("8", 1, 9))).size, 2)
    check("marks begin words, accents or not", EumailSearchCore.marks("Zoë and the zoo, Azoe", "zo").map { "Zoë and the zoo, Azoe".substring(it) }, listOf("Zo", "zo"))
    if (bad > 0) { println("FAILED: $bad"); exitProcess(1) }; println("PASSED")
}
