package com.gimw.arco.ui.broker

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.TextureView
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.gimw.arco.sdk.BrokerKit
import com.gimw.arco.sdk.PendingConsent
import com.gimw.arco.sdk.PreviewGeometry
import com.gimw.arco.sdk.QrCameraScanner
import com.gimw.arco.sdk.QrImageDecoder
import com.gimw.arco.sdk.ScanContentRouter
import com.gimw.arco.sdk.ScanFrameGeometry
import com.gimw.arco.sdk.ScanRoute
import com.gimw.arco.shared.generated.Res
import com.gimw.arco.shared.generated.action_cancel
import com.gimw.arco.shared.generated.action_done
import com.gimw.arco.shared.generated.broker_consent_deny
import com.gimw.arco.shared.generated.broker_consent_no_account
import com.gimw.arco.shared.generated.broker_scan_camera_denied
import com.gimw.arco.shared.generated.broker_scan_camera_hint
import com.gimw.arco.shared.generated.broker_scan_confirm_body
import com.gimw.arco.shared.generated.broker_scan_confirm_done
import com.gimw.arco.shared.generated.broker_scan_confirm_title
import com.gimw.arco.shared.generated.broker_scan_decoding
import com.gimw.arco.shared.generated.broker_scan_grant_done
import com.gimw.arco.shared.generated.broker_scan_invalid
import com.gimw.arco.shared.generated.broker_scan_invalid_reason
import com.gimw.arco.shared.generated.broker_scan_open_settings
import com.gimw.arco.shared.generated.broker_scan_pick_image
import com.gimw.arco.shared.generated.broker_scan_retry
import com.gimw.arco.ui.theme.ArcoTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/**
 * 扫码授权入口（2026-11-01）。
 *
 * ## 形态：**取景页为主，本地选图为页内次要入口**
 *
 * 扫码的本命场景是**跨设备**（另一块屏幕上的码）——摄像头拍不到自己的屏幕，
 * 所以「同机兄弟应用」只能走本地图片（见报告 §1 的几何表）。两者共用同一条
 * 解码 → [ScanContentRouter] 严格分流管线，**差别只在输入源**：
 *
 * ```
 * 我的页标题栏扫码 → 本页
 *    ├─ 相机取景（主）：Camera2 出帧 → zxing 解码 → 文本
 *    └─ 从相册选择（次）：文件选择器 → 位图解码 → 文本
 *                     ↓
 *   ScanContentRouter.route(text)
 *    ├─ LoginConfirm  ⇒ 确认页（明示当前账号，非静默）→ AuthManager.confirmQrLogin
 *    ├─ Authorize     ⇒ 授权页（scope + 账号选择）→ grant + approvePending
 *    └─ Invalid       ⇒ 「未识别」页（可重新扫码 / 关闭）
 * ```
 *
 * ## 2026-11-01 UI 重做（用户裁决 D17①/D18②/D19②）
 *
 * - **框即解码区**（D18②）：解码只解取景框那一块（[ScanFrameGeometry] 与
 *   [PreviewGeometry.viewRectToBuffer] 同一组数字），框不再是装饰，单帧像素降到约 1/4。
 * - 遮罩 + 四角标 + 提示紧贴框下，视觉重心明确；「从相册选择」降为文字按钮。
 * - **不做手电筒**（D19②）。
 * - 关闭按钮加半透明圆底；权限被拒给「去设置」，从设置回来自动重新检查。
 *
 * 🔴 **零信任**：图片与画面都是不可信输入，只可能落进上面三条路，没有第四条。
 * 🔴 **不静默**：两条路都必须经过用户显式确认（确认页 / 授权页），没有「扫到即执行」。
 * 🔴 **权限最小**：只申请 CAMERA；拒绝后**不退出页面**——仍可用「从相册选择」。
 */
class ScanEntryActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 取景期间别让屏幕睡过去：扫码是「举着手机对准」的动作，灭屏会把流程打断。
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            ArcoTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    ScanRouteHost(
                        context = this,
                        onFinish = { finish() },
                        // 诊断开关（见 ScanPatternDebug）：--ez pattern true 时用已知图案代替相机
                        debugPattern = intent?.getBooleanExtra("pattern", false) == true,
                    )
                }
            }
        }
    }
}

private sealed interface ScanPhase {
    /** 取景页（主形态）。相机不可用/未授权时本页会降级成「只能从相册选」。 */
    data object Camera : ScanPhase

    /** 从相册选图后的解码中（位图解码，通常 <100ms）。 */
    data object Decoding : ScanPhase

    data class GrantConsent(val pending: PendingConsent, val appLabel: String) : ScanPhase
    data class LoginConfirm(val ticket: String, val tokenTypes: Int) : ScanPhase
    data class Invalid(val reason: String) : ScanPhase
    data class Done(val message: String) : ScanPhase
}

@Composable
private fun ScanRouteHost(context: Context, onFinish: () -> Unit, debugPattern: Boolean = false) {
    var phase by remember { mutableStateOf<ScanPhase>(ScanPhase.Camera) }
    val scope = rememberCoroutineScope()

    // 相机权限：进页面申请一次；拒绝 ⇒ 取景页降级（仍可选图），不退出页面。
    var cameraDenied by remember {
        mutableStateOf(
            context.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED,
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> cameraDenied = !granted }

    LaunchedEffect(Unit) {
        if (cameraDenied) permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    // 从系统设置改完权限回来要自动生效，否则用户会卡在「已授权但仍显示未授权」。
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                cameraDenied =
                    context.checkSelfPermission(Manifest.permission.CAMERA) !=
                        PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // 文本 → 受控流程（相机与相册两条输入源共用）。
    suspend fun handleText(text: String?) {
        val route = text?.let { ScanContentRouter.route(it) }
        phase = when (route) {
            null -> ScanPhase.Invalid(getString(Res.string.broker_scan_invalid_reason, "decode failed"))
            is ScanRoute.Invalid ->
                ScanPhase.Invalid(getString(Res.string.broker_scan_invalid_reason, route.reason))
            is ScanRoute.LoginConfirm -> {
                // 二维码自带 expire：过期码本地就拒，不发必然失败的确认请求。
                val nowSec = System.currentTimeMillis() / 1000L
                if (route.expireSec != null && route.expireSec < nowSec) {
                    ScanPhase.Invalid(getString(Res.string.broker_scan_invalid_reason, "expired"))
                } else {
                    ScanPhase.LoginConfirm(route.ticket, route.tokenTypes ?: 1)
                }
            }
            is ScanRoute.Authorize -> {
                val pending = runCatching { BrokerKit.vault(context) }.getOrNull()
                    ?.pendingOfNonceAny(route.nonce)
                if (pending == null) {
                    ScanPhase.Invalid(getString(Res.string.broker_scan_invalid_reason, "unknown request"))
                } else {
                    val grants = runCatching { BrokerKit.grants(context) }.getOrNull()
                    val priorLabel = pending.preferredUid?.let { uid ->
                        grants?.find(pending.callerPackage, uid)?.labelSnapshot
                    } ?: pending.callerPackage.let { pkg ->
                        grants?.grantsOf(pkg)?.firstOrNull()?.labelSnapshot
                    }
                    ScanPhase.GrantConsent(
                        pending,
                        resolveDisplayLabel(context, priorLabel, pending.callerPackage),
                    )
                }
            }
        }
    }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        // 选图是**页内次要入口**：取消 ⇒ 回到取景页，不退出整个扫码流程。
        if (uri != null) {
            scope.launch {
                phase = ScanPhase.Decoding
                val text = withContext(Dispatchers.IO) { QrImageDecoder.decode(context, uri) }
                handleText(text)
            }
        }
    }

    when (val p = phase) {
        ScanPhase.Camera -> CameraStage(
            debugPattern = debugPattern,
            cameraDenied = cameraDenied,
            onDecoded = { text -> scope.launch { handleText(text) } },
            onPickImage = { pickImage.launch("image/*") },
            onOpenSettings = { context.openAppSettings() },
            onClose = onFinish,
        )

        ScanPhase.Decoding -> Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CircularProgressIndicator()
            Text(stringResource(Res.string.broker_scan_decoding), style = MaterialTheme.typography.bodyMedium)
        }

        is ScanPhase.Invalid -> Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(Res.string.broker_scan_invalid), style = MaterialTheme.typography.titleMedium)
            Text(
                p.reason,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = { phase = ScanPhase.Camera }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(Res.string.broker_scan_retry))
            }
            TextButton(onClick = onFinish) {
                Text(stringResource(Res.string.action_done))
            }
        }

        is ScanPhase.Done -> Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(p.message, style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = onFinish) {
                Text(stringResource(Res.string.action_done))
            }
        }

        is ScanPhase.LoginConfirm -> {
            var confirming by remember { mutableStateOf(false) }
            var failText by remember { mutableStateOf<String?>(null) }
            // 当前账号展示要读凭据容器（挂起），与确认页一起异步取。
            var accountText by remember { mutableStateOf<String?>(null) }
            LaunchedEffect(p.ticket) { accountText = currentAccountDisplay(context) }
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    stringResource(Res.string.broker_scan_confirm_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    stringResource(Res.string.broker_scan_confirm_body, accountText ?: "…"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = {
                        if (confirming) return@Button
                        confirming = true
                        scope.launch {
                            when (val r = BrokerKit.confirmLoginTicket(context, p.ticket, p.tokenTypes)) {
                                is BrokerKit.ConfirmOutcome.Success -> {
                                    phase = ScanPhase.Done(getString(Res.string.broker_scan_confirm_done))
                                }
                                is BrokerKit.ConfirmOutcome.NotLoggedIn -> {
                                    failText = getString(Res.string.broker_consent_no_account)
                                    confirming = false
                                }
                                is BrokerKit.ConfirmOutcome.Failed -> {
                                    failText = r.message
                                    confirming = false
                                }
                            }
                        }
                    },
                    enabled = !confirming && failText == null,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(Res.string.broker_scan_confirm_title))
                }
                failText?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = onFinish) {
                        Text(stringResource(Res.string.broker_consent_deny))
                    }
                }
            }
        }

        is ScanPhase.GrantConsent -> {
            var accounts by remember { mutableStateOf<List<BrokerKit.ConsentAccount>>(emptyList()) }
            var loaded by remember { mutableStateOf(false) }
            LaunchedEffect(p.pending.requestId) {
                accounts = runCatching { BrokerKit.consentAccounts(context) }.getOrDefault(emptyList())
                loaded = true
            }
            if (!loaded) {
                CircularProgressIndicator(Modifier.padding(24.dp))
            } else {
                Column(Modifier.fillMaxSize()) {
                    BrokerConsentContent(
                        context = context,
                        record = p.pending,
                        appLabel = p.appLabel,
                        accounts = accounts,
                        mode = BrokerConsentMode.SCAN,
                        onDone = { _ ->
                            scope.launch {
                                phase = ScanPhase.Done(
                                    getString(Res.string.broker_scan_grant_done, p.appLabel),
                                )
                            }
                        },
                        onDismiss = onFinish,
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------- 取景页

/**
 * 取景页（主形态）。
 *
 * 层级（自下而上）：预览 → 遮罩挖洞 → 四角标 → 提示 → 关闭 → 底部操作。
 * 相机不可用/未授权时**就地降级**：预览与遮罩都不画，只留说明 + 出口，
 * 不把用户踢出流程——「扫码」的两种输入源在这一页同时可见。
 */
@Composable
private fun CameraStage(
    cameraDenied: Boolean,
    debugPattern: Boolean = false,
    onDecoded: (String) -> Unit,
    onPickImage: () -> Unit,
    onOpenSettings: () -> Unit,
    onClose: () -> Unit,
) {
    var cameraError by remember { mutableStateOf<String?>(null) }
    val live = !cameraDenied && cameraError == null

    BoxWithConstraints(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        val density = LocalDensity.current.density
        val viewW = constraints.maxWidth
        val viewH = constraints.maxHeight
        // 取景框几何：画框与解码区用**同一个**纯函数结果（漂移 = 「框里有码却扫不出」）。
        val frame = remember(viewW, viewH, density) {
            ScanFrameGeometry.frameRect(viewW, viewH, density)
        }

        if (live && debugPattern) {
            PatternPreview(modifier = Modifier.fillMaxSize())
            ScanFrameOverlay(frame = frame, viewWidth = viewW, viewHeight = viewH)
        } else if (live) {
            CameraPreview(
                scanRegion = frame,
                onDecoded = onDecoded,
                onFailure = { cameraError = it },
                modifier = Modifier.fillMaxSize(),
            )
            ScanFrameOverlay(frame = frame, viewWidth = viewW, viewHeight = viewH)

            // 提示紧贴框下（原先在顶部 48dp，视线要在「提示」和「框」之间来回找）。
            Text(
                text = stringResource(Res.string.broker_scan_camera_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.9f),
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .offset(y = with(LocalDensity.current) { (frame.bottom + 16 * density).toDp() }),
            )
        } else {
            // 降级：不留黑屏，直接给说明与出口。
            Column(
                modifier = Modifier.align(Alignment.Center).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    text = if (cameraDenied) {
                        stringResource(Res.string.broker_scan_camera_denied)
                    } else {
                        cameraError ?: ""
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.9f),
                    textAlign = TextAlign.Center,
                )
                if (cameraDenied) {
                    Button(onClick = onOpenSettings) {
                        Text(stringResource(Res.string.broker_scan_open_settings))
                    }
                } else {
                    Button(onClick = { cameraError = null }) {
                        Text(stringResource(Res.string.broker_scan_retry))
                    }
                    // 「被系统禁用 / 被其它应用占用」这类失败重试没用，出口在设置里。
                    TextButton(onClick = onOpenSettings) {
                        Text(
                            text = stringResource(Res.string.broker_scan_open_settings),
                            color = Color.White.copy(alpha = 0.85f),
                        )
                    }
                }
            }
        }

        // 关闭：视觉 30dp 圆底（够小不抢戏），但外层留 48dp 触摸区（不牺牲可点性）。
        // 不用 IconButton：Material 会强加 48dp 最小尺寸，视觉上缩不下来（用户反馈「太大」）。
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .safeDrawingPadding()
                .padding(4.dp)
                .size(48.dp)
                .clickable(onClick = onClose),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .background(Color.White.copy(alpha = 0.18f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(Res.string.action_cancel),
                    tint = Color.White,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        // 底部操作：选图是**次要入口**，但必须看得见——给一层半透明药丸底 + 图标。
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .safeDrawingPadding()
                .padding(bottom = 28.dp),
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .background(Color.White.copy(alpha = 0.16f))
                    .clickable(onClick = onPickImage)
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.PhotoLibrary,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = stringResource(Res.string.broker_scan_pick_image),
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

/** 遮罩（框外压暗 62%）+ 四角标。两者都用 px 直接画，与 [ScanFrameGeometry] 完全对齐。 */
@Composable
private fun ScanFrameOverlay(
    frame: PreviewGeometry.Rect,
    viewWidth: Int,
    viewHeight: Int,
) {
    val density = LocalDensity.current.density
    val armPx = 28 * density
    val strokePx = 3 * density
    val scrim = Color.Black.copy(alpha = 0.62f)
    val corner = Color.White.copy(alpha = 0.92f)

    Canvas(modifier = Modifier.fillMaxSize()) {
        // 四块遮罩拼出中间的洞（比 BlendMode.Clear 稳，不依赖图层合成）。
        drawRect(scrim, Offset(0f, 0f), Size(viewWidth.toFloat(), frame.top))
        drawRect(
            scrim,
            Offset(0f, frame.bottom),
            Size(viewWidth.toFloat(), (viewHeight - frame.bottom).coerceAtLeast(0f)),
        )
        drawRect(scrim, Offset(0f, frame.top), Size(frame.left, frame.height))
        drawRect(
            scrim,
            Offset(frame.right, frame.top),
            Size((viewWidth - frame.right).coerceAtLeast(0f), frame.height),
        )

        // 四角标（L 形），比整圈边框更像「取景」而不是「卡片」。
        fun bracket(x: Float, y: Float, dx: Float, dy: Float) {
            drawLine(corner, Offset(x, y), Offset(x + dx * armPx, y), strokePx, StrokeCap.Round)
            drawLine(corner, Offset(x, y), Offset(x, y + dy * armPx), strokePx, StrokeCap.Round)
        }
        bracket(frame.left, frame.top, 1f, 1f)
        bracket(frame.right, frame.top, -1f, 1f)
        bracket(frame.left, frame.bottom, 1f, -1f)
        bracket(frame.right, frame.bottom, -1f, -1f)
    }
}

/** TextureView + Camera2 取景；解出第一个码即释放相机并回调。 */
@Composable
private fun CameraPreview(
    scanRegion: PreviewGeometry.Rect,
    onDecoded: (String) -> Unit,
    onFailure: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var scanner by remember { mutableStateOf<QrCameraScanner?>(null) }

    // 取景框随布局变化（旋转/分屏）时要同步给解码器，否则会按旧框裁。
    LaunchedEffect(scanRegion) { scanner?.setScanRegion(scanRegion) }

    // 🔴 相机与前台生命周期绑定：息屏/切后台必须先放相机再回来。
    //    否则「仅在使用中允许」在应用不可见时收回权限，回来开相机就抛 SecurityException，
    //    界面会误报「未获得相机权限」（2026-11-01 用户实测）。
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> scanner?.onResume()
                Lifecycle.Event.ON_PAUSE -> scanner?.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            TextureView(ctx).also { view ->
                val created = QrCameraScanner(
                    context = context,
                    textureView = view,
                    onDecoded = onDecoded,
                    onFailure = onFailure,
                )
                created.setScanRegion(scanRegion)
                scanner = created
                view.surfaceTextureListener = created
                // 显式 start：若 Surface 在设置监听之前就已就绪，光靠回调会永远等不到。
                created.start()
                if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    created.onResume()
                }
            }
        },
        onRelease = {
            scanner?.release()
            scanner = null
        },
    )
}

/** 跳到本应用的系统设置页（权限被永久拒绝时的唯一出口）。 */
private fun Context.openAppSettings() {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", packageName, null),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { startActivity(intent) }
}

/** 显示名解析链：grant 里落过的应用名快照 → 实时 PackageManager（受可见性限制，常失败）→ 包名兜底。 */
private fun resolveDisplayLabel(context: Context, labelSnapshot: String?, fallback: String): String =
    labelSnapshot?.takeIf { it.isNotBlank() } ?: runCatching {
        val pm = context.packageManager
        pm.getApplicationInfo(fallback, 0).loadLabel(pm).toString()
    }.getOrNull() ?: fallback

/** 确认接力页的当前账号展示：昵称优先，缺档案回退明文 UID（2026-10-31 UID 非隐私裁决）。 */
private suspend fun currentAccountDisplay(context: Context): String = runCatching {
    BrokerKit.consentAccounts(context).firstOrNull { it.isCurrent }
        ?.let { it.nickname ?: it.uid }
        ?: ""
}.getOrDefault("")
