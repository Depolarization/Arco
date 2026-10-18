package com.gimw.arco.ui.login

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gimw.arco.data.auth.AuthHttp
import com.gimw.arco.data.auth.AuthManager
import com.gimw.arco.data.auth.CredentialStore
import com.gimw.arco.data.auth.DeviceIdProvider
import com.gimw.arco.data.keepalive.AutostartPreference
import com.gimw.arco.data.keepalive.cancelKeepAlive
import com.gimw.arco.data.keepalive.scheduleKeepAlive
import com.gimw.arco.data.local.LocalRepository
import com.gimw.arco.data.settings.DEFAULT_CLOUD_SYNC_INTERVAL_DAYS
import com.gimw.arco.data.settings.SettingsPreferences
import com.gimw.arco.data.cloud.CloudAccess
import com.gimw.arco.data.cloud.CloudResultStore
import com.gimw.arco.data.sync.CloudRestoreOutcome
import com.gimw.arco.data.sync.SyncOrchestrator
import com.gimw.arco.data.sync.SyncOutcome
import com.gimw.arco.data.update.AppVersionRepository
import com.gimw.arco.data.update.UpdateChecker
import com.gimw.arco.data.update.UpdateResult
import com.gimw.arco.domain.sync.CloudSyncInterval
import com.gimw.arco.domain.sync.EVENT_SYNC_COOLDOWN_MS
import com.gimw.arco.domain.sync.shouldAllowManualCloudSync
import com.gimw.arco.domain.sync.shouldTriggerEventSync
import com.gimw.arco.platform.ArcoLog
import com.gimw.arco.platform.ArcoRuntime
import com.gimw.arco.ui.navigation.ArcoNavHostRoot
import com.gimw.arco.ui.sync.CloudRestore
import com.gimw.arco.ui.sync.CloudStatus
import com.gimw.arco.ui.sync.FailureKind
import com.gimw.arco.ui.sync.LocalCloudRestoreAction
import com.gimw.arco.ui.sync.CloudLastUpload
import com.gimw.arco.ui.sync.LocalCloudStatus
import com.gimw.arco.ui.sync.LocalSyncActions
import com.gimw.arco.ui.sync.LocalSyncState
import com.gimw.arco.ui.sync.SyncActions
import com.gimw.arco.ui.sync.SyncUiState
import com.gimw.arco.ui.update.LocalUpdateActions
import com.gimw.arco.ui.update.LocalUpdateState
import com.gimw.arco.ui.update.UpdateDialogHost
import com.gimw.arco.ui.update.UpdateUiActions
import com.gimw.arco.ui.update.UpdateUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import com.gimw.arco.shared.generated.Res
import com.gimw.arco.shared.generated.*
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

class GateViewModel : ViewModel() {

    val authManager: AuthManager = AuthManager(
        deviceIdProvider = DeviceIdProvider(),
        credentialStore = CredentialStore(),
        http = AuthHttp(),
    )
    private val local = LocalRepository()
    private val settings = SettingsPreferences()
    private val orchestrator = SyncOrchestrator.get()

    private val _accounts = MutableStateFlow<List<ArcoAccount>>(emptyList())
    val accounts: StateFlow<List<ArcoAccount>> = _accounts.asStateFlow()

    sealed interface GateState {
        data object Login : GateState
        data class Main(val showLoginOverlay: Boolean) : GateState
    }

    private val _gateState = MutableStateFlow<GateState>(GateState.Login)
    val gateState: StateFlow<GateState> = _gateState.asStateFlow()

    private val _syncState = MutableStateFlow<SyncUiState>(SyncUiState.Idle(null))
    val syncState: StateFlow<SyncUiState> = _syncState.asStateFlow()

    private val autostartPref = AutostartPreference()
    private val _autostart = MutableStateFlow(false)
    val autostart: StateFlow<Boolean> = _autostart.asStateFlow()

    private val versionRepository = AppVersionRepository()
    private val updateChecker = UpdateChecker(
        OkHttpClient(),
        Json { ignoreUnknownKeys = true },
        ArcoRuntime.platform.versionName,
        ArcoRuntime.platform.versionCode,
    )
    private val _updateState = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val updateState: StateFlow<UpdateUiState> = _updateState.asStateFlow()

