package com.eumeter.euinstaller.core

import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Locale
import java.util.TimeZone
import org.json.JSONObject

/**
 * WHAT EUINSTALLER TRUSTS (docs/EUINSTALLER.md, "Trust"). Plain Kotlin, tested on the JVM.
 *
 * The family list (eu-index.json) is believed only when [INDEX_KEY] accepts its signature (eu-index.json.sig, made
 * by scripts/release/make-index.py with the family's list key), and only when it is not older than the last list
 * believed. An APK is installed only when the list names it, its size and SHA-256 are the list's, its package is the
 * list's and of the family, and it is signed by the family's key ([RELEASE_CERT]; Android 8 sees [DEBUG_CERT], the key
 * the rotation starts from: scripts/release/family-sign.sh).
 */
object Family {
    /** Where the newest list is: the latest public release. */
    const val INDEX_URL = "https://github.com/jimbonesgit/eusuite/releases/latest/download/eu-index.json"

    /** Where the newest EARLY list is ([Channel.EARLY]): one address, whose list is replaced with each early release. */
    const val EARLY_URL = "https://github.com/jimbonesgit/eusuite/releases/download/early/eu-early.json"

    /** The public half of the family's list key (scripts/release/eu-index-public.pem). */
    const val INDEX_KEY = """-----BEGIN PUBLIC KEY-----
MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEue82Ip2vnPMDZMSXg+SiccyuZUWq
yvwrnQgXtIzQkFSWNlOxwzdh8Moz9gJuZF6mreQmYInnEC/RBVZOMBvexg==
-----END PUBLIC KEY-----"""

    /** SHA-256 of the family's signing certificate (CN=Jim Bones): every app's signer from Android 9 on. */
    const val RELEASE_CERT = "e0e339436a7aaf66186e3f5e871453c315122a205379dc239a4a65b16ccf95f4"
    /** SHA-256 of the key the rotation starts from (the debug key): what Android 8 sees on the same APK. */
    const val DEBUG_CERT = "0364097fcc0faf32872f7f19b57e666961afb1384f97bee9255c94713083cfc9"

    /** A debug build's tests only (src/debug): the computer an emulator sees, over plain http. Never in a release build. */
    const val TEST_HOST = "http://10.0.2.2:"
    /** The same over the USB cable's own way (`adb reverse`), so that the emulator can be in airplane mode with no network at all. */
    const val TEST_CABLE = "http://127.0.0.1:"
    fun isTest(url: String) = url.startsWith(TEST_HOST) || url.startsWith(TEST_CABLE)

    /** A package of the family: com.eumeter.<word> (euhome's com.eumeter.eulock, eusafe's com.eumeter.keys among them). */
    fun isFamilyPackage(pkg: String) = Regex("com\\.eumeter\\.[a-z0-9]+").matches(pkg)

    /** Does [publicKeyPem] accept [sig] (DER ECDSA, as openssl writes it) over [data]? */
    fun signatureGood(data: ByteArray, sig: ByteArray, publicKeyPem: String = INDEX_KEY): Boolean = runCatching {
        val der = Base64.getDecoder().decode(publicKeyPem.lines().filter { it.isNotBlank() && !it.startsWith("-----") }.joinToString(""))
        val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(der))
        Signature.getInstance("SHA256withECDSA").run { initVerify(key); update(data); verify(sig) }
    }.getOrDefault(false)

    fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).hex()
    fun ByteArray.hex(): String = joinToString("") { "%02x".format(it) }
}

/**
 * THE TWO LISTS (docs/EUINSTALLER.md, "Early builds"). Both are signed by the one list key, so each says inside, where the
 * signature covers it, which it is: a public list is of format 1, an early one of format 2 with "channel": "early". Each is
 * believed only where it belongs ([IndexReader.read]), whoever serves it; an euinstaller from before 2026-12-26 knows only
 * format 1 and refuses an early list outright. The early one is read only while "Try early builds" is on.
 */
enum class Channel(val url: String, val format: Int, val word: String) {
    PUBLIC(Family.INDEX_URL, 1, "public"), EARLY(Family.EARLY_URL, 2, "early");
    /** Its list's file name. */
    val file: String get() = url.substringAfterLast('/')
}

/** Set on a build that comes from the early list: where its files are, its source, and that release's number ([FamilyIndex.number]). */
data class Early(val base: String, val commit: String, val number: Long)

/** One phone app in a list. [built] is when it was built (ms since 1970), as make-index.py read it. */
data class PhoneBuild(
    val app: String, val pkg: String, val file: String, val size: Long, val sha256: String, val built: Long,
    val versionCode: Long, val versionName: String, val minSdk: Int, val signer: String,
    /** Null: from the public list. */
    val early: Early? = null,
)

