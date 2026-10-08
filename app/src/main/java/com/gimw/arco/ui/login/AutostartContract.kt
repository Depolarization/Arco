package com.gimw.arco.ui.login

import androidx.compose.runtime.compositionLocalOf

data class AutostartActions(val toggle: () -> Unit)

val LocalAutostartEnabled = compositionLocalOf<Boolean> { false }
val LocalAutostartActions = compositionLocalOf<AutostartActions> { error("AutostartActions 未提供") }
