// TOOLS-GITHUB-ACTIONS-MONITOR-ANDROID - alerts without a connection (the chat the monitor sends to) and how the app tells the refusals of an exposed monitor.
package es.electrohobby3d.ghamonitor.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotifyChannelTest {
    private fun good(text: String) = (ChannelLink.check(text) as LinkCheck.Good).link
    private fun failure(status: Int, body: String): ApiException? = try {
        MonitorApi("https://vpn.example", "t", "", FakeTransport.status(status, body), Assets.config()).health()
        null
    } catch (e: ApiException) {
        e
    }

    @Test fun anHttpsLinkATelegramLinkOrNothingIsAccepted() {
        assertEquals("", good("   "))
        assertEquals("https://t.me/my_alert_bot", good(" https://t.me/my_alert_bot "))
        assertEquals("https://discord.com/channels/1/2", good("https://discord.com/channels/1/2"))
        assertEquals("tg://resolve?domain=my_alert_bot", good("tg://resolve?domain=my_alert_bot"))
    }

    @Test fun everyOtherLinkIsRefusedBecauseItCouldOpenSomethingElse() {
        for (bad in listOf("http://t.me/x", "javascript:alert(1)", "intent://x#Intent;scheme=http;end", "file:///sdcard/x", "content://x/y", "tel:123", "https://", "https://user:pw@t.me/x",
            "https://t.me/a b", "tg://", "https://t.me/\u0000", "not a link", "https://t.me/" + "a".repeat(ChannelLink.MAX_LENGTH))) {
            assertTrue(bad, ChannelLink.check(bad) is LinkCheck.Bad)
        }
    }

    @Test fun anUnknownChannelCodeIsNone() {
        assertEquals(NotifyChannel.NONE, NotifyChannel.parse(null))
        assertEquals(NotifyChannel.NONE, NotifyChannel.parse("whatsapp"))
        assertEquals(NotifyChannel.MATRIX, NotifyChannel.parse("matrix"))
        assertEquals(6, NotifyChannel.values().size)
    }

    @Test fun theChannelIsOffByDefaultAndItsLinkIsKeptSealed() {
        val store = MemoryStore()
        val repo = SettingsRepository(store, ReverseBox())
        assertEquals(NotifyChannel.NONE, repo.load().channel)
        assertEquals("", repo.load().channelLink)
        repo.setChannel(NotifyChannel.TELEGRAM, " https://t.me/secret_invite ")
        assertTrue(store.map.values.none { it.contains("secret_invite") })
        val loaded = SettingsRepository(store, ReverseBox()).load()
        assertEquals(NotifyChannel.TELEGRAM, loaded.channel)
        assertEquals("https://t.me/secret_invite", loaded.channelLink)
        repo.setChannel(NotifyChannel.NONE, "https://t.me/secret_invite")
        assertEquals("", repo.load().channelLink)
        assertFalse(store.map.containsKey(SettingsRepository.KEY_CHANNEL_LINK))
    }

    @Test fun theRefusalsOfAnExposedMonitorHaveTheirOwnWords() {
        // an address outside listen.allowed_networks, or a name that is not in listen.allowed_hosts: 403 {"error":"forbidden"}
        assertEquals(ErrorKey.HOST_NOT_ALLOWED, failure(403, """{"error":"forbidden"}""")!!.key)
        // too many wrong tokens from this address: 429 {"error":"locked"}
        assertEquals(ErrorKey.LOCKED, failure(429, """{"error":"locked"}""")!!.key)
        // a wrong token: 401 {"error":"access"}
        assertEquals(ErrorKey.UNAUTHORIZED, failure(401, """{"error":"access"}""")!!.key)
        // the text of a refusal never repeats the token or the address
        val text = failure(401, """{"error":"access"}""")!!.let { it.message.orEmpty() + it.reason }
        assertFalse(text.contains("vpn.example") || text.contains("token"))
    }
}
