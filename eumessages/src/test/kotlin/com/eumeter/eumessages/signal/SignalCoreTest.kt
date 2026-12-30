package com.eumeter.eumessages.signal

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.signal.libsignal.protocol.IdentityKeyPair
import org.signal.libsignal.protocol.SignalProtocolAddress
import org.signal.libsignal.protocol.ecc.ECKeyPair
import org.signal.libsignal.protocol.state.impl.InMemorySignalProtocolStore
import org.signal.libsignal.provisioning.Provisioning
import org.signal.libsignal.provisioning.RecvProvisionCiphertextState
import java.util.UUID

/**
 * libsignal itself, on the JVM, offline: two people's devices in this
 * process, no server. What the server would pass between them is handed
 * across by the test.
 */
class SignalCoreTest {

    private class Party(val aci: String = UUID.randomUUID().toString(), val device: Int = 1) {
        val identity: IdentityKeyPair = IdentityKeyPair.generate()
        val store = InMemorySignalProtocolStore(identity, SignalCore.registrationId())
        val address get() = SignalProtocolAddress(aci, device)

        /** What GET /v2/keys/<aci>/<device> would answer for this device. */
        fun keysJson(): String {
            val k = SignalCore.signedKeys(identity, 1, 2)
            store.storeSignedPreKey(1, k.signed); store.storeKyberPreKey(2, k.lastResort)
            val pre = SignalCore.oneTimePreKeys(10, 1).single().also { store.storePreKey(it.id, it) }
            return JSONObject().put("identityKey", SignalCore.enc(identity.publicKey.serialize())).put("devices", JSONArray().put(
                JSONObject().put("deviceId", device).put("registrationId", store.localRegistrationId)
                    .put("signedPreKey", SignalCore.signedJson(k.signed)).put("preKey", SignalCore.preKeyJson(pre)).put("pqPreKey", SignalCore.kyberJson(k.lastResort)),
            )).toString()
        }
    }

    @Test fun aMessageGoesFromEumessagesToSomeoneAndBack() {
        val me = Party(device = 3); val ann = Party()
        // first message: a session from Ann's published keys, sealed for her one device
        SignalCore.startSessions(me.store, me.address, ann.aci, SignalCore.bundles(ann.keysJson()))
        assertEquals(listOf(1), SignalCore.devicesOf(me.store, ann.aci))
        val data = SignalProtos.dataMessageBytes("hello from eumessages", 1000)
        val sent = SignalCore.messagesJson(me.store, me.address, ann.aci, listOf(1), SignalProtos.contentWithData(data), 1000)
        val m = sent.getJSONArray("messages").getJSONObject(0)
        assertEquals(SignalProtos.EnvelopeType.PREKEY_BUNDLE, m.getInt("type"))
        // the server hands it to Ann as an envelope
        val env = SignalProtos.Envelope(m.getInt("type"), me.aci, me.device, 1000, SignalCore.dec(m.getString("content")), null, 1001, ann.aci)
        val opened = SignalCore.open(ann.store, ann.aci, null, 1, SignalCore.trust(), env)!!
        assertEquals("hello from eumessages", opened.content.data!!.body)
        assertEquals(me.aci, opened.senderAci)
        // and her answer comes back over the session that now exists
        val back = SignalCore.messagesJson(ann.store, ann.address, me.aci, listOf(3), SignalProtos.contentWithData(SignalProtos.dataMessageBytes("hi!", 2000)), 2000)
            .getJSONArray("messages").getJSONObject(0)
        assertEquals(SignalProtos.EnvelopeType.CIPHERTEXT, back.getInt("type"))
        val env2 = SignalProtos.Envelope(back.getInt("type"), ann.aci, 1, 2000, SignalCore.dec(back.getString("content")), null, 2001, me.aci)
        assertEquals("hi!", SignalCore.open(me.store, me.aci, null, 3, SignalCore.trust(), env2)!!.content.data!!.body)
    }