/** One package for a computer in a list. */
data class DeskBuild(
    val app: String, val pkg: String, val file: String, val size: Long, val sha256: String, val built: Long, val version: String, val arch: String,
    /** Null: from the public list. */
    val early: Early? = null,
)

/** A file of the release that is no app (the store's pages). */
data class ListedFile(val file: String, val size: Long, val sha256: String)

data class FamilyIndex(
    val published: String, val release: String, val base: String, val commit: String, val phone: List<PhoneBuild>,
    val computer: List<DeskBuild> = emptyList(),
    /** The store's pages (StorePages.kt); null in a list older than the store. */
    val store: ListedFile? = null,
    /** The early list, when this one is the two together ([offered]). */
    val early: FamilyIndex? = null,
) {
    fun urlOf(b: PhoneBuild) = (b.early?.base ?: base) + b.file
    fun commitOf(b: PhoneBuild) = b.early?.commit ?: commit
    fun commitOf(b: DeskBuild) = b.early?.commit ?: commit
    fun numberOf(b: DeskBuild) = b.early?.number ?: number
    /** The family's one number (gradle/eu-version.properties) this release was built with: the highest of its phone apps'. */
    val number: Long get() = phone.filter { it.early == null }.maxOfOrNull { it.versionCode } ?: 0
}

/**
 * WHAT A DEVICE IS OFFERED OF BOTH LISTS: each app's newer build. A phone app's own version number says which that is; a
 * computer's package has none, so there the release with the higher family number gives every app it has (as
 * eu-apply-updates `one_list` does). The same number, or the same file: the public one. An early build this Android ([sdk])
 * is too old for never hides a public one it can take. [early] null (the switch off, or no early list): the public list as it is.
 */
fun offered(public: FamilyIndex, early: FamilyIndex?, sdk: Int = Int.MAX_VALUE): FamilyIndex {
    if (early == null) return public
    val mark = Early(early.base, early.commit, early.number)
    val phone = early.phone.associateBy { it.pkg }
    val desk = early.computer.associateBy { it.pkg }
    fun newer(p: PhoneBuild, e: PhoneBuild?) = e != null && e.versionCode > p.versionCode && e.sha256 != p.sha256 && !(e.minSdk > sdk && p.minSdk <= sdk)
    return public.copy(
        phone = public.phone.map { p -> phone[p.pkg].let { e -> if (newer(p, e)) e!!.copy(early = mark) else p } } +
            early.phone.filter { e -> public.phone.none { it.pkg == e.pkg } }.map { it.copy(early = mark) },
        computer = public.computer.map { p -> desk[p.pkg].let { e -> if (e != null && early.number > public.number && e.sha256 != p.sha256) e.copy(early = mark) else p } } +
            early.computer.filter { e -> public.computer.none { it.pkg == e.pkg } }.map { it.copy(early = mark) },
        early = early,
    )
}

object IndexReader {
    private val SUM = Regex("[0-9a-f]{64}")
    private val TIME = Regex("\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\dZ")

