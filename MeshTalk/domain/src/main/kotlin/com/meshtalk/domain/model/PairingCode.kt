package com.meshtalk.domain.model

import com.meshtalk.domain.crypto.E2eCrypto
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.UUID

data class PairingInfo(val userId: String, val displayName: String, val publicKey: String)

/**
 * Text carried inside the pairing QR code:
 *   meshtalk://pair?v=2&id=<uuid>&n=<url-encoded name>&k=<base64url P-256 public key>
 *
 * Both people must scan each other's code, in person. That in-person exchange is the trust anchor:
 * the public key arrives over the camera, not over the air, so nobody nearby can substitute theirs.
 */
object PairingCode {
    const val VERSION = 2
    private const val PREFIX = "meshtalk://pair?"

    fun encode(profile: UserProfile): String =
        PREFIX + "v=$VERSION&id=${enc(profile.id)}&n=${enc(profile.username)}&k=${enc(profile.publicKey)}"

    fun decode(raw: String): PairingInfo? {
        val text = raw.trim()
        if (!text.startsWith(PREFIX)) return null
        return try {
            val params = text.removePrefix(PREFIX).split("&").mapNotNull { part ->
                val i = part.indexOf('=')
                if (i <= 0) null else part.substring(0, i) to URLDecoder.decode(part.substring(i + 1), "UTF-8")
            }.toMap()
            if (params["v"] != VERSION.toString()) return null
            val id = UUID.fromString(params["id"] ?: return null).toString()
            val name = (params["n"] ?: return null).trim()
            if (UsernameValidator.validate(name) != null) return null
            val key = params["k"] ?: return null
            if (!E2eCrypto.isValidPublicKey(key)) return null
            PairingInfo(id, name, key)
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun enc(value: String) = URLEncoder.encode(value, "UTF-8")
}
