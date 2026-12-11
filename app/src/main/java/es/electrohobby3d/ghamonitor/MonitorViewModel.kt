// TOOLS-GITHUB-ACTIONS-MONITOR-ANDROID - the state of every screen and the calls to the monitor, off the main thread.
// Copyright (C) 2026 JuanenRac (Electro Hobby 3D). GPL-3.0-or-later.
package es.electrohobby3d.ghamonitor

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import es.electrohobby3d.ghamonitor.core.AlertList
import es.electrohobby3d.ghamonitor.core.ApiConfig
import es.electrohobby3d.ghamonitor.core.ApiException
import es.electrohobby3d.ghamonitor.core.AppConfig
import es.electrohobby3d.ghamonitor.core.AuthState
import es.electrohobby3d.ghamonitor.core.AvailableUpdate
import es.electrohobby3d.ghamonitor.core.CacheOnlyTransport
import es.electrohobby3d.ghamonitor.core.CachingTransport
import es.electrohobby3d.ghamonitor.core.CallEntry
import es.electrohobby3d.ghamonitor.core.CallLog
import es.electrohobby3d.ghamonitor.core.ChannelLink
import es.electrohobby3d.ghamonitor.core.ConfigException
import es.electrohobby3d.ghamonitor.core.ConnectionPlan
import es.electrohobby3d.ghamonitor.core.DeepLink
import es.electrohobby3d.ghamonitor.core.Endpoint
import es.electrohobby3d.ghamonitor.core.ErrorKey
import es.electrohobby3d.ghamonitor.core.HttpUrlTransport
import es.electrohobby3d.ghamonitor.core.LessonList
import es.electrohobby3d.ghamonitor.core.LinkCheck
import es.electrohobby3d.ghamonitor.core.MonitorApi
import es.electrohobby3d.ghamonitor.core.MonitorSettings
import es.electrohobby3d.ghamonitor.core.MonitorUrl
import es.electrohobby3d.ghamonitor.core.NotifyChannel
import es.electrohobby3d.ghamonitor.core.PairCode
import es.electrohobby3d.ghamonitor.core.PairRequest
import es.electrohobby3d.ghamonitor.core.ProfileKind
import es.electrohobby3d.ghamonitor.core.ProfileProblem
import es.electrohobby3d.ghamonitor.core.ProfileRepository
import es.electrohobby3d.ghamonitor.core.Proposal
import es.electrohobby3d.ghamonitor.core.ProposalLink
import es.electrohobby3d.ghamonitor.core.ProposalList
import es.electrohobby3d.ghamonitor.core.RemoteProfile
import es.electrohobby3d.ghamonitor.core.ResponseCache
import es.electrohobby3d.ghamonitor.core.RetryingTransport
import es.electrohobby3d.ghamonitor.core.Route
import es.electrohobby3d.ghamonitor.core.RoutedMonitor
import es.electrohobby3d.ghamonitor.core.SettingsRepository
import es.electrohobby3d.ghamonitor.core.Summary
import es.electrohobby3d.ghamonitor.core.TeamHealth
import es.electrohobby3d.ghamonitor.core.Transport
import es.electrohobby3d.ghamonitor.core.UpdateCheck
import es.electrohobby3d.ghamonitor.core.UrlCheck
import es.electrohobby3d.ghamonitor.core.UrlProblem
import es.electrohobby3d.ghamonitor.core.loadSummary
import es.electrohobby3d.ghamonitor.core.sessionIsOver
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Notice { SETTINGS_SAVED, TOKEN_FORGOTTEN, CONNECTED, SIGNED_OUT, PROFILE_SAVED, PROFILE_DELETED, CHANNEL_SAVED, CACHE_CLEARED }

/** The proposal open on the screen: [linkMismatch] is true when it was opened by a link whose hash is not the content the monitor holds now. */
data class ProposalDetail(val proposal: Proposal, val linkMismatch: Boolean)

/** Which route of the monitor failed, through which way, and how long the app waited: what the screens say when something does not answer. */
data class ErrorDetail(val path: String, val elapsedMs: Long, val routeId: String)