    /**
     * 云通道判据（换库后的运行期判据，取代原先的编译期常量）：Edge Function 可达 ∧ JWT 获取成功。
     * 判定缓存住在 [CloudAccess]（进程内共享），本 VM 只在登录态变化时触发探测。
     */
    val cloudReady: StateFlow<Boolean> = CloudAccess.Shared.availability

    private var reactivateUid: String? = null

    init {
        viewModelScope.launch {
            refreshAccounts()
            if (authManager.activeAccountKey() != null) {
                _gateState.value = GateState.Main(false)
                scheduleKeepAlive()
                reloadSyncIdle()
                probeCloudChannel()
            } else {
                _gateState.value = GateState.Login
            }
        }
        viewModelScope.launch {
            versionRepository.recordCurrent(ArcoRuntime.platform.versionName, ArcoRuntime.platform.versionCode)
            runUpdateCheck(manual = false)
        }
        viewModelScope.launch {
            autostartPref.enabled.collect { _autostart.value = it }
        }
    }

    private suspend fun refreshAccounts() {
        val keys = authManager.savedAccountKeys()
        val activeKey = authManager.activeAccountKey()
        val creds = keys.mapNotNull { k ->
            authManager.loadCredential(k)?.let { k to it }
        }
        val profiles = local.listProfiles().associateBy { it.gameUid }
        // 🔴 账号列表 = 仅「持有凭据」的账号（用户裁决 2026-10-13）：登出后该账号**立即从列表移除**；
        //    其本地数据（matches / level_stats / profiles 均按 gameUid 索引）原样保留 ⇒ 重新登录同一
        //    gameUid 后自动套用，无需迁移。
        //    🔴 不再并入 profiles.keys —— 那会把已登出账号、乃至同玩者（peer）的资料也当成「账号」列出。
        _accounts.value = creds.mapNotNull { (key, cred) ->
            val uid = cred.gameUid ?: return@mapNotNull null
            val profile = profiles[uid]
            ArcoAccount(
                gameUid = uid,
                nickname = profile?.nickname,
                avatarType = profile?.avatarType,
                avatarThumbKey = profile?.avatarThumbKey,
                loggedIn = true,
                isCurrent = key == activeKey,
                lastSyncedAt = local.getSyncState(uid)?.lastSuccessAt,
            )
        }
    }

    fun consumeOverlayKey(): String =
        reactivateUid?.let { "overlay_reactivate_$it" } ?: "overlay_add"

    fun switchAccount(gameUid: String) {
        viewModelScope.launch {
            val keys = authManager.savedAccountKeys()
            val creds = keys.mapNotNull { k ->
                authManager.loadCredential(k)?.let { k to it }
            }
            val credKey = creds.firstOrNull { it.second.gameUid == gameUid }?.first
            if (credKey != null) {
                authManager.switchAccount(credKey)
                refreshAccounts()
                // 「通道可用」判定是全局的，切号后必须按新账号重算（票面缓存按 gameUid 独立，不冲突）。
                probeCloudChannel()
                // 方案 B（数据文档 §10.5.1）：切号即触发新账号自己的两段式同步。
                // 活跃账户已切换，探测缓存按 gameUid 独立，必跑该账号的探测；不做 token 预热。
                launchSync(force = false, forceCloud = false)
            } else {
                reactivateUid = gameUid
                _gateState.value = GateState.Main(true)
            }
        }
    }

    fun addAccount() {
        reactivateUid = null
        _gateState.value = GateState.Main(true)
    }

