package com.gimw.arco.sdk

/**
 * 中枢**本机管理面**：「我的」页授权管理卡的只读 + 撤销入口（报告 §7.1）。
 *
 * 刻意只有这两件事：授权的**创建**只发生在授权页（人工同意），任何后台/管理路径都拿不到
 * 「直接 grant」的能力——撤销面存在的地方（本类），发放面必须不在。
 */
class BrokerAdmin(private val grants: GrantStore) {

    /** 全部授权行（含已被消费方主动 revoke 前的记录）。UI 展示用，无凭据字段。 */
    suspend fun grants(): List<Grant> = grants.all()

    /** 撤销一条授权。撤销后中枢对后续 acquire/exchange 一律拒发（BrokerCoreTest 钉死）。 */
    suspend fun revoke(grantId: String): Boolean = grants.revoke(grantId)
}

/**
 * 平台工厂：Android 返回真实管理面；桌面返回 **null**。
 *
 * 🔴 `null` 不是「没实现完」，而是 Windows 通道冻结（2026-10-31 用户裁决）的代码事实：
 * 桌面没有传输层 ⇒ 永远不会产生 grant ⇒ 管理面也不该在 UI 上占一个空位。
 * 消费方 UI（MyScreen 的授权卡）以 `LocalBrokerAdmin == null` 整段隐藏。
 */
expect fun createBrokerAdmin(): BrokerAdmin?
