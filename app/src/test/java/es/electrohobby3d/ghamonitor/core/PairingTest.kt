// TOOLS-GITHUB-ACTIONS-MONITOR-ANDROID - the pairing by a one-use code: what is accepted as a code or a link, what is sent, what each refusal becomes.
// Copyright (C) 2026 JuanenRac (Electro Hobby 3D). GPL-3.0-or-later.
package es.electrohobby3d.ghamonitor.core

import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingTest {
    private val config = Assets.config()
    private val pair = config.pair
    private val code = "ABCDEFGHJKLM"

    @Test fun aCodeIsReadWithAnyCapitalsSpacesAndDashes() {
        assertEquals(code, PairCode.normalize("abcd-efgh-jklm", pair))
        assertEquals(code, PairCode.normalize(" ABCD EFGH JKLM ", pair))
        assertEquals("ABCD-EFGH-JKLM", PairCode.grouped(code))
    }

    @Test fun aTextThatIsNotACodeIsRefused() {
        assertNull(PairCode.normalize("ABCDEFGHJKL", pair))        // one character short
        assertNull(PairCode.normalize("ABCDEFGHJKLMN", pair))       // one too many
        assertNull(PairCode.normalize("ABCDEFGHJKL0", pair))        // 0, 1, I, O and L-like characters are not in the alphabet of the monitor
        assertNull(PairCode.parse("", pair))
        assertNull(PairCode.parse("hello", pair))
    }

    @Test fun theLinkOfThePairingPageGivesTheAddressAndTheCode() {
        val request = PairCode.parse("http://192.168.0.20:8765/pair?c=$code", pair)
        assertEquals(PairRequest("http://192.168.0.20:8765", code), request)
        assertEquals(PairRequest("https://gha.example/monitor", code), PairCode.parse("https://gha.example/monitor/pair?c=${code.lowercase()}", pair))
    }

    @Test fun theLinkThatOpensTheAppGivesTheAddressAndTheCode() {
        val request = PairCode.parse("ghamon://pair?u=http%3A%2F%2F192.168.0.20%3A8765&c=$code", pair)
        assertEquals(PairRequest("http://192.168.0.20:8765", code), request)
    }

    @Test fun aCodeAloneHasNoAddress() {
        assertEquals(PairRequest("", code), PairCode.parse(code, pair))
    }

    @Test fun otherLinksAreNotPairingLinks() {
        assertNull(PairCode.parse("https://gha.example/other?c=$code", pair))
        assertNull(PairCode.parse("ghamon://proposal/p000001?hash=${"a".repeat(64)}", pair))
        assertNull(PairCode.parse("ftp://host/pair?c=$code", pair))
        assertNull(PairCode.parse("https://gha.example/pair", pair))
        assertNull(PairCode.parse("ghamon://pair?u=x", pair))
    }

    @Test fun theCodeIsSentOnceWithNoTokenAndAsAnApp() {
        val transport = FakeTransport.ok("""{"ok":true,"device":{"id":"abc","name":"Android device"},"token":"dev_abcdefghijklmnopqrstuvwxyz0123456789"}""")
        val result = MonitorApi("http://192.168.0.20:8765", "", "", transport, config).pair(code)
        assertEquals("dev_abcdefghijklmnopqrstuvwxyz0123456789", result.token)
        assertEquals("Android device", result.deviceName)
        val sent = transport.requests.single()
        assertEquals("POST", sent.method)
        assertEquals("http://192.168.0.20:8765/api/pair/redeem", sent.url)
        assertFalse(sent.headers.containsKey("X-Monitor-Access"))
        val body = JSONObject(sent.body!!)
        assertEquals(code, body.getString("code"))
        assertEquals("api", body.getString("client"))
    }

    @Test fun anAnswerWithoutTheTokenOfTheDeviceIsUnreadable() {
        assertThrows(JSONException::class.java) { parsePairResult(JSONObject("""{"ok":true,"device":{"name":"x"}}""")) }
        assertThrows(JSONException::class.java) { parsePairResult(JSONObject("""{"ok":true,"token":"msn_not_a_device"}""")) }
        assertThrows(JSONException::class.java) { parsePairResult(JSONObject("""{"ok":false,"token":"dev_abcdefghijklmnop"}""")) }
        val broken = MonitorApi("https://gha.example", "", "", FakeTransport.ok("""{"ok":true,"device":{}}"""), config)
        assertEquals(ErrorKey.BAD_RESPONSE, runCatching { broken.pair(code) }.exceptionOrNull().let { (it as ApiException).key })
    }

    private fun refusal(status: Int, body: String): ErrorKey =
        (runCatching { MonitorApi("https://gha.example", "", "", FakeTransport.status(status, body), config).pair(code) }.exceptionOrNull() as ApiException).key

    @Test fun eachRefusalOfThePairingHasItsOwnWord() {
        assertEquals(ErrorKey.PAIR_CLOSED, refusal(403, """{"ok":false,"error":"closed"}"""))
        assertEquals(ErrorKey.PAIR_WRONG, refusal(403, """{"ok":false,"error":"wrong"}"""))
        assertEquals(ErrorKey.PAIR_FULL, refusal(403, """{"ok":false,"error":"full"}"""))
        assertEquals(ErrorKey.PAIR_OFF, refusal(404, """{"ok":false,"error":"off"}"""))
        assertEquals(ErrorKey.PAIR_OFF, refusal(409, """{"ok":false,"error":"not_network"}"""))
        assertEquals(ErrorKey.LOCKED, refusal(429, """{"ok":false,"error":"locked"}"""))
        assertEquals(ErrorKey.HOST_NOT_ALLOWED, refusal(403, """{"error":"forbidden"}"""))
    }

    @Test fun theTokenOfAPairedPhoneIsKeptSealedAndMarkedAsPaired() {
        val store = MemoryStore()
        val settings = SettingsRepository(store, ReverseBox())
        settings.savePaired("http://192.168.0.20:8765", "dev_abcdefghijklmnop")
        val loaded = settings.load()
        assertEquals("dev_abcdefghijklmnop", loaded.token)
        assertTrue(loaded.paired)
        assertTrue(store.map.values.none { "dev_abcdefghijklmnop" in it && !it.startsWith("sealed:") })
        settings.save("http://192.168.0.20:8765", "typed-token-0123456789")      // a typed token replaces the pairing
        assertFalse(settings.load().paired)
        settings.savePaired("http://192.168.0.20:8765", "dev_abcdefghijklmnop")
        settings.forgetToken()
        assertFalse(settings.load().paired)
        assertEquals("", settings.load().token)
    }
}
