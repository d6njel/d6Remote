package de.d6downloader.remote.data

import android.content.Context
import android.net.ConnectivityManager
import android.os.Build
import de.d6downloader.remote.crypto.PairRequest
import de.d6downloader.remote.crypto.RemoteCrypto
import de.d6downloader.remote.net.LinkSplitter
import de.d6downloader.remote.net.NtfyClient
import de.d6downloader.remote.net.RelayEvent
import de.d6downloader.remote.net.RemoteMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Der Zustand der App und alles, was mit dem PC spricht. Kein Dienst im Hintergrund, kein Dauer-Abo. */
class Remote private constructor(private val context: Context) {
    /** Überlebt das Schließen des Teilen-Dialogs: Ein begonnenes Senden läuft zu Ende. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val store = PairingStore(context)
    private val prefs = context.getSharedPreferences("history", Context.MODE_PRIVATE)
    private val _pairing = MutableStateFlow(store.load())
    private val _history = MutableStateFlow(History.expire(History.fromJson(prefs.getString("entries", null)), now()))

    val pairing: StateFlow<Pairing?> = _pairing.asStateFlow()
    val history: StateFlow<List<Entry>> = _history.asStateFlow()

    private fun now() = System.currentTimeMillis()

    @Synchronized
    private fun update(change: (List<Entry>) -> List<Entry>) {
        val next = change(_history.value)
        _history.value = next
        prefs.edit().putString("entries", History.toJson(next)).apply()
    }

    fun clearHistory() = update { emptyList() }

    private fun online(): Boolean =
        context.getSystemService(ConnectivityManager::class.java)?.activeNetwork != null

    private fun errorText(e: Exception) = if (!online()) "Kein Internet" else NtfyClient.errorText(e)

    /** Sendet die Links. Rückgabe: Kennungen der Einträge oder null, wenn es zu viele sind oder nicht gekoppelt ist. */
    suspend fun send(links: List<String>, source: String): List<String>? {
        val pairing = _pairing.value ?: return null
        val parts = LinkSplitter.split(links) ?: return null
        val group = if (parts.size > 1) RemoteCrypto.newId() else null
        val entries = parts.map {
            Entry(RemoteCrypto.newId(), now(), History.shorten(it.first()), it.size, Status.SENDING, text = it.joinToString("\n"))
        }
        for (entry in entries.reversed()) update { History.add(it, entry) }
        return scope.async {
            entries.forEachIndexed { i, entry ->
                publish(pairing, entry, source, group, if (group != null) i + 1 else null, if (group != null) parts.size else null)
            }
            entries.map { it.id }
        }.await()
    }

    /** Erneut senden mit derselben Kennung: Kam die erste Sendung doch an, verwirft der PC die zweite. */
    suspend fun resend(ids: List<String>) {
        val pairing = _pairing.value ?: return
        val entries = _history.value.filter { it.id in ids && it.status == Status.FAILED && it.text != null }
        if (entries.isEmpty()) return
        update { History.resending(it, ids) }
        scope.async { for (entry in entries) publish(pairing, entry, "manual", null, null, null) }.await()
        await(entries.map { it.id })
    }

