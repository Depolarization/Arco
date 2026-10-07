// 登录页状态机（M0 演示版，规格 §8.2）：Checking → Qr(待扫/已扫) → Finalizing → LoggedIn。
// 与 GIGI LoginViewModel 的差异是刻意的：本版没有角色选择、没有服务器预选、不落凭据、
// 不保存二维码到相册——扫码时序全部由 DemoLoginGateway 的 delay 推进（不联网）。

package com.gimw.arco.ui.login

import android.app.Application
import android.graphics.Bitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.gimw.arco.data.login.DemoIdentity
import com.gimw.arco.data.login.DemoLoginGateway
import com.gimw.arco.data.login.DemoStage
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface LoginUiState {
    data object Checking : LoginUiState
    data class Qr(val qrPayload: String, val scanned: Boolean) : LoginUiState
    data object Finalizing : LoginUiState
    data class Failed(val message: String) : LoginUiState
    data class LoggedIn(val identity: DemoIdentity) : LoginUiState
}

class LoginViewModel(
    app: Application,
    private val identity: DemoIdentity,
) : AndroidViewModel(app) {

    private val gateway = DemoLoginGateway()

    private val _uiState = MutableStateFlow<LoginUiState>(LoginUiState.Checking)
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    private var flowJob: Job? = null

    init {
        begin()
    }

    /** 重开一轮：丢弃旧 Job 后重新 collect（「刷新二维码」按钮的唯一动作）。 */
    fun begin() {
        flowJob?.cancel()
        flowJob = viewModelScope.launch {
            _uiState.value = LoginUiState.Checking
            try {
                gateway.begin(identity).collect { (stage, payload) ->
                    when (stage) {
                        DemoStage.Checking -> _uiState.value = LoginUiState.Checking
                        DemoStage.Qr -> _uiState.value = LoginUiState.Qr(payload, scanned = false)
                        DemoStage.Scanned -> _uiState.value = LoginUiState.Qr(payload, scanned = true)
                        DemoStage.Finalizing -> _uiState.value = LoginUiState.Finalizing
                    }
                }
                _uiState.value = LoginUiState.LoggedIn(identity)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                _uiState.value = LoginUiState.Failed(e.message ?: "unknown")
            }
        }
    }

    fun retry() = begin()

    /**
     * 离开组合时丢弃进行中的流程并复位终态。
     * 🔴 必须存在：本 VM 挂在 Activity 级 ViewModelStore 上、跨组合进出持久，
     * 「添加账号」叠加层退出后若残留 LoggedIn，下一次进入叠加层会被 LaunchedEffect 立即消费
     * 而瞬间自关（GIGI V7E 实测过的同一个坑）。
     */
    fun cancel() {
        flowJob?.cancel()
        flowJob = null
        _uiState.value = LoginUiState.Checking
    }

    /** ZXing 编码：URL → BitMatrix → 黑白位图（UI 侧 asImageBitmap 后展示）。 */
    fun encodeQrBitmap(payload: String, size: Int = QR_SIZE): Bitmap {
        val matrix = try {
            com.google.zxing.qrcode.QRCodeWriter().encode(
                payload,
                com.google.zxing.BarcodeFormat.QR_CODE,
                size,
                size,
                mapOf(com.google.zxing.EncodeHintType.MARGIN to 1),
            )
        } catch (e: Exception) {
            throw IOException("二维码生成失败", e)
        }
        val pixels = IntArray(matrix.width * matrix.height)
        var i = 0
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                pixels[i++] = if (matrix.get(x, y)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
            }
        }
        return Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
    }

    companion object {
        private const val QR_SIZE = 560

        fun factory(app: Application, identity: DemoIdentity): ViewModelProvider.Factory =
            object : ViewModelProvider.AndroidViewModelFactory(app) {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    LoginViewModel(app, identity) as T
            }
    }
}