    fun logout(gameUid: String) {
        viewModelScope.launch {
            val keys = authManager.savedAccountKeys()
            val creds = keys.mapNotNull { k ->
                authManager.loadCredential(k)?.let { k to it }
            }
            val credKey = creds.firstOrNull { it.second.gameUid == gameUid }?.first
            val wasActive = credKey != null && credKey == authManager.activeAccountKey()
            if (credKey != null) {
                // 🔴 必须用 removeAccount 而非 logout：前者含「删除的是当前账号 ⇒ 切到剩余列表第一个」语义
                // （见 AuthManager.removeAccount KDoc），后者只清凭据、把 UI 直接甩回登录页
                // —— 用户实测 bug：登出当前账号时其余已登录账号被一并"丢失"。
                authManager.removeAccount(credKey)
            }
            // 缓存的 JWT 与「通道可用」判定都属被登出的那个账号 ⇒ 一起作废，否则 UI 会留着一条死通道。
            CloudAccess.Shared.invalidate(gameUid)
            refreshAccounts()
            if (authManager.activeAccountKey() == null) {
                cancelKeepAlive()
                _gateState.value = GateState.Login
            } else if (wasActive) {
                // 已自动切到剩余账号 ⇒ 按新账号重算通道 + 触发其两段式同步（与 switchAccount 同口径）。
                probeCloudChannel()
                launchSync(force = false, forceCloud = false)
            } else {
                reloadSyncIdle()
            }
        }
    }

    fun cancelAddAccount() {
        reactivateUid = null
        _gateState.value = GateState.Main(false)
    }

    fun onLoggedIn(accountKey: String) {
        viewModelScope.launch {
            reactivateUid = null
            refreshAccounts()
            _gateState.value = GateState.Main(false)
            scheduleKeepAlive()
            probeCloudChannel()
            // 首登即同步：本次进程内刚完成登录 ⇒ 走 forceCloud 通道放行一次云上行
            // （绕过节流与档位到期判定；「永不」档仍由 shouldSyncCloud 挡下）。
            // 🔴 冷启动恢复已有会话不走这里，仍是 autoSync 的 forceCloud=false。
            launchSync(force = true, forceCloud = true)
        }
    }

    /**
     * 触发一次云通道探测（结果写进 [cloudReady]，判据本身缓存在 [CloudAccess]）。
     * 命中缓存时**一个请求都不发**；未登录时凭据取不到 ⇒ Disabled，同样不发请求。
     */
    private fun probeCloudChannel() {
        viewModelScope.launch { orchestrator.cloudChannelAvailable() }
    }

    private suspend fun reloadSyncIdle() {
        val activeKey = authManager.activeAccountKey() ?: return
        val cred = authManager.loadCredential(activeKey) ?: return
        val uid = cred.gameUid ?: return
        val lastMs = local.getSyncState(uid)?.lastSuccessAt
        _syncState.value = SyncUiState.Idle(lastMs)
    }

    /**
     * R11：「永不」档同玩者残留清洗。切到「永不」时由组合层 [AppGate] 调用；
     * 幂等（已清过 ⇒ 删 0 行）。selfUids = 本机全部凭据账号 uid（缺当前账号时兜底加入）。
     */
    fun purgePeerRows(selfUids: Set<String>) {
        val uids = selfUids.filter { it.isNotBlank() }
        if (uids.isEmpty()) return
        viewModelScope.launch { local.deletePeerMatches(uids) }
    }

    /**
     * 自动同步入口（spec §1.2 双端事件驱动）。
     *
     * @param fromEvent true = 获焦 / resume 事件（L2 单的双端钩子回调）；受 10min 事件冷却。
     *        false = 启动（`LaunchedEffect(Unit)`）与账号激活等既有路径：**永远放行**，
     *        不受冷却——这修掉了「切回来被节流挡回、用户以为没同步」的体感问题。
     *
     * 🔴 冷却未过时**直接 return**：不改 `_syncState`、不记同步状态，只是静默忽略这次事件。
     */
    fun autoSync(fromEvent: Boolean = false) {
        if (!fromEvent) {
            launchSync(force = false, forceCloud = false)
            return
        }
        viewModelScope.launch {
            val activeKey = authManager.activeAccountKey() ?: return@launch
            val gameUid = authManager.loadCredential(activeKey)?.gameUid ?: return@launch
            val nowMs = System.currentTimeMillis()
            val lastEventMs = settings.lastEventSyncAtMs.first()
            if (!shouldTriggerEventSync(lastEventMs, nowMs)) {
                ArcoLog.i("AppGate", "autoSync(fromEvent) suppressed: within ${EVENT_SYNC_COOLDOWN_MS}ms")
                return@launch
            }
            // 先落时间戳再发同步：即便 launchSync 被 Running 守卫挡回，这次事件也算用掉了冷却。
            settings.setLastEventSyncAtMs(nowMs)
            launchSync(force = false, forceCloud = false)
        }
    }