    /**
     * The list in [json], read at [channel]'s address, or why it is not believed: a list of the other channel is refused there,
     * however well it is signed. [lastPublished] is the time of the last list believed: an older
     * one is refused. Entries that are not the family's, or not whole, are left out, never guessed at.
     */
    fun read(json: ByteArray, sig: ByteArray, lastPublished: String?, publicKeyPem: String = Family.INDEX_KEY, testHost: Boolean = false, channel: Channel = Channel.PUBLIC): Result<FamilyIndex> {
        if (!Family.signatureGood(json, sig, publicKeyPem)) return Result.failure(Refused("the list's signature is not good"))
        val d = runCatching { JSONObject(String(json, Charsets.UTF_8)) }.getOrElse { return Result.failure(Refused("the list is not readable")) }
        val says = d.optString("channel", Channel.PUBLIC.word)
        Channel.entries.firstOrNull { it != channel && it.format == d.optInt("format") && it.word == says }
            ?.let { return Result.failure(Refused("the list at this address is the ${it.word} one, not the ${channel.word} one")) }
        if (d.optInt("format") != channel.format || says != channel.word) return Result.failure(Refused("a list of a format this euinstaller does not know; update euinstaller"))
        val published = d.optString("published")
        if (!TIME.matches(published)) return Result.failure(Refused("the list has no time"))
        if (!lastPublished.isNullOrBlank() && published < lastPublished)
            return Result.failure(Refused("the list is older than one already seen ($published, before $lastPublished)"))
        val base = d.optString("base")
        if (!base.startsWith("https://") && !(testHost && Family.isTest(base)))
            return Result.failure(Refused("the list's files are not at an https address"))
        val phone = d.optJSONArray("phone")
        val builds = (0 until (phone?.length() ?: 0)).mapNotNull { i ->
            val e = phone!!.optJSONObject(i) ?: return@mapNotNull null
            val pkg = e.optString("package"); val file = e.optString("file"); val sum = e.optString("sha256")
            if (!Family.isFamilyPackage(pkg) || !Regex("[A-Za-z0-9._+-]+\\.apk").matches(file) || !Regex("[0-9a-f]{64}").matches(sum)) return@mapNotNull null
            val built = parseTime(e.optString("built")) ?: return@mapNotNull null
            PhoneBuild(e.optString("app").ifBlank { pkg }, pkg, file, e.optLong("size"), sum, built,
                e.optLong("versionCode"), e.optString("versionName"), e.optInt("minSdk", 26), e.optString("signer"))
        }.distinctBy { it.pkg }
        val desk = d.optJSONArray("computer")
        val packages = (0 until (desk?.length() ?: 0)).mapNotNull { i ->
            val e = desk!!.optJSONObject(i) ?: return@mapNotNull null
            val pkg = e.optString("package"); val file = e.optString("file"); val sum = e.optString("sha256")
            if (!Regex("eu[a-z0-9]+").matches(pkg) || !Regex("[A-Za-z0-9._+~-]+\\.deb").matches(file) || !SUM.matches(sum)) return@mapNotNull null
            val built = parseTime(e.optString("built")) ?: return@mapNotNull null
            DeskBuild(e.optString("app").ifBlank { pkg }, pkg, file, e.optLong("size"), sum, built, e.optString("version"), e.optString("arch"))
        }.distinctBy { it.pkg }
        val store = d.optJSONObject("store")?.let { ListedFile(it.optString("file"), it.optLong("size"), it.optString("sha256")) }
            ?.takeIf { it.file == "eu-store.json" && SUM.matches(it.sha256) && it.size in 1..StoreReader.MOST_BYTES }
        val commit = d.optString("commit").takeIf { Regex("[0-9a-f]{7,64}").matches(it) } ?: ""
        return Result.success(FamilyIndex(published, d.optString("release"), base.let { if (it.endsWith("/")) it else "$it/" }, commit, builds, packages, store))
    }

    fun parseTime(s: String): Long? = if (!TIME.matches(s)) null else runCatching {
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(s)!!.time
    }.getOrNull()
}

/**
 * eutube is not in the family's shared list of apps (EuApps: it has no door and lends nothing to the others), so its
 * name and its line are here. It is also the one app of the family made for a TV, beside euinstaller itself.
 */
object OnTv {
    const val EUTUBE = "com.eumeter.eutube"
    const val EUTUBE_WHAT = "YouTube without adverts, on the phone and on a TV; the phone is the TV's remote"
    private const val SELF = "com.eumeter.euinstaller"

    /** What a TV is shown of the list: the apps a remote can work. Anything else the TV already has stays in view, so it can be updated. */
    fun shows(b: PhoneBuild, tv: Boolean, installed: Boolean): Boolean = !tv || installed || b.pkg == EUTUBE || b.pkg == SELF
}

class Refused(why: String) : Exception(why)

/** What this phone has of an app. [fromList]: euinstaller put this very file on, from the public list. [builtFrom]/[builtFromAt]: install-phone.sh said which source it was built from, at which install. */
data class Installed(
    val versionName: String?, val lastUpdate: Long, val sha256: String?, val builtFrom: String? = null, val builtFromAt: Long? = null,
    val fromList: Boolean = false,
    /** The list's file this install was once found to be the same as, by its source: from then on the list is followed. */
    val sameAs: String? = null,
    /** Android's version number of the install (a phone); null where there is none to compare. */
    val versionCode: Long? = null,
)

enum class Kind { GET, UPDATE, UP_TO_DATE, NEWER_HERE, NEEDS_ANDROID }

/**
 * IS THE LIST'S BUILD NEWER THAN THIS PHONE'S? The family's version numbers do not move with every build, so:
 *   - the same file (SHA-256) is up to date;
 *   - an install built from the very source the list was built from (install-phone.sh says so) is up to date;
 *   - an install once found to be the same as a list's build follows the list from then on: while the list still names
 *     that build it is up to date, when it names another that is the update (Jim, 2026-12-20: after the second release
 *     "a lot of my apps are also now weirdly saying newer than public when they before said up to date": the release's
 *     commit had moved, the apps' builds had not);
 *   - an app that came from the public list follows the list: whatever the newest list has instead is the update (also a
 *     build made before that install and published after it: an app got at noon, a release built that morning and
 *     published in the evening);
 *   - a build made after this phone last installed the app is an update;
 *   - otherwise this phone's own build is the newer (a developer's phone), and nothing is offered over it.
 * And before any of that on a phone: a listed build with a LOWER version number than the one here is never an update,
 * whatever its dates say ([olderThanHere]).
 */
