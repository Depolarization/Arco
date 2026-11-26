package com.gimw.arco.data.local

import com.gimw.arco.data.local.entity.ProfileEntity
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * peer 资料缓存 TTL 的**真 Room** 验收（2026-10-19）。
 *
 * 背景：`insertIgnore` + 「补过一次就不再问」叠加 ⇒ 别人改了昵称/头像，本机永远旧值。
 * 修法 = ①判定「补过」加 7 天 TTL；②落库改成「IGNORE 建行 + 刷新可变字段」。
 *
 * 🔴 本类存在的硬目的：`ProfileDao.uidsWithData()` 的 SQL 里 **86400000 是字面量**
 *   （Room `@Query` 只吃编译期常量字符串，插不进 `LocalRepository.PROFILE_METADATA_TTL_MS`）⇒
 *   常量改了而 SQL 忘了改会静默产生 1000 倍偏差。由 [ttlConstantMatchesSqlLiteral] 兜底。
 */
class ProfileDaoTtlTest {

    private val dayMs = 24L * 3600 * 1000

    private fun withDb(block: suspend (ArcoDatabase) -> Unit) = runBlocking {
        val dir = File(System.getProperty("java.io.tmpdir"), "arco-ttl-${System.nanoTime()}")
        check(dir.mkdirs())
        val db = arcoDatabaseBuilderAt(File(dir, "arco.db").absolutePath).build()
        try {
            block(db)
        } finally {
            db.close()
            dir.deleteRecursively()
        }
    }

    private fun profile(
        uid: String,
        nickname: String? = "nick-$uid",
        fetchedAt: Long?,
        avatarFullKey: String? = null,
        avatarThumbKey: String? = "thumb-$uid",
        avatarType: Int? = 1,
    ) = ProfileEntity(
        gameUid = uid,
        nickname = nickname,
        avatarType = avatarType,
        avatarFullKey = avatarFullKey,
        avatarThumbKey = avatarThumbKey,
        fetchedAt = fetchedAt,
    )

    /** 🔴 常量必须与 SQL 字面量恒等；改一处忘另一处会在这里红。 */
    @Test
    fun ttlConstantMatchesSqlLiteral() {
        assertEquals(86_400_000L, LocalRepository.PROFILE_METADATA_TTL_MS)
        assertEquals(dayMs, LocalRepository.PROFILE_METADATA_TTL_MS)
    }

    /** 新鲜行（刚抓）算「已补过」⇒ 不再重复问 home_info。 */
    @Test
    fun freshRowCountsAsFilled() = withDb { db ->
        val now = System.currentTimeMillis()
        db.profileDao().insertIgnore(listOf(profile("u1", fetchedAt = now)))
        assertTrue(db.profileDao().uidsWithData().contains("u1"))
        assertFalse(db.profileDao().uidsWithDataBefore(now - dayMs).contains("u1"))
        assertFalse(db.profileDao().staleUids(now - dayMs).contains("u1"))
    }

    /**
     * 🔴 2026-10-28 回归钉：`uidsWithDataAfter`（显式阈值的新鲜集合，补源层判据）
     * 与 `uidsWithDataBefore`（过期集合）必须**互补**，不能接反——
     * 接反会让「该刷新的人」被当成新鲜而全部跳过（天梯过期资料永不重拉）。
     */
    @Test
    fun freshAfterIsComplementOfBefore() = withDb { db ->
        val now = System.currentTimeMillis()
        val threshold = now - LocalRepository.PROFILE_METADATA_TTL_MS
        db.profileDao().insertIgnore(
            listOf(
                profile("fresh", fetchedAt = now),
                profile("expired", fetchedAt = now - 8 * dayMs),
                profile("noFetchTime", fetchedAt = null),
                profile("noNickname", nickname = null, fetchedAt = now),
            ),
        )
        assertEquals(listOf("fresh"), db.profileDao().uidsWithDataAfter(threshold))
        // Before 只覆盖「有昵称」的行；没有昵称的行由 staleUids 兜（见 missingNicknameIsStale）。
        assertEquals(setOf("expired", "noFetchTime"), db.profileDao().uidsWithDataBefore(threshold).toSet())
        assertTrue(db.profileDao().staleUids(threshold).contains("noNickname"))
    }

