package com.gimw.arco.sdk

import com.gimw.arco.platform.appContextOf

/**
 * Android 侧管理面：走 [BrokerKit] 单例（与 Provider / 授权页同一份 [GrantStore]，
 * 撤销即时生效——这正是「管理面与协议面共享一处事实」的全部意义）。
 */
actual fun createBrokerAdmin(): BrokerAdmin? = runCatching {
    BrokerKit.admin(appContextOf(null))
}.getOrElse { null }
