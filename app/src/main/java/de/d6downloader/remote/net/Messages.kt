package de.d6downloader.remote.net

import de.d6downloader.remote.crypto.RemoteCrypto
import de.d6downloader.remote.crypto.RemoteKeys
import org.json.JSONException
import org.json.JSONObject

/** Klartext im Umschlag, Feldnamen wie `RemoteMessage` auf dem PC. */
data class RemoteMessage(
    val t: String,
    val id: String,
    val ts: Long,
    val name: String? = null,
    val text: String? = null,
    val src: String? = null,
    val part: Int? = null,
    val parts: Int? = null,
    val grp: String? = null,
    val pc: String? = null,
    val mode: String? = null,
    val ref: String? = null,
    val state: String? = null,
    val n: Int? = null,
    val skipped: Int? = null,
    val err: String? = null,
    val ver: String? = null,
) {
    fun toBytes(): ByteArray {
        val json = JSONObject()
        json.put("t", t).put("id", id).put("ts", ts)
        // put(key, null) lässt das Feld weg
        json.put("name", name).put("text", text).put("src", src).put("part", part).put("parts", parts).put("grp", grp)
        json.put("pc", pc).put("mode", mode).put("ref", ref).put("state", state).put("n", n).put("skipped", skipped)
        json.put("err", err).put("ver", ver)
        return json.toString().toByteArray(Charsets.UTF_8)
    }

    /** Verschlüsselt für den PC. */
    fun sealUp(keys: RemoteKeys): String =
        RemoteCrypto.seal(keys.keyUp, RemoteCrypto.UP, keys.deviceId, keys.topicUp, toBytes())

    companion object {
        fun parse(bytes: ByteArray): RemoteMessage? = try {
            val json = JSONObject(String(bytes, Charsets.UTF_8))
            fun text(key: String): String? = if (json.isNull(key)) null else json.optString(key)
            fun number(key: String): Int? = if (json.isNull(key)) null else json.optInt(key)
            val t = text("t")
            val id = text("id")
            if (t.isNullOrEmpty() || id.isNullOrEmpty() || id.length > 64) null
            else RemoteMessage(
                t, id, json.optLong("ts"), text("name"), text("text"), text("src"), number("part"), number("parts"),
                text("grp"), text("pc"), text("mode"), text("ref"), text("state"), number("n"), number("skipped"),
                text("err"), text("ver"),
            )
        } catch (e: JSONException) {
            null
        }

        /** Entschlüsselt eine Nachricht vom PC; null bei allem Fremden. */
        fun openDown(keys: RemoteKeys, body: String?): RemoteMessage? =
            RemoteCrypto.open(keys.keyDown, RemoteCrypto.DOWN, keys.deviceId, keys.topicDown, body)?.let(::parse)
    }
}

/** Teilt viele Links auf höchstens fünf Nachrichten auf (je höchstens 50 Links und 2800 Byte Klartext). */
object LinkSplitter {
    const val MAX_LINKS = 50
    const val MAX_PARTS = 5

    /** null: zu viel (mehr als fünf Nachrichten nötig oder ein einzelner Link zu lang). */
    fun split(links: List<String>): List<List<String>>? {
        val result = ArrayList<List<String>>()
        var current = ArrayList<String>()
        for (link in links) {
            if (current.isNotEmpty() && (current.size >= MAX_LINKS || !fits(current + link))) {
                result.add(current)
                current = ArrayList()
            }
            if (current.isEmpty() && !fits(listOf(link))) return null
            current.add(link)
        }
        if (current.isNotEmpty()) result.add(current)
        return if (result.size <= MAX_PARTS) result else null
    }

    private fun fits(links: List<String>): Boolean {
        // Mit allen Feldern in größter Länge gemessen, damit die echte Nachricht sicher passt.
        val probe = RemoteMessage(
            "links", "A".repeat(22), 9_999_999_999_999L, text = links.joinToString("\n"), src = "clipboard",
            part = MAX_PARTS, parts = MAX_PARTS, grp = "A".repeat(22),
        )
        return probe.toBytes().size <= RemoteCrypto.MAX_PLAIN
    }
}
