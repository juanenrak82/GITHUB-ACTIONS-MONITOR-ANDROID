// TOOLS-GITHUB-ACTIONS-MONITOR-ANDROID - the last good answers of the monitor, kept sealed on the phone for when it does not answer.
// Copyright (C) 2026 JuanenRac (Electro Hobby 3D). GPL-3.0-or-later.
//
// A screen that cannot be filled because the monitor is slow or out of reach shows the last picture it read, with the time it was read, instead of a blank page. What is kept is the body of a
// read (never a sign-in), sealed with the same box as the token, under a key made from the address of the monitor and the route, a few entries at most, and each one only for a limited time.
// Signing out, forgetting the token, pairing again and turning the switch off clear everything.
package es.electrohobby3d.ghamonitor.core

import java.io.IOException
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

data class CachedBody(val body: String, val atSeconds: Long)

class ResponseCache(
    private val store: KeyValueStore,
    private val box: SecretBox,
    private val scope: String,
    private val maxEntries: Int,
    private val maxAgeSeconds: Long,
    private val maxBodyBytes: Int,
    private val clock: () -> Long = { System.currentTimeMillis() / 1000 },
) {
    fun put(path: String, body: String) {
        if (body.length > maxBodyBytes) return
        val key = keyOf(path)
        val entry = JSONObject().put("at", clock()).put("p", path).put("b", body).toString()
        store.put(key, box.seal(entry))
        val order = index().filter { it != key } + key
        val kept = order.takeLast(maxEntries)
        for (old in order.dropLast(kept.size)) store.remove(old)
        writeIndex(kept)
    }

    /** The body kept for a route, or null when there is none, it is too old or it cannot be opened. */
    fun get(path: String): CachedBody? {
        val key = keyOf(path)
        val sealed = store.get(key) ?: return null
        val plain = box.open(sealed) ?: run { store.remove(key); return null }
        return try {
            val o = JSONObject(plain)
            val at = o.getLong("at")
            if (o.getString("p") != path || clock() - at > maxAgeSeconds) null else CachedBody(o.getString("b"), at)
        } catch (e: JSONException) {
            null
        }
    }

    fun clear() {
        for (key in index()) store.remove(key)
        store.remove(KEY_INDEX)
    }

    private fun keyOf(path: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest((scope + "\n" + path).toByteArray(Charsets.UTF_8))
        return KEY_PREFIX + digest.take(10).joinToString("") { "%02x".format(it) }
    }

    private fun index(): List<String> = try {
        val array = JSONArray(store.get(KEY_INDEX) ?: "[]")
        (0 until array.length()).map { array.getString(it) }.filter { it.startsWith(KEY_PREFIX) }
    } catch (e: JSONException) {
        emptyList()
    }

    private fun writeIndex(keys: List<String>) = store.put(KEY_INDEX, JSONArray(keys).toString())

    companion object {
        const val KEY_PREFIX = "cache_"
        const val KEY_INDEX = "cache_index"

        /** The route and query of an address: "http://host:8765/api/alerts?level=error" is "/api/alerts?level=error". */
        fun pathOf(url: String): String {
            val rest = url.substringAfter("://", url)
            val slash = rest.indexOf('/')
            return if (slash < 0) "/" else rest.substring(slash)
        }
    }
}

/** Keeps the body of every good read that passes through (never of a sign-in or sign-out, and only a plain 200). */
class CachingTransport(private val inner: Transport, private val cache: ResponseCache) : Transport {
    @Throws(IOException::class)
    override fun send(method: String, url: String, headers: Map<String, String>, body: String?): HttpResult {
        val result = inner.send(method, url, headers, body)
        val path = ResponseCache.pathOf(url)
        if (method == "GET" && result.status == 200 && !path.startsWith("/api/auth/")) cache.put(path, result.body)
        return result
    }
}

/** Answers reads from what was kept, so the parsers and screens that fill a page from the monitor fill it from the last picture; it never touches the network. */
class CacheOnlyTransport(private val cache: ResponseCache) : Transport {
    /** The oldest time among the answers given so far: the picture is as old as its oldest part. 0 while none was given. */
    @Volatile
    var oldestSeconds: Long = 0
        private set

    @Throws(IOException::class)
    override fun send(method: String, url: String, headers: Map<String, String>, body: String?): HttpResult {
        if (method != "GET") throw IOException("a kept answer is only for reads")
        val kept = cache.get(ResponseCache.pathOf(url)) ?: throw IOException("nothing kept for this route")
        if (oldestSeconds == 0L || kept.atSeconds < oldestSeconds) oldestSeconds = kept.atSeconds
        return HttpResult(200, kept.body)
    }
}
