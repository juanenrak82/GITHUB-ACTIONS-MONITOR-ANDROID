// TOOLS-GITHUB-ACTIONS-MONITOR-ANDROID - the last answers kept for when the monitor does not answer: sealed, bounded, scoped to the monitor and never of a sign-in.
// Copyright (C) 2026 JuanenRac (Electro Hobby 3D). GPL-3.0-or-later.
package es.electrohobby3d.ghamonitor.core

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ResponseCacheTest {
    private val config = Assets.config()
    private val store = MemoryStore()
    private var now = 1_000L

    private fun cache(scope: String = "https://gha.example", entries: Int = 3, age: Long = 3600, body: Int = 10_000) =
        ResponseCache(store, ReverseBox(), scope, entries, age, body) { now }

    @Test fun whatWasKeptComesBackWithTheTimeItWasRead() {
        val kept = cache()
        kept.put("/api/alerts?level=error", "{\"a\":1}")
        assertEquals(CachedBody("{\"a\":1}", 1_000L), kept.get("/api/alerts?level=error"))
        assertNull(kept.get("/api/alerts"))
    }

    @Test fun itIsSealedAndNeverInClear() {
        cache().put("/api/health", "SECRET-REPO-NAME")
        assertTrue(store.map.values.none { "SECRET-REPO-NAME" in it })
        assertTrue(store.map.values.any { it.startsWith("sealed:") })
    }

    @Test fun anotherMonitorSeesNothingOfIt() {
        cache("https://one.example").put("/api/health", "{}")
        assertNull(cache("https://two.example").get("/api/health"))
    }

    @Test fun anOldPictureIsNotShown() {
        val kept = cache(age = 100)
        kept.put("/api/health", "{}")
        now += 101
        assertNull(kept.get("/api/health"))
        now -= 2
        assertNotNull(kept.get("/api/health"))
    }

    @Test fun onlyTheNewestEntriesStay() {
        val kept = cache(entries = 2)
        kept.put("/a", "1")
        kept.put("/b", "2")
        kept.put("/c", "3")
        assertNull(kept.get("/a"))
        assertEquals("3", kept.get("/c")?.body)
        assertEquals(2, store.map.keys.count { it.startsWith(ResponseCache.KEY_PREFIX) && it != ResponseCache.KEY_INDEX })
        kept.put("/b", "2b")      // the same route again replaces, it does not add
        assertEquals(2, store.map.keys.count { it.startsWith(ResponseCache.KEY_PREFIX) && it != ResponseCache.KEY_INDEX })
    }

    @Test fun aBodyOverTheLimitIsNotKept() {
        val kept = cache(body = 10)
        kept.put("/big", "x".repeat(11))
        assertNull(kept.get("/big"))
    }

    @Test fun clearingRemovesEverything() {
        val kept = cache()
        kept.put("/a", "1")
        kept.put("/b", "2")
        kept.clear()
        assertNull(kept.get("/a"))
        assertEquals(emptyList<String>(), store.map.keys.filter { it.startsWith(ResponseCache.KEY_PREFIX) })
    }

    @Test fun aBodyThatCannotBeOpenedIsDroppedNotGuessed() {
        val kept = cache()
        kept.put("/a", "1")
        val key = store.map.keys.first { it != ResponseCache.KEY_INDEX && it.startsWith(ResponseCache.KEY_PREFIX) }
        store.map[key] = "tampered"
        assertNull(kept.get("/a"))
        assertFalse(store.map.containsKey(key))
    }

    @Test fun theRouteIsTheAddressWithoutTheHost() {
        assertEquals("/api/alerts?level=error", ResponseCache.pathOf("http://192.168.0.2:8765/api/alerts?level=error"))
        assertEquals("/api/health", ResponseCache.pathOf("https://gha.example/api/health"))
        assertEquals("/api/health", ResponseCache.pathOf("/api/health"))
    }

    @Test fun aGoodReadIsKeptAndALaterFailureIsAnsweredFromIt() {
        val kept = cache(entries = 12, body = 500_000)
        val good = """{"ok":true,"version":"2.2.3","lite":false,"loaded":true,"offline":false}"""
        val live = MonitorApi("https://gha.example", "t", "", CachingTransport(FakeTransport.ok(good), kept), config)
        assertEquals("2.2.3", live.health().version)
        val down = MonitorApi("https://gha.example", "t", "", CachingTransport(FakeTransport.down(), kept), config)
        try {
            down.health()
            fail("the monitor is down")
        } catch (e: ApiException) {
            assertEquals(ErrorKey.NETWORK, e.key)
        }
        val offline = CacheOnlyTransport(kept)
        assertEquals("2.2.3", MonitorApi("", "", "", offline, config).health().version)
        assertEquals(1_000L, offline.oldestSeconds)
    }

    @Test fun aSignInIsNeverKeptAndAWriteIsNeverServed() {
        val kept = cache(entries = 12, body = 500_000)
        val login = FakeTransport.ok("""{"ok":true,"token":"msn_abc","user":"a","role":"viewer"}""")
        MonitorApi("https://gha.example", "t", "", CachingTransport(login, kept), config).login("a", "pw")
        assertEquals(emptyList<String>(), store.map.keys.filter { it.startsWith(ResponseCache.KEY_PREFIX) })
        val me = FakeTransport.ok("""{"enabled":true,"authenticated":true,"mode":"team","user":"a","role":"viewer","accounts":[],"csrf":"","bootstrap":false}""")
        MonitorApi("https://gha.example", "t", "", CachingTransport(me, kept), config).me()
        assertEquals(emptyList<String>(), store.map.keys.filter { it.startsWith(ResponseCache.KEY_PREFIX) })      // /api/auth/ is never kept
        try {
            CacheOnlyTransport(kept).send("POST", "/api/auth/login", emptyMap(), "{}")
            fail("a kept answer is only for reads")
        } catch (e: IOException) {
            assertTrue(true)
        }
    }

    @Test fun anErrorAnswerIsNotKept() {
        val kept = cache(entries = 12, body = 500_000)
        val api = MonitorApi("https://gha.example", "t", "", CachingTransport(FakeTransport.status(500, "{}"), kept), config)
        try {
            api.health()
        } catch (e: ApiException) {
            assertEquals(ErrorKey.SERVER_ERROR, e.key)
        }
        assertNull(kept.get("/api/health"))
    }
}
