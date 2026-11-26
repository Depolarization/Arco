package com.gimw.arco.sdk

/**
 * 桌面侧：**null = Windows 通道冻结**（2026-10-31 用户裁决；见 [BrokerAdmin] 的 KDoc）。
 *
 * 冻结边界写清楚：jvmSharedMain 里的协议与核心（BrokerContract/BrokerCore/BrokerState/ConsumerCore）
 * 是平台无关代码，随桌面目标一起编译——它们不构成「桌面改造」，因为桌面没有任何传输实现，
 * 也没有任何路径能把 grant 写进 [GrantStore]（`createBrokerAdmin()` 返回 null ⇒ 管理卡隐藏，
 * 无 provider/无回环 socket/无文件中转）。P2 解冻时本文件是第一个要改的地方。
 */
actual fun createBrokerAdmin(): BrokerAdmin? = null
