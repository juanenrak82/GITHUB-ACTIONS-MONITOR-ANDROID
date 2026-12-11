// TOOLS-GITHUB-ACTIONS-MONITOR-ANDROID - the summary screen asks several things; each one succeeds or fails by itself.
// Copyright (C) 2026 JuanenRac (Electro Hobby 3D). GPL-3.0-or-later.
package es.electrohobby3d.ghamonitor.core

/** One part of the summary that failed: what went wrong, which route of the monitor it was and how long the app waited. */
data class CallProblem(val key: ErrorKey, val path: String, val elapsedMs: Long)

/** A part that failed is null and the others are shown; [error] is the failure to tell and [problems] lists every part that failed with its route and its wait. */
data class Summary(
    val health: Health?,
    val alerts: AlertList?,
    val team: TeamHealth?,
    val accounts: List<Account>,
    val error: ErrorKey?,
    val takenAtSeconds: Long,
    val problems: List<CallProblem> = emptyList(),
)

/** With one of these there is no point in asking the rest: it would only add wrong tries, and the monitor locks a phone out after a few. */
private val STOPPERS = setOf(ErrorKey.NETWORK, ErrorKey.TIMEOUT, ErrorKey.TLS_UNTRUSTED, ErrorKey.TLS_PIN, ErrorKey.UNAUTHORIZED, ErrorKey.HOST_NOT_ALLOWED, ErrorKey.LOCKED)

fun loadSummary(api: MonitorApi, nowSeconds: Long = System.currentTimeMillis() / 1000): Summary {
    var first: ErrorKey? = null
    val problems = ArrayList<CallProblem>()
    fun <T> part(block: () -> T): T? = try {
        block()
    } catch (e: ApiException) {
        if (first == null || e.key == ErrorKey.SIGN_IN) first = e.key
        problems.add(CallProblem(e.key, e.path, e.elapsedMs))
        null
    }
    val health = part { api.health() }
    if (health == null && first in STOPPERS) return Summary(null, null, null, emptyList(), first, nowSeconds, problems)
    if (health?.lite == true) return Summary(health, null, null, emptyList(), null, nowSeconds, problems)
    val alerts = part { api.alerts(muted = "hide") }
    if (alerts == null && first in STOPPERS) return Summary(health, null, null, emptyList(), first, nowSeconds, problems)
    val team = part { api.teamHealth() }
    val accounts = part { api.accounts() } ?: emptyList()
    return Summary(health, alerts, team, accounts, first, nowSeconds, problems)
}