    /** 米哈游层强制全量；云端仍按用户设定的间隔走（两层不传导）。 */
    fun syncNow() = launchSync(force = true, forceCloud = false)

    /** 我的 → 云端同步 → [立即同步]：云端这一层也放行一次，受 1 小时手动节流。 */
    fun syncCloudNow() {
        viewModelScope.launch {
            // 节流期内退化为「米哈游层全量、不发云端上行」：按钮照常刷新本地战绩，语义与 syncNow 一致。
            // 🔴 launchSync 的 Running 守卫与置位之间无挂起点，连点不会双开。
            launchSync(force = true, forceCloud = manualCloudAllowed())
        }
    }

    /** 手动按钮是否放行本轮云上行；判据是纯函数，见 [shouldAllowManualCloudSync]。 */
    private suspend fun manualCloudAllowed(): Boolean {
        val uid = _accounts.value.firstOrNull { it.isCurrent }?.gameUid ?: return false
        val intervalDays = settings.cloudSyncIntervalDays.first()
        val lastCloudAtMs = settings.lastCloudSyncAtMs(uid).first()
        return shouldAllowManualCloudSync(intervalDays, lastCloudAtMs, System.currentTimeMillis())
    }

    private fun launchSync(force: Boolean, forceCloud: Boolean) {
        if (_syncState.value is SyncUiState.Running) return
        viewModelScope.launch {
            // 🔴 2026-10-17 诊断埋点（用户报「立即同步出加载但无同步无报错」）：catch 原来吞异常零日志、
            // Failed 态在云端卡也无任何呈现 ⇒ 故障完全静默。先把入口/异常/结局三处都落到 stdout。
            ArcoLog.i("AppGate", "launchSync: force=$force forceCloud=$forceCloud")
            val prevLastMs = when (val s = _syncState.value) {
                is SyncUiState.Idle -> s.lastSuccessAtMs
                is SyncUiState.Failed -> s.lastSuccessAtMs
                else -> null
            }
            _syncState.value = SyncUiState.Running()
            val outcome = try {
                orchestrator.sync(force = force, forceCloud = forceCloud) { restored, total ->
                    _syncState.value = SyncUiState.Running(CloudRestore(restored, total))
                }
            } catch (e: Exception) {
                ArcoLog.e("AppGate", "launchSync threw（原 catch 吞异常零日志）: $e")
                SyncOutcome.RetryableFailure("unknown", null)
            }
            ArcoLog.i("AppGate", "launchSync outcome=${outcome.javaClass.simpleName}")
            when (outcome) {
                is SyncOutcome.Throttled -> reloadSyncIdle()
                // 探测判「已是最新」：正常空闲，不报错、不踢登录（数据文档 §10.2）。
                is SyncOutcome.UpToDate -> reloadSyncIdle()
                is SyncOutcome.Success -> {
                    _syncState.value = SyncUiState.Success(
                        finishedAtMs = outcome.finishedAtMs,
                        rowsInserted = outcome.rowsInserted,
                        rowsFetched = outcome.rowsFetched,
                    )
                }
                is SyncOutcome.RetryableFailure -> {
                    _syncState.value = SyncUiState.Failed(FailureKind.Retryable, prevLastMs)
                }
                is SyncOutcome.DataFormatFailure -> {
                    _syncState.value = SyncUiState.Failed(FailureKind.Format, prevLastMs)
                }
                is SyncOutcome.ReloginRequired -> {
                    _gateState.value = GateState.Login
                }
            }
            if (outcome !is SyncOutcome.ReloginRequired) {
                refreshAccounts()
            }
        }
    }

    fun restoreFromCloud() {
        if (_syncState.value is SyncUiState.Running) return
        viewModelScope.launch {
            _syncState.value = SyncUiState.Running()
            val outcome = orchestrator.restoreFromCloudManually { restored, total ->
                _syncState.value = SyncUiState.Running(CloudRestore(restored, total))
            }
            when (outcome) {
                is CloudRestoreOutcome.Skipped -> reloadSyncIdle()
                is CloudRestoreOutcome.Merged -> reloadSyncIdle()
                is CloudRestoreOutcome.Failed -> {
                    val prevLastMs = when (val s = _syncState.value) {
                        is SyncUiState.Idle -> s.lastSuccessAtMs
                        is SyncUiState.Failed -> s.lastSuccessAtMs
                        else -> null
                    }
                    _syncState.value = SyncUiState.Failed(FailureKind.Retryable, prevLastMs)
                }
            }
            refreshAccounts()
        }
    }

