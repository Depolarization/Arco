package com.gimw.arco.data.auth

/**
 * 读取凭据的**三态**结论（T1）：把「没有凭据」与「有凭据但这次读不出来」分开。
 *
 * 🔴 存在的理由：旧 [CredentialStore.load] 只有一个 `null`，于是「Keystore 密钥暂时丢失」
 * 这种**可恢复**的故障也只能塌成「未登录」，而上层唯一的补救就是把密文删掉 —— 用户被永久
 * 赶去重新扫码（事故 T1）。三态让调用方能够「保留密文 + 标记账号需重新登录」。
 */
sealed interface CredentialState {

    /** 读到并解密成功。 */
    data class Ok(val credential: StoredCredential) : CredentialState

    /**
     * 盘上有密文但**这次**读不出来：密文必须原样保留，不得清理。
     *
     * @param gameUid 明文索引里的角色 UID；索引缺失（老数据）时为 null，调用方按旧行为降级。
     * @param reason 机器可读的失败类别（如 `keystore_key_lost` / `payload_corrupt` / `decrypt_failed`），
     *        **只含类别，不含任何凭据内容**，可安全进日志。
     */
    data class Unreadable(val gameUid: String?, val reason: String) : CredentialState

    /** 盘上确实没有该账户的密文（真未登录）。 */
    data object Absent : CredentialState
}

/**
 * 凭据加密存储契约（W3b 平台边界）。
 *
 * 🔴 具体实现（Android Keystore AES-256-GCM + SharedPreferences / 桌面端 DPAPI）留在各平台源集：
 * - androidMain `AndroidCredentialStore` = 迁移前逐字逻辑（别名/密文格式/commit 语义/降级策略一律不变）；
 * - 调用点 `CredentialStore(app)` 由 androidMain 同名工厂函数 [com.gimw.arco.data.auth.CredentialStore] 承接
 *   （照 W3a `LocalRepository` 先例：`import` 同带类型与顶层函数）。
 *
 * 桌面端 DPAPI actual 由 W7 提供；本单共享层只按接口注入（AuthManager 不 new 实现），故 desktop 无实现也能编译。
 *
 * 语义红线（全部由实现保证）：磁盘上绝不明文、读取失败安全降级为「未登录」、全类不打凭据明文进日志。
 */
interface CredentialStore {

    /** 由登录身份派生隔离键（单向、稳定、不含明文）；无任何身份字段时抛 [IllegalArgumentException]。 */
    fun accountKeyFor(
        gameUid: String?,
        accountId: String? = null,
        cookieString: String? = null,
        loginToken: String? = null,
    ): String

    /** 当前活跃账户键；没有则 null（未登录）。 */
    suspend fun activeAccountKey(): String?

    suspend fun setActiveAccount(accountKey: String)

    /** 已保存的账户键列表（哈希值，非明文 UID），供多账户切换。 */
    suspend fun savedAccountKeys(): List<String>

    /** 加密写入整条凭据；不改活跃账户。返回是否落盘成功。 */
    suspend fun save(credential: StoredCredential): Boolean

    /**
     * 🔴 刷新路径专用的加密写入（2026-10-25 审计 A1/A2，存储层原子闸）。
     *
     * 与 [save]（登录路径，允许新账号落盘）的差别是两条拒绝规则，且判定必须与写入
     * 在**同一把进程级锁内**原子完成：
     * 1. 盘上**无此键** ⇒ 拒绝写入 —— 在飞续期不得复活已登出/已移除的账号
     *    （否则 `obtainKey` 会重新生成 Keystore 密钥，把含长期 stoken 的完整凭据写回盘上）；
     * 2. 盘上记录的 updatedAt **严格晚于** [baseUpdatedAt] ⇒ 拒绝写入 ——
     *    陈旧快照不得覆盖新状态（重登刚写入的新 stoken 不被在飞旧续期整条回退）。
     *
     * 🔴 [baseUpdatedAt] 必须传**读快照时刻**盘上记录的 updatedAt（发起续期网络请求**之前**取的值），
     *    不是写盘时刻 —— 复审 2026-10-26 阻断项：调用方在网络返回后才打 `now()` 戳的话，
     *    该戳恒新于重登写入，陈旧判定会完全失效。
     *    时钟回拨导致误拒的代价只是少存一次 token、下轮续期自愈，可接受。
     *
     * 返回是否落盘成功；拒绝写入返回 false（调用方按既有 PersistFailed 分支处理）。
     */
    suspend fun saveForRefresh(credential: StoredCredential, baseUpdatedAt: Long = credential.updatedAt): Boolean =
        save(credential)

    /** 只清 `ugc_token` 的非破坏性原子操作；返回是否真的改变了盘上状态。 */
    suspend fun clearUgcToken(accountKey: String? = null): Boolean

    /** 解密读取；[accountKey] 为空时读活跃账户；任何异常降级为 null（未登录）。 */
    suspend fun load(accountKey: String? = null): StoredCredential?

    /**
     * T1：与 [load] 读同一份盘，但把「读不出来」如实分成 [CredentialState] 三态返回，
     * 🔴 且**任何** Unreadable 分支都**不得清理密文**（可恢复故障留给下一次重试）。
     * [load] 必须由本方法实现（内部塌成 `Ok → cred / 其余 → null`），避免两套逻辑分叉。
     */
    suspend fun loadState(accountKey: String? = null): CredentialState

    /** 清除指定账户（默认活跃账户）的密文与密钥；若为活跃账户一并清活跃键。 */
    suspend fun clear(accountKey: String? = null)
}

/**
 * 🔴 W5b：`Any?` 容错工厂（原 androidMain `CredentialStore(context: Context)` 提升为 expect，照 `ArcoDatabase.getInstance` 先例）。
 *
 * 共享 UI（records 屏）只能传平台无关句柄 ⇒
 *  • androidMain actual：传 Context 就用它（:app 既有 `CredentialStore(app)` 零改动），否则回退已装 application Context；
 *  • desktopMain actual：占位实现，保证可编译；真存取（DPAPI/文件）留 W7。
 */
expect fun CredentialStore(context: Any? = null): CredentialStore
