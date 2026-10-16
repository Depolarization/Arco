package com.gimw.arco.data.auth

/**
 * 「当前活跃凭据」的读取缓存（F1 串号根治的落点）。
 *
 * 存在的理由：本进程有 ≥2 处 AuthManager 实例（GateViewModel 与 SyncOrchestrator 各一），
 * 各持独立的内存缓存；[AuthManager.switchAccount] 只失效**本实例**的缓存 ⇒ 另一实例的
 * 陈旧缓存仍指旧账号，于是「凭据 A 拉的战绩」会按「凭据 B 的 game_uid」落库
 * （2026-10-11 真机串号事故，uid 261958214 / 277195128 各 214 行 100% 同指纹）。
 *
 * 规则：**盘上活跃键是唯一事实源**。缓存命中前必须先校验 `cached.accountKey == activeKey()`，
 * 不符即弃用并从盘重读；活跃键为空 ⇒ 缓存一并作废，绝不返回无主凭据。
 *
 * 独立成类（而非 AuthManager 私有方法）的唯一目的就是可单测：AuthManager 依赖 Keystore，
 * 纯 JVM 测试构造不了；本类只吃两个函数引用，双实例切号场景可以直接复现。
 */
internal class ActiveRecordCache(
    private val activeKey: suspend () -> String?,
    private val load: suspend (String) -> StoredCredential?,
) {

    @Volatile
    private var cached: StoredCredential? = null

    /** 读「当前活跃账号」的凭据；缓存与盘上活跃键不一致时以盘为准（见类 KDoc）。 */
    suspend fun get(): StoredCredential? {
        val key = activeKey()
        if (key == null) {
            cached = null
            return null
        }
        cached?.let { if (it.accountKey == key) return it }
        val loaded = load(key) ?: return null
        cached = loaded
        return loaded
    }

    /** 写入一条刚落盘的凭据（登录成功 / 续期成功）；键由调用方保证与活跃键一致。 */
    fun put(record: StoredCredential) {
        cached = record
    }

    /** 本实例失效（切号 / 登出 / 作废 token）；其它实例靠 [get] 的活跃键校验兜底。 */
    fun invalidate() {
        cached = null
    }
}
