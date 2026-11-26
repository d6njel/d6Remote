package de.d6downloader.remote.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

class RelayEvent(val kind: String, val id: String?, val time: Long, val body: String?)

class HttpError(val code: Int) : IOException("HTTP $code")

/** Antwort auf eine Veröffentlichung: Kennung und Zeit des Servers (Sekunden), 0 = unbekannt. */
class Published(val id: String?, val time: Long)

/** ntfy ohne Konto. Weiterleitungen werden nicht verfolgt, Zeilen sind in der Länge begrenzt. */
object NtfyClient {
    private const val MAX_LINE = 32 * 1024

    /** Eine JSON-Zeile des Stroms; null bei Unbekanntem und Unlesbarem. */
    fun parseLine(line: String): RelayEvent? = try {
        val json = JSONObject(line)
        val kind = json.optString("event")
        val body = if (json.isNull("message")) null else json.optString("message")
        val id = if (json.isNull("id")) null else json.optString("id")
        when {
            kind == "open" || kind == "keepalive" -> RelayEvent(kind, id, json.optLong("time"), null)
            kind == "message" && body != null -> RelayEvent(kind, id, json.optLong("time"), body)
            else -> null
        }
    } catch (e: JSONException) {
        null
    }

    private fun connect(url: String, readTimeout: Int): HttpURLConnection {
        require(url.startsWith("https://"))
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = readTimeout
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("User-Agent", "d6remote/0.1")
        return connection
    }

    suspend fun publish(server: String, topic: String, body: String): Published = withContext(Dispatchers.IO) {
        val connection = connect("$server/$topic", 15_000)
        try {
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "text/plain; charset=utf-8")
            connection.setRequestProperty("X-Firebase", "no")
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            if (connection.responseCode != 200) throw HttpError(connection.responseCode)
            val answer = connection.inputStream.use { readLine(it) }
            try {
                val json = JSONObject(answer.orEmpty())
                Published(json.optString("id").ifEmpty { null }, json.optLong("time"))
            } catch (e: JSONException) {
                Published(null, 0)
            }
        } finally {
            connection.disconnect()
        }
    }

    /** Einmal den Zwischenspeicher abholen. */
    suspend fun poll(server: String, topic: String, since: Long): List<RelayEvent> = withContext(Dispatchers.IO) {
        val connection = connect("$server/$topic/json?poll=1&since=$since", 15_000)
        try {
            if (connection.responseCode != 200) throw HttpError(connection.responseCode)
            val result = ArrayList<RelayEvent>()
            connection.inputStream.use { input ->
                while (result.size < 1000) {
                    val line = readLine(input) ?: break
                    parseLine(line)?.takeIf { it.kind == "message" }?.let(result::add)
                }
            }
            result
        } finally {
            connection.disconnect()
        }
    }

    /** Hört höchstens [timeoutMs] zu, bis [onMessage] true liefert. Rückgabe: ob es dazu kam. */
    suspend fun listen(
        server: String, topic: String, since: Long, timeoutMs: Long, onMessage: (RelayEvent) -> Boolean,
    ): Boolean = withContext(Dispatchers.IO) {
        val connection = connect("$server/$topic/json?since=$since", timeoutMs.toInt())
        // Blockierendes Lesen endet nur, wenn die Verbindung getrennt wird: bei Zeitablauf und bei Abbruch (dann wird auch
        // dieser Wächter abgebrochen).
        val timer = launch {
            try {
                delay(timeoutMs)
            } finally {
                connection.disconnect()
            }
        }
        try {
            if (connection.responseCode != 200) throw HttpError(connection.responseCode)
            connection.inputStream.use { input ->
                while (true) {
                    val line = readLine(input) ?: break
                    val event = parseLine(line) ?: continue
                    if (event.kind == "message" && onMessage(event)) return@withContext true
                }
            }
            false
        } catch (e: HttpError) {
            throw e
        } catch (e: IOException) {
            ensureActive()
            if (timer.isCompleted) false else throw e
        } finally {
            timer.cancel()
        }
    }

    /** Eine Zeile ohne Zeilenende; überlange werden zu "". null am Ende. */
    fun readLine(input: InputStream): String? {
        val line = ByteArrayOutputStream()
        var tooLong = false
        while (true) {
            val b = input.read()
            if (b == -1) {
                return if (line.size() == 0 && !tooLong) null else if (tooLong) "" else line.toString("UTF-8")
            }
            if (b == '\n'.code) return if (tooLong) "" else line.toString("UTF-8")
            if (line.size() < MAX_LINE) line.write(b) else tooLong = true
        }
    }

    /** Was beim Senden schiefging, für die Anzeige. */
    fun errorText(error: Throwable): String = when {
        error is HttpError && error.code == 429 -> "ntfy-Limit, später erneut"
        error is HttpError && error.code == 413 -> "Zu groß: Bitte weniger Links auf einmal senden"
        error is HttpError -> "Fehler ${error.code}"
        error is java.net.UnknownHostException || error is java.net.ConnectException
            || error is java.net.NoRouteToHostException -> "Kein Internet oder Server nicht erreichbar"
        error is java.net.SocketTimeoutException -> "Zeitüberschreitung, später erneut"
        error is javax.net.ssl.SSLException -> "Sichere Verbindung fehlgeschlagen"
        error is IOException -> "Kein Internet oder Server nicht erreichbar"
        else -> "Fehler: ${error.javaClass.simpleName}"
    }
}
