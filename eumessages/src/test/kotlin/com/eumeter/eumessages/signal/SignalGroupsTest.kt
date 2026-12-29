package com.eumeter.eumessages.signal

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.signal.libsignal.protocol.IdentityKeyPair
import org.signal.libsignal.protocol.ServiceId
import org.signal.libsignal.protocol.SignalProtocolAddress
import org.signal.libsignal.protocol.state.impl.InMemorySignalProtocolStore
import org.signal.libsignal.zkgroup.ServerSecretParams
import org.signal.libsignal.zkgroup.auth.AuthCredentialPresentation
import org.signal.libsignal.zkgroup.auth.ServerZkAuthOperations
import org.signal.libsignal.zkgroup.groups.ClientZkGroupCipher
import org.signal.libsignal.zkgroup.groups.GroupPublicParams
import org.signal.libsignal.zkgroup.groups.GroupSecretParams
import org.signal.libsignal.zkgroup.profiles.ProfileKey
import java.time.Instant
import java.util.UUID

/** A made-up group and a made-up server: the server's half is libsignal's own, in this process, nothing sent. */
class SignalGroupsTest {
    private val secret = ServerSecretParams.generate()
    private val server = secret.publicParams
    private val ops = ServerZkAuthOperations(secret)
    private val g = GroupSecretParams.generate()
    private val master = g.masterKey.serialize()
    private val me = UUID.randomUUID(); private val ann = UUID.randomUUID(); private val tom = UUID.randomUUID()
    private val now = 1_798_500_000_000L
    private val day = SignalGroups.day(now)
    private val annKey = ProfileKey(ByteArray(32) { 7 })

    private fun sealed(w: ProtoWriter) = ClientZkGroupCipher(g).encryptBlob(w.toBytes())
    private fun member(who: UUID, admin: Boolean, key: ProfileKey? = null) = ClientZkGroupCipher(g).let { c ->
        ProtoWriter().bytes(1, c.encrypt(ServiceId.Aci(who)).serialize()).long(2, if (admin) 2 else 1).bytes(3, key?.let { c.encryptProfileKey(it, ServiceId.Aci(who)).serialize() })
    }
    private fun answer(revision: Long = 4, title: String = "Climbing", adminsOnly: Boolean = false, ended: Boolean = false) = ProtoWriter().msg(1, ProtoWriter()
        .bytes(1, g.publicParams.serialize()).bytes(2, sealed(ProtoWriter().str(1, title))).str(3, "groups/abc/d+e")
        .bytes(4, sealed(ProtoWriter().long(3, 604_800))).long(6, revision)
        .msg(7, member(me, false)).msg(7, member(ann, true, annKey)).msg(7, member(tom, false))
        .bool(12, adminsOnly).bool(14, ended)).toBytes()

    @Test fun signalsOwnGroupKeyIsReadable() { SignalGroups.server().serialize() }

    @Test fun theServerAcceptsOurSignInForTheGroupAndLearnsNoName() {
        val pni = UUID.randomUUID()
        val made = ops.issueAuthCredentialWithPniZkc(ServiceId.Aci(me), ServiceId.Pni(pni), Instant.ofEpochSecond(day))
        val json = JSONObject().put("pni", "PNI:$pni").put("credentials", JSONArray()
            .put(JSONObject().put("redemptionTime", day + 86_400).put("credential", "AAAA"))
            .put(JSONObject().put("redemptionTime", day).put("credential", SignalCore.enc(made.serialize())))).toString()
        checked(SignalGroups.signIn(server, master, SignalGroups.credential(server, json, me.toString(), null, day)))
    }

    @Test fun anAccountWhoseNumberHasNoIdUsesTheSaltTheLinkBrought() {
        val salt = ByteArray(32) { 3 }
        val made = ops.issueAuthCredentialZkcWithoutPni(ServiceId.Aci(me), salt, Instant.ofEpochSecond(day))
        val json = JSONObject().put("credentials", JSONArray().put(JSONObject().put("redemptionTime", day).put("credential", SignalCore.enc(made.serialize())))).toString()
        checked(SignalGroups.signIn(server, master, SignalGroups.credential(server, json, me.toString(), salt, day)))
        assertThrows(SignalWords.Unreadable::class.java) { SignalGroups.credential(server, json, me.toString(), null, day) }
    }

    /** What the storage server does with a sign-in. */
    private fun checked(header: String) {
        val (group, shown) = String(SignalCore.dec(header.removePrefix("Basic "))).split(":").map { h -> h.chunked(2).map { it.toInt(16).toByte() }.toByteArray() }
        assertFalse(header.contains(me.toString()))
        val p = AuthCredentialPresentation(shown)
        ops.verifyAuthCredentialPresentation(GroupPublicParams(group), p, Instant.ofEpochMilli(now))
        // it is the group's own member the server finds, by the sealed id alone
        assertArrayEquals(ClientZkGroupCipher(g).encrypt(ServiceId.Aci(me)).serialize(), p.uuidCiphertext.serialize())
    }

