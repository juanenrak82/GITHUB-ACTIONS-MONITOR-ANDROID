// TOOLS-GITHUB-ACTIONS-MONITOR-ANDROID - the remote access: the address of each kind of server, the saved servers and how their secrets are kept, the order of the routes and the new failures.
package es.electrohobby3d.ghamonitor.core

import java.net.SocketTimeoutException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteAccessTest {
    private val pin = "sha256/brboMx+9aihm9beLeDh9IhG911HOraVT0WSGgtfHveU="
    private val health = """{"ok":true,"version":"2.2.3","lite":false,"loaded":true,"offline":false}"""

    private fun bad(kind: ProfileKind, input: String) = (MonitorUrl.checkRemote(kind, input) as UrlCheck.Bad).reason
    private fun good(kind: ProfileKind, input: String) = MonitorUrl.checkRemote(kind, input) as UrlCheck.Good
    private fun repo(store: MemoryStore = MemoryStore(), max: Int = 8) = ProfileRepository(store, ReverseBox(), max, newId = ids())

    private fun ids(): () -> String {
        var n = 0
        return { "id" + (++n) }
    }

    private fun save(
        repo: ProfileRepository, id: String = "", name: String = "Phone VPN", kind: ProfileKind = ProfileKind.VPN, url: String = "https://vpn.example",
        token: String = "remote-token", pin: String = "", header: String = "", value: String = "",
    ) = repo.save(id, name, kind, url, token, pin, header, value)

    private fun failure(block: () -> Any?): ApiException? = try {
        block()
        null
    } catch (e: ApiException) {
        e
    }

    // ---- addresses ----

    @Test fun aPrivateNetworkAcceptsPlainHttpOnlyForPrivateRanges() {
        for (host in listOf("10.1.2.3", "192.168.1.5", "100.64.0.1", "100.127.255.255", "laptop.tailnet-1234.ts.net", "monitor.local")) {
            assertFalse(host, good(ProfileKind.VPN, "http://$host:8765").secure)
        }
        for (host in listOf("100.63.255.255", "100.128.0.1", "8.8.8.8", "example.com")) {
            assertEquals(host, UrlProblem.CLEAR_TEXT_OUTSIDE_VPN, bad(ProfileKind.VPN, "http://$host"))
        }
        assertTrue(good(ProfileKind.VPN, "https://anything.example").secure)
    }

    @Test fun aTunnelAndAnOpenPortAlwaysNeedHttps() {
        for (kind in listOf(ProfileKind.TUNNEL, ProfileKind.PORT)) {
            for (host in listOf("localhost", "10.0.0.1", "100.64.0.1", "example.com")) assertEquals(UrlProblem.REMOTE_NEEDS_HTTPS, bad(kind, "http://$host"))
            assertEquals("https://monitor.example", good(kind, "monitor.example").base)
            assertEquals(UrlProblem.CREDENTIALS, bad(kind, "https://user:pw@monitor.example"))
            assertEquals(UrlProblem.EXTRA, bad(kind, "https://monitor.example/?token=1"))
        }
    }

    // ---- the saved servers ----

    @Test fun theTokensOfAServerAreSealedAndNeverKeptAsPlainText() {
        val store = MemoryStore()
        val repo = repo(store)
        assertNull(save(repo, token = "  long-remote-token  ", pin = pin, header = "CF-Access-Client-Id", value = "header-secret"))
        assertTrue(store.map.values.none { it.contains("long-remote-token") || it.contains("header-secret") })
        val endpoint = repo.endpoint(repo.list().single())!!
        assertEquals("long-remote-token", endpoint.token)
        assertEquals(mapOf("CF-Access-Client-Id" to "header-secret"), endpoint.extraHeaders)
        assertEquals(1, endpoint.pins.size)
        assertTrue(endpoint.remote)
    }

    @Test fun twoExtraHeadersAreKeptSealedForTheServiceTokenOfATunnel() {
        val store = MemoryStore()
        val repo = repo(store)
        assertNull(repo.save("", "Tunnel", ProfileKind.TUNNEL, "https://t.example", "tok", "", "CF-Access-Client-Id", "id-secret", "CF-Access-Client-Secret", "sec-secret"))
        assertTrue(store.map.values.none { it.contains("id-secret") || it.contains("sec-secret") })
        val profile = repo.list().single()
        assertEquals(mapOf("CF-Access-Client-Id" to "id-secret", "CF-Access-Client-Secret" to "sec-secret"), repo.endpoint(profile)!!.extraHeaders)
        // the two names must differ, whatever their case
        assertEquals(ProfileProblem.HEADER_INVALID, repo.save("", "x", ProfileKind.TUNNEL, "https://t.example", "tok", "", "A-B", "1", "a-b", "2"))
        repo.delete(profile.id)
        assertTrue(store.map.keys.none { it.startsWith(ProfileRepository.KEY_HEADER) || it.startsWith(ProfileRepository.KEY_HEADER2) })
    }

    @Test fun editingKeepsTheTokenOnlyWhileTheAddressIsTheSame() {
        val repo = repo()
        save(repo, token = "first", header = "CF-Access-Client-Id", value = "v1")
        val id = repo.list().single().id
        assertNull(save(repo, id = id, name = "Renamed", token = "  "))
        assertEquals("first", repo.endpoint(repo.list().single())!!.token)
        assertEquals("Renamed", repo.list().single().name)
        // another address: the old token and header value are dropped and a new token is required
        assertEquals(ProfileProblem.TOKEN_EMPTY, save(repo, id = id, url = "https://other.example", token = ""))
        assertNull(save(repo, id = id, url = "https://other.example", token = "second"))
        val endpoint = repo.endpoint(repo.list().single())!!
        assertEquals("second", endpoint.token)
        assertTrue(endpoint.extraHeaders.isEmpty())
    }

    @Test fun whatIsWrongWithAServerIsSaidAndNothingIsKept() {
        val repo = repo(max = 2)
        assertEquals(ProfileProblem.NAME_EMPTY, save(repo, name = "   "))
        assertEquals(ProfileProblem.TOKEN_EMPTY, save(repo, token = ""))
        assertEquals(ProfileProblem.PIN_INVALID, save(repo, pin = "sha256/short"))
        for (name in listOf("Authorization", "X-Monitor-Access", "Cookie", "Host", "bad header", "x".repeat(61))) {
            assertEquals(name, ProfileProblem.HEADER_INVALID, save(repo, header = name))
        }
        assertTrue(repo.list().isEmpty())
        assertTrue(ProfileRepository.headerAllowed("CF-Access-Client-Secret"))
        assertNull(save(repo, name = "one"))
        assertNull(save(repo, name = "two"))
        assertEquals(ProfileProblem.LIMIT_REACHED, save(repo, name = "three"))
        assertEquals(2, repo.list().size)
    }

    @Test fun deletingAServerRemovesItsSecretsToo() {
        val store = MemoryStore()
        val repo = repo(store)
        save(repo, token = "t1", header = "CF-Access-Client-Id", value = "v1")
        val id = repo.list().single().id
        assertTrue(repo.hasToken(id))
        repo.delete(id)
        assertTrue(repo.list().isEmpty())
        assertFalse(repo.hasToken(id))
        assertTrue(store.map.keys.none { it.startsWith(ProfileRepository.KEY_TOKEN) || it.startsWith(ProfileRepository.KEY_HEADER) })
    }

    @Test fun aServerWhoseTokenCannotBeOpenedIsNeverUsed() {
        val store = MemoryStore()
        save(repo(store))
        val stranger = object : SecretBox {
            override fun seal(plain: String): String = plain
            override fun open(sealed: String): String? = null
        }
        val other = ProfileRepository(store, stranger)
        assertNull(other.endpoint(other.list().single()))
        assertTrue(store.map.keys.none { it.startsWith(ProfileRepository.KEY_TOKEN) })
    }

    // ---- the routes ----

    private fun endpoint(id: String, rank: Int = 0, remote: Boolean = true) = Endpoint(id, id, "https://$id.example", "t-$id", remote = remote, kindRank = rank)

    @Test fun withTheRemoteAccessOffOnlyTheHomeAddressIsUsed() {
        val home = endpoint("home", remote = false)
        val plan = ConnectionPlan.build(home, false, listOf(endpoint("a")), ConnectionPlan.AUTO)
        assertEquals(listOf("home"), plan.map { it.id })
        assertTrue(ConnectionPlan.build(null, false, listOf(endpoint("a")), ConnectionPlan.AUTO).isEmpty())
    }

    @Test fun automaticTriesHomeFirstThenThePrivateNetworkThenTheTunnelAndTheOpenPortLast() {
        val remotes = listOf(endpoint("port", 2), endpoint("tunnel", 1), endpoint("vpn", 0), endpoint("vpn2", 0))
        assertEquals(listOf("home", "vpn", "vpn2", "tunnel", "port"), ConnectionPlan.build(endpoint("home", remote = false), true, remotes, ConnectionPlan.AUTO).map { it.id })
        assertEquals(listOf("vpn", "vpn2", "tunnel", "port"), ConnectionPlan.build(null, true, remotes, ConnectionPlan.AUTO).map { it.id })
    }

    @Test fun aChosenRouteIsTheOnlyOneAndAnUnknownChoiceFallsBackToAutomatic() {
        val home = endpoint("home", remote = false)
        val remotes = listOf(endpoint("vpn", 0), endpoint("port", 2))
        assertEquals(listOf("port"), ConnectionPlan.build(home, true, remotes, "port").map { it.id })
        assertEquals(listOf("home"), ConnectionPlan.build(home, true, remotes, ConnectionPlan.HOME).map { it.id })
        assertEquals(listOf("home", "vpn", "port"), ConnectionPlan.build(home, true, remotes, "deleted-one").map { it.id })
    }

    @Test fun theRemoteSwitchesAreOffByDefaultAndTheChoicesAreKept() {
        val store = MemoryStore()
        val repo = SettingsRepository(store, ReverseBox())
        val loaded = repo.load()
        assertFalse(loaded.remoteEnabled)
        assertFalse(loaded.relay)
        assertEquals(ConnectionPlan.AUTO, loaded.route)
        repo.setRemoteEnabled(true)
        repo.setRoute("abc123")
        repo.setRelay(true)
        val again = SettingsRepository(store, ReverseBox()).load()
        assertTrue(again.remoteEnabled && again.relay)
        assertEquals("abc123", again.route)
        assertTrue(SettingsRepository(MemoryStore(), ReverseBox(), remoteByDefault = true).load().remoteEnabled)
    }

    @Test fun theShippedRemoteSettingsAreOffAndWithinBounds() {
        val remote = Assets.config().remote
        assertFalse(remote.enabledByDefault)
        assertFalse(remote.relayEnabledByDefault)
        assertTrue(remote.attempts in 1..5)
        assertTrue(remote.homeProbeConnectMs < remote.connectTimeoutMs)
    }

    // ---- what the client sends and the new failures ----

    @Test fun theExtraHeaderTravelsWithTheTokenAndNeverInAnErrorText() {
        val transport = FakeTransport.ok(health)
        val api = MonitorApi("https://vpn.example", "remote-token", "", transport, Assets.config(), mapOf("CF-Access-Client-Id" to "header-secret"))
        api.health()
        val headers = transport.requests.single().headers
        assertEquals("header-secret", headers["CF-Access-Client-Id"])
        assertEquals("remote-token", headers["X-Monitor-Access"])
        val refused = MonitorApi("https://vpn.example", "remote-token", "", FakeTransport.status(401, "{}"), Assets.config(), mapOf("CF-Access-Client-Id" to "header-secret"))
        val error = failure { refused.health() }!!
        val text = error.message.orEmpty() + error.reason
        assertFalse(text.contains("remote-token") || text.contains("header-secret"))
    }

    @Test fun aSecureConnectionThatFailsAndATimeoutHaveTheirOwnWords() {
        fun key(transport: FakeTransport) = failure { MonitorApi("https://vpn.example", "t", "", transport, Assets.config()).health() }?.key
        assertEquals(ErrorKey.TLS_PIN, key(FakeTransport { throw TlsException(true) }))
        assertEquals(ErrorKey.TLS_UNTRUSTED, key(FakeTransport { throw TlsException(false) }))
        assertEquals(ErrorKey.TIMEOUT, key(FakeTransport { throw SocketTimeoutException("slow") }))
        assertEquals(ErrorKey.NETWORK, key(FakeTransport.down()))
    }

    @Test fun aSummaryWithNoAnswerAtAllStopsAtOnceForTheNewFailuresToo() {
        val failures = listOf<() -> HttpResult>({ throw SocketTimeoutException("slow") }, { throw TlsException(true) })
        for (failing in failures) {
            val transport = FakeTransport { failing() }
            val summary = loadSummary(MonitorApi("https://vpn.example", "t", "", transport, Assets.config()), 1000)
            assertNull(summary.health)
            assertEquals(1, transport.requests.size)           // the rest is not asked: it would only add wrong tries
        }
    }
}
