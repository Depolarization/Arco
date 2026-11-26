package com.gimw.arco.data.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 账号池（2026-10-28 用户裁决）：本机曾登录过的 uid 登记表，与同玩者判定无关。
 * 登录入池、登出只置 flag（私人数据保留）、重登清 flag；池 uid = 私人数据白名单。
 */
class AccountPoolTest {

    @Test
    fun `首次登入入池且可见`() {
        val pool = poolWithLoggedIn(emptyList(), listOf("A"))
        assertEquals(listOf(PooledAccount("A", loggedOut = false)), pool)
    }

    @Test
    fun `登出只置 flag，条目保留`() {
        val pool = poolWithLoggedIn(emptyList(), listOf("A", "B"))
        val after = poolWithLoggedOut(pool, "A")
        assertEquals(2, after.size)
        assertTrue(after.first { it.uid == "A" }.loggedOut)
        assertFalse(after.first { it.uid == "B" }.loggedOut)
    }

    @Test
    fun `重登清 flag，恢复多账户系统可见`() {
        val after = poolWithLoggedIn(
            listOf(PooledAccount("A", loggedOut = true), PooledAccount("B", loggedOut = true)),
            listOf("A"),
        )
        assertFalse(after.first { it.uid == "A" }.loggedOut)
        assertTrue(after.first { it.uid == "B" }.loggedOut)
        // 无变化时返回等值列表（上层据此跳过写盘）。
        assertEquals(after, poolWithLoggedIn(after, listOf("A")))
    }

    @Test
    fun `升级迁移——本机战绩 uid 一律先标已登出，随后由在册账号覆盖`() {
        val boot = poolBootstrapped(listOf("A", "B", "A", " "))
        assertEquals(listOf(PooledAccount("A", true), PooledAccount("B", true)), boot)
        // 当前在册的 A 登录态覆盖，已登出的 B 保持 flag。
        val after = poolWithLoggedIn(boot, listOf("A"))
        assertFalse(after.first { it.uid == "A" }.loggedOut)
        assertTrue(after.first { it.uid == "B" }.loggedOut)
    }

    @Test
    fun `私人数据白名单包含已登出账号`() {
        val pool = listOf(PooledAccount("A", loggedOut = true), PooledAccount("B"))
        assertEquals(setOf("A", "B"), poolUids(pool))
    }

    @Test
    fun `编解码往返 + 容错——坏 JSON 与空值都是空池（宁缺毋错）`() {
        val pool = listOf(PooledAccount("A", true), PooledAccount("B", false))
        assertEquals(pool, decodeAccountPool(encodeAccountPool(pool)))
        assertEquals(emptyList<PooledAccount>(), decodeAccountPool(null))
        assertEquals(emptyList<PooledAccount>(), decodeAccountPool("not-json"))
        assertEquals(emptyList<PooledAccount>(), decodeAccountPool("{}"))
        // 缺省 loggedOut 字段按可见（false）解析。
        assertEquals(listOf(PooledAccount("C", false)), decodeAccountPool("""[{"uid":"C"}]"""))
    }

    @Test
    fun `登出未入池账号会补一条已登出记录（不丢 uid）`() {
        val after = poolWithLoggedOut(emptyList(), "X")
        assertEquals(listOf(PooledAccount("X", true)), after)
    }
}
