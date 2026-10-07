// 登录态门控（覆写 T1a 临时桩）：照 GIGI AppGate 的分支机制，去掉多角色选择与真实网关。
// 两条不变式：
// 1) 🔴 叠加层不切分支——添加账号/重新登录时在 Main 内盖一层 LoginScreen，ArcoNavHost
//    始终留在组合里 ⇒ 导航栈与滚动位置在「添加→返回」路径上原样保留（GIGI V7B）。
// 2) 🔴 叠加层 VM 的终态必须复位——LoginViewModel 挂在 Activity 级 ViewModelStore 上、
//    跨组合进出持久，残留 LoggedIn 会让下一次进入立即自关（GIGI V7E）。
// 账号操作语义（切换/登出/添加）按规格 §8.4.0：登出只改 loggedIn，账号与数据一律保留。

package com.gimw.arco.ui.login

import android.app.Application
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
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gimw.arco.data.login.DemoIdentity
import com.gimw.arco.data.login.DemoLoginGateway
import com.gimw.arco.ui.navigation.ArcoNavHost
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class GateViewModel(app: Application) : AndroidViewModel(app) {

    private val gateway = DemoLoginGateway()

    private val _accounts = MutableStateFlow<List<ArcoAccount>>(emptyList())
    val accounts: StateFlow<List<ArcoAccount>> = _accounts.asStateFlow()

    sealed interface GateState {
        data object Login : GateState
        data class Main(val showLoginOverlay: Boolean) : GateState
    }

    private val _gateState = MutableStateFlow<GateState>(GateState.Login)
    val gateState: StateFlow<GateState> = _gateState.asStateFlow()

    /** 待重新登录的账号（loggedIn=false 被点选时记下，登录成功后 upsert 回同一 UID）。 */
    private var reactivateTarget: ArcoAccount? = null

    /** 新身份路径缓存：一次叠加层展示里 consumeIdentity() 只应发一次号。 */
    private var pendingIdentity: DemoIdentity? = null

    /**
     * 取本次登录要用的身份：重新登录用目标账号原有字段（保持 UID 不变），
     * 否则向演示网关发一个新号并缓存，直到登录成功/取消才清。
     */
    fun consumeIdentity(): DemoIdentity {
        val target = reactivateTarget
        if (target != null) {
            reactivateTarget = null
            return DemoIdentity(
                gameUid = target.gameUid,
                nickname = target.nickname ?: "演示账号",
                avatarType = target.avatarType ?: 900003,
            )
        }
        return pendingIdentity ?: gateway.nextIdentity().also { pendingIdentity = it }
    }

    fun cancelAddAccount() {
        reactivateTarget = null
        pendingIdentity = null
        val current = _gateState.value
        if (current is GateState.Main) {
            _gateState.value = current.copy(showLoginOverlay = false)
        }
    }

    fun onLoginSuccess(identity: DemoIdentity) {
        pendingIdentity = null
        val current = _accounts.value
        val index = current.indexOfFirst { it.gameUid == identity.gameUid }
        val upserted = ArcoAccount(
            gameUid = identity.gameUid,
            nickname = identity.nickname,
            avatarType = identity.avatarType,
            avatarThumbKey = current.getOrNull(index)?.avatarThumbKey,
            loggedIn = true,
            isCurrent = true,
        )
        _accounts.value = if (index >= 0) {
            current.mapIndexed { i, account ->
                if (i == index) upserted else account.copy(isCurrent = false)
            }
        } else {
            current.map { it.copy(isCurrent = false) } + upserted
        }
        _gateState.value = GateState.Main(showLoginOverlay = false)
    }

    /** 点选即切，无二次确认（可逆）；未登录的账号走「重新登录」叠加层。 */
    fun switchAccount(gameUid: String) {
        val current = _accounts.value
        val target = current.firstOrNull { it.gameUid == gameUid } ?: return
        if (target.loggedIn) {
            _accounts.value = current.map { it.copy(isCurrent = it.gameUid == gameUid) }
        } else {
            reactivateTarget = target
            _gateState.value = GateState.Main(showLoginOverlay = true)
        }
    }

    fun addAccount() {
        reactivateTarget = null
        _gateState.value = GateState.Main(showLoginOverlay = true)
    }

    /**
     * 登出：只置 loggedIn=false（账号与本地/云端数据一律保留，§8.4.0 硬规则）。
     * 若登出的正是当前账号，把 isCurrent 让给另一个已登录账号；一个都不剩才回登录墙。
     */
    fun logout(gameUid: String) {
        val current = _accounts.value
        val target = current.firstOrNull { it.gameUid == gameUid } ?: return
        val updated = current.map {
            if (it.gameUid != gameUid) it else it.copy(loggedIn = false, isCurrent = false)
        }
        if (!target.isCurrent) {
            _accounts.value = updated
            return
        }
        val next = updated.firstOrNull { it.loggedIn }
        _accounts.value = if (next == null) {
            updated
        } else {
            updated.map { it.copy(isCurrent = it.gameUid == next.gameUid) }
        }
        if (next == null) _gateState.value = GateState.Login
    }
}

@Composable
fun AppGate() {
    val vm: GateViewModel = viewModel()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val gateState by vm.gateState.collectAsStateWithLifecycle()
    val app = vm.getApplication<Application>()

    CompositionLocalProvider(
        LocalAccounts provides accounts,
        LocalAccountActions provides AccountActions(
            switchAccount = vm::switchAccount,
            addAccount = vm::addAccount,
            logout = vm::logout,
        ),
    ) {
        when (val current = gateState) {
            GateViewModel.GateState.Login -> {
                // 🔴 身份只在进入本分支时取一次（remember 包住）：每次 recompose 发号会让
                // VM 的 key 与身份一直漂移，二维码每帧重出一张。
                val identity = remember { vm.consumeIdentity() }
                val loginViewModel: LoginViewModel = viewModel(
                    key = "first_login",
                    factory = LoginViewModel.factory(app, identity),
                )
                val loginState by loginViewModel.uiState.collectAsStateWithLifecycle()
                LoginScreen(viewModel = loginViewModel, addAccount = false)
                // VM 跨组合持久：重进本分支（登出最后一个账号后回墙）init 不再跑，靠 begin() 重启
                LaunchedEffect(loginViewModel) { loginViewModel.begin() }
                DisposableEffect(loginViewModel) {
                    onDispose { loginViewModel.cancel() }
                }
                LaunchedEffect(loginState) {
                    (loginState as? LoginUiState.LoggedIn)?.let { vm.onLoginSuccess(it.identity) }
                }
            }

            is GateViewModel.GateState.Main -> {
                Box(Modifier.fillMaxSize()) {
                    ArcoNavHost()
                    if (current.showLoginOverlay) {
                        val identity = remember { vm.consumeIdentity() }
                        val overlayViewModel: LoginViewModel = viewModel(
                            key = "overlay_${identity.gameUid}",
                            factory = LoginViewModel.factory(app, identity),
                        )
                        val overlayState by overlayViewModel.uiState.collectAsStateWithLifecycle()
                        // 不透明纯色覆盖：盖住顶栏与底部导航，阻断穿透点击
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .background(MaterialTheme.colorScheme.surface),
                        ) {
                            LoginScreen(
                                viewModel = overlayViewModel,
                                addAccount = true,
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
                            (overlayState as? LoginUiState.LoggedIn)?.let { vm.onLoginSuccess(it.identity) }
                        }
                    }
                }
            }
        }
    }
}
