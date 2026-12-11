// TOOLS-GITHUB-ACTIONS-MONITOR-ANDROID - the tuned values of the app, read from assets/app_config.json (nothing tuned lives in the code).
// Copyright (C) 2026 JuanenRac (Electro Hobby 3D). GPL-3.0-or-later.
package es.electrohobby3d.ghamonitor.core

import org.json.JSONException
import org.json.JSONObject

/** The file is damaged or lacks something the app cannot work without. */
class ConfigException(message: String) : Exception(message)

/**
 * The timeouts of the home address. A read that loses the network is tried [homeAttempts] times in all, pausing [homeBackoffMs] times the number of the attempt; an answer slower than
 * [slowAfterMs] is marked as slow in the list of the last calls.
 */
data class ApiConfig(
    val connectTimeoutMs: Int,
    val readTimeoutMs: Int,
    val maxResponseBytes: Int,
    val homeAttempts: Int = 2,
    val homeBackoffMs: Int = 600,
    val slowAfterMs: Int = 4000,
)

data class PushConfig(
    val enabledByDefault: Boolean,
    val onlyLevel: Level,
    val maxTitleChars: Int,
    val rememberAlertIds: Int,
    val channelId: String,
)

/** The lessons tab is off until the person turns it on in the settings; [maxShown] caps how many lessons one list shows. */
data class LessonsConfig(val enabledByDefault: Boolean, val maxShown: Int)

data class DeepLinkConfig(val scheme: String, val host: String)

/**
 * The remote connections (a private network, a tunnel or an open port). They are off until the person turns them on; [homeProbeConnectMs] is how long the home address
 * gets before the next route is tried; [attempts] and [backoffMs] are how a read is repeated when the network drops; [skipAfterFailureMs] is how long a route that failed is left alone.
 */
data class RemoteConfig(
    val enabledByDefault: Boolean,
    val maxProfiles: Int,
    val connectTimeoutMs: Int,
    val readTimeoutMs: Int,
    val homeProbeConnectMs: Int,
    val attempts: Int,
    val backoffMs: Int,
    val skipAfterFailureMs: Int,
    val relayEnabledByDefault: Boolean,
)

/** The pairing with a one-use code: the code is [codeLength] characters of [alphabet] (the monitor makes it), and the timeouts of the one request that spends it. */
data class PairConfig(val codeLength: Int, val alphabet: String, val connectTimeoutMs: Int, val readTimeoutMs: Int)

/** The last answers kept sealed on the phone for when the monitor does not answer: how many, and for how long they are still shown. */
data class CacheConfig(val enabledByDefault: Boolean, val maxEntries: Int, val maxAgeHours: Int, val maxBodyKb: Int)

/** How many of the last calls the connection details list. */
data class CallLogConfig(val maxEntries: Int)

/**
 * The update of the app from the releases of its own repository: [repository] and [assetName] are the only place and file it trusts, [allowedHosts] are the hosts a download may
 * go through, [maxApkBytes] caps the download and [checkOnStartDefault] is off: nothing is asked of GitHub until the person turns it on or presses the button. [allowPrerelease] is on
 * while every release of the app is a pre-release (the "latest" route of GitHub finds none of them).
 */
data class UpdateConfig(
    val repository: String,
    val assetName: String,
    val checkOnStartDefault: Boolean,
    val allowPrerelease: Boolean,
    val maxApkBytes: Long,
    val connectTimeoutMs: Int,
    val readTimeoutMs: Int,
    val allowedHosts: List<String>,
)

