package com.gimw.arco.data.heat

import com.gimw.arco.data.gateway.LevelHeatClient
import com.gimw.arco.data.local.dao.LevelHeatDao
import com.gimw.arco.data.local.entity.LevelHeatEntity
import com.gimw.arco.domain.ArcoConstants
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 热度本地自愈（2026-12-13 新关卡迁移）的三条硬约束。
 *
 * 背景：后端把 `arco_level_heat` 清空并改成「只存新关卡」之后，客户端如果不清本地、
 * 或者把云端返回的空序列当成「可以什么都不做」，旧关卡的 55 行曲线会一直留在图表上，
 * 或者新序列被错误地挂到旧代际上。三条用例分别钉死：
 * ① 代际标记不一致（含老用户缺键）⇒ 先清空本地再落库；
 * ② 云端返回空 ⇒ **不落库**（更不能补 0），本地保持空态；
 * ③ 落库时 levelId 必须是当前关卡（不依赖实体默认值）。
 */
class HeatRepositoryTest {

    private class FakeDao(initial: List<LevelHeatEntity> = emptyList()) : LevelHeatDao {
        val rows = initial.toMutableList()
        var clearCount = 0

        override suspend fun upsert(rows: List<LevelHeatEntity>) {
            this.rows += rows
        }

        override fun observeSeries(levelId: String): Flow<List<LevelHeatEntity>> =
            flowOf(this.rows.filter { it.levelId == levelId })

        override suspend fun clearAll() {
            clearCount++
            rows.clear()
        }
    }

    private class FakeStore(var marker: String?) : HeatCacheLevelStore {
        var writes = 0
        override suspend fun current(): String? = marker
        override suspend fun write(levelId: String) {
            writes++
            marker = levelId
        }
    }

    private fun repo(
        dao: LevelHeatDao,
        cloud: HeatCloud,
        store: HeatCacheLevelStore,
    ) = HeatRepository(
        official = LevelHeatClient(),
        dao = dao,
        cloud = cloud,
        cacheLevel = store,
    )

    /** ① 老用户升级：标记缺失 + 本地残留旧关卡行 ⇒ 清空、写新标记，且返回值仍是云端序列。 */
    @Test
    fun `marker mismatch clears local cache before writing`() = runTest {
        val dao = FakeDao(
            listOf(
                LevelHeatEntity(
                    levelId = ArcoConstants.LEVEL_ID_LEGACY,
                    sampledDay = "2026-12-12",
                    hotScore = 268,
                    goodRatePct = 68.0,
                    updatedAt = 0L,
                )
            )
        )
        val store = FakeStore(marker = null)
        val cloud = HeatCloud { listOf(HeatSample("2026-12-13", 55, null)) }

        val result = repo(dao, cloud, store).refreshCloud(days = 30)

        assertEquals(1, dao.clearCount)
        assertEquals(ArcoConstants.LEVEL_ID, store.marker)
        assertEquals(1, result.size)
        assertEquals(55, result.first().hotScore)
        assertNull("官方 good_rate 为 -- ⇒ 必须保持 null，不许补 0", result.first().goodRatePct)
        // 落库行只剩新关卡的那一条，旧关卡行已被清空。
        assertEquals(1, dao.rows.size)
        assertEquals(ArcoConstants.LEVEL_ID, dao.rows.single().levelId)
        assertEquals("2026-12-13", dao.rows.single().sampledDay)
    }

    /** ② 云端为空（后端刚清空）⇒ 不落库、不补 0、不重复清空；序列原样为空。 */
    @Test
    fun `empty cloud does not write and keeps chart empty`() = runTest {
        val dao = FakeDao()
        val store = FakeStore(marker = ArcoConstants.LEVEL_ID)

        val result = repo(dao, HeatCloud { emptyList() }, store).refreshCloud(days = 30)

        assertTrue(result.isEmpty())
        assertTrue(dao.rows.isEmpty())
        assertEquals("标记已是当前关卡 ⇒ 不该再清一次", 0, dao.clearCount)
        assertEquals(0, store.writes)
    }

    /** ③ 标记已是当前关卡 ⇒ 不动本地；落库行的 levelId 显式等于当前关卡。 */
    @Test
    fun `same marker keeps rows and stamps current level id`() = runTest {
        val dao = FakeDao()
        val store = FakeStore(marker = ArcoConstants.LEVEL_ID)
        val cloud = HeatCloud {
            listOf(
                HeatSample("2026-12-12", 57, null),
                HeatSample("2026-12-13", 55, null),
            )
        }

        val result = repo(dao, cloud, store).refreshCloud(days = 30)

        assertEquals(2, result.size)
        assertEquals(0, dao.clearCount)
        assertTrue(dao.rows.all { it.levelId == ArcoConstants.LEVEL_ID })
    }

    /** ④ seriesFlow 只读当前关卡：库里即使还有旧关卡行，也一条都不出现。 */
    @Test
    fun `seriesFlow hides legacy level rows`() = runTest {
        val dao = FakeDao(
            listOf(
                LevelHeatEntity(
                    levelId = ArcoConstants.LEVEL_ID_LEGACY,
                    sampledDay = "2026-12-12",
                    hotScore = 268,
                    goodRatePct = 68.0,
                    updatedAt = 0L,
                )
            )
        )
        val series = repo(dao, HeatCloud { emptyList() }, FakeStore(ArcoConstants.LEVEL_ID))
            .seriesFlow()
            .first()
        assertTrue("旧关卡行必须被 DAO 过滤掉", series.isEmpty())
    }
}