data class UiState(
    val configProblem: Boolean = false,
    val settings: MonitorSettings = MonitorSettings("", ""),
    val tab: Int = 0,
    val loading: Boolean = false,
    val error: ErrorKey? = null,
    val errorDetail: ErrorDetail? = null,
    val notice: Notice? = null,
    val urlProblem: UrlProblem? = null,
    val pairUrlProblem: UrlProblem? = null,
    val pairDraft: PairRequest? = null,
    val profiles: List<RemoteProfile> = emptyList(),
    val profilesWithToken: Set<String> = emptySet(),
    val profileUrlProblem: UrlProblem? = null,
    val profileProblem: ProfileProblem? = null,
    val channelLinkBad: Boolean = false,
    val activeRoute: String = "",
    val auth: AuthState? = null,
    val summary: Summary? = null,
    val alerts: AlertList? = null,
    val alertLevel: String? = null,
    val repos: TeamHealth? = null,
    val repoFilter: String = "",
    val proposals: ProposalList? = null,
    val lessons: LessonList? = null,
    val proposalFilter: String? = null,
    val detail: ProposalDetail? = null,
    /** For each tab that shows the last picture because the monitor did not answer: the second (Unix time) that picture was read. */
    val staleAt: Map<Int, Long> = emptyMap(),
    val calls: List<CallEntry> = emptyList(),
    val waitSeconds: Int = 15,
    val slowAfterMs: Int = 4000,
    val showAbout: Boolean = false,
    val repository: String = "",
    val update: UpdateState = UpdateState.Idle,
)

class MonitorViewModel(app: Application) : AndroidViewModel(app) {
    companion object {
        const val PREFS = "ghamonitor_settings"

        /** A failure after which the last picture is worth showing: the monitor is slow, busy or out of reach. A refusal, a certificate problem or a lock-out is never hidden behind it. */
        val STALE_OK = setOf(ErrorKey.NETWORK, ErrorKey.TIMEOUT, ErrorKey.SERVER_ERROR, ErrorKey.BAD_RESPONSE)
    }

    private val config: AppConfig? = try {
        AppConfig.parse(app.assets.open("app_config.json").bufferedReader().use { it.readText() })
    } catch (e: ConfigException) {
        null
    } catch (e: IOException) {
        null
    }
    private val prefs = PreferencesStore(app.getSharedPreferences(PREFS, Context.MODE_PRIVATE))
    private val box = KeystoreBox()
    private val settingsRepo = SettingsRepository(
        prefs, box, showLessonsByDefault = config?.lessons?.enabledByDefault ?: false,
        remoteByDefault = config?.remote?.enabledByDefault ?: false, relayByDefault = config?.remote?.relayEnabledByDefault ?: false,
        cacheByDefault = config?.cache?.enabledByDefault ?: true, updateCheckByDefault = config?.update?.checkOnStartDefault ?: false,
    )
    private val profileRepo = ProfileRepository(prefs, box, maxProfiles = config?.remote?.maxProfiles ?: 8)
    private val callLog = CallLog(config?.callLog?.maxEntries ?: 20)
    private val updater: ApkUpdater? = config?.let { ApkUpdater(app, it.update) }

    private val _ui = MutableStateFlow(UiState(configProblem = config == null))
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    private var api: RoutedMonitor? = null
    private var cache: ResponseCache? = null      // the last answers of the monitor of the saved address; null while there is no address
    private var cacheOn = true

    init {
        reloadSettings()
        if (_ui.value.settings.updateCheckOnStart) checkForUpdate()
    }

    // ---- settings and signing in ----------------------------------------------------------------------------------------------------------------------

