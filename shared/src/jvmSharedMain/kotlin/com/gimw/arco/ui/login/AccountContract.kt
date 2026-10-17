package com.gimw.arco.ui.login

import androidx.compose.runtime.compositionLocalOf

data class ArcoAccount(
    val gameUid: String,
    val nickname: String?,
    val avatarType: Int?,        // 千星 f1：900001/900002/900003/null
    val avatarThumbKey: String?,
    val loggedIn: Boolean,
    val isCurrent: Boolean,
    // 上次同步成功时刻，epoch 毫秒；null = 从未同步。同步只跑当前活跃账号，
    // 非活跃账号停在此时刻，UI 需据此给「上次同步」提示以免误判数据不对（设计报告 §0.4）。
    val lastSyncedAt: Long? = null,
)

sealed interface SyncAge {
    data object Never : SyncAge
    data object JustNow : SyncAge
    data class Minutes(val n: Int) : SyncAge
    data class Hours(val n: Int) : SyncAge
    data class Days(val n: Int) : SyncAge
}

fun syncAge(nowMs: Long, lastSuccessAtMs: Long?): SyncAge {
    if (lastSuccessAtMs == null) return SyncAge.Never
    val delta = nowMs - lastSuccessAtMs
    if (delta < 60_000L) return SyncAge.JustNow // 未来时间（delta<0）一并归此，不产生负数
    if (delta < 3_600_000L) return SyncAge.Minutes((delta / 60_000L).toInt())
    if (delta < 86_400_000L) return SyncAge.Hours((delta / 3_600_000L).toInt())
    return SyncAge.Days((delta / 86_400_000L).toInt())
}

data class AccountActions(
    val switchAccount: (gameUid: String) -> Unit,
    val addAccount: () -> Unit,
    val logout: (gameUid: String) -> Unit,
)

val LocalAccounts = compositionLocalOf<List<ArcoAccount>> { error("LocalAccounts not provided") }
val LocalAccountActions = compositionLocalOf<AccountActions> { error("LocalAccountActions not provided") }
