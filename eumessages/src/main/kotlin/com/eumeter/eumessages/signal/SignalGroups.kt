package com.eumeter.eumessages.signal

import org.json.JSONArray
import org.json.JSONObject
import org.signal.libsignal.protocol.ServiceId
import org.signal.libsignal.zkgroup.ServerPublicParams
import org.signal.libsignal.zkgroup.auth.AuthCredentialWithPni
import org.signal.libsignal.zkgroup.auth.AuthCredentialWithPniResponse
import org.signal.libsignal.zkgroup.auth.ClientZkAuthOperations
import org.signal.libsignal.zkgroup.groups.ClientZkGroupCipher
import org.signal.libsignal.zkgroup.groups.GroupMasterKey
import org.signal.libsignal.zkgroup.groups.GroupSecretParams
import org.signal.libsignal.zkgroup.groups.ProfileKeyCiphertext
import org.signal.libsignal.zkgroup.groups.UuidCiphertext
import org.signal.libsignal.zkgroup.profiles.ProfileKey
import java.util.UUID

/**
 * SIGNAL GROUPS (T27: "how can we get signal groups proper? Do want that").
 * A group message carries only the group's key. Its name, picture and
 * members lie sealed on Signal's storage server; whoever holds the key and
 * can show, without saying who they are, that they are a member may fetch
 * and open them. This is that part, free of Android and of any network:
 * the credential, the request's sign-in, and the sealed group opened
 * (SignalGroupsTest plays the server with libsignal's own server half).
 *
 * Shapes as Signal's own apps use them (Signal Desktop 8.36, read
 * 2026-12-28): docs/EUMESSAGES_CLIENTS.md §S.
 */
object SignalGroups {

    /** Signal's production key for its groups, as in its published apps. */
    private const val SERVER = "AMhf5ywVwITZMsff/eCyudZx9JDmkkkbV6PInzG4p8x3VqVJSFiMvnvlEKWuRob/1eaIetR31IYeAbm0NdOuHH8Qi+Rexi1wLlpzIo1gstHWBfZzy1+qHRV5A4TqPp15YzBPm0WSggW6PbSn+F4lf57VCnHF7p8SvzAA2ZZJPYJURt8X7bbg+H3i+PEjH9DXItNEqs2sNcug37xZQDLm7X36nOoGPs54XsEGzPdEV+itQNGUFEjY6X9Uv+Acuks7NpyGvCoKxGwgKgE5XyJ+nNKlyHHOLb6N1NuHyBrZrgtY/JYJHRooo5CEqYKBqdFnmbTVGEkCvJKxLnjwKWf+fEPoWeQFj5ObDjcKMZf2Jm2Ae69x+ikU5gBXsRmoF94GXTLfN0/vLt98KDPnxwAQL9j5V1jGOY8jQl6MLxEs56cwXN0dqCnImzVH3TZT1cJ8SW1BRX6qIVxEzjsSGx3yxF3suAilPMqGRp4ffyopjMD1JXiKR2RwLKzizUe5e8XyGOy9fplzhw3jVzTRyUZTRSZKkMLWcQ/gv0E4aONNqs4P+NameAZYOD12qRkxosQQP5uux6B2nRyZ7sAV54DgFyLiRcq1FvwKw2EPQdk4HDoePrO/RNUbyNddnM/mMgj4FW65xCoT1LmjrIjsv/Ggdlx46ueczhMgtBunx1/w8k8V+l8LVZ8gAT6wkU5J+DPQalQguMg12Jzug3q4TbdHiGCmD9EunCwOmsLuLJkz6EcSYXtrlDEnAM+hicw7iergYLLlMXpfTdGxJCWJmP4zqUFeTTmsmhsjGBt7NiEB/9pFFEB3pSbf4iiUukw63Eo8Aqnf4iwob6X1QviCWuc8t0LUlT9vALgh/f2DPVOOmR0RW6bgRvc7DSF20V/omg+YBw=="
    fun server(): ServerPublicParams = ServerPublicParams(SignalCore.dec(SERVER))

    const val STORAGE = "https://storage.signal.org/v2/groups"
    const val CDN = "https://cdn.signal.org/"

    data class Member(val aci: String, val admin: Boolean)

    /** A group as it stood at [revision]. [avatar] = where its picture lies ("" = none); [timer] = its disappearing messages, in seconds (0 = off). */
    class State(
        val master: ByteArray, val revision: Int, val title: String, val members: List<Member>,
        val avatar: String = "", val timer: Int = 0, val adminsOnly: Boolean = false, val ended: Boolean = false, val at: Long = 0,
    ) {
        /** May [aci] write to it: a member of a group that goes on, and an admin where only those may. */
        fun mayWrite(aci: String): Boolean = !ended && members.any { it.aci == aci && (it.admin || !adminsOnly) }

        fun json(): String = JSONObject().put("master", SignalCore.enc(master)).put("revision", revision).put("title", title)
            .put("members", JSONArray(members.map { JSONObject().put("aci", it.aci).put("admin", it.admin) }))
            .put("avatar", avatar).put("timer", timer).put("adminsOnly", adminsOnly).put("ended", ended).put("at", at).toString()
    }

