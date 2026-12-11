package es.electrohobby3d.ghamonitor.core

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RetryingTransportTest {
    private class Scripted(private val steps: List<() -> HttpResult>) : Transport {
        var calls = 0
        override fun send(method: String, url: String, headers: Map<String, String>, body: String?): HttpResult = steps[minOf(calls++, steps.size - 1)]()
    }

    private fun drop(): () -> HttpResult = { throw IOException("reset") }
    private fun answer(status: Int): () -> HttpResult = { HttpResult(status, "{}") }

    private fun retrying(inner: Transport, pauses: MutableList<Long> = ArrayList(), attempts: Int = 3) = RetryingTransport(inner, attempts, 100, { pauses.add(it) })

    @Test fun aReadIsRepeatedWhenTheNetworkDropsAndThePausesGrow() {
        val inner = Scripted(listOf(drop(), drop(), answer(200)))
        val pauses = ArrayList<Long>()
        assertEquals(200, retrying(inner, pauses).send("GET", "https://x.example/a", emptyMap(), null).status)
        assertEquals(3, inner.calls)
        assertEquals(listOf(100L, 200L), pauses)
    }

    @Test fun aBusyGatewayIsTriedAgainButARefusalIsNot() {
        val busy = Scripted(listOf(answer(503), answer(502), answer(200)))
        assertEquals(200, retrying(busy).send("GET", "https://x.example/a", emptyMap(), null).status)
        for (status in listOf(401, 403, 404, 429, 500)) {
            val refused = Scripted(listOf(answer(status), answer(200)))
            assertEquals(status, retrying(refused).send("GET", "https://x.example/a", emptyMap(), null).status)
            assertEquals(1, refused.calls)
        }
    }

    @Test fun aWriteIsSentOnlyOnce() {
        val inner = Scripted(listOf(drop(), answer(200)))
        assertThrows(IOException::class.java) { retrying(inner).send("POST", "https://x.example/login", emptyMap(), "{}") }
        assertEquals(1, inner.calls)
    }

    @Test fun aCertificateProblemIsNeverTriedAgain() {
        val inner = Scripted(listOf({ throw TlsException(true) }, answer(200)))
        assertThrows(TlsException::class.java) { retrying(inner).send("GET", "https://x.example/a", emptyMap(), null) }
        assertEquals(1, inner.calls)
    }

    @Test fun whenEveryTryFailsTheLastErrorIsThrownAfterTheAttempts() {
        val inner = Scripted(listOf(drop()))
        assertThrows(IOException::class.java) { retrying(inner, attempts = 4).send("GET", "https://x.example/a", emptyMap(), null) }
        assertEquals(4, inner.calls)
        val busy = Scripted(listOf(answer(504)))
        assertEquals(504, retrying(busy).send("GET", "https://x.example/a", emptyMap(), null).status)
        assertEquals(3, busy.calls)
        assertTrue(RetryingTransport.RETRY_STATUS.containsAll(listOf(502, 503, 504)))
    }
}
