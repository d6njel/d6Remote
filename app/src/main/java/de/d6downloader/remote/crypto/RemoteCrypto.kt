package de.d6downloader.remote.crypto

import java.net.URI
import java.net.URLDecoder
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Alles, was beide Seiten aus dem Seed ableiten. */
class RemoteKeys(
    val keyUp: ByteArray,
    val keyDown: ByteArray,
    val topicUp: String,
    val topicDown: String,
    val deviceId: String,
)

/**
 * Protokoll v1, dieselben Regeln wie `RemoteCrypto.cs` im d6Downloader (gemeinsame Testvektoren):
 * HKDF-SHA256, AES-256-GCM, Richtung, Gerät und Topic in der AAD.
 */
object RemoteCrypto {
    const val UP = "up"
    const val DOWN = "down"
    const val SEED_SIZE = 16
    const val MAX_ENVELOPE = 4000
    const val MAX_PLAIN = 2800
    private const val CONTEXT = "d6remote/1"
    private const val PREFIX = "d6r1."
    private const val NONCE_SIZE = 12
    private const val TAG_BITS = 128
    private const val CODE_LENGTH = 26

    // Crockford: ohne I, L, O, U.
    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"

    private val random = SecureRandom()

    /** HKDF nach RFC 5869 mit SHA-256. */
    fun hkdf(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(if (salt.isEmpty()) ByteArray(32) else salt, "HmacSHA256"))
        val prk = mac.doFinal(ikm)
        mac.init(SecretKeySpec(prk, "HmacSHA256"))
        val out = ByteArray(length)
        var block = ByteArray(0)
        var done = 0
        var counter = 1
        while (done < length) {
            mac.update(block)
            mac.update(info)
            mac.update(counter.toByte())
            block = mac.doFinal()
            val n = minOf(block.size, length - done)
            block.copyInto(out, done, 0, n)
            done += n
            counter++
        }
        return out
    }

    fun derive(seed: ByteArray): RemoteKeys {
        require(seed.size == SEED_SIZE) { "Der Seed hat nicht 16 Byte." }
        fun d(info: String, length: Int) = hkdf(seed, CONTEXT.toByteArray(), info.toByteArray(), length)
        return RemoteKeys(
            d("key up", 32),
            d("key down", 32),
            "d6r" + base32(d("topic up", 15)).lowercase(),
            "d6r" + base32(d("topic down", 15)).lowercase(),
            base32(d("device id", 5)).lowercase(),
        )
    }

    fun seal(
        key: ByteArray, direction: String, deviceId: String, topic: String, plain: ByteArray,
        nonce: ByteArray = ByteArray(NONCE_SIZE).also { random.nextBytes(it) },
    ): String {
        require(plain.size <= MAX_PLAIN) { "Nachricht zu groß." }
        val cipher = cipher(Cipher.ENCRYPT_MODE, key, nonce, direction, deviceId, topic)
        return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(nonce + cipher.doFinal(plain))
    }

    /** null, wenn der Umschlag nicht passt (fremd, verändert, falsche Richtung, zu groß). */
    fun open(key: ByteArray, direction: String, deviceId: String, topic: String, body: String?): ByteArray? {
        if (body == null || body.length > MAX_ENVELOPE || !body.startsWith(PREFIX)) return null
        return try {
            val data = Base64.getUrlDecoder().decode(body.substring(PREFIX.length))
            if (data.size < NONCE_SIZE + TAG_BITS / 8) return null
            cipher(Cipher.DECRYPT_MODE, key, data.copyOfRange(0, NONCE_SIZE), direction, deviceId, topic)
                .doFinal(data, NONCE_SIZE, data.size - NONCE_SIZE)
        } catch (e: IllegalArgumentException) {
            null
        } catch (e: java.security.GeneralSecurityException) {
            null
        }
    }

    private fun cipher(mode: Int, key: ByteArray, nonce: ByteArray, direction: String, deviceId: String, topic: String): Cipher {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD("$CONTEXT|$direction|$deviceId|$topic".toByteArray())
        return cipher
    }

    fun newId(): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(16).also { random.nextBytes(it) })

    private fun base32(data: ByteArray): String {
        val text = StringBuilder()
        var buffer = 0
        var bits = 0
        for (b in data) {
            buffer = ((buffer shl 8) or (b.toInt() and 0xFF)) and 0xFFF
            bits += 8
            while (bits >= 5) {
                bits -= 5
                text.append(ALPHABET[(buffer shr bits) and 31])
            }
        }
        if (bits > 0) text.append(ALPHABET[(buffer shl (5 - bits)) and 31])
        return text.toString()
    }

    fun encodeCode(seed: ByteArray): String = base32(seed).chunked(4).joinToString("-")

    /** Liest einen eingetippten Code: Bindestriche und Leerzeichen egal, O gilt als 0, I und L als 1. */
    fun decodeCode(code: String): ByteArray? {
        val seed = ByteArray(SEED_SIZE)
        var buffer = 0
        var bits = 0
        var count = 0
        var written = 0
        for (raw in code) {
            if (raw == '-' || raw.isWhitespace()) continue
            val c = when (val u = raw.uppercaseChar()) {
                'O' -> '0'
                'I', 'L' -> '1'
                else -> u
            }
            val value = ALPHABET.indexOf(c)
            if (value < 0 || ++count > CODE_LENGTH) return null
            buffer = ((buffer shl 5) or value) and 0xFFF
            bits += 5
            if (bits >= 8) {
                bits -= 8
                seed[written++] = (buffer shr bits).toByte()
            }
        }
        // Die zwei Füllbits am Ende müssen null sein.
        return if (count == CODE_LENGTH && buffer and ((1 shl bits) - 1) == 0) seed else null
    }
}