    fun stateOf(json: String): State = JSONObject(json).let { o ->
        val m = o.getJSONArray("members")
        State(SignalCore.dec(o.getString("master")), o.getInt("revision"), o.getString("title"),
            (0 until m.length()).map { i -> m.getJSONObject(i).let { Member(it.getString("aci"), it.optBoolean("admin")) } },
            o.optString("avatar"), o.optInt("timer"), o.optBoolean("adminsOnly"), o.optBoolean("ended"), o.optLong("at"))
    }

    fun secrets(master: ByteArray): GroupSecretParams = GroupSecretParams.deriveFromMasterKey(GroupMasterKey(master))
    /** The conversation's key for a group: its public identifier. */
    fun key(master: ByteArray): String = SignalLink.GROUP + SignalCore.enc(secrets(master).publicParams.groupIdentifier.serialize())

    // ── the right to ask ────────────────────────────────────────────────────

    /** The start of the day [now] lies in, in seconds: credentials are made out for whole days. */
    fun day(now: Long): Long = now / 86_400_000L * 86_400L
    fun credentialPath(day: Long): String =
        "/v1/certificate/auth/group?redemptionStartSeconds=$day&redemptionEndSeconds=${day + 86_400}&v101=true&zkcCredential=true"

    /** The answer to [credentialPath]: the credential for [day]. [salt] came with the link, for accounts whose number has no id of its own. */
    fun credential(server: ServerPublicParams, json: String, aci: String, salt: ByteArray?, day: Long): AuthCredentialWithPni {
        val o = JSONObject(json)
        val list = o.getJSONArray("credentials")
        val one = (0 until list.length()).map(list::getJSONObject).firstOrNull { it.getLong("redemptionTime") == day } ?: throw SignalWords.Unreadable("no credential for today")
        val sealed = AuthCredentialWithPniResponse(SignalCore.dec(one.getString("credential")))
        val me = ServiceId.Aci(UUID.fromString(aci))
        val ops = ClientZkAuthOperations(server)
        val pni = o.optString("pni").takeIf { it.isNotEmpty() && it != "null" }?.removePrefix("PNI:")
        return if (pni != null) ops.receiveAuthCredentialWithPniAsServiceId(me, ServiceId.Pni(UUID.fromString(pni)), day, sealed)
        else ops.receiveAuthCredentialWithoutPni(me, salt ?: throw SignalWords.Unreadable("no salt"), day, sealed)
    }

    /** What the storage server is shown: the group's public half, and proof of being a member that names nobody. */
    fun signIn(server: ServerPublicParams, master: ByteArray, credential: AuthCredentialWithPni): String {
        val g = secrets(master)
        val shown = ClientZkAuthOperations(server).createAuthCredentialPresentation(g, credential)
        return "Basic " + SignalCore.enc("${hex(g.publicParams.serialize())}:${hex(shown.serialize())}".toByteArray())
    }
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    // ── the group, opened ───────────────────────────────────────────────────

    /** The server's answer opened: the group, and each member's profile key (with which their name opens). */
    fun open(master: ByteArray, answer: ByteArray, now: Long): Pair<State, Map<String, ByteArray>> {
        val g = ProtoReader.read(ProtoReader.read(answer).bytes(1) ?: throw SignalWords.Unreadable("no group"))
        val cipher = ClientZkGroupCipher(secrets(master))
        fun blob(n: Int) = g.bytes(n)?.takeIf { it.isNotEmpty() }?.let { b -> runCatching { ProtoReader.read(cipher.decryptBlob(b)) }.getOrNull() }
        val keys = HashMap<String, ByteArray>()
        val members = g.all(7).mapNotNull { m ->
            runCatching {
                val f = ProtoReader.read(m)
                val who = cipher.decrypt(UuidCiphertext(f.bytes(1)!!)) as ServiceId.Aci
                val aci = who.rawUUID.toString()
                f.bytes(3)?.let { k -> runCatching { keys[aci] = cipher.decryptProfileKey(ProfileKeyCiphertext(k), who).serialize() } }
                Member(aci, f.long(2) == 2L)
            }.getOrNull()
        }
        if (members.isEmpty()) throw SignalWords.Unreadable("no members")
        return State(
            master, (g.long(6) ?: 0).toInt(), blob(2)?.str(1).orEmpty().trim(), members, g.str(3).orEmpty(),
            (blob(4)?.long(3) ?: 0).toInt(), adminsOnly = g.bool(12), ended = g.bool(14), at = now,
        ) to keys
    }

    /** The group's picture, opened. */
    fun picture(master: ByteArray, sealed: ByteArray): ByteArray? =
        runCatching { ProtoReader.read(ClientZkGroupCipher(secrets(master)).decryptBlob(sealed)).bytes(2) }.getOrNull()

    /** The path a person's profile is asked for by: their name is given out only to who holds their profile key. */
    fun profilePath(aci: String, profileKey: ByteArray): String =
        "/v1/profile/$aci/" + ProfileKey(profileKey).getProfileKeyVersion(ServiceId.Aci(UUID.fromString(aci))).serialize()
}
