package de.d6downloader.remote

import java.net.IDN
import java.net.MalformedURLException
import java.net.URL

/** Dieselbe Regel wie `LinkParser.cs` im d6Downloader: http(s)-Links aus beliebigem Text, jeder einmal. */
object LinkExtractor {
    private val pattern = Regex("""https?://[^\s"'<>\[\]{}|\\^`]+""", RegexOption.IGNORE_CASE)

    fun extract(text: String?): List<String> {
        if (text.isNullOrEmpty()) return emptyList()
        val seen = HashSet<String>()
        val result = ArrayList<String>()
        for (match in pattern.findAll(text)) {
            val url = trimEnd(match.value)
            val key = normalize(url) ?: continue
            if (seen.add(key)) result.add(url)
        }
        return result
    }

    /** Schlüssel für Duplikate: Schema und Host klein, ohne Standardport und ohne #Anker. null = kein brauchbarer Link. */
    private fun normalize(url: String): String? {
        val parsed = try {
            URL(url)
        } catch (e: MalformedURLException) {
            return null
        }
        if (parsed.host.isEmpty() || parsed.port > 65535) return null
        val host = try {
            IDN.toASCII(parsed.host, IDN.ALLOW_UNASSIGNED)
        } catch (e: IllegalArgumentException) {
            parsed.host
        }.lowercase()
        val port = if (parsed.port == -1 || parsed.port == parsed.defaultPort) "" else ":${parsed.port}"
        val path = parsed.file.ifEmpty { "/" }.let { if (it.startsWith("?")) "/$it" else it }
        return parsed.protocol.lowercase() + "://" + host + port + path
    }

    /** Schließende Klammern nur abschneiden, wenn sie im Link nicht geöffnet wurden (Wikipedia-Links). */
    private fun trimEnd(url: String): String {
        var text = url
        while (text.isNotEmpty()) {
            val c = text.last()
            text = when {
                c in ".,;:!?'\"" -> text.dropLast(1)
                c == ')' && text.count { it == '(' } < text.count { it == ')' } -> text.dropLast(1)
                else -> break
            }
        }
        return text
    }
}
