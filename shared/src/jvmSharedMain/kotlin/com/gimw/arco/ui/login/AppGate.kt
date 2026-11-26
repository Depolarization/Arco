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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gimw.arco.data.auth.AuthHttp
import com.gimw.arco.data.auth.AuthManager
import com.gimw.arco.data.auth.CredentialState
import com.gimw.arco.data.auth.CredentialStore
import com.gimw.arco.data.auth.DeviceIdProvider
import com.gimw.arco.data.keepalive.AutostartPreference
import com.gimw.arco.data.keepalive.cancelKeepAlive
import com.gimw.arco.data.keepalive.scheduleKeepAlive
import com.gimw.arco.data.local.LocalRepository
import com.gimw.arco.data.peers.PeerDataCoordinator
import com.gimw.arco.data.settings.SettingsPreferences
import com.gimw.arco.data.settings.poolUids
import com.gimw.arco.data.cloud.CloudAccess
import com.gimw.arco.data.cloud.CloudResultStore
import com.gimw.arco.data.cloud.CloudTelemetry
import com.gimw.arco.data.cloud.RestTelemetrySink
import com.gimw.arco.data.sync.CloudRestoreOutcome
import com.gimw.arco.data.sync.EventSyncTrigger
import com.gimw.arco.data.sync.SyncOrchestrator
import com.gimw.arco.data.sync.SyncOutcome
import com.gimw.arco.data.update.AppVersionRepository
import com.gimw.arco.data.update.UpdateChecker
import com.gimw.arco.data.update.UpdateCheckPolicy
import com.gimw.arco.data.update.UpdateResult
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.collect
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
    private val orchestrator = SyncOrchestrator.get()
    private val settings = SettingsPreferences()

    private val _accounts = MutableStateFlow<List<ArcoAccount>>(emptyList())
    val accounts: StateFlow<List<ArcoAccount>> = _accounts.asStateFlow()

    /**
     * **账号池** uid（含已主动登出的账号）；`null` = 尚未加载。
     * 🔴 只作第一人称私人数据白名单（peer 占位行排除 / 忽略完成对局 / 「永不」清洗）；
     *    同玩者展示不读它（只看 play_at 同秒）。
     */
    private val _accountPoolUids = MutableStateFlow<Set<String>?>(null)
    val accountPoolUids: StateFlow<Set<String>?> = _accountPoolUids.asStateFlow()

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

    // 🔴 T36 §5.6：冷启动自动检查失败的「回前台补查」节流状态（进程内记忆，不落盘——
    //   跨进程下次冷启动本来就会重新检查）。只补网络类/无源失败；验签失败不补（攻击信号）。
    private var lastAutoCheckFailAtMs: Long = 0L
    private var autoCheckRetryCount: Int = 0

    /**
     * 云通道判据（换库后的运行期判据，取代原先的编译期常量）：Edge Function 可达 ∧ JWT 获取成功。
     * 判定缓存住在 [CloudAccess]（进程内共享），本 VM 只在登录态变化时触发探测。
     */
    val cloudReady: StateFlow<Boolean> = CloudAccess.Shared.availability

    private var reactivateUid: String? = null

    /** 同玩者数据的账号级绑定 / 全史补拉任务（换账号时取消重来）。 */
    private val peerCoordinator = PeerDataCoordinator.shared
    private var peerBootstrapJob: Job? = null

    init {
        // v9 加固接线（加固报告 §5.2）：客户端遥测（anon RPC，fire-and-forget，覆盖①③类失败归因）
        // + Transport 短退避自动重试作用域（15s 后重试一次，作用域随本 VM 生命周期）。
        CloudTelemetry.install(RestTelemetrySink())
        CloudAccess.Shared.useRetryScope(viewModelScope)
        viewModelScope.launch {
            // 账号池是**持久登记表**：登录/登出只改 flag，不删条目（私人数据保留）。
            settings.accountPool.collect { pool -> _accountPoolUids.value = pool?.let(::poolUids) }
        }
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
        // 🔴 2026-10-22（湖北 IP 事件残留 1）：旧**全局**设置键的一次性迁移。
        //    此前 per-uid 键缺失时**永久**回退全局键 ⇒ 升级后新加的账号会继承旧账号的
        //    「云端备份 / 参与端外天梯」两个开关值（跨账号残留，与 T6 同族）。
        //    这里对**全部已保存账号**搬一次值并置位消费标记，之后任何账号都不再兜底。
        //    🔴 必须覆盖全部账号：非活跃账号同样可能只有全局键，只搬活跃账号会把它们的
        //    设置从「继承全局值」打落成「默认值」= 引入新回归（实测踩到过）。
        viewModelScope.launch {
            // 🔴 2026-10-25 审计 D3：三态收集 uid——`loadCredential`（Ok）会漏掉「密文在盘上但
            //    Keystore 瞬时读不出」的账号，而 Unreadable 的 gameUid 就在**明文索引**里。
            //    漏掉的账号会被一次性消费标记跳过迁移，恢复可读后其「全局不上榜」被静默翻成
            //    默认上榜（隐私回归）。Absent（索引也没有）才跳过。
            val uids = authManager.savedAccountKeys().mapNotNull { key ->
                when (val state = authManager.loadCredentialState(key)) {
                    is CredentialState.Ok -> state.credential.gameUid
                    is CredentialState.Unreadable -> state.gameUid
                    CredentialState.Absent -> null
                }
            }
            settings.claimLegacyGlobalForAll(uids)
        }
        // 🔴 2026-10-25 审计 D1：事件/保活路径不写 `_syncState`（EventSyncTrigger 直调 orchestrator），
        //    旧版 launchSync 只认 `_syncState` ⇒ 切号/手动刷新撞上事件同步在飞时被 Throttled 静默丢弃。
        //    以 orchestrator.inFlight 为第二并闸（见 launchSync），在飞结束的下降沿触发补跑（幂等）。
        viewModelScope.launch {
            orchestrator.inFlight.drop(1).filter { !it }.collect { drainPendingSync() }
        }
        viewModelScope.launch {
            autostartPref.enabled.collect { _autostart.value = it }
        }
        // 🔴 同玩者数据 = **账号级**（2026-10-28 用户裁决方案 A）：账号会话建立（当前 uid + 账号池就绪）后
        //    绑定协调器，本人数据可用再补拉全史——页面不再拥有拉取调度。
        //    池未就绪（null）不绑：否则会用「只有当前 uid」的残缺集合落 peer 占位行。
        viewModelScope.launch {
            combine(_accounts, _accountPoolUids) { accounts, pool ->
                accounts.firstOrNull { it.isCurrent }?.gameUid to pool
            }.distinctUntilChanged().collect { (uid, pool) ->
                if (uid == null || pool == null) return@collect
                peerBootstrapJob?.cancel()
                peerBootstrapJob = viewModelScope.launch {
                    peerCoordinator.bind(uid, pool)
                    // 🔴 本地尚无本人对局（新装/首登、同步未落库）⇒ 等它出现再补拉；没有自己的局就没有同玩可算。
                    local.observeEarliest(uid).filterNotNull().first()
                    peerCoordinator.ensureFullHistory()
                }
            }
        }
    }

    private suspend fun refreshAccounts() {
        // 🔴 账号池升级迁移（2026-10-28 用户裁决）：键缺失时用「本机真实战绩 uid」补建
        //    （一律先标 loggedOut，随后由在册账号覆盖）——否则升级用户此前主动登出的账号
        //    会从池里缺席 ⇒ 其战绩可能被「永不」清洗误删、也可能被当同玩者落占位行。
        runCatching { settings.ensureAccountPoolInitialized(local.distinctOwnLikeUids()) }
        val keys = authManager.savedAccountKeys()
        val activeKey = authManager.activeAccountKey()
        // 🔴 T1-b：账号列表 = savedAccountKeys() **全集**，而不是「这次能解密的那部分」。
        //    旧写法 keys.mapNotNull { loadCredential(k)?... } 会把「Keystore 暂时读不出来」的账号
        //    整个从列表消失 —— 用户看到的不是「需要重新登录」，而是账号凭空少了一个。
        val entries = keys.mapNotNull { k ->
            when (val state = authManager.loadCredentialState(k)) {
                is CredentialState.Ok -> AccountEntry(k, state.credential.gameUid, loggedIn = true)
                is CredentialState.Unreadable ->
                    // 索引里没有 UID ⇒ 老数据，无法显示「是哪个号」，按旧行为安全降级跳过。
                    state.gameUid?.takeIf { it.isNotBlank() }
                        ?.let { AccountEntry(k, it, loggedIn = false) }
                CredentialState.Absent -> null
            }
        }
        val profiles = local.listProfiles().associateBy { it.gameUid }
        // 🔴 账号列表 = 仅「本机存着凭据」的账号（用户裁决 2026-10-13）：主动登出后该账号**立即从列表移除**；
        //    其本地数据（matches / level_stats / profiles 均按 gameUid 索引）原样保留 ⇒ 重新登录同一
        //    gameUid 后自动套用，无需迁移。
        //    🔴 不再并入 profiles.keys —— 那会把已登出账号、乃至同玩者（peer）的资料也当成「账号」列出。
        //    🔴 T1-b 补一条边界：**解密失败**不属于「主动登出」，密文还在盘上 ⇒ 账号留在列表，
        //    用 ArcoAccount.loggedIn=false 表达「需重新登录」（本轮不新增字段）。
        _accounts.value = entries.mapNotNull { entry ->
            val uid = entry.gameUid ?: return@mapNotNull null
            val profile = profiles[uid]
            ArcoAccount(
                gameUid = uid,
                nickname = profile?.nickname,
                avatarType = profile?.avatarType,
                avatarThumbKey = profile?.avatarThumbKey,
                loggedIn = entry.loggedIn,
                isCurrent = entry.key == activeKey,
                lastSyncedAt = local.getSyncState(uid)?.lastSuccessAt,
            )
        }
        // 🔴 登录态同步：在册账号一律入池/清 loggedOut；主动登出的账号已不在凭据索引里
        //    （logout 时先置 flag）⇒ 留在池中且保持 loggedOut。幂等（无变化不写盘）。
        runCatching { settings.markAccountsLoggedIn(entries.mapNotNull { it.gameUid }) }
    }

    /** 列表刷新的中间事实：accountKey + 可读出的 UID + 凭据当前是否可用（T1-b）。 */
    private data class AccountEntry(val key: String, val gameUid: String?, val loggedIn: Boolean)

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
                launchSync(force = false)
            } else {
                // 🔴 T1-b：走到这里可能是「真没这条凭据」，也可能是「密文在盘上但这次解不开」
                //    （列表里它就是 loggedIn=false）。两种都走「引导重新扫码」，
                //    🚫 绝不删密文、绝不把账号从列表抹掉 —— 重新登录只是覆盖同一条 accountKey。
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
                // 🔴 先置登出 flag 再刷新账号列表：refreshAccounts 只把「在册账号」标为登录中，
                //    本账号已不在索引 ⇒ 停在 loggedOut（账号池保留条目 = 私人数据保留）。
                //    登出只改多账户系统可见性，同玩者展示不受影响（公开数据）。
                runCatching { settings.markAccountLoggedOut(gameUid) }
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
                launchSync(force = false)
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
            // 首登即同步：本次进程内刚完成登录 ⇒ 本地层强制全量（保证首屏就有战绩）。
            // 🔴 冷启动恢复已有会话不走这里，仍是 autoSync 的 force=false。
            // 🔴 云端**不**由本路径单独放行：新策略下上行只走合并窗口 +「云端备份」总闸。
            launchSync(force = true)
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
     * R11：「永不」档同玩者残留清洗。切到「永不」时由组合层 [AppGate] 调用；幂等（已清过 ⇒ 删 0 行）。
     * 🔴 [keepUids] = **账号池** uid（含已主动登出）+ 当前 uid —— 池内账号的本地战绩/资料是私人数据，
     *    永不被清洗（登出 ≠ 删除）。
     * 🔴 调用方必须等账号池加载完成再调（`poolUids != null`）；空集合直接返回，绝不在未加载时删。
     */
    fun purgePeerRows(keepUids: Set<String>) {
        val uids = keepUids.filter { it.isNotBlank() }
        if (uids.isEmpty()) return
        viewModelScope.launch {
            local.deletePeerMatches(uids)
            local.deletePeerProfiles(uids)
        }
    }

    /**
     * 自动同步入口（spec §1.2 双端事件驱动）。
     *
     * @param fromEvent true = 获焦 / resume 事件（[EventSyncTrigger] 的 VM 侧入口）；
     *        false = 启动（`LaunchedEffect(Unit)`）与账号激活等既有路径：**永远放行**，
     *        不受冷却——这修掉了「切回来被节流挡回、用户以为没同步」的体感问题。
     *
     * 🔴 `fromEvent = true` 只是**壳层回调的落点**：判据、时间戳回写与同步发起都在
     * [EventSyncTrigger.fromEvent] 里（双端壳直接调它即可，不必经 VM）。冷却未过时它**静默 return**：
     * 不改 `_syncState`、不记同步状态。
     */
    fun autoSync(fromEvent: Boolean = false) {
        if (fromEvent) {
            viewModelScope.launch { EventSyncTrigger.fromEvent() }
            return
        }
        launchSync(force = false)
    }

    /**
     * 米哈游层强制全量（首页下拉刷新 / 顶栏刷新图标）——spec §1.4 明确保留的唯一手动出口。
     *
     * 🔴 两层不传导：本地强制全量，但云端不受本调用影响——上行走 [EventSyncTrigger] 同链路的
     *    合并上行窗口 +「云端备份」总闸，下行走 12h 节流。
     */
    fun syncNow() = launchSync(force = true)

    /**
     * 🔴 T15：同步进行中收到的刷新请求**不得静默丢弃**。
     *
     * 旧写法是「读到 Running 就直接 return」，让用户的「下拉刷新 / 立即同步 / 云端恢复」在上一轮
     * 没跑完时凭空失效（点了没反应、也没有任何提示），体感就是「刷新坏了」。现在把请求并成挂起标志，
     * 当前轮收尾时**最多补跑一次**并清标志 ⇒ 既不丢请求，也不会形成自激循环。
     *
     * 🔴 判据与置位都放在协程体内（紧跟 `Running()` 之前）：原代码的闸在 `launch` **之前**，
     * 同一帧里连点两次都读到「非 Running」⇒ 各起一轮真同步。移进协程后，同一调度器上
     * 「判 Running → 置 Running」是原子的，连点会被正确合并成一次挂起请求。
     * 多次同类请求合并成 1 次；`force` 取并集（强刷语义不能被普通刷稀释）。
     * 只在 viewModelScope（主调度器）里读写，无需额外同步。
     */
    private var pendingSyncRequested = false
    private var pendingSyncForce = false
    private var pendingRestoreRequested = false

    private fun launchSync(force: Boolean, restore: Boolean = false) {
        viewModelScope.launch {
            // 🔴 2026-10-25 审计 D1：`orchestrator.inFlight` 覆盖**未 tracked** 的在飞同步
            //    （事件/保活路径直调 orchestrator、不经 `_syncState`）。撞上它们时不再丢弃用户意图，
            //    改为排队，由 inFlight 的下降沿收集器触发 drainPendingSync 补跑（幂等）。
            if (_syncState.value is SyncUiState.Running || orchestrator.inFlight.value) {
                pendingSyncRequested = true
                pendingSyncForce = pendingSyncForce || force
                if (restore) pendingRestoreRequested = true
                return@launch
            }
            // 🔴 2026-10-17 诊断埋点（用户报「立即同步出加载但无同步无报错」）：catch 原来吞异常零日志、
            // Failed 态在云端卡也无任何呈现 ⇒ 故障完全静默。先把入口/异常/结局三处都落到 stdout。
            ArcoLog.i("AppGate", "launchSync: force=$force restore=$restore")
            val prevLastMs = when (val s = _syncState.value) {
                is SyncUiState.Idle -> s.lastSuccessAtMs
                is SyncUiState.Failed -> s.lastSuccessAtMs
                else -> null
            }
            _syncState.value = SyncUiState.Running()
            try {
                if (restore) {
                    val outcome = try {
                        orchestrator.restoreFromCloudManually { restored, total ->
                            _syncState.value = SyncUiState.Running(CloudRestore(restored, total))
                        }
                    } catch (e: Exception) {
                        ArcoLog.e("AppGate", "restoreFromCloud threw: $e")
                        CloudRestoreOutcome.Failed("unknown")
                    }
                    ArcoLog.i("AppGate", "restoreFromCloud outcome=${outcome.javaClass.simpleName}")
                    when (outcome) {
                        is CloudRestoreOutcome.Skipped -> reloadSyncIdle()
                        is CloudRestoreOutcome.Merged -> reloadSyncIdle()
                        is CloudRestoreOutcome.Failed -> {
                            _syncState.value = SyncUiState.Failed(FailureKind.Retryable, prevLastMs)
                        }
                    }
                    refreshAccounts()
                } else {
                    val outcome = try {
                        // 🔴 2026-10-22 T14：**手动刷新（force=true）走 syncNow()** —— 它在 sync 之后
                        //    立即 `UploadMerger.flushNow()`，否则上行闭包只排进 10 分钟合并窗口，
                        //    用户「下拉刷新了但云端一直没传」，要等窗口到期才成功。
                        //    事件驱动路径（force=false）仍走 sync()，保留 debounce 合并，避免上行风暴。
                        val onRestore: (Int, Int) -> Unit = { restored, total ->
                            _syncState.value = SyncUiState.Running(CloudRestore(restored, total))
                        }
                        if (force) {
                            orchestrator.syncNow(onRestore)
                        } else {
                            orchestrator.sync(force = false, onCloudRestore = onRestore)
                        }
                    } catch (e: Exception) {
                        ArcoLog.e("AppGate", "launchSync threw（原 catch 吞异常零日志）: $e")
                        SyncOutcome.RetryableFailure("unknown", null)
                    }
                    ArcoLog.i("AppGate", "launchSync outcome=${outcome.javaClass.simpleName}")
                    when (outcome) {
                        is SyncOutcome.Throttled -> {
                            // 🔴 2026-10-25 审计 D1 加固（复审建议3）：inFlight 判定与 orchestrator
                            //    tryLock 之间存在指令级窗口，落进窗口的请求仍会拿到 Throttled——
                            //    不再静默丢弃，转入 pending 队列，由下方 finally 的 drainPendingSync 补跑。
                            pendingSyncRequested = true
                            pendingSyncForce = pendingSyncForce || force
                            reloadSyncIdle()
                        }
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
            } finally {
                drainPendingSync()
            }
        }
    }

    /**
     * 当前轮收尾时排空挂起请求（**最多补跑一次**：先清标志再起新一轮，故不可能自激循环）。
     * 🔴 云端恢复优先：它是用户的显式动作，普通刷新可被顺带覆盖（force 合并），反向则等于丢请求。
     */
    private fun drainPendingSync() {
        val restore = pendingRestoreRequested
        val sync = pendingSyncRequested
        if (!restore && !sync) return
        pendingRestoreRequested = false
        pendingSyncRequested = false
        val force = pendingSyncForce
        pendingSyncForce = false
        launchSync(force = force || restore, restore = restore)
    }

    /** 「从云端恢复」= 同一把闸、同一条队列（T15：进行中再点不丢，收尾补跑一次）。 */
    fun restoreFromCloud() = launchSync(force = true, restore = true)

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

    /**
     * 回前台补查（T36 §5.6）：上次自动检查失败（网络/无源）后，回前台且距失败 ≥60s 才补，
     * 同进程 ≤3 次（[UpdateCheckPolicy]）。手动检查不受此节流。
     */
    fun onHostResumed() {
        if (!UpdateCheckPolicy.shouldAutoRetry(lastAutoCheckFailAtMs, System.currentTimeMillis(), autoCheckRetryCount)) return
        autoCheckRetryCount += 1
        viewModelScope.launch { runUpdateCheck(manual = false) }
    }

    private suspend fun runUpdateCheck(manual: Boolean) {
        if (_updateState.value is UpdateUiState.Checking) return
        _updateState.value = UpdateUiState.Checking
        when (val result = updateChecker.check()) {
            is UpdateResult.UpToDate -> {
                lastAutoCheckFailAtMs = 0L
                versionRepository.markUpToDate(System.currentTimeMillis())
                // 自动检查完全静默回 Idle；手动检查交给 AboutScreen 的结果对话框。
                _updateState.value = if (manual) UpdateUiState.UpToDate(result.versionName) else UpdateUiState.Idle
            }
            is UpdateResult.Available -> {
                lastAutoCheckFailAtMs = 0L
                versionRepository.recordLatest(result.info, System.currentTimeMillis())
                _updateState.value = UpdateUiState.Available(
                    result.info.versionName, result.info.body, result.info.links, result.source,
                    force = result.info.force,
                )
            }
            // T3-b：UpdateChecker 已把失败分成「网络 / 验签 / 说不清」三态，这里如实映射，
            //    不再统一塌成一句「无法获取更新信息」（自动检查保持静默，手动检查必须给回执）。
            // 🔴 UpdateFailReason 写全限定名：本文件的 import 区不在本轮授权范围内。
            is UpdateResult.NetworkFailure, UpdateResult.SignatureFailure, UpdateResult.NoSource -> {
                val reason = when (result) {
                    is UpdateResult.NetworkFailure -> com.gimw.arco.ui.update.UpdateFailReason.Network
                    UpdateResult.SignatureFailure -> com.gimw.arco.ui.update.UpdateFailReason.Signature
                    else -> com.gimw.arco.ui.update.UpdateFailReason.NoSource
                }
                if (!manual) {
                    // 补查节流只认「网络类/无源」；验签失败（攻击信号）清零时刻=不补。
                    lastAutoCheckFailAtMs = if (result is UpdateResult.NetworkFailure || result is UpdateResult.NoSource) {
                        System.currentTimeMillis()
                    } else {
                        0L
                    }
                }
                _updateState.value = if (manual) UpdateUiState.Failed(reason) else UpdateUiState.Idle
            }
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

    // 🔴 T36 §5.6：ON_RESUME 补查挂点。宿主不派发生命周期（部分桌面宿主）⇒ 特性静默不生效，
    //   退化为仅冷启动检查（与旧行为一致）；派发者（Android 活动/桌面窗口激活）获得补查。
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) vm.onHostResumed()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 云是否启用 = **运行期**用户选择（「云端备份」开关，默认开）∧ 云端通道可用。
    // 第二个操作数 = 换库后的判据「Edge Function 可达 ∧ JWT 获取成功」，读 [CloudAccess] 的缓存判定
    // （探测在 VM 触发，这里不发请求）。第一个操作数是根本判据：关「云端备份」⇒ 云端入口整体消失（用户裁决：等同解绑）。
    // 🔴 spec §1.1/§1.6：频率档位（1/3/7/永不）已整体退役，读路径含存量迁移（缺失⇒开、旧 0⇒关）。
    val settings = remember { SettingsPreferences() }
    // 🔴 2026-10-19：备份开关**按账号独立** ⇒ 必须先有 uid 再订阅（顺序不能反）。
    val currentUid = accounts.firstOrNull { it.isCurrent }?.gameUid
    // 初值取该账号上次读到的值，避免切号瞬间先用常量 true 渲染一次（= 视觉抖动）。
    val cloudBackupEnabled by remember(currentUid) {
        currentUid?.let { settings.cloudBackupEnabled(it) } ?: kotlinx.coroutines.flow.flowOf(true)
    }.collectAsStateWithLifecycle(
        initialValue = currentUid?.let { settings.cachedCloudBackupEnabled(it) } ?: true,
    )
    val cloudChannelReady by vm.cloudReady.collectAsStateWithLifecycle()
    val cloudEnabled = cloudBackupEnabled && cloudChannelReady
    // R11：关「云端备份」⇒ 清洗本地同玩者残留行（与关于页「关备份 = 同玩者查询一并关闭」文案对齐）。
    // 🔴 语义平移：旧版判据是「间隔 = 永不（0 天）」，新总闸等价于它（关 = 永不）。
    // 幂等：每次开关/账号变化都跑一次 DELETE（百行级，<10ms；已清过删 0 行）。
    // 🔴 白名单 = **账号池** uid（含已主动登出，私人数据永不误删）+ 当前 uid；
    //    池未加载（null）时**不许删** —— 旧实现用「在册账号」当白名单，登出的账号会被连带清洗。
    val poolUids by vm.accountPoolUids.collectAsStateWithLifecycle()
    LaunchedEffect(cloudBackupEnabled, poolUids, currentUid) {
        if (!cloudBackupEnabled) {
            // 🔴 池未加载（null）或**空池**都绝不删：坏 JSON 解码成空池时，
            //    若按「池外全删」执行会把本机所有战绩/资料清掉。空池只可能是未初始化或损坏。
            val keep = poolUids?.takeIf { it.isNotEmpty() } ?: return@LaunchedEffect
            vm.purgePeerRows(keep + listOfNotNull(currentUid))
        }
    }
    val cloudResultStore = remember { CloudResultStore() }
    // 🔴 回执必须**可观察**：旧实现在组合时 snapshot 一次，后台上行结果（成功/失败）不会刷新 UI，
    //    失败留痕会一直挂到下一次 AppGate 偶然重组；反向地，清除后也不会立刻消失。
    // 🔴 且切号时**第一帧就必须是新账号的值**：collectAsStateWithLifecycle 的 state 跨 flow 更换被保留，
    //    新 flow 在 LaunchedEffect 里才起收集 ⇒ 中间会有一帧仍显示旧账号回执（可触发 T23 Snackbar）。
    //    故状态对象按 uid 重建（初值同步读 snapshot），收集只负责后续刷新。
    fun cloudLastUploadOf(uid: String?): CloudLastUpload? = uid?.let { u ->
        cloudResultStore.snapshot(u)?.let {
            CloudLastUpload(it.ok, it.atMs, it.uploadedMatches, it.message, code = it.code)
        }
    }
    val cloudLastUploadState = remember(currentUid) { mutableStateOf(cloudLastUploadOf(currentUid)) }
    val cloudLastUpload by cloudLastUploadState
    LaunchedEffect(currentUid) {
        val uid = currentUid ?: return@LaunchedEffect
        cloudResultStore.observe(uid).collect { last ->
            cloudLastUploadState.value = last?.let {
                CloudLastUpload(it.ok, it.atMs, it.uploadedMatches, it.message, code = it.code)
            }
        }
    }
    val cloudStatus = CloudStatus(
        enabled = cloudEnabled,
        account = if (cloudEnabled) currentUid?.let { "u$it" } else null,
        lastUpload = cloudLastUpload,
    )

    CompositionLocalProvider(
        LocalAccounts provides accounts,
        LocalAccountPoolUids provides poolUids,
        LocalAccountActions provides AccountActions(
            switchAccount = vm::switchAccount,
            addAccount = vm::addAccount,
            logout = vm::logout,
        ),
        LocalSyncState provides syncState,
        LocalSyncActions provides object : SyncActions {
            override fun syncNow() = vm.syncNow()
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
