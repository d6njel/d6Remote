package de.d6downloader.remote

import de.d6downloader.remote.crypto.PairRequest
import de.d6downloader.remote.crypto.RemoteCrypto
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteCryptoTest {
    // Interop-Vektoren: dieselben Konstanten stehen in RemoteCryptoTests.cs des d6Downloader.
    private val seed = ByteArray(16) { it.toByte() }
    private val nonce = ByteArray(12) { (0xa0 + it).toByte() }
    private val plain = "{\"t\":\"ping\",\"id\":\"AAAAAAAAAAAAAAAAAAAAAA\",\"ts\":1700000000000}"
    private val envelope = "d6r1.oKGio6SlpqeoqaqrlF84NjhXlVYR1utCMbmHcdbwbJE8Rk_yvNjPisTJ2sA3qjPTk6Fi0TOcsEyGutR1zQqB9eSIUq2nYRrnWSBfyp47xmgeXgf4JVyVoXQ"

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
    private fun bytes(hex: String) = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    @Test
    fun hkdfMatchesRfc5869TestCase1() {
        val okm = RemoteCrypto.hkdf(
            ByteArray(22) { 0x0b }, bytes("000102030405060708090a0b0c"), bytes("f0f1f2f3f4f5f6f7f8f9"), 42,
        )
        assertEquals("3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865", hex(okm))
    }

    @Test
    fun derivationMatchesTheInteropVectors() {
        val keys = RemoteCrypto.derive(seed)
        assertEquals("2591f0e5abc098d86764f9d5ec29a6be153852292a26073bda9d5ab5ef21e54c", hex(keys.keyUp))
        assertEquals("20175b727033dc02bdc68477be04b11e548c1ba211e9eeff85b60c807eb3c3d6", hex(keys.keyDown))
        assertEquals("d6rvh58z0ganpsm0swhvvtjv7s5", keys.topicUp)
        assertEquals("d6rnys4vd47tfz605wyy5zk0vfx", keys.topicDown)
        assertEquals("jx837f4p", keys.deviceId)
        assertEquals("000G-40R4-0M30-E209-185G-R38E-1W", RemoteCrypto.encodeCode(seed))
    }

    @Test
    fun envelopeMatchesTheInteropVector() {
        val keys = RemoteCrypto.derive(seed)
        val sealed = RemoteCrypto.seal(keys.keyUp, "up", keys.deviceId, keys.topicUp, plain.toByteArray(), nonce)
        assertEquals(envelope, sealed)
        assertEquals(plain, String(RemoteCrypto.open(keys.keyUp, "up", keys.deviceId, keys.topicUp, envelope)!!))
    }

    @Test
    fun tamperingWrongDirectionTopicOrDeviceIsRejected() {
        val keys = RemoteCrypto.derive(seed)
        val body = RemoteCrypto.seal(keys.keyUp, "up", keys.deviceId, keys.topicUp, "geheim".toByteArray())
        assertNotNull(RemoteCrypto.open(keys.keyUp, "up", keys.deviceId, keys.topicUp, body))
        assertNull(RemoteCrypto.open(keys.keyDown, "up", keys.deviceId, keys.topicUp, body))
        assertNull(RemoteCrypto.open(keys.keyUp, "down", keys.deviceId, keys.topicUp, body))
        assertNull(RemoteCrypto.open(keys.keyUp, "up", "andere00", keys.topicUp, body))
        assertNull(RemoteCrypto.open(keys.keyUp, "up", keys.deviceId, keys.topicDown, body))
        for (i in 5 until body.length - 1) {
            val changed = body.substring(0, i) + (if (body[i] == 'A') 'B' else 'A') + body.substring(i + 1)
            assertNull(RemoteCrypto.open(keys.keyUp, "up", keys.deviceId, keys.topicUp, changed))
        }
        for (bad in listOf("", "d6r1.", "d6r1.!!!!", "hallo", "d6r1.AAAA", "d6r1." + "A".repeat(4000))) {
            assertNull(RemoteCrypto.open(keys.keyUp, "up", keys.deviceId, keys.topicUp, bad))
        }
    }

    @Test
    fun codeToleratesTypicalTyping() {
        assertArrayEquals(seed, RemoteCrypto.decodeCode("000G-40R4-0M30-E209-185G-R38E-1W"))
        assertArrayEquals(seed, RemoteCrypto.decodeCode(" ooog40r4om3oe2o9i85gr38elw "))
        for (bad in listOf("", "000G", "000G40R40M30E209185GR38E1WW", "U00G40R40M30E209185GR38E1W", "000G40R40M30E209185GR38E1Z")) {
            assertNull(RemoteCrypto.decodeCode(bad))
        }
    }

    @Test
    fun pairUriFromThePcIsRead() {
        val plain = PairRequest.parseUri("d6remote://pair?v=1&k=000G40R40M30E209185GR38E1W&n=mein%20pc+1")!!
        assertArrayEquals(seed, plain.seed)
        assertEquals("https://ntfy.sh", plain.server)
        assertEquals("mein pc+1", plain.pcName)
        val own = PairRequest.parseUri(
            "d6remote://pair?v=1&k=000G40R40M30E209185GR38E1W&n=pc&s=https%3A%2F%2Fntfy.example.org%3A8443",
        )!!
        assertEquals("https://ntfy.example.org:8443", own.server)
        for (bad in listOf(
            "https://example.com", "d6remote://pair?v=2&k=000G40R40M30E209185GR38E1W", "d6remote://pair?v=1&k=kurz",
            "d6remote://pair?v=1&k=000G40R40M30E209185GR38E1W&s=http%3A%2F%2Fboese.example", "d6remote://pair?v=1",
            "d6remote://pair?v=1&k=%zz",
        )) {
            assertNull(bad, PairRequest.parseUri(bad))
        }
    }

    @Test
    fun onlyHttpsServersAreAccepted() {
        assertEquals("https://ntfy.sh", PairRequest.parseServer(""))
        assertEquals("https://ntfy.example.org", PairRequest.parseServer(" https://ntfy.example.org/ "))
        for (bad in listOf("http://ntfy.sh", "ntfy.sh", "https://a:b@ntfy.sh", "https://ntfy.sh/?a=1", "https://x y")) {
            assertNull(bad, PairRequest.parseServer(bad))
        }
        assertTrue(PairRequest.fromCode("000G40R40M30E209185GR38E1W", "") != null)
        assertNull(PairRequest.fromCode("000G40R40M30E209185GR38E1W", "http://ntfy.sh"))
    }
}
