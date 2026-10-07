package com.gimw.arco.ui.login

import android.app.Application
import android.graphics.Bitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.gimw.arco.R
import com.gimw.arco.data.auth.AuthManager
import com.gimw.arco.data.auth.LoginResult
import com.gimw.arco.data.auth.QrState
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
    data class Failed(val messageRes: Int) : LoginUiState
    data class LoggedIn(val accountKey: String) : LoginUiState
}

class LoginViewModel(
    app: Application,
    private val auth: AuthManager,
) : AndroidViewModel(app) {

    private val _uiState = MutableStateFlow<LoginUiState>(LoginUiState.Checking)
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    private var flowJob: Job? = null

    init {
        begin()
    }

    fun begin() {
        flowJob?.cancel()
        flowJob = viewModelScope.launch {
            _uiState.value = LoginUiState.Checking
            var lastQrContent: String? = null
            try {
                val result = auth.loginByQrCode(
                    onState = { qr ->
                        when (qr) {
                            is QrState.Idle -> _uiState.value = LoginUiState.Checking
                            is QrState.WaitingForScan -> {
                                lastQrContent = qr.qrContent
                                _uiState.value = LoginUiState.Qr(qr.qrContent, scanned = false)
                            }
                            is QrState.ScannedAwaitingConfirm -> {
                                _uiState.value = LoginUiState.Qr(lastQrContent ?: "", scanned = true)
                            }
                            is QrState.Succeeded -> _uiState.value = LoginUiState.Finalizing
                            is QrState.Expired -> _uiState.value = LoginUiState.Failed(R.string.login_qr_expired)
                            is QrState.Cancelled -> _uiState.value = LoginUiState.Failed(R.string.login_failed_generic)
                            is QrState.Failed -> _uiState.value = LoginUiState.Failed(R.string.login_failed_generic)
                        }
                    },
                )
                when (result) {
                    is LoginResult.Success -> _uiState.value = LoginUiState.LoggedIn(result.accountKey)
                    is LoginResult.Failure -> _uiState.value = LoginUiState.Failed(R.string.login_failed_generic)
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                _uiState.value = LoginUiState.Failed(R.string.login_failed_generic)
            }
        }
    }

    fun retry() = begin()

    fun cancel() {
        flowJob?.cancel()
        flowJob = null
        _uiState.value = LoginUiState.Checking
    }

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

        fun factory(app: Application, auth: AuthManager): ViewModelProvider.Factory =
            object : ViewModelProvider.AndroidViewModelFactory(app) {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    LoginViewModel(app, auth) as T
            }
    }
}