/** Was aus QR-Code oder Eingabe zum Koppeln gebraucht wird. */
class PairRequest(val seed: ByteArray, val server: String, val pcName: String?) {
    companion object {
        const val DEFAULT_SERVER = "https://ntfy.sh"

        /** Nur https mit Host, ohne Anmeldedaten, Anfrage oder Anker. Ohne Schrägstrich am Ende, leer = ntfy.sh. */
        fun parseServer(url: String?): String? {
            val text = url?.trim().orEmpty().ifEmpty { DEFAULT_SERVER }
            val uri = try {
                URI(text)
            } catch (e: java.net.URISyntaxException) {
                return null
            }
            if (!"https".equals(uri.scheme, ignoreCase = true) || uri.host.isNullOrEmpty() || uri.userInfo != null
                || uri.query != null || uri.fragment != null
            ) return null
            return text.trimEnd('/')
        }

        /** `d6remote://pair?v=1&k=…&n=…&s=…`, null bei allem anderen. */
        fun parseUri(text: String): PairRequest? {
            val prefix = "d6remote://pair?"
            if (!text.startsWith(prefix)) return null
            val values = HashMap<String, String>()
            for (part in text.substring(prefix.length).split('&')) {
                val at = part.indexOf('=')
                if (at <= 0) continue
                values[part.substring(0, at)] = try {
                    // %20 und +: Der PC kodiert Leerzeichen als %20, ein + ist ein echtes Plus.
                    URLDecoder.decode(part.substring(at + 1).replace("+", "%2B"), "UTF-8")
                } catch (e: IllegalArgumentException) {
                    return null
                }
            }
            if (values["v"] != "1") return null
            val seed = RemoteCrypto.decodeCode(values["k"] ?: return null) ?: return null
            val server = parseServer(values["s"]) ?: return null
            return PairRequest(seed, server, values["n"]?.take(40))
        }

        fun fromCode(code: String, server: String?): PairRequest? {
            val seed = RemoteCrypto.decodeCode(code) ?: return null
            return PairRequest(seed, parseServer(server) ?: return null, null)
        }
    }
}