    private suspend fun publish(pairing: Pairing, entry: Entry, source: String, group: String?, part: Int?, parts: Int?) {
        try {
            val keys = RemoteCrypto.derive(pairing.seed)
            val message = RemoteMessage(
                "links", entry.id, now(), text = entry.text, src = source, part = part, parts = parts, grp = group,
            )
            val published = NtfyClient.publish(pairing.server, keys.topicUp, message.sealUp(keys))
            update { History.sent(it, entry.id, published.time) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            update { History.failed(it, entry.id, errorText(e)) }
        }
    }

    /** Nach dem Senden höchstens 60 s auf die Quittungen warten, solange die Oberfläche sichtbar ist. */
    suspend fun await(ids: List<String>) {
        val pairing = _pairing.value ?: return
        fun pending() = _history.value.filter { it.id in ids && it.status == Status.WAITING }
        val since = History.pollSince(pending()) ?: return
        try {
            val keys = RemoteCrypto.derive(pairing.seed)
            NtfyClient.listen(pairing.server, keys.topicDown, since, 60_000) {
                handle(pairing, it)
                pending().isEmpty()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Der Eintrag bleibt „wartet auf PC“, die nächste Abfrage holt die Quittung.
        }
    }

    /** Beim Öffnen und beim Ziehen: einmal nachsehen, nur wenn etwas offen ist. Rückgabe: Fehlertext oder null. */
    suspend fun poll(): String? {
        update { History.expire(it, now()) }
        val pairing = _pairing.value ?: return null
        val since = History.pollSince(_history.value) ?: return null
        return try {
            val keys = RemoteCrypto.derive(pairing.seed)
            for (event in NtfyClient.poll(pairing.server, keys.topicDown, since)) handle(pairing, event)
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorText(e)
        }
    }

    private fun handle(used: Pairing, event: RelayEvent) {
        if (_pairing.value !== used) return
        val message = RemoteMessage.openDown(RemoteCrypto.derive(used.seed), event.body) ?: return
        if (!isNew(message)) return
        when (message.t) {
            "receipt" -> update { History.receipt(it, message) }
            "bye" -> forget() // der PC hat dieses Handy entfernt
        }
    }

    /** Gesehene Kennungen der letzten 13 h. */
    @Synchronized
    private fun isNew(message: RemoteMessage): Boolean {
        val oldest = now() - 13 * 60 * 60 * 1000L
        val seen = prefs.getString("seen", "").orEmpty().split('\n')
            .filter { (it.substringAfter(' ', "").toLongOrNull() ?: 0) >= oldest }
        if (seen.any { it.substringBefore(' ') == message.id }) return false
        prefs.edit().putString("seen", (seen + "${message.id} ${now()}").takeLast(200).joinToString("\n")).apply()
        return true
    }

    /** Sendet `hello` und wartet bis zu 60 s auf `hello-ack`. Rückgabe: Fehlertext oder null. */
    suspend fun pair(request: PairRequest): String? = scope.async {
        try {
            val keys = RemoteCrypto.derive(request.seed)
            val name = Build.MODEL.orEmpty().take(40).ifEmpty { "Handy" }
            val hello = RemoteMessage("hello", RemoteCrypto.newId(), now(), name = name)
            val published = NtfyClient.publish(request.server, keys.topicUp, hello.sealUp(keys))
            val since = if (published.time > 0) published.time - 5 else now() / 1000 - 60
            var pc: String? = null
            NtfyClient.listen(request.server, keys.topicDown, since, 60_000) {
                val answer = RemoteMessage.openDown(keys, it.body)
                if (answer?.t == "hello-ack") pc = answer.pc?.take(40) ?: request.pcName ?: "PC"
                pc != null
            }
            val found = pc ?: return@async "Keine Antwort vom PC. Läuft d6Downloader und ist der Code noch gültig?"
            val pairing = Pairing(request.seed, request.server, found)
            store.save(pairing)
            _pairing.value = pairing
            update { emptyList() }
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorText(e)
        }
    }.await()

    /** „Verbindung testen“: ping, bis zu 20 s auf pong warten. */
    suspend fun ping(): String {
        val pairing = _pairing.value ?: return "Nicht gekoppelt"
        return try {
            val keys = RemoteCrypto.derive(pairing.seed)
            val ping = RemoteMessage("ping", RemoteCrypto.newId(), now())
            val published = NtfyClient.publish(pairing.server, keys.topicUp, ping.sealUp(keys))
            val since = if (published.time > 0) published.time - 5 else now() / 1000 - 60
            var answer: RemoteMessage? = null
            NtfyClient.listen(pairing.server, keys.topicDown, since, 20_000) {
                val message = RemoteMessage.openDown(keys, it.body)
                if (message?.t == "pong" && message.ref == ping.id) answer = message
                answer != null
            }
            val pong = answer ?: return "Keine Antwort. Ist der PC wach und läuft d6Downloader?"
            val mode = if (pong.mode == "auto") "startet sofort" else "fragt im Dialog"
            "Verbunden mit ${pong.pc ?: pairing.pcName} (d6Downloader ${pong.ver.orEmpty()}, $mode)"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorText(e)
        }
    }

    /** Entkoppeln: dem PC Bescheid geben (ohne Gewähr), den Seed lokal löschen. */
    suspend fun unpair() {
        val pairing = _pairing.value ?: return
        forget()
        scope.async {
            try {
                val keys = RemoteCrypto.derive(pairing.seed)
                val bye = RemoteMessage("bye", RemoteCrypto.newId(), now())
                NtfyClient.publish(pairing.server, keys.topicUp, bye.sealUp(keys))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Der PC behält den Eintrag, dort lässt er sich entfernen.
            }
        }.await()
    }

    private fun forget() {
        store.clear()
        _pairing.value = null
        update { list -> list.map { if (it.open) it.copy(status = Status.EXPIRED, detail = "entkoppelt", text = null) else it.copy(text = null) } }
    }

    companion object {
        @Volatile
        private var instance: Remote? = null

        fun get(context: Context): Remote = instance ?: synchronized(this) {
            instance ?: Remote(context.applicationContext).also { instance = it }
        }
    }
}