    /** Reads what is kept and makes a client for it; what was shown belonged to the settings before, so it goes. */
    private fun reloadSettings() {
        val cfg = config ?: return
        val settings = settingsRepo.load()
        val profiles = profileRepo.list()
        val home = if (settings.configured) Endpoint(ConnectionPlan.HOME, "", settings.baseUrl, settings.token) else null
        val remotes = if (settings.remoteEnabled) profiles.mapNotNull { profileRepo.endpoint(it) } else emptyList()
        val plan = ConnectionPlan.build(home, settings.remoteEnabled, remotes, settings.route)
        cacheOn = settings.cacheEnabled
        cache = if (settings.baseUrl.isEmpty()) null else ResponseCache(prefs, box, settings.baseUrl, cfg.cache.maxEntries, cfg.cache.maxAgeHours * 3600L, cfg.cache.maxBodyKb * 1024)
        api = if (plan.isEmpty()) null else RoutedMonitor(plan.map { routeFor(cfg, it, settings.session, plan.size > 1) }, cfg.remote.skipAfterFailureMs.toLong())
        _ui.update {
            it.copy(
                settings = settings, profiles = profiles, profilesWithToken = profiles.filter { p -> profileRepo.hasToken(p.id) }.map { p -> p.id }.toSet(), activeRoute = "", loading = false,
                auth = null, summary = null, alerts = null, repos = null, proposals = null, lessons = null, detail = null, staleAt = emptyMap(), errorDetail = null,
                waitSeconds = (cfg.api.readTimeoutMs / 1000).coerceAtLeast(1), slowAfterMs = cfg.api.slowAfterMs, repository = cfg.update.repository,
            )
        }
    }

    /**
     * One route: a remote one gets its own timeouts, its pin and a bounded retry of the reads; the home one is only probed briefly when there is another way to try, and otherwise retried a
     * little too. What a good read brings is kept for when the monitor does not answer later.
     */
    private fun routeFor(cfg: AppConfig, endpoint: Endpoint, session: String, hasAlternative: Boolean): Route {
        val timeouts = when {
            endpoint.remote -> ApiConfig(cfg.remote.connectTimeoutMs, cfg.remote.readTimeoutMs, cfg.api.maxResponseBytes)
            hasAlternative -> cfg.api.copy(connectTimeoutMs = cfg.remote.homeProbeConnectMs)
            else -> cfg.api
        }
        val base: Transport = HttpUrlTransport(timeouts, endpoint.pins)
        val retrying: Transport = when {
            endpoint.remote -> RetryingTransport(base, cfg.remote.attempts, cfg.remote.backoffMs.toLong())
            hasAlternative -> base
            else -> RetryingTransport(base, cfg.api.homeAttempts, cfg.api.homeBackoffMs.toLong())
        }
        val keeping = cache
        val transport: Transport = if (cacheOn && keeping != null) CachingTransport(retrying, keeping) else retrying
        return Route(endpoint.id, endpoint.name, MonitorApi(endpoint.baseUrl, endpoint.token, session, transport, cfg, endpoint.extraHeaders, callLog))
    }

    /** Keeps the address and the token, then asks the monitor who we are: that says whether the token is right and whether it also asks a person to sign in. */
    fun saveSettings(url: String, token: String) {
        when (val checked = MonitorUrl.check(url)) {
            is UrlCheck.Bad -> _ui.update { it.copy(urlProblem = checked.reason, notice = null) }
            is UrlCheck.Good -> {
                if (token.isNotBlank() || checked.base != _ui.value.settings.baseUrl) clearCache()
                settingsRepo.save(checked.base, token)
                reloadSettings()
                _ui.update { it.copy(urlProblem = null, notice = Notice.SETTINGS_SAVED, error = null) }
                if (api != null) checkConnection()
            }
        }
    }

