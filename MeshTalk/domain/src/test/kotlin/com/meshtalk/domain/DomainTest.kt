package com.meshtalk.domain

import com.meshtalk.domain.crypto.E2eCrypto
import com.meshtalk.domain.model.Packet
import com.meshtalk.domain.model.PacketCodec
import com.meshtalk.domain.model.PairingCode
import com.meshtalk.domain.model.UserProfile
import com.meshtalk.domain.model.UsernameError
import com.meshtalk.domain.model.UsernameValidator
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.UUID

class DomainTest {
    private fun newUser(name: String): UserProfile {
        val (pub, priv) = E2eCrypto.generateKeyPair()
        return UserProfile(UUID.randomUUID().toString(), name, pub, priv)
    }

    @Test fun usernameRules() {
        assertEquals(UsernameError.TOO_SHORT, UsernameValidator.validate("ab"))
        assertEquals(UsernameError.TOO_LONG, UsernameValidator.validate("a".repeat(25)))
        assertEquals(UsernameError.INVALID_CHARACTERS, UsernameValidator.validate("bad|name"))
        assertNull(UsernameValidator.validate("Layla K."))
    }

    @Test fun pairingRoundTripCarriesKey() {
        val p = newUser("Layla K.-Ahmad")
        val info = PairingCode.decode(PairingCode.encode(p))
        assertNotNull(info)
        assertEquals(p.id, info!!.userId)
        assertEquals("Layla K.-Ahmad", info.displayName)
        assertEquals(p.publicKey, info.publicKey)
    }

    @Test fun pairingRejectsGarbage() {
        val p = newUser("Ali")
        assertNull(PairingCode.decode("hello"))
        assertNull(PairingCode.decode(PairingCode.encode(p).replace("v=2", "v=1")))
        assertNull(PairingCode.decode("meshtalk://pair?v=2&id=${p.id}&n=Ali&k=AAAA"))
    }

    @Test fun encryptionOnlyWorksBetweenTheTwoPeople() {
        val a = newUser("Ali")
        val b = newUser("Bilal")
        val c = newUser("Chris")
        val id = UUID.randomUUID().toString()
        val ct = E2eCrypto.encrypt(a.privateKey, b.publicKey, a.id, b.id, id, "salam".toByteArray())
        assertEquals("salam", String(E2eCrypto.decrypt(b.privateKey, a.publicKey, b.id, a.id, id, ct)!!))
        assertNull(E2eCrypto.decrypt(c.privateKey, a.publicKey, b.id, a.id, id, ct))
        ct[ct.size - 1] = (ct[ct.size - 1].toInt() xor 1).toByte()
        assertNull(E2eCrypto.decrypt(b.privateKey, a.publicKey, b.id, a.id, id, ct))
    }

    @Test fun packetRoundTrip() {
        val p = Packet(UUID.randomUUID().toString(), UUID.randomUUID().toString(), UUID.randomUUID().toString(), 3, 42L, byteArrayOf(1, 2, 3))
        val back = PacketCodec.decode(PacketCodec.encode(p))!!
        assertEquals(p.messageId, back.messageId)
        assertEquals(3, back.ttl)
        assertArrayEquals(p.payload, back.payload)
        assertNull(PacketCodec.decode(byteArrayOf(1, 2, 3)))
    }
}
