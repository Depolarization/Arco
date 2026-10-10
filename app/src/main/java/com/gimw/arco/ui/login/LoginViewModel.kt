package com.gimw.arco.ui.login

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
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
import kotlinx.coroutines.Dispatchers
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

/**
 * 保存动作回执（R-07）：Success 带相册相对路径（Snackbar 文案参数）；Failure 已含可展示文案。
 */
sealed interface QrSaveOutcome {
    data class Success(val albumPath: String) : QrSaveOutcome
    data class Failure(val message: String) : QrSaveOutcome
}

class LoginViewModel(
    app: Application,
    private val auth: AuthManager,
) : AndroidViewModel(app) {

    private val _uiState = MutableStateFlow<LoginUiState>(LoginUiState.Checking)
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    private var flowJob: Job? = null

    private val _qrSaving = MutableStateFlow(false)

    /** 保存进行中：UI 据此禁用按钮并显示进度环 */
    val qrSaving: StateFlow<Boolean> = _qrSaving.asStateFlow()

    /** 相册里最后保存的那张二维码的 uri：只在登录成功这一刻删（R-08），换码/取消不动 */
    private var lastSavedQrUri: Uri? = null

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
                    is LoginResult.Success -> {
                        // R-08：登录成功这一刻静默删除已保存二维码，置 LoggedIn 之前调
                        deleteSavedQr()
                        _uiState.value = LoginUiState.LoggedIn(result.accountKey)
                    }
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

    /**
     * 保存当前展示的二维码到相册（R-07）：Pictures/Arco/二维码/扫码登录_yyyy-MM-dd.png，强制 PNG。
     * 位图由 UI 按 payload 缓存的同一编码逻辑现场生成，不 recycle（UI 仍在展示同一张码）。
     */
    suspend fun saveQrToAlbum(): QrSaveOutcome {
        val state = _uiState.value as? LoginUiState.Qr
            ?: return QrSaveOutcome.Failure(saveFailedText())
        // 防重入：UI 已按 qrSaving 禁用，这里兜住竞态
        if (!_qrSaving.compareAndSet(expect = false, update = true)) {
            return QrSaveOutcome.Failure(saveFailedText())
        }
        return try {
            val bitmap = encodeQrBitmap(state.qrPayload)
            val baseName = qrSaveBaseName(QR_FILE_PREFIX, qrDateText())
            val uri = QrImageSaver(getApplication()).saveBitmap(bitmap, baseName)
            if (uri != null) lastSavedQrUri = uri
            QrSaveOutcome.Success(qrAlbumPath())
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: Exception) {
            QrSaveOutcome.Failure(e.message ?: saveFailedText())
        } finally {
            _qrSaving.value = false
        }
    }

    /**
     * 登录成功后的相册清理（R-08）：只删最后保存的那一张，先取 uri 并立即清状态避免重复删。
     * 🔴 静默容错 —— 走 IO 协程，删图失败（含返回 false / 抛异常）只记 Log.w，绝不影响登录流程。
     */
    private fun deleteSavedQr() {
        val uri = lastSavedQrUri ?: return
        lastSavedQrUri = null
        viewModelScope.launch(Dispatchers.IO) {
            val deleted = QrImageSaver(getApplication()).deleteSaved(uri)
            if (!deleted) {
                Log.w("ArcoQr", "删除已保存二维码失败：uri=$uri")
            }
        }
    }

    private fun saveFailedText(): String =
        getApplication<Application>().getString(R.string.toast_save_failed)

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