    /**
     * Pairs this phone with the monitor by the one-use code its screen shows. [linkText] can be the pairing link, the link that opens the app, the address of the monitor or the code itself;
     * [codeText] the code when the address was typed apart. The monitor gives back a token that belongs to this phone alone: it is kept sealed and the long access token is never typed.
     */
    fun pair(linkText: String, codeText: String) {
        val cfg = config ?: return
        val parsed = PairCode.parse(linkText, cfg.pair)
        val code = parsed?.code ?: PairCode.normalize(codeText, cfg.pair)
        if (code == null) {
            _ui.update { it.copy(error = ErrorKey.PAIR_WRONG, errorDetail = null, notice = null) }
            return
        }
        val typed = (parsed?.address?.takeIf { it.isNotEmpty() } ?: if (parsed == null) linkText.trim() else "").ifEmpty { _ui.value.settings.baseUrl }
        when (val checked = MonitorUrl.check(typed)) {
            is UrlCheck.Bad -> _ui.update { it.copy(pairUrlProblem = checked.reason, error = null, errorDetail = null, notice = null) }
            is UrlCheck.Good -> {
                _ui.update { it.copy(pairUrlProblem = null, loading = true, error = null, errorDetail = null, notice = null) }
                val client = MonitorApi(checked.base, "", "", HttpUrlTransport(ApiConfig(cfg.pair.connectTimeoutMs, cfg.pair.readTimeoutMs, cfg.api.maxResponseBytes)), cfg, callLog = callLog)
                viewModelScope.launch {
                    val result: Result<es.electrohobby3d.ghamonitor.core.PairResult> = withContext(Dispatchers.IO) {
                        try {
                            Result.success(client.pair(code))
                        } catch (e: ApiException) {
                            Result.failure(e)
                        } catch (e: Exception) {
                            Result.failure(ApiException(ErrorKey.UNKNOWN))
                        }
                    }
                    val paired = result.getOrNull()
                    if (paired != null) {
                        clearCache()
                        settingsRepo.savePaired(checked.base, paired.token)
                        reloadSettings()
                        _ui.update { it.copy(pairDraft = null, calls = callLog.snapshot()) }
                        checkConnection()
                    } else {
                        failed(result.exceptionOrNull() as? ApiException ?: ApiException(ErrorKey.UNKNOWN))
                    }
                }
            }
        }
    }

    fun checkConnection() {
        call({ it.me() }) { auth ->
            // /api/auth/me answers 200 for a session that ran out: forget it, or the settings would keep saying "signed in" and offer no way to sign in again
            val over = sessionIsOver(auth, _ui.value.settings.session)
            if (over) {
                settingsRepo.forgetSession()
                reloadSettings()
            }
            val problem = if (auth.bootstrap) ErrorKey.BOOTSTRAP else if (over) ErrorKey.SIGN_IN else null
            _ui.update { it.copy(auth = auth, notice = if (auth.needsSignIn) null else Notice.CONNECTED, error = problem) }
        }
    }

    /** The password goes to the monitor and nowhere else; what is kept is the session it gives back, sealed. */
    fun signIn(user: String, password: String) {
        if (user.isBlank() || password.isEmpty()) {
            _ui.update { it.copy(error = ErrorKey.INVALID_CREDENTIALS, errorDetail = null, notice = null) }
            return
        }
        call({ it.login(user.trim(), password) }) { session ->
            clearCache()      // what was kept belonged to nobody or to another person
            settingsRepo.saveSession(session.user, session.token)
            reloadSettings()
            checkConnection()
        }
    }

    fun signOut() {
        val client = api
        clearCache()
        settingsRepo.forgetSession()
        reloadSettings()
        _ui.update { it.copy(notice = Notice.SIGNED_OUT, error = null) }
        if (client != null) {
            viewModelScope.launch(Dispatchers.IO) {
                try {
                    client.ask { it.logout() }
                } catch (e: ApiException) {
                    // the session is gone from this phone either way; the monitor ends it by itself when it runs out
                }
            }
        }
    }

    // ---- remote access: the master switch, the choice of route and the remote servers -------------------------------------------------------------------

    fun setRemoteEnabled(on: Boolean) {
        settingsRepo.setRemoteEnabled(on)
        reloadSettings()
    }

    /** "auto", "home" or the id of a remote server. */
    fun setRoute(choice: String) {
        settingsRepo.setRoute(choice)
        reloadSettings()
    }

    /** Remembers the chat the monitor sends its alerts to and the link that opens it; a link that cannot be opened safely is refused. */
    fun saveChannel(channel: NotifyChannel, link: String) {
        when (val checked = ChannelLink.check(link)) {
            is LinkCheck.Bad -> _ui.update { it.copy(channelLinkBad = true, notice = null) }
            is LinkCheck.Good -> {
                settingsRepo.setChannel(channel, checked.link)
                reloadSettings()
                _ui.update { it.copy(channelLinkBad = false, notice = Notice.CHANNEL_SAVED, error = null) }
            }
        }
    }

    /** Only records the choice: the monitor has no push service yet, so nothing is sent or received. */
    fun setRelay(on: Boolean) {
        settingsRepo.setRelay(on)
        reloadSettings()
    }

