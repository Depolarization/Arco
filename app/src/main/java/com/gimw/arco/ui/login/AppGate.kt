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
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gimw.arco.data.auth.AuthHttp
import com.gimw.arco.data.auth.AuthManager
import com.gimw.arco.data.auth.CredentialStore
import com.gimw.arco.data.auth.DeviceIdProvider
import com.gimw.arco.data.keepalive.KeepAliveSchedule
import com.gimw.arco.data.local.LocalRepository
import com.gimw.arco.data.cloud.BuildConfigSaltProvider
import com.gimw.arco.data.cloud.CloudResultStore
import com.gimw.arco.data.sync.CloudRestoreOutcome
import com.gimw.arco.data.sync.SyncOrchestrator
import com.gimw.arco.data.sync.SyncOutcome
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.ui.navigation.ArcoNavHost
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class GateViewModel(app: Application) : AndroidViewModel(app) {

    val authManager: AuthManager = AuthManager(
        app,
        DeviceIdProvider(app),
        CredentialStore(app),
        AuthHttp(),
    )
    private val local = LocalRepository(app)
    private val orchestrator = SyncOrchestrator.get(app)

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

    private var reactivateUid: String? = null

    init {
        viewModelScope.launch {
            refreshAccounts()
            if (authManager.activeAccountKey() != null) {
                _gateState.value = GateState.Main(false)
                KeepAliveSchedule.schedule(getApplication())
                reloadSyncIdle()
            } else {
                _gateState.value = GateState.Login
            }
        }
    }

    private suspend fun refreshAccounts() {
        val keys = authManager.savedAccountKeys()
        val activeKey = authManager.activeAccountKey()
        val creds = keys.mapNotNull { k ->
            authManager.loadCredential(k)?.let { k to it }
        }
        val profiles = local.listProfiles().associateBy { it.gameUid }
        val knownUids = (creds.mapNotNull { it.second.gameUid } + profiles.keys).distinct()
        _accounts.value = knownUids.map { uid ->
            val credPair = creds.firstOrNull { it.second.gameUid == uid }
            val profile = profiles[uid]
            ArcoAccount(
                gameUid = uid,
                nickname = profile?.nickname,
                avatarType = profile?.avatarType,
                avatarThumbKey = profile?.avatarThumbKey,
                loggedIn = credPair != null,
                isCurrent = credPair?.first == activeKey,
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
                reloadSyncIdle()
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
            if (credKey != null) {
                authManager.logout(credKey)
            }
            refreshAccounts()
            if (authManager.activeAccountKey() == null) {
                KeepAliveSchedule.cancel(getApplication())
                _gateState.value = GateState.Login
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
            KeepAliveSchedule.schedule(getApplication())
        }
    }

    private suspend fun reloadSyncIdle() {
        val activeKey = authManager.activeAccountKey() ?: return
        val cred = authManager.loadCredential(activeKey) ?: return
        val uid = cred.gameUid ?: return
        val lastMs = local.getSyncState(uid, ArcoConstants.LEVEL_ID)?.lastSuccessAt
        _syncState.value = SyncUiState.Idle(lastMs)
    }

    fun autoSync() = launchSync(force = false)

    fun syncNow() = launchSync(force = true)

    private fun launchSync(force: Boolean) {
        if (_syncState.value is SyncUiState.Running) return
        viewModelScope.launch {
            val prevLastMs = when (val s = _syncState.value) {
                is SyncUiState.Idle -> s.lastSuccessAtMs
                is SyncUiState.Failed -> s.lastSuccessAtMs
                else -> null
            }
            _syncState.value = SyncUiState.Running()
            val outcome = try {
                orchestrator.sync(force = force) { restored, total ->
                    _syncState.value = SyncUiState.Running(CloudRestore(restored, total))
                }
            } catch (_: Exception) {
                SyncOutcome.RetryableFailure("unknown", null)
            }
            when (outcome) {
                is SyncOutcome.Throttled -> reloadSyncIdle()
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
}

@Composable
fun AppGate() {
    val vm: GateViewModel = viewModel()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val gateState by vm.gateState.collectAsStateWithLifecycle()
    val syncState by vm.syncState.collectAsStateWithLifecycle()
    val app = vm.getApplication<Application>()

    val cloudEnabled = BuildConfigSaltProvider().available()
    val currentUid = accounts.firstOrNull { it.isCurrent }?.gameUid
    val cloudResultStore = remember { CloudResultStore(app) }
    val lastUpload = currentUid?.let { uid ->
        cloudResultStore.snapshot(uid)?.let {
            CloudLastUpload(it.ok, it.atMs, it.uploadedMatches, it.message)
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
        LocalSyncActions provides SyncActions { vm.syncNow() },
        LocalCloudStatus provides cloudStatus,
        LocalCloudRestoreAction provides { vm.restoreFromCloud() },
    ) {
        when (val current = gateState) {
            GateViewModel.GateState.Login -> {
                val loginViewModel: LoginViewModel = viewModel(
                    key = "first_login",
                    factory = LoginViewModel.factory(app, vm.authManager),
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
                Box(Modifier.fillMaxSize()) {
                    ArcoNavHost()
                    LaunchedEffect(Unit) { vm.autoSync() }
                    if (current.showLoginOverlay) {
                        val overlayKey = remember { vm.consumeOverlayKey() }
                        val isReactivate = overlayKey.startsWith("overlay_reactivate_")
                        val overlayViewModel: LoginViewModel = viewModel(
                            key = overlayKey,
                            factory = LoginViewModel.factory(app, vm.authManager),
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
        }
    }
}
