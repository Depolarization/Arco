package com.gimw.arco.data.auth

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * W7a 门槛⑤：桌面 DPAPI 凭据存储的密文往返。
 * 🔴 「跨 Windows 用户解密失败」本机无法自动化（需两个账户）⇒ 留人工复测项，写入探针。
 * 这里验：① 文件确为密文（不含明文 stoken）② encrypt→decrypt 得回原值 ③ 非破坏性 clearUgcToken ④ 活跃账户语义。
 */
class DesktopCredentialStoreTest {

    private fun sample(key: String) = StoredCredential(
        accountKey = key,
        gameUid = "10086",
        stoken = "STOKEN_SUPER_SECRET",
        loginToken = null,
        ugcToken = "UGC_ABC",
        ugcTokenExpireAt = 123L,
        stokenExpireAt = 456L,
        updatedAt = 789L,
        cookieString = "ck=x",
        accountId = "acc1",
        updatedAtElapsedRealtime = 1L,
        stokenCookie = "sck=y",
        region = "cn_gf01",
    )

    @Test
    fun roundTripIsCiphertextNotPlaintext() {
        val dir = File(System.getProperty("java.io.tmpdir"), "arco-w7a-cred-${System.nanoTime()}")
        assertTrue(dir.mkdirs())
        val file = File(dir, "credential.bin")
        try {
            val store = DesktopCredentialStore(file)
            val key = "a".repeat(64)
            val cred = sample(key)
            assertTrue(runBlocking { store.save(cred) })

            // ① 盘上是密文：原始 stoken 明文不得出现在文件字节里。
            val raw = String(file.readBytes(), Charsets.ISO_8859_1)
            assertFalse("凭据文件疑似明文，含 stoken", raw.contains("STOKEN_SUPER_SECRET"))

            // ② encrypt→decrypt 得回原值（data class 结构相等）。
            val loaded = runBlocking { store.load(key) }
            assertNotNull(loaded)
            assertEquals(cred, loaded)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun activeAccountAndClearUgcTokenSemantics() {
        val dir = File(System.getProperty("java.io.tmpdir"), "arco-w7a-cred2-${System.nanoTime()}")
        assertTrue(dir.mkdirs())
        val file = File(dir, "credential.bin")
        try {
            val store = DesktopCredentialStore(file)
            val key = "b".repeat(64)
            // 未登录：无文件 ⇒ active 为 null（真未登录，非「解密失败假象」）。
            assertNull(runBlocking { store.activeAccountKey() })

            runBlocking { store.save(sample(key)) }
            assertEquals(listOf(key), runBlocking { store.savedAccountKeys() })
            runBlocking { store.setActiveAccount(key) }
            assertEquals(key, runBlocking { store.activeAccountKey() })

            // 非破坏性 clearUgcToken：只清 token 对，stoken/cookie 原样保留，记录仍有效。
            assertTrue(runBlocking { store.clearUgcToken(key) })
            val after = runBlocking { store.load(key) }!!
            assertNull(after.ugcToken)
            assertEquals(0L, after.ugcTokenExpireAt)
            assertEquals("STOKEN_SUPER_SECRET", after.stoken)
            // 再清一次已是失效态 ⇒ false（盘上无变化）。
            assertFalse(runBlocking { store.clearUgcToken(key) })

            // clear 掉活跃账户 ⇒ active 归零。
            runBlocking { store.clear(key) }
            assertNull(runBlocking { store.activeAccountKey() })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun loadState_absentThenOk_andNeverDeletes() {
        val dir = File(System.getProperty("java.io.tmpdir"), "arco-t1-loadstate-${System.nanoTime()}")
        assertTrue(dir.mkdirs())
        val file = File(dir, "credential.bin")
        try {
            val store = DesktopCredentialStore(file)
            val key = "d".repeat(64)
            // 无文件 = 真的没有凭据 ⇒ Absent（不是「读不出来」）。
            assertTrue(runBlocking { store.loadState(key) } is CredentialState.Absent)

            runBlocking { store.save(sample(key)) }
            val state = runBlocking { store.loadState(key) }
            assertTrue("save 后应读到 Ok，实际=$state", state is CredentialState.Ok)
            assertEquals(sample(key), (state as CredentialState.Ok).credential)
            // 无活跃账户时 loadState(null) 也按 Absent（不误报 Unreadable）。
            assertTrue(runBlocking { store.loadState(null) } is CredentialState.Absent)
            // 🔴 T1：读一次绝不能删文件（删除只属于 clear）。
            assertTrue(file.exists())
            assertTrue(runBlocking { store.loadState(key) } is CredentialState.Ok)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun corruptCiphertextFailsFastNotSilent() {
        val dir = File(System.getProperty("java.io.tmpdir"), "arco-w7a-cred3-${System.nanoTime()}")
        assertTrue(dir.mkdirs())
        val file = File(dir, "credential.bin")
        try {
            // 写入一段「不是 DPAPI 输出」的垃圾密文 ⇒ load 必须抛，绝不静默返回未登录。
            file.writeBytes(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8))
            val store = DesktopCredentialStore(file)
            val threw = try {
                runBlocking { store.load(null) }
                false
            } catch (e: IllegalStateException) {
                true
            }
            assertTrue("损坏密文应 fail-fast，而非降级为未登录", threw)
        } finally {
            dir.deleteRecursively()
        }
    }

    /** 2026-10-25 审计 A1/A2：刷新路径专用写入的存储层闸（判定与写入原子，桌面端可直接跑真容器）。 */
    private fun sampleAt(key: String, updatedAt: Long) = sample(key).copy(updatedAt = updatedAt)

    @Test
    fun saveForRefreshRejectsAbsentKeySoLoggedOutAccountCannotResurrect() {
        val dir = File(System.getProperty("java.io.tmpdir"), "arco-a1-cred-${System.nanoTime()}")
        assertTrue(dir.mkdirs())
        val file = File(dir, "credential.bin")
        try {
            val store = DesktopCredentialStore(file)
            val key = "c".repeat(64)
            // 盘上无此键（从未登录 / 已被 clear）⇒ 在飞续期不得复活凭据（A1）。
            assertFalse(runBlocking { store.saveForRefresh(sampleAt(key, updatedAt = 100L)) })
            assertTrue(runBlocking { store.savedAccountKeys().isEmpty() })

            runBlocking { store.save(sampleAt(key, updatedAt = 100L)) }
            runBlocking { store.clear(key) }
            assertFalse(runBlocking { store.saveForRefresh(sampleAt(key, updatedAt = 200L)) })
            assertTrue("登出后的账号不得被在飞续期写回盘上", runBlocking { store.savedAccountKeys().isEmpty() })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun saveForRefreshRejectsStaleSnapshotSoReloginIsNotRolledBack() {
        val dir = File(System.getProperty("java.io.tmpdir"), "arco-a2-cred-${System.nanoTime()}")
        assertTrue(dir.mkdirs())
        val file = File(dir, "credential.bin")
        try {
            val store = DesktopCredentialStore(file)
            val key = "d".repeat(64)
            // 重登先写（updatedAt=200）；在飞旧续期随后带着旧快照（updatedAt=100）回来 ⇒ 拒绝（A2）。
            assertTrue(runBlocking { store.save(sampleAt(key, updatedAt = 200L)) })
            assertFalse(runBlocking { store.saveForRefresh(sampleAt(key, updatedAt = 100L)) })
            assertEquals(200L, runBlocking { store.load(key) }?.updatedAt)

            // 反向时序：旧快照在盘（100）→ 续期新值（200）⇒ 放行。
            runBlocking { store.save(sampleAt(key, updatedAt = 100L)) }
            assertTrue(runBlocking { store.saveForRefresh(sampleAt(key, updatedAt = 200L)) })
            assertEquals(200L, runBlocking { store.load(key) }?.updatedAt)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun saveForRefreshAcceptsNewerSnapshotOfExistingAccount() {
        val dir = File(System.getProperty("java.io.tmpdir"), "arco-a2b-cred-${System.nanoTime()}")
        assertTrue(dir.mkdirs())
        val file = File(dir, "credential.bin")
        try {
            val store = DesktopCredentialStore(file)
            val key = "e".repeat(64)
            runBlocking { store.save(sampleAt(key, updatedAt = 100L)) }
            val renewed = sampleAt(key, updatedAt = 200L).copy(ugcToken = "UGC_NEW")
            assertTrue(runBlocking { store.saveForRefresh(renewed) })
            assertEquals("UGC_NEW", runBlocking { store.load(key) }?.ugcToken)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun saveForRefreshExplicitBaseRefusesWhenDiskIsNewerThanSnapshot() {
        val dir = File(System.getProperty("java.io.tmpdir"), "arco-a2c-cred-${System.nanoTime()}")
        assertTrue(dir.mkdirs())
        val file = File(dir, "credential.bin")
        try {
            val store = DesktopCredentialStore(file)
            val key = "f".repeat(64)
            // 复审阻断项的调用方形态：盘上已在 t=200 被重登写入；在飞续期带的是**读快照时刻**的
            // 基准 base=100（快照 updatedAt），哪怕待写记录自己盖了 updatedAt=300 的新戳，也必须拒绝。
            runBlocking { store.save(sampleAt(key, updatedAt = 200L)) }
            assertFalse(runBlocking { store.saveForRefresh(sampleAt(key, updatedAt = 300L), baseUpdatedAt = 100L) })
            assertEquals(200L, runBlocking { store.load(key) }?.updatedAt)
        } finally {
            dir.deleteRecursively()
        }
    }
}