    /** Checks the address for its kind, then keeps the server. [id] blank makes a new one. */
    fun saveProfile(
        id: String, name: String, kind: ProfileKind, url: String, token: String, pin: String, headerName: String, headerValue: String, headerName2: String = "", headerValue2: String = "",
    ) {
        when (val checked = MonitorUrl.checkRemote(kind, url)) {
            is UrlCheck.Bad -> _ui.update { it.copy(profileUrlProblem = checked.reason, profileProblem = null, notice = null) }
            is UrlCheck.Good -> {
                val problem = profileRepo.save(id, name, kind, checked.base, token, pin, headerName, headerValue, headerName2, headerValue2)
                reloadSettings()
                _ui.update { it.copy(profileUrlProblem = null, profileProblem = problem, notice = if (problem == null) Notice.PROFILE_SAVED else null, error = null) }
            }
        }
    }

    fun deleteProfile(id: String) {
        profileRepo.delete(id)
        if (_ui.value.settings.route == id) settingsRepo.setRoute(ConnectionPlan.AUTO)
        reloadSettings()
        _ui.update { it.copy(notice = Notice.PROFILE_DELETED, error = null) }
    }

    fun forgetToken() {
        clearCache()
        settingsRepo.forgetToken()
        reloadSettings()
        _ui.update { it.copy(notice = Notice.TOKEN_FORGOTTEN, error = null) }
    }

    // ---- the last answers, kept for when the monitor does not answer -----------------------------------------------------------------------------------

    /** Turning it off also throws away what was kept. */
    fun setCacheEnabled(on: Boolean) {
        settingsRepo.setCacheEnabled(on)
        if (!on) clearCache()
        reloadSettings()
    }

    fun clearCache() {
        cache?.clear()
        _ui.update { it.copy(staleAt = emptyMap()) }
    }

    fun clearCacheByHand() {
        clearCache()
        _ui.update { it.copy(notice = Notice.CACHE_CLEARED) }
    }

    // ---- calls ----------------------------------------------------------------------------------------------------------------------------------------

    /** What a call gave: the value, and when the monitor did not answer, the failure and (if the value is the last picture) the time it was read. */
    private class Outcome<T>(val value: T?, val failure: ApiException?, val staleAt: Long)

    /** The same question asked of what was kept: the last picture, or null when it is not all there. */
    private fun <T> fromCache(block: (MonitorApi) -> T, failure: ApiException): Outcome<T> {
        val cfg = config
        val keeping = cache
        if (cfg != null && keeping != null && cacheOn && failure.key in STALE_OK) {
            val transport = CacheOnlyTransport(keeping)
            val value = try {
                block(MonitorApi("", "", "", transport, cfg))
            } catch (e: ApiException) {
                null
            }
            if (value != null && transport.oldestSeconds > 0) return Outcome<T>(value, failure, transport.oldestSeconds)
        }
        return Outcome<T>(null, failure, 0)
    }

    /**
     * Runs [block] with the client off the main thread; [done] runs on the main one. Any failure ends in [UiState.error]. With a [tab], a monitor that does not answer shows that tab's
     * last picture (with the time it was read) when there is one, and still says what failed.
     */
    private fun <T> call(block: (MonitorApi) -> T, tab: Int? = null, done: (T) -> Unit) {
        val client = api
        if (client == null) {
            _ui.update { it.copy(error = ErrorKey.NOT_CONFIGURED, errorDetail = null) }
            return
        }
        _ui.update { it.copy(loading = true, error = null, errorDetail = null) }
        viewModelScope.launch {
            val outcome: Outcome<T> = withContext(Dispatchers.IO) {
                try {
                    Outcome<T>(client.ask(block), null, 0)
                } catch (e: ApiException) {
                    if (tab != null) fromCache(block, e) else Outcome<T>(null, e, 0)
                } catch (e: Exception) {
                    Outcome<T>(null, ApiException(ErrorKey.UNKNOWN), 0)
                }
            }
            if (client !== api) return@launch      // the settings changed while the monitor was being asked
            val value = outcome.value
            if (value != null) {
                _ui.update {
                    val marked = if (tab == null) it.staleAt else if (outcome.staleAt > 0) it.staleAt + (tab to outcome.staleAt) else it.staleAt - tab
                    it.copy(loading = false, activeRoute = if (outcome.failure == null) client.activeId else it.activeRoute, staleAt = marked, calls = callLog.snapshot())
                }
                done(value)
                outcome.failure?.let { problem -> _ui.update { it.copy(error = problem.key, errorDetail = detailOf(problem)) } }
            } else {
                failed(outcome.failure ?: ApiException(ErrorKey.UNKNOWN))
            }
        }
    }

