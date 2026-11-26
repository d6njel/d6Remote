package de.d6downloader.remote

import de.d6downloader.remote.crypto.RemoteCrypto
import de.d6downloader.remote.data.Entry
import de.d6downloader.remote.data.History
import de.d6downloader.remote.data.Status
import de.d6downloader.remote.net.HttpError
import de.d6downloader.remote.net.LinkSplitter
import de.d6downloader.remote.net.NtfyClient
import de.d6downloader.remote.net.RemoteMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class LinkExtractorTest {
    // Fälle wie in den LinkParser-Tests des d6Downloader.
    @Test
    fun extractsTrimsAndDeduplicates() {
        val text = """Hier: https://example.com/a.zip, (https://example.com/b.zip) und
            <a href="http://example.com/c.zip">x</a> HTTPS://EXAMPLE.COM:443/a.zip#teil ftp://x/y
            https://de.wikipedia.org/wiki/Baum_(Datenstruktur)."""
        assertEquals(
            listOf(
                "https://example.com/a.zip", "https://example.com/b.zip", "http://example.com/c.zip",
                "https://de.wikipedia.org/wiki/Baum_(Datenstruktur)",
            ),
            LinkExtractor.extract(text),
        )
    }

    @Test
    fun differentQueriesAndPortsStayAndNonsenseIsDropped() {
        assertEquals(3, LinkExtractor.extract("http://e.de/a?x=1 http://e.de/a?x=2 http://e.de:81/a?x=1").size)
        assertEquals(1, LinkExtractor.extract("http://e.de http://E.DE/").size)
        assertEquals(listOf("http://mein_host.example/x"), LinkExtractor.extract("http://mein_host.example/x"))
        assertTrue(LinkExtractor.extract("http:// https://, nix").isEmpty())
        assertTrue(LinkExtractor.extract(null).isEmpty())
    }
}

class SplitterTest {
    @Test
    fun splitsByCountAndSizeAndRefusesTooMuch() {
        val short = List(120) { "http://e.de/$it" }
        assertEquals(listOf(50, 50, 20), LinkSplitter.split(short)!!.map { it.size })

        val long = List(20) { "https://example.com/$it/" + "x".repeat(400) }
        val parts = LinkSplitter.split(long)!!
        assertTrue(parts.size > 1)
        assertEquals(long, parts.flatten())
        val keys = RemoteCrypto.derive(ByteArray(16))
        for ((i, part) in parts.withIndex()) {
            val message = RemoteMessage(
                "links", RemoteCrypto.newId(), System.currentTimeMillis(), text = part.joinToString("\n"), src = "clipboard",
                part = i + 1, parts = parts.size, grp = RemoteCrypto.newId(),
            )
            assertTrue(message.toBytes().size <= RemoteCrypto.MAX_PLAIN)
            assertTrue(message.sealUp(keys).length <= RemoteCrypto.MAX_ENVELOPE)
        }

        assertNull(LinkSplitter.split(List(251) { "http://e.de/$it" }))
        assertNull(LinkSplitter.split(listOf("http://e.de/" + "x".repeat(3000))))
    }

    @Test
    fun messagesRoundTripAndForeignOnesAreDropped() {
        val message = RemoteMessage("receipt", "id1", 5, ref = "r", state = "queued", n = 2, skipped = 1)
        assertEquals(message, RemoteMessage.parse(message.toBytes()))
        assertNull(RemoteMessage.parse("nix".toByteArray()))
        assertNull(RemoteMessage.parse("{\"t\":\"x\"}".toByteArray()))
        val keys = RemoteCrypto.derive(ByteArray(16))
        // eine Nachricht in Senderichtung gilt nicht als Antwort des PCs (keine Spiegelung)
        assertNull(RemoteMessage.openDown(keys, message.sealUp(keys)))
        val down = RemoteCrypto.seal(keys.keyDown, "down", keys.deviceId, keys.topicDown, message.toBytes())
        assertEquals(message, RemoteMessage.openDown(keys, down))
    }
}

class HistoryTest {
    private fun entry(id: String, time: Long = 1000, status: Status = Status.SENDING) =
        Entry(id, time, "e.de/x", 1, status, text = "http://e.de/x")

    private fun receipt(ref: String, state: String, err: String? = null, n: Int = 1, skipped: Int? = null) =
        RemoteMessage("receipt", "q", 1, ref = ref, state = state, err = err, n = n, skipped = skipped)

    @Test
    fun statusChangesFollowSendingAndReceipts() {
        var list = History.add(emptyList(), entry("a"))
        list = History.sent(list, "a", 500)
        assertEquals(Status.WAITING, list[0].status)
        // die erste Sendezeit des Handys (1 s) minus 60 s liegt vor der Serverzeit
        assertEquals(-59L, History.pollSince(list))
        assertEquals(495L, History.pollSince(listOf(list[0].copy(time = 1_000_000))))

        assertEquals(list, History.receipt(list, receipt("fremd", "queued")))
        list = History.receipt(list, receipt("a", "pending-confirmation"))
        assertEquals(Status.ARRIVED, list[0].status)
        assertNull(list[0].text)
        assertNull(History.pollSince(list))
        // eine zweite Quittung ändert nichts mehr
        assertEquals(list, History.receipt(list, receipt("a", "rejected", "no-link")))

        for ((state, expected) in listOf("queued" to Status.QUEUED, "partial" to Status.PARTIAL, "rejected" to Status.REJECTED)) {
            assertEquals(expected, History.receipt(listOf(entry("b")), receipt("b", state, "all-duplicate"))[0].status)
        }
        assertTrue(History.receipt(listOf(entry("b")), receipt("b", "queued", n = 2, skipped = 1))[0].detail.contains("1 übersprungen"))
    }