    fun toggleAutostart() {
        val target = !_autostart.value
        viewModelScope.launch {
            autostartPref.setEnabled(target)
            if (target) {
                scheduleKeepAlive()
                if (!openAutostartSettings()) {
                    // 🔴 W4：这条提示在 viewModelScope 协程（非组合）里，文案用 suspend 的
                    //    compose.resources.getString 取；原「Toast(int resid)」这条框架通路已随文案迁入 CMP 而消失。
                    // 🔴 W5d：Toast 本身收进 PlatformEnv.toast（桌面端无 Toast），行为仍是「找不到厂商入口就给可读提示」。
                    ArcoRuntime.platform.toast(getString(Res.string.autostart_on_toast))
                }
            }
        }
    }

    fun requestUpdateCheck() {
        viewModelScope.launch { runUpdateCheck(manual = true) }
    }

    private suspend fun runUpdateCheck(manual: Boolean) {
        if (_updateState.value is UpdateUiState.Checking) return
        _updateState.value = UpdateUiState.Checking
        when (val result = updateChecker.check()) {
            is UpdateResult.UpToDate -> {
                versionRepository.markUpToDate(System.currentTimeMillis())
                // 自动检查完全静默回 Idle；手动检查交给 AboutScreen 的结果对话框。
                _updateState.value = if (manual) UpdateUiState.UpToDate(result.versionName) else UpdateUiState.Idle
            }
            is UpdateResult.Available -> {
                versionRepository.recordLatest(result.info, System.currentTimeMillis())
                _updateState.value = UpdateUiState.Available(
                    result.info.versionName, result.info.body, result.info.links, result.source,
                    force = result.info.force,
                )
            }
            // 自动检查保持静默；手动检查失败必须给用户回执（网络/源/解析异常在 UpdateChecker 统一收敛成 NoSource）。
            UpdateResult.NoSource -> _updateState.value = if (manual) UpdateUiState.Failed else UpdateUiState.Idle
        }
    }

    fun dismissUpdateDialog() {
        if (_updateState.value is UpdateUiState.Available) _updateState.value = UpdateUiState.Idle
    }

    fun consumeUpToDate() {
        if (_updateState.value is UpdateUiState.UpToDate) _updateState.value = UpdateUiState.Idle
    }

    fun consumeFailed() {
        if (_updateState.value is UpdateUiState.Failed) _updateState.value = UpdateUiState.Idle
    }
}