    /** 补源层实际走的接线：`LocalRepository.freshProfileUids` 必须返回新鲜集合（不是过期集合）。 */
    @Test
    fun repositoryFreshUidsReturnsFreshRows() = withDb { db ->
        val now = System.currentTimeMillis()
        db.profileDao().insertIgnore(
            listOf(
                profile("fresh", fetchedAt = now),
                profile("expired", fetchedAt = now - 8 * dayMs),
            ),
        )
        // 命名参数 database：绕开同名工厂 `LocalRepository(context)`，显式构造注入本测试的库。
        val local = LocalRepository(database = db)
        val fresh = local.freshProfileUids(now - LocalRepository.PROFILE_METADATA_TTL_MS)
        assertEquals(listOf("fresh"), fresh)
    }

    /** 过期行（8 天前抓的）不再算「已补过」⇒ 重新进补拉目标（本类要修的就是这一条）。 */
    @Test
    fun expiredRowIsNoLongerFilled() = withDb { db ->
        val now = System.currentTimeMillis()
        db.profileDao().insertIgnore(listOf(profile("u2", fetchedAt = now - 8 * dayMs)))
        assertFalse(db.profileDao().uidsWithData().contains("u2"))
        assertTrue(db.profileDao().staleUids(now - LocalRepository.PROFILE_METADATA_TTL_MS).contains("u2"))
    }

    /** 残行（有昵称但 fetchedAt 为空）永远算过期 —— 否则残行会把自己锁成「已补过」。 */
    @Test
    fun nullFetchedAtIsAlwaysStale() = withDb { db ->
        val now = System.currentTimeMillis()
        db.profileDao().insertIgnore(listOf(profile("u3", fetchedAt = null)))
        assertTrue(db.profileDao().staleUids(now - LocalRepository.PROFILE_METADATA_TTL_MS).contains("u3"))
    }

    /** 没有昵称的行算「该刷新」。 */
    @Test
    fun missingNicknameIsStale() = withDb { db ->
        val now = System.currentTimeMillis()
        db.profileDao().insertIgnore(listOf(profile("u4", nickname = null, fetchedAt = now)))
        assertTrue(db.profileDao().staleUids(now - LocalRepository.PROFILE_METADATA_TTL_MS).contains("u4"))
    }

    /**
     * 🔴 核心：`upsertPeerProfiles` 必须刷新可变字段，**且不能抹掉本机自己的 `avatarFullKey`**。
     * 用 REPLACE/upsert 会把它写成 null ⇒ 首页大图变占位图。
     */
    @Test
    fun upsertRefreshesMutableFieldsButKeepsFullKey() = withDb { db ->
        val now = System.currentTimeMillis()
        val dao = db.profileDao()
        dao.insertIgnore(
            listOf(
                profile(
                    "u5",
                    nickname = "旧昵称",
                    fetchedAt = now - 30 * dayMs,
                    avatarFullKey = "full-original",
                    avatarThumbKey = "thumb-old",
                    avatarType = 1,
                ),
            ),
        )

        dao.upsertPeerProfiles(
            listOf(
                profile(
                    "u5",
                    nickname = "新昵称",
                    fetchedAt = now,
                    avatarFullKey = null, // 补拉侧本来就不带原图，绝不能因此把本机原图冲掉
                    avatarThumbKey = "thumb-new",
                    avatarType = 2,
                ),
            ),
        )

        // 🔴 用 first() 取首个快照：Room 的 Flow 不会自行完成，collect 会永久挂住。
        val row = dao.observeOne("u5").first().firstOrNull()
        assertEquals("新昵称", row?.nickname)
        assertEquals(2, row?.avatarType)
        assertEquals("thumb-new", row?.avatarThumbKey)
        assertEquals(now, row?.fetchedAt)
        // 🔴 原图不被抹掉 = 本用例的核心断言
        assertEquals("full-original", row?.avatarFullKey)
    }

    /** 没有的行由 `upsertPeerProfiles` 正常建出来（IGNORE 建行那一半）。 */
    @Test
    fun upsertCreatesMissingRow() = withDb { db ->
        val now = System.currentTimeMillis()
        db.profileDao().upsertPeerProfiles(listOf(profile("u6", nickname = "新人", fetchedAt = now)))
        val out = db.profileDao().observeOne("u6").first().firstOrNull()
        assertEquals("新人", out?.nickname)
        assertEquals(now, out?.fetchedAt)
    }
}