    @Test
    fun aFastReceiptIsNotOverwrittenBySent() {
        val list = History.receipt(listOf(entry("a")), receipt("a", "queued"))
        assertEquals(Status.QUEUED, History.sent(list, "a", 5)[0].status)
        assertEquals(Status.QUEUED, History.failed(list, "a", "x")[0].status)
    }

    @Test
    fun entriesExpireAfterTwelveHours() {
        val waiting = entry("a", status = Status.WAITING)
        assertEquals(Status.WAITING, History.expire(listOf(waiting), 1000 + History.EXPIRY_MS - 1)[0].status)
        val expired = History.expire(listOf(waiting), 1000 + History.EXPIRY_MS)
        assertEquals(Status.EXPIRED, expired[0].status)
        assertNull(expired[0].text)
        // eine späte Quittung zählt trotzdem
        assertEquals(Status.QUEUED, History.receipt(expired, receipt("a", "queued"))[0].status)
        assertEquals(Status.FAILED, History.expire(listOf(entry("b")), 1000 + 3 * 60_000)[0].status)
    }

    // Die erste Sendung kam an, das Handy sah aber einen Fehler: Der PC quittiert die erneute Sendung nicht mehr,
    // also muss die erste Quittung noch gefunden werden.
    @Test
    fun resendingAfterAFalseFailureStillFindsTheFirstReceipt() {
        val start = 1_000_000_000L
        val firstReceipt = start / 1000 + 5
        val timedOut = History.failed(listOf(entry("a", start)), "a", "Zeitüberschreitung")
        val killed = History.expire(listOf(entry("a", start)), start + 3 * 60_000)
        for (failed in listOf(timedOut, killed)) {
            // schon vor dem erneuten Senden wird danach gefragt
            assertTrue(History.pollSince(failed)!! <= firstReceipt)

            var list = History.resending(failed, listOf("a"))
            assertEquals(Status.SENDING, list[0].status)
            assertEquals(start, list[0].time)
            list = History.sent(list, "a", start / 1000 + 600)
            assertEquals(Status.WAITING, list[0].status)
            assertTrue(History.pollSince(list)!! <= firstReceipt)
            assertEquals(Status.QUEUED, History.receipt(list, receipt("a", "queued"))[0].status)
        }
        // nach 12 h sind die Links weg: nichts mehr abzufragen und nichts erneut zu senden
        val old = History.expire(timedOut, start + History.EXPIRY_MS)
        assertNull(History.pollSince(old))
        assertEquals(old, History.resending(old, listOf("a")))
    }

    @Test
    fun keepsThirtyEntriesAndSurvivesStorage() {
        var list = emptyList<Entry>()
        repeat(40) { list = History.add(list, entry("id$it")) }
        assertEquals(30, list.size)
        assertEquals("id39", list[0].id)
        assertEquals(list, History.fromJson(History.toJson(list)))
        assertTrue(History.fromJson("kaputt").isEmpty())
        assertTrue(History.shorten("https://example.com/" + "a".repeat(200)).length <= 60)
    }
}

class NtfyClientTest {
    @Test
    fun parsesStreamLines() {
        assertEquals("open", NtfyClient.parseLine("""{"id":"a","time":1,"event":"open","topic":"t"}""")!!.kind)
        assertEquals("keepalive", NtfyClient.parseLine("""{"id":"a","time":1,"event":"keepalive"}""")!!.kind)
        val message = NtfyClient.parseLine("""{"id":"b","time":7,"event":"message","topic":"t","message":"d6r1.x"}""")!!
        assertEquals("d6r1.x", message.body)
        assertEquals(7L, message.time)
        for (bad in listOf("", "nix", "{}", """{"event":"message"}""", """{"event":"poll_request"}""")) {
            assertNull(NtfyClient.parseLine(bad))
        }
    }

    @Test
    fun readsBoundedLines() {
        val input = ("a\n" + "x".repeat(40_000) + "\nb").byteInputStream()
        assertEquals("a", NtfyClient.readLine(input))
        assertEquals("", NtfyClient.readLine(input))
        assertEquals("b", NtfyClient.readLine(input))
        assertNull(NtfyClient.readLine(input))
    }

    @Test
    fun mapsErrors() {
        assertEquals("ntfy-Limit, später erneut", NtfyClient.errorText(HttpError(429)))
        assertTrue(NtfyClient.errorText(HttpError(413)).startsWith("Zu groß"))
        assertEquals("Fehler 500", NtfyClient.errorText(HttpError(500)))
        assertTrue(NtfyClient.errorText(IOException()).startsWith("Kein Internet"))
    }
}
