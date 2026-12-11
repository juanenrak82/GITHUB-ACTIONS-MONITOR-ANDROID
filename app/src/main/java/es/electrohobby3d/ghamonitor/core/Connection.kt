// TOOLS-GITHUB-ACTIONS-MONITOR-ANDROID - several ways to reach the monitor: the home address and the remote servers (private network, tunnel, open port), and the choice between them.
// Copyright (C) 2026 JuanenRac (Electro Hobby 3D). GPL-3.0-or-later.
//
// Nothing remote is used until the person turns the remote access on. Every remote server has its own address, its own sealed token and, if wanted, a certificate pin and one extra
// header (for the service token of a tunnel); the secrets are sealed with the same box as the home token and are sent only to the server they were typed for.
package es.electrohobby3d.ghamonitor.core

import java.util.concurrent.ConcurrentHashMap
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** The three kinds of remote connection, in the order the app tries them: the private network is the safest, the open port the last resort. */
enum class ProfileKind(val code: String) {
    VPN("vpn"),
    TUNNEL("tunnel"),
    PORT("port");

    companion object {
        fun parse(code: String?): ProfileKind? = values().firstOrNull { it.code == code }
    }
}

/** What is kept in clear about a remote server; its token and its extra header value are sealed apart. */
data class RemoteProfile(val id: String, val name: String, val kind: ProfileKind, val baseUrl: String, val pin: String = "", val headerName: String = "", val headerName2: String = "")

/** A place the monitor can be reached at, with everything needed to ask it. [id] is "home" or the id of a profile; [kindRank] orders the remote ones. */
data class Endpoint(
    val id: String,
    val name: String,
    val baseUrl: String,
    val token: String,
    val pins: List<ByteArray> = emptyList(),
    val extraHeaders: Map<String, String> = emptyMap(),
    val remote: Boolean = false,
    val kindRank: Int = 0,
)

/** What can be wrong with a remote server the person typed. */
enum class ProfileProblem { NAME_EMPTY, TOKEN_EMPTY, PIN_INVALID, HEADER_INVALID, LIMIT_REACHED }

class ProfileRepository(
    private val store: KeyValueStore,
    private val box: SecretBox,
    private val maxProfiles: Int = 8,
    private val newId: () -> String = { java.util.UUID.randomUUID().toString().replace("-", "").take(10) },
) {
    fun list(): List<RemoteProfile> {
        val text = store.get(KEY_LIST) ?: return emptyList()
        return try {
            val array = JSONArray(text)
            (0 until array.length()).mapNotNull { index ->
                val o = array.optJSONObject(index) ?: return@mapNotNull null
                val kind = ProfileKind.parse(o.optString("kind")) ?: return@mapNotNull null
                val id = o.optString("id")
                if (!ID.matches(id)) return@mapNotNull null
                RemoteProfile(id, o.optString("name"), kind, o.optString("url"), o.optString("pin"), o.optString("header"), o.optString("header2"))
            }
        } catch (e: JSONException) {
            emptyList()
        }
    }

    fun hasToken(id: String): Boolean = open(KEY_TOKEN + id).isNotEmpty()

    /** The profile with its secrets opened, as the endpoint the client talks to; null when it has no token (a profile without one is never used). */
    fun endpoint(profile: RemoteProfile): Endpoint? {
        val token = open(KEY_TOKEN + profile.id)
        if (token.isEmpty()) return null
        val pins = if (profile.pin.isEmpty()) emptyList() else listOfNotNull(CertPin.parse(profile.pin))
        val headers = LinkedHashMap<String, String>()
        val first = if (profile.headerName.isEmpty()) "" else open(KEY_HEADER + profile.id)
        if (first.isNotEmpty()) headers[profile.headerName] = first
        val second = if (profile.headerName2.isEmpty()) "" else open(KEY_HEADER2 + profile.id)
        if (second.isNotEmpty()) headers[profile.headerName2] = second
        return Endpoint(profile.id, profile.name, profile.baseUrl, token, pins, headers, remote = true, kindRank = profile.kind.ordinal)
    }

    /**
     * Keeps a remote server. [address] was already checked by [MonitorUrl.checkRemote]. A blank [token] keeps the stored one, but only while the address is the same: with another
     * address the old token and header value are dropped, so they never go to a host they were not typed for. [id] blank makes a new server.
     */
    fun save(
        id: String, name: String, kind: ProfileKind, address: String, token: String, pin: String, headerName: String, headerValue: String,
        headerName2: String = "", headerValue2: String = "",
    ): ProfileProblem? {
        val current = list()
        val existing = current.firstOrNull { it.id == id }
        if (existing == null && current.size >= maxProfiles) return ProfileProblem.LIMIT_REACHED
        val cleanName = name.trim().take(40)
        if (cleanName.isEmpty()) return ProfileProblem.NAME_EMPTY
        val cleanPin = pin.trim()
        val parsedPin = if (cleanPin.isEmpty()) null else CertPin.parse(cleanPin)
        if (cleanPin.isNotEmpty() && parsedPin == null) return ProfileProblem.PIN_INVALID
        val cleanHeader = headerName.trim()
        if (cleanHeader.isNotEmpty() && !headerAllowed(cleanHeader)) return ProfileProblem.HEADER_INVALID
        val cleanHeader2 = headerName2.trim()
        if (cleanHeader2.isNotEmpty() && (!headerAllowed(cleanHeader2) || cleanHeader2.equals(cleanHeader, ignoreCase = true))) return ProfileProblem.HEADER_INVALID
        val sameAddress = existing != null && existing.baseUrl == address
        val keepsToken = existing != null && sameAddress && hasToken(existing.id)
        if (token.isBlank() && !keepsToken) return ProfileProblem.TOKEN_EMPTY
        val finalId = existing?.id ?: newId().filter { it.isLetterOrDigit() }.lowercase().take(16).ifEmpty { "x" + current.size }
        if (!sameAddress) {
            store.remove(KEY_TOKEN + finalId)
            store.remove(KEY_HEADER + finalId)
            store.remove(KEY_HEADER2 + finalId)
        }
        if (token.isNotBlank()) store.put(KEY_TOKEN + finalId, box.seal(token.trim()))
        if (cleanHeader.isEmpty()) store.remove(KEY_HEADER + finalId) else if (headerValue.isNotBlank()) store.put(KEY_HEADER + finalId, box.seal(headerValue.trim()))
        if (cleanHeader2.isEmpty()) store.remove(KEY_HEADER2 + finalId) else if (headerValue2.isNotBlank()) store.put(KEY_HEADER2 + finalId, box.seal(headerValue2.trim()))
        val profile = RemoteProfile(finalId, cleanName, kind, address, if (parsedPin == null) "" else CertPin.toText(parsedPin), cleanHeader, cleanHeader2)
        write(current.filter { it.id != finalId } + profile)
        return null
    }

    fun delete(id: String) {
        store.remove(KEY_TOKEN + id)
        store.remove(KEY_HEADER + id)
        store.remove(KEY_HEADER2 + id)
        write(list().filter { it.id != id })
    }

    private fun write(profiles: List<RemoteProfile>) {
        val array = JSONArray()
        for (p in profiles) array.put(JSONObject().put("id", p.id).put("name", p.name).put("kind", p.kind.code).put("url", p.baseUrl).put("pin", p.pin).put("header", p.headerName).put("header2", p.headerName2))
        store.put(KEY_LIST, array.toString())
    }

    private fun open(key: String): String {
        val sealed = store.get(key) ?: return ""
        return box.open(sealed) ?: run { store.remove(key); "" }
    }

    companion object {
        const val KEY_LIST = "remote_profiles"
        const val KEY_TOKEN = "remote_token_sealed_"
        const val KEY_HEADER = "remote_header_sealed_"
        const val KEY_HEADER2 = "remote_header2_sealed_"
        private val ID = Regex("^[a-z0-9]{1,16}\$")
        private val HEADER = Regex("^[A-Za-z0-9-]{1,60}\$")
        private val FORBIDDEN_HEADERS = setOf("authorization", "x-monitor-access", "host", "cookie", "content-length", "content-type", "accept", "transfer-encoding", "connection")

        /** A header the app does not already set and that cannot carry the session or change how the request is framed. */
        fun headerAllowed(name: String): Boolean = HEADER.matches(name) && name.lowercase() !in FORBIDDEN_HEADERS
    }
}

