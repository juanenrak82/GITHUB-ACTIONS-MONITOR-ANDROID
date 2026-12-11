// TOOLS-GITHUB-ACTIONS-MONITOR-ANDROID - pairing with the monitor by a one-use code instead of typing the long access token.
// Copyright (C) 2026 JuanenRac (Electro Hobby 3D). GPL-3.0-or-later.
//
// The monitor (network mode, `pairing.enabled`) shows a QR code and a code of a few letters on its own computer. The code works once and for a few minutes; the app spends it and the monitor
// answers with a token that belongs to this phone alone and can be taken away alone, so the access token of the monitor never has to be typed. What is typed or pasted can be the code,
// the link of the pairing page (https://host:port/pair?c=CODE) or the link that page offers to open the app (ghamon://pair?u=ADDRESS&c=CODE).
package es.electrohobby3d.ghamonitor.core

import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import org.json.JSONObject

/** What the person gave to pair: [address] is "" when the text carried none (the code was typed alone); the address is not checked here, [MonitorUrl] does it. */
data class PairRequest(val address: String, val code: String)

/** What a pairing gave back: the token of this phone (to be kept sealed) and the name the monitor lists it under. */
data class PairResult(val token: String, val deviceName: String)

object PairCode {
    /** The code in capitals without spaces or dashes ("abcd-efgh-jklm" is "ABCDEFGHJKLM"), or null when it is not a code of the alphabet and the length of the monitor. */
    fun normalize(text: String, config: PairConfig): String? {
        val code = text.uppercase().filter { it.isLetterOrDigit() }
        return code.takeIf { it.length == config.codeLength && it.all { c -> c in config.alphabet } }
    }

    /** The code written for reading aloud and typing: groups of four. */
    fun grouped(code: String): String = code.chunked(4).joinToString("-")

    /** Reads what the person typed or pasted; null when it is none of the three forms. */
    fun parse(input: String, config: PairConfig): PairRequest? {
        val text = input.trim()
        if (text.isEmpty() || text.length > 600) return null
        if (!text.contains("://")) return normalize(text, config)?.let { PairRequest("", it) }
        val uri = try {
            URI(text)
        } catch (e: URISyntaxException) {
            return null
        }
        val query = queryOf(uri.rawQuery)
        val scheme = uri.scheme?.lowercase()
        if (scheme == "ghamon") {
            if (uri.host?.lowercase() != "pair") return null
            val code = normalize(query["c"].orEmpty(), config) ?: return null
            return PairRequest(query["u"].orEmpty().take(300), code)
        }
        if (scheme != "https" && scheme != "http") return null
        val host = uri.host ?: return null
        val path = (uri.rawPath ?: "").trimEnd('/')
        if (!path.endsWith("/pair")) return null
        val code = normalize(query["c"].orEmpty(), config) ?: return null
        val port = if (uri.port == -1) "" else ":${uri.port}"
        return PairRequest("$scheme://$host$port${path.removeSuffix("/pair")}", code)
    }

    private fun queryOf(raw: String?): Map<String, String> {
        if (raw.isNullOrEmpty()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (part in raw.split("&")) {
            val name = part.substringBefore("=")
            if (name.isEmpty() || name in out) continue
            out[name] = try {
                URLDecoder.decode(part.substringAfter("=", ""), "UTF-8")
            } catch (e: IllegalArgumentException) {
                ""
            }
        }
        return out
    }
}

/** The answer of the monitor to a spent code: {"ok": true, "device": {"name": ...}, "token": "dev_..."}. A token that is not of the family the monitor makes is not accepted. */
fun parsePairResult(o: JSONObject): PairResult {
    val token = o.text("token")
    if (!o.optBoolean("ok", false) || !token.startsWith("dev_") || token.length !in 12..120 || token.any { it.isWhitespace() }) throw org.json.JSONException("not a pairing answer")
    val device = o.optJSONObject("device")
    return PairResult(token, device?.text("name").orEmpty().take(40))
}