    @Test fun theSealedGroupIsOpened() {
        val (s, keys) = SignalGroups.open(master, answer(), now)
        assertEquals("Climbing", s.title); assertEquals(4, s.revision); assertEquals(604_800, s.timer); assertEquals("groups/abc/d+e", s.avatar)
        assertEquals(listOf(SignalGroups.Member(me.toString(), false), SignalGroups.Member(ann.toString(), true), SignalGroups.Member(tom.toString(), false)), s.members)
        assertEquals(setOf(ann.toString()), keys.keys); assertArrayEquals(annKey.serialize(), keys[ann.toString()])
        assertTrue(SignalGroups.key(master).startsWith("grp:"))
        // another group's key opens nothing
        assertThrows(SignalWords.Unreadable::class.java) { SignalGroups.open(GroupSecretParams.generate().masterKey.serialize(), answer(), now) }
        // kept and read back whole
        val back = SignalGroups.stateOf(s.json())
        assertEquals(s.json(), back.json()); assertArrayEquals(master, back.master)
    }

    @Test fun whoMayWrite() {
        fun may(who: UUID, a: ByteArray) = SignalGroups.open(master, a, now).first.mayWrite(who.toString())
        assertTrue(may(me, answer())); assertFalse(may(me, answer(adminsOnly = true))); assertTrue(may(ann, answer(adminsOnly = true)))
        assertFalse(may(ann, answer(ended = true))); assertFalse(may(UUID.randomUUID(), answer()))
    }

    @Test fun theGroupsPictureIsOpened() {
        val picture = ByteArray(5000) { it.toByte() }
        assertArrayEquals(picture, SignalGroups.picture(master, sealed(ProtoWriter().bytes(2, picture))))
        assertEquals(null, SignalGroups.picture(master, ByteArray(100)))
    }

    @Test fun aNameIsAskedForByThePersonsKey() {
        val p = SignalGroups.profilePath(ann.toString(), annKey.serialize())
        assertEquals("/v1/profile/$ann/" + annKey.getProfileKeyVersion(ServiceId.Aci(ann)).serialize(), p)
        assertEquals(64, p.substringAfterLast('/').length)
    }

    @Test fun aGroupMessageNamesItsGroupAndReachesEachMember() {
        val sender = me.toString()
        fun store() = InMemorySignalProtocolStore(IdentityKeyPair.generate(), SignalCore.registrationId())
        val mine = store(); val self = SignalProtocolAddress(sender, 3)
        val data = SignalProtos.dataMessageBytes("on Sunday?", now, groupMasterKey = master, groupRevision = 4, timer = 604_800,
            quote = SignalProtos.Quote(now - 9, ann.toString(), "when?"))
        for (who in listOf(ann, tom)) {
            val theirs = store()
            val k = SignalCore.signedKeys(theirs.identityKeyPair, 1, 2)
            theirs.storeSignedPreKey(1, k.signed); theirs.storeKyberPreKey(2, k.lastResort)
            val keys = JSONObject().put("identityKey", SignalCore.enc(theirs.identityKeyPair.publicKey.serialize())).put("devices", JSONArray().put(JSONObject().put("deviceId", 1)
                .put("registrationId", theirs.localRegistrationId).put("signedPreKey", SignalCore.signedJson(k.signed)).put("pqPreKey", SignalCore.kyberJson(k.lastResort)))).toString()
            SignalCore.startSessions(mine, self, who.toString(), SignalCore.bundles(keys))
            val m = SignalCore.messagesJson(mine, self, who.toString(), listOf(1), SignalProtos.contentWithData(data), now).getJSONArray("messages").getJSONObject(0)
            val got = SignalCore.open(theirs, who.toString(), null, 1, SignalCore.trust(), SignalProtos.Envelope(m.getInt("type"), sender, 3, now, SignalCore.dec(m.getString("content")), null, now, who.toString()))!!.content.data!!
            assertEquals("on Sunday?", got.body); assertArrayEquals(master, got.groupMasterKey); assertEquals(4, got.groupRevision)
            assertEquals(ann.toString(), got.quote!!.authorAci)
            assertEquals(604_800L, ProtoReader.read(data).long(5))
        }
    }

    @Test fun onesOwnOtherDevicesAreToldWhomItReached() {
        val data = SignalProtos.dataMessageBytes("hi", now, groupMasterKey = master, groupRevision = 4)
        val b = SignalProtos.contentWithGroupTranscript(listOf(ann.toString(), tom.toString()), now, data)
        val s = SignalProtos.content(b).sync!!.sent!!
        assertEquals(null, s.destinationServiceId); assertArrayEquals(master, s.message!!.groupMasterKey)
        val raw = ProtoReader.read(ProtoReader.read(ProtoReader.read(b).bytes(2)!!).bytes(1)!!)
        assertEquals(listOf(ann.toString(), tom.toString()), raw.all(5).map { ProtoReader.read(it).str(3) })
        val e = SignalProtos.content(SignalProtos.contentWithGroupTranscript(listOf(ann.toString()), now, data, edit = now - 5)).sync!!.sent!!
        assertEquals(null, e.message); assertEquals(now - 5, e.edit!!.first); assertArrayEquals(master, e.edit!!.second.groupMasterKey)
    }

    @Test fun aNamedPersonInAGroupMessageIsRead() {
        val m = SignalProtos.dataMessage(ProtoWriter().str(1, "\uFFFC hi").msg(18, ProtoWriter().long(1, 0).long(2, 1).bytes(5, SignalProtos.idBytes(ann.toString()))).msg(18, ProtoWriter().long(1, 2).long(2, 2).long(4, 1)).toBytes())
        assertEquals(listOf(0 to ann.toString()), m.mentions)
    }
}
