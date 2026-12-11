// TOOLS-GITHUB-ACTIONS-MONITOR-ANDROID - what the person typed in the settings, and how it is kept: the tokens only sealed, the password never.
// Copyright (C) 2026 JuanenRac (Electro Hobby 3D). GPL-3.0-or-later.
package es.electrohobby3d.ghamonitor.core

/** The few places the settings are written. */
interface KeyValueStore {
    fun get(key: String): String?
    fun put(key: String, value: String)
    fun remove(key: String)
}

/** Seals and opens a text; what is sealed can only be opened by the same box (the Android Keystore in the app, a fake in the tests). */
interface SecretBox {
    fun seal(plain: String): String

    /** The text, or null when it was not sealed by this box (a new phone, a restored backup, tampering). */
    fun open(sealed: String): String?
}

/**
 * [token] is the access token of the monitor, or the token of this phone when it was [paired] with a code; [session] the session of a person ("" unless the monitor asks to sign in and they did).
 * [cacheEnabled] keeps the last answers for when the monitor does not answer; [updateCheckOnStart] asks GitHub for a newer version when the app opens (off until the person turns it on).
 */
data class MonitorSettings(
    val baseUrl: String, val token: String, val session: String = "", val userName: String = "", val showLessons: Boolean = false,
    val remoteEnabled: Boolean = false, val route: String = ConnectionPlan.AUTO, val relay: Boolean = false,
    val channel: NotifyChannel = NotifyChannel.NONE, val channelLink: String = "",
    val paired: Boolean = false, val cacheEnabled: Boolean = true, val updateCheckOnStart: Boolean = false,
) {
    val configured: Boolean get() = baseUrl.isNotEmpty() && token.isNotEmpty()
}

/** True when a kept session is no longer accepted: the monitor asks to sign in although one was sent with the question. */
fun sessionIsOver(auth: AuthState, session: String): Boolean = auth.needsSignIn && session.isNotEmpty()

class SettingsRepository(
    private val store: KeyValueStore,
    private val box: SecretBox,
    private val showLessonsByDefault: Boolean = false,
    private val remoteByDefault: Boolean = false,
    private val relayByDefault: Boolean = false,
    private val cacheByDefault: Boolean = true,
    private val updateCheckByDefault: Boolean = false,
) {
    /** What is kept; a token that cannot be opened is dropped (it is not guessed). */
    fun load(): MonitorSettings = MonitorSettings(store.get(KEY_URL).orEmpty(), open(KEY_TOKEN), open(KEY_SESSION), store.get(KEY_USER).orEmpty(), showLessons(), flag(KEY_REMOTE, remoteByDefault), store.get(KEY_ROUTE) ?: ConnectionPlan.AUTO, flag(KEY_RELAY, relayByDefault), NotifyChannel.parse(store.get(KEY_CHANNEL)), open(KEY_CHANNEL_LINK), flag(KEY_PAIRED, false), flag(KEY_CACHE, cacheByDefault), flag(KEY_UPDATE_CHECK, updateCheckByDefault))

    private fun showLessons(): Boolean = when (store.get(KEY_LESSONS)) {
        "1" -> true
        "0" -> false
        else -> showLessonsByDefault
    }

    fun setShowLessons(on: Boolean) { store.put(KEY_LESSONS, if (on) "1" else "0") }

    private fun flag(key: String, default: Boolean): Boolean = when (store.get(key)) {
        "1" -> true
        "0" -> false
        else -> default
    }

    fun setCacheEnabled(on: Boolean) { store.put(KEY_CACHE, if (on) "1" else "0") }

    fun setUpdateCheckOnStart(on: Boolean) { store.put(KEY_UPDATE_CHECK, if (on) "1" else "0") }

    /** The master switch of every remote connection (private network, tunnel, open port). */
    fun setRemoteEnabled(on: Boolean) { store.put(KEY_REMOTE, if (on) "1" else "0") }

    /** "auto", "home" or the id of a remote server. */
    fun setRoute(choice: String) { store.put(KEY_ROUTE, choice.take(32)) }

    /** The chat the monitor sends its alerts to, and the link that opens it (sealed: an invitation link can be a secret). A blank link keeps no link. */
    fun setChannel(channel: NotifyChannel, link: String) {
        store.put(KEY_CHANNEL, channel.code)
        if (link.isBlank() || channel == NotifyChannel.NONE) store.remove(KEY_CHANNEL_LINK) else store.put(KEY_CHANNEL_LINK, box.seal(link.trim()))
    }

    /** The notification relay switch. It only records the choice: the monitor has no push service yet. */
    fun setRelay(on: Boolean) { store.put(KEY_RELAY, if (on) "1" else "0") }

    private fun open(key: String): String {
        val sealed = store.get(key) ?: return ""
        return box.open(sealed) ?: run { store.remove(key); "" }
    }

    /**
     * Keeps the address (already checked by [MonitorUrl]) and the token sealed. A blank token keeps the one that was there, but only for the same address: with another address the old
     * token and session are dropped, so they are never sent to a host they were not typed for.
     */
    fun save(baseUrl: String, token: String) {
        if (baseUrl != store.get(KEY_URL)) forgetToken()
        store.put(KEY_URL, baseUrl)
        if (token.isNotBlank()) {
            store.put(KEY_TOKEN, box.seal(token.trim()))
            store.put(KEY_PAIRED, "0")
            forgetSession()
        }
    }

    /** Keeps the address and the token that a pairing gave this phone; whatever token or session was kept before is replaced. */
    fun savePaired(baseUrl: String, deviceToken: String) {
        store.put(KEY_URL, baseUrl)
        store.put(KEY_TOKEN, box.seal(deviceToken.trim()))
        store.put(KEY_PAIRED, "1")
        forgetSession()
    }

    fun saveSession(userName: String, session: String) {
        store.put(KEY_USER, userName.trim().take(64))
        store.put(KEY_SESSION, box.seal(session))
    }

    fun forgetSession() { store.remove(KEY_SESSION) }

    /** Forgets the token and the session; the address stays. */
    fun forgetToken() {
        store.remove(KEY_TOKEN)
        store.remove(KEY_PAIRED)
        forgetSession()
    }

    companion object {
        const val KEY_URL = "monitor_url"
        const val KEY_TOKEN = "monitor_token_sealed"
        const val KEY_SESSION = "monitor_session_sealed"
        const val KEY_USER = "user_name"
        const val KEY_LESSONS = "show_lessons"
        const val KEY_REMOTE = "remote_enabled"
        const val KEY_ROUTE = "remote_route"
        const val KEY_RELAY = "relay_only"
        const val KEY_PAIRED = "paired_device"
        const val KEY_CACHE = "keep_last_answers"
        const val KEY_UPDATE_CHECK = "update_check_on_start"
        const val KEY_CHANNEL = "alert_channel"
        const val KEY_CHANNEL_LINK = "alert_channel_link_sealed"
    }
}
