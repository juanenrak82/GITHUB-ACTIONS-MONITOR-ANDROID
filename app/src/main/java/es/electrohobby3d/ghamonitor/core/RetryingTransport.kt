// TOOLS-GITHUB-ACTIONS-MONITOR-ANDROID - repeats a read when the network drops: bounded, with a growing pause, and never for a write or a refusal.
// Copyright (C) 2026 JuanenRac (Electro Hobby 3D). GPL-3.0-or-later.
package es.electrohobby3d.ghamonitor.core

import java.io.IOException

/**
 * Only a GET is repeated (a sign-in or sign-out is sent once). A lost network or an answer of a gateway that is busy (502, 503, 504) is tried again up to [attempts] times in all, pausing
 * [backoffMs] times the number of the attempt; a refusal (401, 403, 429), a certificate problem and every other answer are returned or thrown at once.
 */
class RetryingTransport(
    private val inner: Transport,
    private val attempts: Int,
    private val backoffMs: Long,
    private val pause: (Long) -> Unit = { Thread.sleep(it) },
) : Transport {
    @Throws(IOException::class)
    override fun send(method: String, url: String, headers: Map<String, String>, body: String?): HttpResult {
        val tries = if (method == "GET") attempts.coerceAtLeast(1) else 1
        var last: IOException? = null
        for (attempt in 1..tries) {
            try {
                val result = inner.send(method, url, headers, body)
                if (result.status !in RETRY_STATUS || attempt == tries) return result
            } catch (e: TlsException) {
                throw e
            } catch (e: IOException) {
                last = e
            }
            if (attempt < tries && backoffMs > 0) pause(backoffMs * attempt)
        }
        throw last ?: IOException("no answer")
    }

    companion object {
        val RETRY_STATUS = setOf(502, 503, 504)
    }
}
