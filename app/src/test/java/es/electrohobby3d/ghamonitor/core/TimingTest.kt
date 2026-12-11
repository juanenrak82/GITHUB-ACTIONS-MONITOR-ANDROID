// TOOLS-GITHUB-ACTIONS-MONITOR-ANDROID - every failure says which route of the monitor it was and how long the app waited; the last calls are listed for the connection details.
// Copyright (C) 2026 JuanenRac (Electro Hobby 3D). GPL-3.0-or-later.
package es.electrohobby3d.ghamonitor.core

import java.io.IOException
import java.net.SocketTimeoutException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class TimingTest {
    private val config = Assets.config()

    /** A clock that moves [step] milliseconds each time it is read: the first read is the start of the call, the second its end. */
    private fun clock(step: Long): () -> Long {
        var t = 0L
        return { t.also { t += step * 1_000_000 } }
    }

    private fun failure(block: () -> Any?): ApiException {
        try {
            block()
        } catch (e: ApiException) {
            return e
        }
        fail("no failure")
        throw IllegalStateException()
    }

    @Test fun aTimeoutNamesTheRouteAndTheWait() {
        val timeout = FakeTransport { throw SocketTimeoutException("read timed out") }
        val log = CallLog(5)
        val e = failure { MonitorApi("https://gha.example", "t", "", timeout, config, callLog = log, nanoTime = clock(15_000)).alerts() }
        assertEquals(ErrorKey.TIMEOUT, e.key)
        assertEquals("/api/alerts", e.path)
        assertEquals(15_000L, e.elapsedMs)
        assertEquals(CallEntry("/api/alerts", 0, ErrorKey.TIMEOUT, 15_000L), log.snapshot().single())
    }

    @Test fun theQueryOfARouteIsNeverInTheFailureNorInTheLog() {
        val log = CallLog(5)
        val e = failure { MonitorApi("https://gha.example", "t", "", FakeTransport.down(), config, callLog = log, nanoTime = clock(10)).teamHealth("secret-repo") }
        assertEquals("/api/team/health", e.path)
        assertTrue(log.snapshot().none { "secret-repo" in it.path })
        assertFalse(e.message!!.contains("192.168"))      // the message of the network error names the address: it is not kept
    }

    @Test fun aRefusalCarriesTheRouteToo() {
        val e = failure { MonitorApi("https://gha.example", "t", "", FakeTransport.status(401, "{}"), config, nanoTime = clock(300)).health() }
        assertEquals(ErrorKey.UNAUTHORIZED, e.key)
        assertEquals("/api/health", e.path)
        assertEquals(300L, e.elapsedMs)
    }

    @Test fun aGoodCallIsLoggedWithItsStatusAndTime() {
        val log = CallLog(5)
        MonitorApi("https://gha.example", "t", "", FakeTransport.ok("""{"ok":true,"version":"2","lite":false,"loaded":true,"offline":false}"""), config, callLog = log, nanoTime = clock(120)).health()
        assertEquals(CallEntry("/api/health", 200, null, 120L), log.snapshot().single())
    }

    @Test fun theLogKeepsTheNewestFirstAndOnlyAFew() {
        val log = CallLog(3)
        for (i in 1..5) log.add(CallEntry("/r$i", 200, null, i.toLong()))
        assertEquals(listOf("/r5", "/r4", "/r3"), log.snapshot().map { it.path })
        log.clear()
        assertEquals(0, log.snapshot().size)
    }

    @Test fun theRouteThatFailedIsNamedWhenSeveralWereTried() {
        val down = Route("home", "", MonitorApi("https://gha.example", "t", "", FakeTransport.down(), config))
        val remote = Route("abc", "Tunnel", MonitorApi("https://tunnel.example", "t", "", FakeTransport { throw SocketTimeoutException() }, config, nanoTime = clock(20_000)))
        val routed = RoutedMonitor(listOf(down, remote), 60_000)
        val e = failure { routed.ask { it.health() } }
        assertEquals(ErrorKey.TIMEOUT, e.key)
        assertEquals("abc", e.routeId)
        assertEquals(20_000L, e.elapsedMs)
    }

    @Test fun theWaitIsWrittenTheWayAPersonReadsIt() {
        assertEquals("0.0 s", Elapsed.text(0))
        assertEquals("0.4 s", Elapsed.text(450))
        assertEquals("15.0 s", Elapsed.text(15_000))
        assertEquals("2 min 5 s", Elapsed.text(125_000))
        assertEquals("0.0 s", Elapsed.text(-5))
    }

    @Test fun theSummaryListsEveryPartThatFailedWithItsRouteAndWait() {
        val transport = FakeTransport { sent ->
            when {
                sent.url.endsWith("/api/health") -> HttpResult(200, """{"ok":true,"version":"2","lite":false,"loaded":true,"offline":false}""")
                sent.url.contains("/api/alerts") -> HttpResult(500, "{}")
                else -> throw IOException("down")
            }
        }
        val summary = loadSummary(MonitorApi("https://gha.example", "t", "", transport, config, nanoTime = clock(250)), 10)
        assertEquals(listOf("/api/alerts", "/api/team/health", "/api/accounts"), summary.problems.map { it.path })
        assertEquals(250L, summary.problems.first().elapsedMs)
        assertEquals(ErrorKey.SERVER_ERROR, summary.error)
        assertNull(summary.alerts)
    }
}
