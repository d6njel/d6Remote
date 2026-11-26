package de.d6downloader.remote.data

import de.d6downloader.remote.net.RemoteMessage
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

enum class Status { SENDING, WAITING, ARRIVED, QUEUED, PARTIAL, REJECTED, FAILED, EXPIRED }

data class Entry(
    val id: String,
    /** Zeit des Handys (ms). */
    val time: Long,
    val first: String,
    val count: Int,
    val status: Status,
    val detail: String = "",
    /** Die Links, nur solange sie vielleicht erneut gesendet werden müssen. */
    val text: String? = null,
    /** Zeit des Servers beim Veröffentlichen (Sekunden), 0 = unbekannt. */
    val serverTime: Long = 0,
) {
    val open: Boolean get() = status == Status.SENDING || status == Status.WAITING

    val label: String
        get() = when (status) {
            Status.SENDING -> "unterwegs"
            Status.WAITING -> "wartet auf PC"
            Status.ARRIVED -> "angekommen"
            Status.QUEUED -> "eingereiht"
            Status.PARTIAL -> "teilweise"
            Status.REJECTED, Status.FAILED -> "Fehler"
            Status.EXPIRED -> "abgelaufen"
        }
}

/** Die letzten 30 Sendungen als unveränderliche Liste, neueste zuerst. Ohne Android, damit sie testbar ist. */
object History {
    const val MAX = 30
    const val EXPIRY_MS = 12 * 60 * 60 * 1000L
    private const val SENDING_MS = 2 * 60 * 1000L

    fun shorten(link: String): String {
        val text = link.substringAfter("://")
        return if (text.length <= 60) text else text.take(40) + "…" + text.takeLast(19)
    }

    fun add(list: List<Entry>, entry: Entry): List<Entry> = (listOf(entry) + list.filter { it.id != entry.id }).take(MAX)

    fun sent(list: List<Entry>, id: String, serverTime: Long): List<Entry> = list.map {
        // Eine schnelle Quittung kann schon da sein: Dann bleibt sie.
        if (it.id == id && it.status == Status.SENDING) it.copy(status = Status.WAITING, serverTime = serverTime, detail = "")
        else if (it.id == id) it.copy(serverTime = serverTime)
        else it
    }

    fun failed(list: List<Entry>, id: String, reason: String): List<Entry> = list.map {
        if (it.id == id && it.status == Status.SENDING) it.copy(status = Status.FAILED, detail = reason) else it
    }

    /** Fehlgeschlagene Einträge, deren Links noch da sind, gehen noch einmal auf die Reise. Die erste Sendezeit bleibt. */
    fun resending(list: List<Entry>, ids: List<String>): List<Entry> = list.map {
        if (it.id in ids && it.status == Status.FAILED && it.text != null) it.copy(status = Status.SENDING, detail = "") else it
    }

    /** Eine Quittung gehört nur zu einem noch unbeantworteten Eintrag (Zuordnung über `ref`). */
    fun receipt(list: List<Entry>, message: RemoteMessage): List<Entry> = list.map {
        if (it.id != message.ref || it.status !in listOf(Status.SENDING, Status.WAITING, Status.EXPIRED, Status.FAILED)) {
            return@map it
        }
        val n = message.n ?: 0
        val skipped = message.skipped ?: 0
        val extra = if (skipped > 0) ", $skipped übersprungen" else ""
        val (status, detail) = when (message.state) {
            "pending-confirmation" -> Status.ARRIVED to "am PC im Dialog bestätigen$extra"
            "queued" -> Status.QUEUED to "$n gestartet$extra"
            "partial" -> Status.PARTIAL to "$n gestartet, Rest am PC im Dialog$extra"
            "rejected" -> Status.REJECTED to errorText(message.err)
            else -> return@map it
        }
        it.copy(status = status, detail = detail, text = null)
    }

    fun errorText(code: String?): String = when (code) {
        "no-link" -> "Der PC fand keinen Link"
        "all-duplicate" -> "Schon am PC vorhanden"
        "blocked-target" -> "Ziel im Heimnetz: nicht automatisch erlaubt"
        "too-large" -> "Zu viele Links"
        "rate-limited" -> "Zu viele Sendungen, in ein paar Minuten erneut"
        "filtered" -> "Durch die Abwähl-Regeln am PC aussortiert"
        else -> "Vom PC abgelehnt"
    }

    /** Ohne Rückmeldung nach 12 h: abgelaufen. Ein abgebrochenes Senden wird zum Fehler (erneut sendbar). */
    fun expire(list: List<Entry>, now: Long): List<Entry> = list.map {
        when {
            it.open && now - it.time >= EXPIRY_MS -> it.copy(
                status = Status.EXPIRED, text = null,
                detail = "keine Rückmeldung (PC war aus?). Am PC nachsehen",
            )
            it.status == Status.SENDING && now - it.time >= SENDING_MS -> it.copy(status = Status.FAILED, detail = "Senden abgebrochen")
            it.status == Status.FAILED && now - it.time >= EXPIRY_MS -> it.copy(text = null)
            else -> it
        }
    }

    /**
     * Ab wann (Server-Sekunden) nach Quittungen gefragt werden muss, null = nichts offen.
     *
     * Maßgeblich ist auch die erste Sendezeit: Kam die erste Sendung trotz Fehlers an, liegt ihre Quittung vor dem
     * erneuten Senden, und der PC quittiert dieselbe Kennung nicht noch einmal. Deshalb zählen auch fehlgeschlagene
     * Einträge, solange ihre Links aufbewahrt werden (12 h, siehe [expire]).
     */
    fun pollSince(list: List<Entry>): Long? = list
        .filter { it.status == Status.WAITING || it.status == Status.SENDING || (it.status == Status.FAILED && it.text != null) }
        .minOfOrNull {
            val first = it.time / 1000 - 60
            if (it.serverTime > 0) minOf(it.serverTime - 5, first) else first
        }

    fun toJson(list: List<Entry>): String {
        val array = JSONArray()
        for (e in list) {
            array.put(
                JSONObject().put("id", e.id).put("time", e.time).put("first", e.first).put("count", e.count)
                    .put("status", e.status.name).put("detail", e.detail).put("text", e.text).put("serverTime", e.serverTime),
            )
        }
        return array.toString()
    }

    fun fromJson(json: String?): List<Entry> = try {
        val array = JSONArray(json ?: "[]")
        (0 until array.length()).map {
            val o = array.getJSONObject(it)
            Entry(
                o.getString("id"), o.getLong("time"), o.optString("first"), o.optInt("count"),
                Status.valueOf(o.getString("status")), o.optString("detail"),
                if (o.isNull("text")) null else o.optString("text"), o.optLong("serverTime"),
            )
        }
    } catch (e: JSONException) {
        emptyList()
    } catch (e: IllegalArgumentException) {
        emptyList()
    }
}