    @Test fun aMessageThatCannotBeOpenedIsAskedForAgain() {
        val me = Party(device = 3); val ann = Party()
        SignalCore.startSessions(ann.store, ann.address, me.aci, SignalCore.bundles(me.keysJson()))
        fun sent(words: String, at: Long) = SignalCore.messagesJson(ann.store, ann.address, me.aci, listOf(3), SignalProtos.contentWithData(SignalProtos.dataMessageBytes(words, at)), at)
            .getJSONArray("messages").getJSONObject(0).let { SignalProtos.Envelope(it.getInt("type"), ann.aci, 1, at, SignalCore.dec(it.getString("content")), null, at + 1, me.aci) }
        SignalCore.open(me.store, me.aci, null, 3, SignalCore.trust(), sent("one", 1000))
        // what is needed to open the next is lost here
        me.store.deleteAllSessions(ann.aci)
        me.store.removePreKey(10)
        val env = sent("two", 2000)
        val e = runCatching { SignalCore.open(me.store, me.aci, null, 3, SignalCore.trust(), env) }.exceptionOrNull() as Exception
        assertTrue(e.javaClass.name, e.javaClass.name.startsWith("org.signal.libsignal")); assertTrue(!SignalCore.nothingToRead(e))
        val u = SignalCore.unopened(e, env)!!
        assertEquals(ann.aci, u.from); assertEquals(null, u.groupId)
        // it goes to her Signal unsealed, and names the message by its time, and nothing else of it
        SignalCore.startSessions(me.store, me.address, ann.aci, SignalCore.bundles(ann.keysJson()))
        val m = SignalCore.messagesJson(me.store, me.address, ann.aci, listOf(1), ByteArray(0), 3000, u.ask).getJSONArray("messages").getJSONObject(0)
        assertEquals(SignalProtos.EnvelopeType.PLAINTEXT_CONTENT, m.getInt("type"))
        val asked = org.signal.libsignal.protocol.message.DecryptionErrorMessage.extractFromSerializedContent(org.signal.libsignal.protocol.message.PlaintextContent(SignalCore.dec(m.getString("content"))).body)
        assertEquals(2000L, asked.timestamp); assertEquals(1, asked.deviceId)
        // nobody named on the envelope: nobody to ask
        assertEquals(null, SignalCore.unopened(e, env.copy(sourceServiceId = null)))
    }

    @Test fun theLinkingMessageIsOpenedWithOurProvisioningKey() {
        val state = RecvProvisionCiphertextState.generate()
        val id = IdentityKeyPair.generate()
        val msg = ProtoWriter().bytes(1, id.publicKey.serialize()).bytes(2, id.privateKey.serialize()).str(3, "+447700900123")
            .str(4, "123456").str(8, "11111111-2222-3333-4444-555555555555").long(7, 1).toBytes()
        val sealed = Provisioning.encryptProvisionMessage(state.publicKey, msg)
        val p = SignalProtos.provisionMessage(state.decryptEnvelope(sealed))
        assertEquals("+447700900123", p.number); assertEquals("123456", p.provisioningCode)
        assertEquals("11111111-2222-3333-4444-555555555555", p.aci); assertTrue(p.readReceipts)
        assertTrue(p.aciIdentityPrivate!!.contentEquals(id.privateKey.serialize()))
        val url = SignalCore.linkUrl("abc def", state.publicKey.serialize())
        assertTrue(url.startsWith("sgnl://linkdevice?uuid=abc+def&pub_key="))
    }

    @Test fun theLinkRequestNamesEveryKeyTheServerAsksFor() {
        val id = IdentityKeyPair.generate()
        val j = SignalCore.linkRequestJson("code", 5, 6, SignalCore.deviceName("eumessages", id.publicKey.publicKey),
            SignalCore.signedKeys(id, 1, 2), SignalCore.signedKeys(id, 3, 4))
        for (k in listOf("verificationCode", "accountAttributes", "aciSignedPreKey", "pniSignedPreKey", "aciPqLastResortPreKey", "pniPqLastResortPreKey")) assertTrue(k, j.has(k))
        assertTrue(j.getJSONObject("accountAttributes").getBoolean("fetchesMessages"))
        // the sealed device name carries an ephemeral key, a synthetic IV and the ciphertext
        val f = ProtoReader.read(SignalCore.dec(j.getJSONObject("accountAttributes").getString("name")))
        assertEquals(33, f.bytes(1)!!.size); assertEquals(16, f.bytes(2)!!.size); assertEquals("eumessages".length, f.bytes(3)!!.size)
    }

    @Test fun aProfileNameOpensWithItsKey() {
        val key = ByteArray(32) { it.toByte() }
        assertEquals("Ann Lee", SignalCore.profileName(key, SignalCore.sealProfileName(key, "Ann", "Lee")))
        assertEquals(null, SignalCore.profileName(ByteArray(32), SignalCore.sealProfileName(key, "Ann")))
    }

    @Test fun theServersDeviceCorrectionsAreRead() {
        val m = SignalCore.mismatch("""{"missingDevices":[2,3],"extraDevices":[4]}""")
        assertEquals(listOf(2, 3), m.missing); assertEquals(listOf(4), m.extra); assertTrue(m.stale.isEmpty())
        assertNotNull(ECKeyPair.generate())
    }
}
