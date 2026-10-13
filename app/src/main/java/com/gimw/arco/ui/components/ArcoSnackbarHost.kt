package com.gimw.arco.ui.components

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * 全工程唯一的 Snackbar 宿主：各处 Snackbar 都经本组件渲染，样式/边距只在此定义一次。
 *
 * 两条约定（改本文件或新增调用点前先读）：
 *
 * 1. **显式四色槽**：`containerColor/contentColor/actionContentColor/dismissActionContentColor`
 *    全部显式传入，不吃 M3 默认回落（沿用 LoginScreen 既有经验：夜间模式下默认回落会浅底浅字不可读）。
 *
 * 2. **duration 必须显式传**（M3 1.3.2 字节码已证实的坑）：`showSnackbar` 的 `duration` 默认值是条件式——
 *    `actionLabel == null ⇒ Short`，`actionLabel != null ⇒ Indefinite`（**永不自动消失**）。
 *    本工程约定：带 actionLabel ⇒ `SnackbarDuration.Long`；纯提示 ⇒ `SnackbarDuration.Short`。
 */
@Composable
fun ArcoSnackbarHost(hostState: SnackbarHostState, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    SnackbarHost(hostState = hostState, modifier = modifier) { data ->
        Snackbar(
            snackbarData = data,
            containerColor = cs.inverseSurface,
            contentColor = cs.inverseOnSurface,
            actionContentColor = cs.inversePrimary,
            dismissActionContentColor = cs.inverseOnSurface,
        )
    }
}

/** 无 Scaffold 槽位的页面（Box 内）用：底部居中 + 8dp 边距（M3 规范建议值）。 */
@Composable
fun BoxScope.ArcoSnackbarHostBottom(hostState: SnackbarHostState) {
    ArcoSnackbarHost(hostState, Modifier.align(Alignment.BottomCenter).padding(8.dp))
}