object ConnectionPlan {
    const val HOME = "home"
    const val AUTO = "auto"

    /**
     * The endpoints to try, in order. With the remote access off only the home one exists. "auto" tries home first and then the remote servers (private network, tunnel, open port);
     * the id of a server, or "home", asks for that one only.
     */
    fun build(home: Endpoint?, remoteOn: Boolean, remotes: List<Endpoint>, choice: String): List<Endpoint> = when {
        !remoteOn -> listOfNotNull(home)
        choice == HOME -> listOfNotNull(home)
        choice != AUTO && remotes.any { it.id == choice } -> remotes.filter { it.id == choice }
        else -> listOfNotNull(home) + remotes.sortedBy { it.kindRank }
    }
}

/** A route of the client: the endpoint and the client built for it. */
class Route(val id: String, val name: String, val api: MonitorApi)

/**
 * Asks the routes in order. A route that has no network or does not answer in time is left alone for a while and the next one is tried; a refusal (wrong token, locked out) or a
 * certificate that is not the right one is never "fixed" by trying another way: it is thrown, so the person sees it.
 */
class RoutedMonitor(private val routes: List<Route>, private val skipMs: Long, private val clock: () -> Long = { System.currentTimeMillis() }) {
    private val failedAt = ConcurrentHashMap<String, Long>()

    @Volatile
    var activeId: String = ""
        private set

    val empty: Boolean get() = routes.isEmpty()

    fun routeName(id: String): String = routes.firstOrNull { it.id == id }?.name ?: ""

    fun <T> ask(block: (MonitorApi) -> T): T {
        val now = clock()
        val fresh = routes.filter { route -> val failed = failedAt[route.id]; failed == null || now - failed >= skipMs }
        val order = if (fresh.isEmpty()) routes else fresh
        var last: ApiException? = null
        for (route in order) {
            try {
                val value = block(route.api)
                activeId = route.id
                failedAt.remove(route.id)
                return value
            } catch (e: ApiException) {
                e.routeId = route.id      // the way that failed, for the line that tells the person which route it was
                if (e.key !in FALLBACK) throw e
                failedAt[route.id] = now
                last = e
            }
        }
        throw last ?: ApiException(ErrorKey.NOT_CONFIGURED)
    }

    companion object {
        /** The failures that make the next route worth a try: no network, or no answer in time. */
        val FALLBACK = setOf(ErrorKey.NETWORK, ErrorKey.TIMEOUT)
    }
}
