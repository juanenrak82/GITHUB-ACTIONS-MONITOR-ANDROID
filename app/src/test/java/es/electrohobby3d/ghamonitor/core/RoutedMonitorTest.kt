package es.electrohobby3d.ghamonitor.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutedMonitorTest {
    private val config = Assets.config()

    private fun route(id: String) = Route(id, id, MonitorApi("https://$id.example", "token-$id", "", FakeTransport.ok("{}"), config))

    private fun routed(vararg ids: String, clock: () -> Long = { 0L }) = RoutedMonitor(ids.map { route(it) }, skipMs = 60_000, clock = clock)

    @Test fun theFirstRouteThatAnswersIsUsedAndRemembered() {
        val monitor = routed("home", "vpn")
        val used = ArrayList<MonitorApi>()
        assertEquals("ok", monitor.ask { used.add(it); "ok" })
        assertEquals(1, used.size)
        assertEquals("home", monitor.activeId)
    }

    @Test fun noNetworkOrNoAnswerMovesOnToTheNextRoute() {
        for (key in listOf(ErrorKey.NETWORK, ErrorKey.TIMEOUT)) {
            val monitor = routed("home", "vpn")
            var first: MonitorApi? = null
            val result = monitor.ask { api -> if (first == null) { first = api; throw ApiException(key) } else "from-second" }
            assertEquals("from-second", result)
            assertEquals("vpn", monitor.activeId)
        }
    }

    @Test fun aRefusalOrACertificateProblemIsNotFixedByAnotherRoute() {
        for (key in listOf(ErrorKey.UNAUTHORIZED, ErrorKey.LOCKED, ErrorKey.TLS_PIN, ErrorKey.TLS_UNTRUSTED, ErrorKey.SERVER_ERROR)) {
            val monitor = routed("home", "port")
            var asked = 0
            val error = assertThrows(ApiException::class.java) { monitor.ask { asked++; throw ApiException(key) } }
            assertEquals(key, error.key)
            assertEquals(1, asked)
        }
    }

    @Test fun aRouteThatFailedIsLeftAloneForAWhileAndThenTriedAgain() {
        var now = 1_000_000L
        val monitor = routed("home", "vpn", clock = { now })
        var home: MonitorApi? = null
        monitor.ask { api -> if (home == null) { home = api; throw ApiException(ErrorKey.NETWORK) } else "x" }
        val seen = ArrayList<MonitorApi>()
        monitor.ask { seen.add(it); "x" }
        assertTrue(seen.single() !== home)                     // within a minute the home one is skipped
        now += 61_000
        seen.clear()
        monitor.ask { seen.add(it); "x" }
        assertTrue(seen.single() === home)                     // after that it gets another chance
        assertEquals("home", monitor.activeId)
    }

    @Test fun whenEveryRouteFailsTheLastFailureIsThrownAndAnEmptyPlanIsNotConfigured() {
        val monitor = routed("home", "vpn")
        val error = assertThrows(ApiException::class.java) { monitor.ask { throw ApiException(ErrorKey.TIMEOUT) } }
        assertEquals(ErrorKey.TIMEOUT, error.key)
        // all of them failed a moment ago: they are all tried again rather than none
        assertThrows(ApiException::class.java) { monitor.ask { throw ApiException(ErrorKey.NETWORK) } }
        val none = RoutedMonitor(emptyList(), 1000)
        assertTrue(none.empty)
        assertEquals(ErrorKey.NOT_CONFIGURED, assertThrows(ApiException::class.java) { none.ask { "x" } }.key)
    }
}
