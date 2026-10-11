package com.gimw.arco.data.auth

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * F1 串号根治的防回归：双 AuthManager 实例共享盘上凭据存储（GateViewModel 与
 * SyncOrchestrator 各一），一侧切号后，另一侧的陈旧缓存**绝不能**再被当作活跃凭据返回。
 * 全 fake：不碰 Keystore、不碰网络。
 */
class ActiveRecordCacheTest {

    private class FakeStore {
        val records = HashMap<String, StoredCredential>()
        var active: String? = null
        var loads = 0

        suspend fun activeKey(): String? = active

        suspend fun load(key: String): StoredCredential? {
            loads++
            return records[key]
        }
    }

    private fun record(key: String, uid: String) = StoredCredential(
        accountKey = key,
        gameUid = uid,
        stoken = "s-$key",
        loginToken = null,
        ugcToken = "t-$key",
        ugcTokenExpireAt = Long.MAX_VALUE / 2,
        stokenExpireAt = 0L,
        updatedAt = 0L,
        stokenCookie = "ck-$key",
        region = "cn_gf01",
    )

    private fun storeWith(vararg records: StoredCredential, activeKey: String): FakeStore =
        FakeStore().apply {
            records.forEach { this.records[it.accountKey] = it }
            active = activeKey
        }

    @Test
    fun `切号后其它实例的陈旧缓存必须让位于盘上活跃账号——事故形态复现`() = runTest {
        val store = storeWith(
            record("kA", "261958214"),
            record("kB", "277195128"),
            activeKey = "kA",
        )
        val uiCache = ActiveRecordCache(store::activeKey, store::load)
        val syncCache = ActiveRecordCache(store::activeKey, store::load)

        // 同步实例先读过 A（缓存 A），UI 实例随后切号到 B 并只失效自己的缓存
        assertEquals("261958214", syncCache.get()?.gameUid)
        store.active = "kB"
        uiCache.invalidate()
        assertEquals("277195128", uiCache.get()?.gameUid)

        // 修复前：syncCache.get() 返回缓存的 A ⇒ A 的战绩按 B 的 uid 落库（214 行串号）。
        // 修复后：cached 与盘上活跃键不符 ⇒ 弃用重读，落库身份 = 凭据身份 = B。
        val got = syncCache.get()
        assertEquals("kB", got?.accountKey)
        assertEquals("277195128", got?.gameUid)
    }

    @Test
    fun `活跃键未变时命中缓存不重复读盘`() = runTest {
        val store = storeWith(record("kA", "111"), activeKey = "kA")
        val cache = ActiveRecordCache(store::activeKey, store::load)
        repeat(3) { assertEquals("111", cache.get()?.gameUid) }
        assertEquals(1, store.loads)
    }

    @Test
    fun `活跃键为空返回空并作废缓存`() = runTest {
        val store = storeWith(record("kA", "111"), activeKey = "kA")
        val cache = ActiveRecordCache(store::activeKey, store::load)
        assertEquals("111", cache.get()?.gameUid)
        store.active = null
        assertNull(cache.get())
        // 重新指回 A：不是拿残留，而是重新读盘
        store.active = "kA"
        assertEquals("111", cache.get()?.gameUid)
    }

    @Test
    fun `put 写入非活跃键的记录不会被下一次 get 采信`() = runTest {
        val store = storeWith(record("kA", "111"), record("kB", "222"), activeKey = "kB")
        val cache = ActiveRecordCache(store::activeKey, store::load)
        cache.put(record("kA", "111"))
        assertEquals("222", cache.get()?.gameUid)
    }

    @Test
    fun `活跃键指向盘上不存在的记录时返回空`() = runTest {
        val store = FakeStore().apply { active = "ghost" }
        val cache = ActiveRecordCache(store::activeKey, store::load)
        assertNull(cache.get())
    }
}