    private fun detailOf(e: ApiException): ErrorDetail? = if (e.path.isEmpty()) null else ErrorDetail(e.path, e.elapsedMs, e.routeId)

    /** A session that ran out is forgotten, and the settings show the sign-in again. */
    private fun failed(e: ApiException) {
        if (e.key == ErrorKey.SIGN_IN) {
            settingsRepo.forgetSession()
            reloadSettings()
            _ui.update { it.copy(auth = AuthState(teamMode = true, authenticated = false, bootstrap = false, user = "", role = "")) }
        }
        _ui.update { it.copy(loading = false, error = e.key, errorDetail = detailOf(e), notice = null, calls = callLog.snapshot()) }
    }

    /** A failure that has no route to tell (a summary part, a sign-in): the key alone. */
    private fun failed(key: ErrorKey) = failed(ApiException(key))

    /** With no answer at all from a route the summary is thrown as a failure, so the next route is tried; a summary that has some parts is shown as it is. */
    fun refreshSummary() = call({ api -> loadSummary(api).also { if (it.health == null && it.error in RoutedMonitor.FALLBACK) throw ApiException(it.error!!, path = it.problems.firstOrNull()?.path.orEmpty(), elapsedMs = it.problems.firstOrNull()?.elapsedMs ?: 0) } }, MainActivity.TAB_SUMMARY) { data ->
        if (data.error == ErrorKey.SIGN_IN) failed(ErrorKey.SIGN_IN) else _ui.update { it.copy(summary = data) }
    }

    fun loadAlerts() {
        val level = _ui.value.alertLevel
        // an answer for a filter that is no longer chosen is dropped: it can arrive after the newer one
        call({ it.alerts(level) }, MainActivity.TAB_ALERTS) { list -> _ui.update { if (it.alertLevel == level) it.copy(alerts = list) else it } }
    }

    fun setAlertLevel(level: String?) {
        _ui.update { it.copy(alertLevel = level, alerts = null) }
        loadAlerts()
    }

    fun loadRepos(filter: String = _ui.value.repoFilter) {
        val text = filter.trim().take(80)
        _ui.update { it.copy(repoFilter = text) }
        call({ it.teamHealth(text) }, MainActivity.TAB_REPOS) { team -> _ui.update { if (it.repoFilter == text) it.copy(repos = team) else it } }
    }

    fun loadProposals() = call({ it.proposals() }) { list -> _ui.update { it.copy(proposals = list) } }

    fun loadLessons() = call({ it.lessons() }) { list -> _ui.update { it.copy(lessons = list) } }

    /** Tries again what the tab that is open asks of the monitor. */
    fun retry() {
        when (_ui.value.tab) {
            MainActivity.TAB_SUMMARY -> refreshSummary()
            MainActivity.TAB_ALERTS -> loadAlerts()
            MainActivity.TAB_REPOS -> loadRepos()
            MainActivity.TAB_PROPOSALS -> loadProposals()
            MainActivity.TAB_LESSONS -> loadLessons()
            else -> checkConnection()
        }
    }

    /** The lessons tab is only there when this is on; turning it off forgets what was read. */
    fun setShowLessons(on: Boolean) {
        settingsRepo.setShowLessons(on)
        _ui.update { it.copy(settings = it.settings.copy(showLessons = on), lessons = null) }
    }

    fun setProposalFilter(status: String?) { _ui.update { it.copy(proposalFilter = status) } }

    fun openProposal(proposal: Proposal) { _ui.update { it.copy(detail = ProposalDetail(proposal, false)) } }

    private fun openLinked(link: ProposalLink) = call({ it.proposals() }) { list ->
        val found = list.items.firstOrNull { it.id == link.proposalId }
        _ui.update { s ->
            if (found == null) s.copy(proposals = list, error = ErrorKey.NOT_FOUND) else s.copy(proposals = list, detail = ProposalDetail(found, !DeepLink.matches(link, found)))
        }
    }

