// 账号池（2026-10-28 用户裁决）：本机「曾登录过」的账号登记表，与同玩者判定**无关**。
//
// 🔴 同玩者的定义：同一 play_at 秒、双方各有一局 ⇒ 这一局的同玩者。它是**公开数据**，
//    只看时间戳，与「谁在本机登录过 / 是否已登出」没有任何关系（代查设备尤其明显）。
//    读路径（RecordsContract.groupGames / peersByPlayAt、MatchDao.coPlayStat）只排除**当前活跃账号**。
//
// 🔴 账号池管的是**第一人称私人数据**的归属与保留：
//    - 首次登入的 uid 入池（[poolWithLoggedIn]）；
//    - 主动登出只把 flag 置 true（[poolWithLoggedOut]）——账号从多账户系统里不可见、私人数据
//      （自己的战绩/资料）仍保留在盘上，重新登录后自动套用；
//    - 「永不」档清洗只删**池外**的同玩占位行与资料，池内账号（含已登出）的战绩永不被误删；
//    - peer 落库只针对池外 uid ⇒ 不会给本机账号伪造「不完整的自己」占位行。
// 🔴 登出后该账号**仍会**作为公开同玩者出现在别人的对局里（只要同秒有局）——其本地真实行不被排除。
package com.gimw.arco.data.settings

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class PooledAccount(
    val uid: String,
    /** 多账户系统可见性：true = 已主动登出（不在账号列表）。同玩判定**绝不**读这个字段。 */
    val loggedOut: Boolean = false,
)

private val poolJson = Json { ignoreUnknownKeys = true }

/** 解析失败 ⇒ 空池（宁缺毋错：空池不产生任何删除；AppGate 的清洗另有「池已加载」守卫）。 */
fun decodeAccountPool(raw: String?): List<PooledAccount> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching { poolJson.decodeFromString<List<PooledAccount>>(raw) }
        .getOrDefault(emptyList())
        .filter { it.uid.isNotBlank() }
        .distinctBy { it.uid }
}

fun encodeAccountPool(pool: List<PooledAccount>): String = poolJson.encodeToString(pool)

/**
 * 登录态同步：首次登入的 uid **入池**；已在池中的 uid 清 loggedOut（重登 ⇒ 账号系统里恢复可见）。
 * 保持入池顺序（按首次出现），只更新 flag；无变化返回同一列表（调用方据此跳过写盘）。
 */
fun poolWithLoggedIn(pool: List<PooledAccount>, uids: Collection<String>): List<PooledAccount> {
    val byUid = LinkedHashMap<String, PooledAccount>()
    pool.forEach { byUid[it.uid] = it }
    uids.filter { it.isNotBlank() }.forEach { uid ->
        byUid[uid] = PooledAccount(uid, loggedOut = false)
    }
    return byUid.values.toList()
}

/** 主动登出：账号留在池中（私人数据保留），只是从多账户系统不可见。 */
fun poolWithLoggedOut(pool: List<PooledAccount>, uid: String): List<PooledAccount> {
    if (uid.isBlank()) return pool
    val byUid = LinkedHashMap<String, PooledAccount>()
    pool.forEach { byUid[it.uid] = it }
    byUid[uid] = PooledAccount(uid, loggedOut = true)
    return byUid.values.toList()
}

/**
 * 首次升级迁移：账号池键缺失时，用「本机已有真实战绩的 uid」补建池。
 *
 * 🔴 这些 uid 的登录态未知（可能是此前已主动登出的账号）⇒ **一律先按 loggedOut=true**；
 *    当前在册账号随后由 [poolWithLoggedIn] 清掉 flag。反序会把已登出账号误标成登录中。
 */
fun poolBootstrapped(ownLikeUids: Collection<String>): List<PooledAccount> =
    ownLikeUids.filter { it.isNotBlank() }
        .distinct()
        .map { PooledAccount(it, loggedOut = true) }

/** 池内全部 uid（私人数据白名单：战绩保留 / 不重复落 peer 占位行）。与同玩可见性无关。 */
fun poolUids(pool: List<PooledAccount>): Set<String> =
    pool.asSequence().map { it.uid }.toSet()
