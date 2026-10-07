package com.gimw.arco.ui.login

import androidx.compose.runtime.compositionLocalOf

data class ArcoAccount(
    val gameUid: String,
    val nickname: String?,
    val avatarType: Int?,        // 千星 f1：900001/900002/900003/null
    val avatarThumbKey: String?,
    val loggedIn: Boolean,
    val isCurrent: Boolean,
)

data class AccountActions(
    val switchAccount: (gameUid: String) -> Unit,
    val addAccount: () -> Unit,
    val logout: (gameUid: String) -> Unit,
)

val LocalAccounts = compositionLocalOf<List<ArcoAccount>> { error("LocalAccounts not provided") }
val LocalAccountActions = compositionLocalOf<AccountActions> { error("LocalAccountActions not provided") }
