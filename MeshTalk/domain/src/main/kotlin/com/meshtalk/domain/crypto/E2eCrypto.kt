package com.meshtalk.domain.crypto

import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * End-to-end encryption between two paired people.
 *
 *  - Identity: an ECDH P-256 key pair per user. The public key travels in the pairing QR code,
 *    so keys are exchanged in person and never over the air.
 *  - Session key: ECDH(my private, their public) -> HKDF-SHA256 (bound to both user ids).
 *  - Message: AES-256-GCM with a random 96-bit nonce; message id and both user ids are authenticated data.
 *
 * Known limits (documented, not hidden): static keys give no forward secrecy, and relays can see
 * routing metadata (who talks to whom, when), just not the text.
 */
object E2eCrypto {
    private const val NONCE_SIZE = 12
    private const val TAG_BITS = 128
    private val random = SecureRandom()

    /** Returns (publicKey, privateKey), both Base64url without padding. */
    fun generateKeyPair(): Pair<String, String> {
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec("secp256r1"))
        val pair = generator.generateKeyPair()
        return encode(pair.public.encoded) to encode(pair.private.encoded)
    }

    fun isValidPublicKey(base64: String): Boolean = try {
        (publicKey(base64) as ECPublicKey).params.curve.field.fieldSize == 256
    } catch (_: Exception) {
        false
    }

    fun encrypt(
        myPrivateKey: String,
        theirPublicKey: String,
        myId: String,
        theirId: String,
        messageId: String,
        plaintext: ByteArray,
    ): ByteArray {
        val key = sessionKey(myPrivateKey, theirPublicKey, myId, theirId)
        val nonce = ByteArray(NONCE_SIZE).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(aad(messageId, myId, theirId))
        return nonce + cipher.doFinal(plaintext)
    }

    /** Returns null when the data is not authentic (wrong key, tampered, or not for us). */
    fun decrypt(
        myPrivateKey: String,
        theirPublicKey: String,
        myId: String,
        senderId: String,
        messageId: String,
        data: ByteArray,
    ): ByteArray? {
        if (data.size < NONCE_SIZE + TAG_BITS / 8) return null
        return try {
            val key = sessionKey(myPrivateKey, theirPublicKey, myId, senderId)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, data.copyOfRange(0, NONCE_SIZE)))
            cipher.updateAAD(aad(messageId, senderId, myId))
            cipher.doFinal(data, NONCE_SIZE, data.size - NONCE_SIZE)
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun aad(messageId: String, senderId: String, receiverId: String) =
        "$messageId|$senderId|$receiverId".toByteArray(Charsets.UTF_8)

    private fun sessionKey(myPrivate: String, theirPublic: String, idA: String, idB: String): SecretKeySpec {
        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(decode(myPrivate))))
        agreement.doPhase(publicKey(theirPublic), true)
        val shared = agreement.generateSecret()
        val (first, second) = listOf(idA, idB).sorted()
        val info = "meshtalk-v1-e2e|$first|$second".toByteArray(Charsets.UTF_8)
        return SecretKeySpec(hkdfSha256(shared, "meshtalk".toByteArray(Charsets.UTF_8), info), "AES")
    }

    private fun publicKey(base64: String) =
        KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(decode(base64)))

    /** HKDF (RFC 5869) producing exactly 32 bytes, which is one HMAC-SHA256 output block. */
    private fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray): ByteArray {
        val extract = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(salt, "HmacSHA256")) }
        val prk = extract.doFinal(ikm)
        val expand = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(prk, "HmacSHA256")) }
        expand.update(info)
        expand.update(0x01.toByte())
        return expand.doFinal()
    }

    private fun encode(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    private fun decode(text: String): ByteArray = Base64.getUrlDecoder().decode(text)
}