fun decide(b: PhoneBuild, i: Installed?, commit: String, sdk: Int): Kind = when {
    sdk < b.minSdk -> Kind.NEEDS_ANDROID
    i?.versionCode != null && b.versionCode < i.versionCode && i.sha256 != b.sha256 -> Kind.NEWER_HERE
    // an early build with a higher number is the newer, also on a phone whose own copy was put on (over adb) after it was built:
    // the times alone would call that copy the newer and the early build would never be offered (seen on the emulator, 2026-12-26)
    b.early != null && i?.versionCode != null && b.versionCode > i.versionCode && !sameSource(i, commit) -> Kind.UPDATE
    else -> decide(b.sha256, b.built, i, commit)
}

/**
 * AN OLDER BUILD IS NEVER PUT OVER A NEWER ONE (Jim, 2026-12-21). Every phone app of the family carries one version
 * number that rises with each release (gradle/eu-version.properties), so Android itself refuses a lower one; this
 * says no first, before a session is made, and in words. [listed]: the number the signed list gives; [archive]: the
 * number inside the download, which the family's key signed; [here]: the installed app's, null for a new app.
 * Null: it may go on. With updates going on unasked, a list that named an old build (a mistake, or a list key in the
 * wrong hands) would otherwise take an app back to a build with a fault since mended.
 */
fun olderThanHere(listed: Long, archive: Long, here: Long?): String? = when {
    archive != listed -> "the download's version number ($archive) is not the one the list names ($listed)"
    here != null && archive < here -> "the list names an older build (number $archive) than the one here (number $here). An older build is never put over a newer one."
    else -> null
}

/** The same on any device: the list's file [sum], built at [built]. */
fun decide(sum: String, built: Long, i: Installed?, commit: String): Kind = when {
    i == null -> Kind.GET
    i.sha256 == sum || i.sameAs == sum -> Kind.UP_TO_DATE
    sameSource(i, commit) -> Kind.UP_TO_DATE
    i.fromList || i.sameAs != null -> Kind.UPDATE
    built > i.lastUpdate -> Kind.UPDATE
    else -> Kind.NEWER_HERE
}

/** Was this install built from the very source the list was? */
fun sameSource(i: Installed, commit: String): Boolean = commit.isNotEmpty() && i.builtFrom == commit && i.builtFromAt == i.lastUpdate

/** May an archive signed by [signers] (SHA-256 of each certificate) go on? Android 9 on: the family key; Android 8: the key it began with. */
fun signedByFamily(signers: Collection<String>, sdk: Int): Boolean =
    if (sdk >= 28) signers.toSet() == setOf(Family.RELEASE_CERT) else signers.toSet() == setOf(Family.DEBUG_CERT) || signers.toSet() == setOf(Family.RELEASE_CERT)

/**
 * THE LAST LIST BELIEVED, kept as it came with its signature, so the store opens on what it knows and checks for news
 * after (Jim, 2026-12-20). Read back it is believed no more than a fresh one: the signature is checked again.
 */
class KeptList(private val dir: java.io.File, private val channel: Channel = Channel.PUBLIC) {
    private val name = if (channel == Channel.PUBLIC) "list.json" else "${channel.word}-list.json"
    private val json = java.io.File(dir, name); private val sig = java.io.File(dir, "$name.sig")
    fun drop() { json.delete(); sig.delete() }
    fun keep(list: ByteArray, signature: ByteArray) { runCatching {
        dir.mkdirs()
        for ((f, b) in listOf(sig to signature, json to list)) { val t = java.io.File(dir, f.name + ".tmp"); t.writeBytes(b); if (!t.renameTo(f)) t.delete() }
    } }
    /** Null: none yet, or not whole (a list half replaced has another's signature; the next check writes both again). */
    fun read(publicKeyPem: String = Family.INDEX_KEY, testHost: Boolean = false): FamilyIndex? = runCatching {
        IndexReader.read(json.readBytes(), sig.readBytes(), null, publicKeyPem, testHost, channel).getOrNull()
    }.getOrNull()
}

/** What Android's INSTALL_FAILED_… answers mean for the person, and what to do; null for one that has no better words than its own. */
fun refusal(message: String?): String? = message?.let { m -> when {
    "DUPLICATE_PERMISSION" in m || "UPDATE_INCOMPATIBLE" in m || "SHARED_USER_INCOMPATIBLE" in m ->
        "an app of the family on this device was built by someone else, or long ago, and the two cannot stand side by side. Back that one up, take it off, then try again."
    "INSUFFICIENT_STORAGE" in m -> "there is not enough room. Free some space, then try again."
    "VERSION_DOWNGRADE" in m -> "a newer one is already here."
    "OLDER_SDK" in m || "NO_MATCHING_ABIS" in m -> "this device is too old, or of another kind, for it."
    else -> null
} }