@Composable
fun AppGate() {
    val vm: GateViewModel = viewModel()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val gateState by vm.gateState.collectAsStateWithLifecycle()
    val syncState by vm.syncState.collectAsStateWithLifecycle()
    val autostart by vm.autostart.collectAsStateWithLifecycle()
    val updateState by vm.updateState.collectAsStateWithLifecycle()

    // 云是否启用 = **运行期**用户选择（>0 天）∧ 云端通道可用。
    // 第二个操作数 = 换库后的判据「Edge Function 可达 ∧ JWT 获取成功」，读 [CloudAccess] 的缓存判定
    // （探测在 VM 触发，这里不发请求）。第一个操作数是根本判据：选「永不」⇒ 云端入口整体消失（用户裁决：等同解绑）。
    val settings = remember { SettingsPreferences() }
    val cloudIntervalDays by settings.cloudSyncIntervalDays
        .collectAsStateWithLifecycle(initialValue = DEFAULT_CLOUD_SYNC_INTERVAL_DAYS)
    val cloudChannelReady by vm.cloudReady.collectAsStateWithLifecycle()
    val cloudEnabled = CloudSyncInterval.isEnabled(cloudIntervalDays) && cloudChannelReady
    val currentUid = accounts.firstOrNull { it.isCurrent }?.gameUid
    // R11：切到「永不」⇒ 清洗本地同玩者残留行（与关于页「永不 = 同玩者查询一并关闭」文案对齐）。
    // 幂等：每次档位/账号变化都跑一次 DELETE（百行级，<10ms；已清过删 0 行）。
    val selfUidsAll = remember(accounts, currentUid) {
        (accounts.map { it.gameUid } + listOfNotNull(currentUid)).toSet()
    }
    LaunchedEffect(cloudIntervalDays, selfUidsAll) {
        if (cloudIntervalDays <= 0) vm.purgePeerRows(selfUidsAll)
    }
    val cloudResultStore = remember { CloudResultStore() }
    val lastUpload = currentUid?.let { uid ->
        cloudResultStore.snapshot(uid)?.let {
            CloudLastUpload(it.ok, it.atMs, it.uploadedMatches, it.message, code = it.code)
        }
    }
    val cloudStatus = CloudStatus(
        enabled = cloudEnabled,
        account = if (cloudEnabled) currentUid?.let { "u$it" } else null,
        lastUpload = lastUpload,
    )

    CompositionLocalProvider(
        LocalAccounts provides accounts,
        LocalAccountActions provides AccountActions(
            switchAccount = vm::switchAccount,
            addAccount = vm::addAccount,
            logout = vm::logout,
        ),
        LocalSyncState provides syncState,
        LocalSyncActions provides object : SyncActions {
            override fun syncNow() = vm.syncNow()
            override fun syncCloudNow() = vm.syncCloudNow()
        },
        LocalCloudStatus provides cloudStatus,
        LocalCloudRestoreAction provides { vm.restoreFromCloud() },
        LocalAutostartEnabled provides autostart,
        LocalAutostartActions provides AutostartActions(toggle = vm::toggleAutostart),
        LocalUpdateState provides updateState,
        LocalUpdateActions provides UpdateUiActions(
            checkUpdate = vm::requestUpdateCheck,
            consumeUpToDate = vm::consumeUpToDate,
            consumeFailed = vm::consumeFailed,
        ),
    ) {
        Box(Modifier.fillMaxSize()) {
            when (val current = gateState) {
                GateViewModel.GateState.Login -> {
                    val loginViewModel: LoginViewModel = viewModel(
                        key = "first_login",
                        factory = LoginViewModel.factory(vm.authManager),
                    )
                    val loginState by loginViewModel.uiState.collectAsStateWithLifecycle()
                    LoginScreen(viewModel = loginViewModel, addAccount = false)
                    LaunchedEffect(loginViewModel) { loginViewModel.begin() }
                    DisposableEffect(loginViewModel) {
                        onDispose { loginViewModel.cancel() }
                    }
                    LaunchedEffect(loginState) {
                        (loginState as? LoginUiState.LoggedIn)?.let { vm.onLoggedIn(it.accountKey) }
                    }
                }

                is GateViewModel.GateState.Main -> {
                    ArcoNavHostRoot()
                    LaunchedEffect(Unit) { vm.autoSync() }
                    if (current.showLoginOverlay) {
                        val overlayKey = remember { vm.consumeOverlayKey() }
                        val isReactivate = overlayKey.startsWith("overlay_reactivate_")
                        val overlayViewModel: LoginViewModel = viewModel(
                            key = overlayKey,
                            factory = LoginViewModel.factory(vm.authManager),
                        )
                        val overlayState by overlayViewModel.uiState.collectAsStateWithLifecycle()
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .background(MaterialTheme.colorScheme.surface),
                        ) {
                            LoginScreen(
                                viewModel = overlayViewModel,
                                addAccount = true,
                                expired = isReactivate,
                                onCancel = {
                                    overlayViewModel.cancel()
                                    vm.cancelAddAccount()
                                },
                            )
                        }
                        LaunchedEffect(overlayViewModel) { overlayViewModel.begin() }
                        DisposableEffect(overlayViewModel) {
                            onDispose { overlayViewModel.cancel() }
                        }
                        LaunchedEffect(overlayState) {
                            (overlayState as? LoginUiState.LoggedIn)?.let {
                                vm.onLoggedIn(it.accountKey)
                            }
                        }
                    }
                }
            }
            UpdateDialogHost(updateState, onClose = vm::dismissUpdateDialog)
        }
    }
}