    fun closeProposal() { _ui.update { it.copy(detail = null) } }

    // ---- updating the app from its own releases ---------------------------------------------------------------------------------------------------------

    fun setUpdateCheckOnStart(on: Boolean) {
        settingsRepo.setUpdateCheckOnStart(on)
        _ui.update { it.copy(settings = it.settings.copy(updateCheckOnStart = on)) }
    }

    fun showAbout(show: Boolean) { _ui.update { it.copy(showAbout = show) } }

    /** Asks the releases of the repository of the app; only reads, never downloads. */
    fun checkForUpdate() {
        val worker = updater ?: return
        if (_ui.value.update is UpdateState.Checking || _ui.value.update is UpdateState.Downloading) return
        _ui.update { it.copy(update = UpdateState.Checking) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { worker.check() }
            _ui.update {
                it.copy(
                    update = when (result) {
                        is UpdateCheck.UpToDate -> UpdateState.UpToDate
                        is UpdateCheck.Available -> UpdateState.Available(result.update)
                        is UpdateCheck.Failed -> UpdateState.Failed(result.problem)
                    },
                )
            }
        }
    }

    /** Called only when the person presses the button: downloads, checks, and opens the installer of the system (or the page where the permission to install is given). */
    fun downloadAndInstall() {
        val worker = updater ?: return
        val offered: AvailableUpdate = when (val state = _ui.value.update) {
            is UpdateState.Available -> state.update
            is UpdateState.NeedsPermission -> state.update
            else -> return
        }
        _ui.update { it.copy(update = UpdateState.Downloading(offered, 0)) }
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                worker.download(offered) { percent -> _ui.update { s -> if (s.update is UpdateState.Downloading) s.copy(update = UpdateState.Downloading(offered, percent)) else s } }
            }
            val file = outcome.file
            if (file == null) {
                _ui.update { it.copy(update = UpdateState.Failed(outcome.problem ?: es.electrohobby3d.ghamonitor.core.UpdateProblem.STORAGE)) }
            } else if (worker.canInstall()) {
                _ui.update { it.copy(update = UpdateState.Installing(offered)) }
                worker.launchInstaller(file)
            } else {
                _ui.update { it.copy(update = UpdateState.NeedsPermission(offered)) }
            }
        }
    }

    fun openInstallPermission() { updater?.openInstallPermissionSettings() }

    /**
     * Called when the app comes back to the front. Back from the page where the permission to install is given, the file that was already downloaded is checked again and the installer opened;
     * back from the installer without having installed, the offer is shown again.
     */
    fun resumed() {
        val worker = updater ?: return
        when (val state = _ui.value.update) {
            is UpdateState.NeedsPermission -> {
                if (!worker.canInstall()) return
                val file = worker.cachedInstallable()
                if (file == null) {
                    _ui.update { it.copy(update = UpdateState.Failed(es.electrohobby3d.ghamonitor.core.UpdateProblem.CACHE_GONE)) }
                } else {
                    _ui.update { it.copy(update = UpdateState.Installing(state.update)) }
                    worker.launchInstaller(file)
                }
            }
            is UpdateState.Installing -> _ui.update { it.copy(update = UpdateState.Available(state.update)) }
            else -> Unit
        }
    }

    // ---- navigation -----------------------------------------------------------------------------------------------------------------------------------

    fun selectTab(tab: Int) { _ui.update { it.copy(tab = tab, error = null, errorDetail = null, notice = null, detail = null, showAbout = false) } }

    /** A link (ghamon://proposal/... or ghamon://pair?...): open what it names. A link never decides anything: a pairing link only fills in the fields and waits for the person to press Pair. */
    fun handleIntent(intent: Intent?) {
        val text = intent?.dataString
        val cfg = config
        if (cfg != null && text != null && text.startsWith("ghamon://pair", ignoreCase = true)) {
            val request = PairCode.parse(text, cfg.pair) ?: return
            _ui.update { it.copy(tab = MainActivity.TAB_SETTINGS, pairDraft = request, error = null, errorDetail = null, notice = null, detail = null, showAbout = false) }
            return
        }
        val link = DeepLink.parse(text) ?: return
        selectTab(MainActivity.TAB_PROPOSALS)
        openLinked(link)
    }
}