data class AppConfig(
    val api: ApiConfig,
    val endpoints: Map<String, String>,
    val push: PushConfig,
    val lessons: LessonsConfig,
    val deepLink: DeepLinkConfig,
    val remote: RemoteConfig,
    val pair: PairConfig,
    val cache: CacheConfig,
    val callLog: CallLogConfig,
    val update: UpdateConfig,
) {
    /** The path of an endpoint of the monitor. */
    fun path(name: String): String = endpoints[name] ?: throw ConfigException("no endpoint named $name")

    companion object {
        /** Names every endpoint the app calls: a file without one is refused when it is read, not when the screen opens. */
        val REQUIRED_ENDPOINTS = listOf("auth_me", "login", "logout", "health", "accounts", "alerts", "team_health", "proposals", "lessons", "pair_redeem")
        private val SEGMENT = Regex("^[A-Za-z0-9_.-]{1,100}\$")
        private val PATH = Regex("^/api/[A-Za-z0-9_/-]{1,150}\$")
        private val REPOSITORY = Regex("^[A-Za-z0-9_.-]{1,60}/[A-Za-z0-9_.-]{1,100}\$")
        private val HOST = Regex("^[a-z0-9.-]{3,100}\$")
        private val ALPHABET = Regex("^[A-Z0-9]{8,64}\$")

        fun parse(text: String): AppConfig {
            try {
                val root = JSONObject(text)
                val api = root.getJSONObject("api")
                val endpoints = root.getJSONObject("endpoints")
                val push = root.getJSONObject("push")
                val lessons = root.getJSONObject("lessons")
                val link = root.getJSONObject("deep_link")
                val remote = root.getJSONObject("remote")
                val pair = root.getJSONObject("pair")
                val cache = root.getJSONObject("cache")
                val callLog = root.getJSONObject("call_log")
                val update = root.getJSONObject("update")
                val map = LinkedHashMap<String, String>()
                for (name in REQUIRED_ENDPOINTS) {
                    val value = endpoints.getString(name)
                    if (!PATH.matches(value)) throw ConfigException("endpoint $name is not a path of the API of the monitor")
                    map[name] = value
                }
                val level = Level.parse(push.getString("only_level")) ?: throw ConfigException("push.only_level is not a level")
                val repository = update.getString("repository").also { if (!REPOSITORY.matches(it)) throw ConfigException("update.repository is not owner/name") }
                val assetName = update.getString("asset_name").also { if (!SEGMENT.matches(it) || !it.endsWith(".apk")) throw ConfigException("update.asset_name is not an apk file name") }
                val hosts = update.getJSONArray("allowed_hosts").let { array -> (0 until array.length()).map { array.getString(it) } }
                if (hosts.isEmpty() || hosts.any { !HOST.matches(it) }) throw ConfigException("update.allowed_hosts is not a list of host names")
                val alphabet = pair.getString("alphabet").also { if (!ALPHABET.matches(it) || it.toSet().size != it.length) throw ConfigException("pair.alphabet is not a set of capital letters and digits") }
                return AppConfig(
                    api = ApiConfig(
                        connectTimeoutMs = ranged(api.getInt("connect_timeout_ms"), 500, 120_000, "connect_timeout_ms"),
                        readTimeoutMs = ranged(api.getInt("read_timeout_ms"), 500, 300_000, "read_timeout_ms"),
                        maxResponseBytes = ranged(api.getInt("max_response_bytes"), 10_000, 50_000_000, "max_response_bytes"),
                        homeAttempts = ranged(api.optInt("home_attempts", 2), 1, 5, "home_attempts"),
                        homeBackoffMs = ranged(api.optInt("home_backoff_ms", 600), 0, 10_000, "home_backoff_ms"),
                        slowAfterMs = ranged(api.optInt("slow_after_ms", 4000), 200, 120_000, "slow_after_ms"),
                    ),
                    endpoints = map,
                    push = PushConfig(
                        enabledByDefault = push.getBoolean("enabled_by_default"),
                        onlyLevel = level,
                        maxTitleChars = ranged(push.getInt("max_title_chars"), 10, 300, "max_title_chars"),
                        rememberAlertIds = ranged(push.getInt("remember_alert_ids"), 10, 5000, "remember_alert_ids"),
                        channelId = push.getString("channel_id").also { if (!SEGMENT.matches(it)) throw ConfigException("bad channel id") },
                    ),
                    lessons = LessonsConfig(lessons.getBoolean("enabled_by_default"), ranged(lessons.getInt("max_shown"), 1, 500, "max_shown")),
                    deepLink = DeepLinkConfig(link.getString("scheme"), link.getString("host")),
                    remote = RemoteConfig(
                        enabledByDefault = remote.getBoolean("enabled_by_default"),
                        maxProfiles = ranged(remote.getInt("max_profiles"), 1, 20, "max_profiles"),
                        connectTimeoutMs = ranged(remote.getInt("connect_timeout_ms"), 500, 120_000, "remote.connect_timeout_ms"),
                        readTimeoutMs = ranged(remote.getInt("read_timeout_ms"), 500, 300_000, "remote.read_timeout_ms"),
                        homeProbeConnectMs = ranged(remote.getInt("home_probe_connect_ms"), 200, 30_000, "home_probe_connect_ms"),
                        attempts = ranged(remote.getInt("attempts"), 1, 5, "attempts"),
                        backoffMs = ranged(remote.getInt("backoff_ms"), 0, 10_000, "backoff_ms"),
                        skipAfterFailureMs = ranged(remote.getInt("skip_after_failure_ms"), 0, 600_000, "skip_after_failure_ms"),
                        relayEnabledByDefault = remote.getBoolean("relay_enabled_by_default"),
                    ),
                    pair = PairConfig(
                        codeLength = ranged(pair.getInt("code_length"), 6, 32, "pair.code_length"),
                        alphabet = alphabet,
                        connectTimeoutMs = ranged(pair.getInt("connect_timeout_ms"), 500, 120_000, "pair.connect_timeout_ms"),
                        readTimeoutMs = ranged(pair.getInt("read_timeout_ms"), 500, 300_000, "pair.read_timeout_ms"),
                    ),
                    cache = CacheConfig(cache.getBoolean("enabled_by_default"), ranged(cache.getInt("max_entries"), 1, 100, "cache.max_entries"), ranged(cache.getInt("max_age_hours"), 1, 24 * 90, "cache.max_age_hours"), ranged(cache.getInt("max_body_kb"), 16, 4096, "cache.max_body_kb")),
                    callLog = CallLogConfig(ranged(callLog.getInt("max_entries"), 5, 100, "call_log.max_entries")),
                    update = UpdateConfig(
                        repository = repository,
                        assetName = assetName,
                        checkOnStartDefault = update.getBoolean("check_on_start_default"),
                        allowPrerelease = update.getBoolean("allow_prerelease"),
                        maxApkBytes = ranged(update.getInt("max_apk_mb"), 1, 200, "update.max_apk_mb") * 1_048_576L,
                        connectTimeoutMs = ranged(update.getInt("connect_timeout_ms"), 500, 120_000, "update.connect_timeout_ms"),
                        readTimeoutMs = ranged(update.getInt("read_timeout_ms"), 500, 300_000, "update.read_timeout_ms"),
                        allowedHosts = hosts,
                    ),
                )
            } catch (e: JSONException) {
                throw ConfigException("app_config.json: " + (e.message ?: "unreadable"))
            }
        }

        private fun ranged(value: Int, low: Int, high: Int, name: String): Int {
            if (value !in low..high) throw ConfigException("$name must be between $low and $high")
            return value
        }
    }
}
