package com.gimw.arco.data.peers

import com.gimw.arco.data.gateway.CreatorHomeInfo
import com.gimw.arco.data.local.LocalRepository
import com.gimw.arco.data.local.entity.ProfileEntity
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/** [ProfileResolver]（资料补源的唯一实现）语义单测：上限 / 分批 / 并发 / 跳过 / 失败隔离。 */
class ProfileResolverTest {

    private class FakeCache(
        var fresh: Set<String> = emptySet(),
        private val throwOnFresh: Boolean = false,
    ) : ProfileCache {
        var freshBeforeMs: Long? = null
        val batches = mutableListOf<List<String>>()
        val saved = mutableListOf<ProfileEntity>()

        override suspend fun freshUids(staleBeforeMs: Long): Set<String> {
            freshBeforeMs = staleBeforeMs
            if (throwOnFresh) error("cache down")
            return fresh
        }

        override suspend fun saveProfiles(rows: List<ProfileEntity>) {
            batches += rows.map { it.gameUid }
            saved += rows
        }
    }

    private fun info(nickname: String?) = CreatorHomeInfo(
        gameUid = null,
        nickname = nickname,
        avatarType = 1,
        avatarFullKey = null,
        avatarThumbKey = "thumb",
    )

    /** 默认 home_info：昵称 = "n<uid>"；calls 记录调用顺序，便于断言「谁被问了」。 */
    private fun resolver(
        cache: ProfileCache,
        calls: MutableList<Long> = mutableListOf(),
        nowMs: () -> Long = { 1_000L },
        onCall: suspend (Long) -> CreatorHomeInfo? = { info("n$it") },
    ) = ProfileResolver(
        cache = cache,
        homeInfo = { uid ->
            calls += uid
            onCall(uid)
        },
        nowMs = nowMs,
    )

    @Test
    fun `limit 截断且新鲜的 uid 不问`() = runBlocking {
        val cache = FakeCache(fresh = setOf("2"))
        val calls = mutableListOf<Long>()
        val learned = resolver(cache, calls).resolve(listOf("1", "2", "3", "4"), limit = 2)
        assertEquals(listOf(1L, 3L), calls)
        assertEquals(listOf("1", "3"), learned.map { it.gameUid })
    }

    @Test
    fun `skip 集合视为已知 不再问`() = runBlocking {
        val cache = FakeCache()
        val calls = mutableListOf<Long>()
        val learned = resolver(cache, calls).resolve(listOf("1", "2"), skip = setOf("1"))
        assertEquals(listOf(2L), calls)
        assertEquals(listOf("2"), learned.map { it.gameUid })
    }

    @Test
    fun `重复 uid 去重后只问一次`() = runBlocking {
        val cache = FakeCache()
        val calls = mutableListOf<Long>()
        resolver(cache, calls).resolve(listOf("1", "1", "2", "1"))
        assertEquals(listOf(1L, 2L), calls)
    }

    @Test
    fun `batchSize 决定落库与回调批次`() = runBlocking {
        val cache = FakeCache()
        val batches = mutableListOf<List<String>>()
        val learned = resolver(cache).resolve(
            uids = (1..5).map { it.toString() },
            batchSize = 2,
            concurrency = 1,
            onBatch = { rows -> batches += rows.map { it.gameUid } },
        )
        assertEquals(listOf(listOf("1", "2"), listOf("3", "4"), listOf("5")), batches)
        assertEquals(batches.flatten(), cache.batches.flatten())
        assertEquals(5, learned.size)
    }

    @Test
    fun `批内并发不超过 concurrency 且确实并行`() = runBlocking {
        val active = AtomicInteger()
        val peak = AtomicInteger()
        val resolver = ProfileResolver(
            cache = FakeCache(),
            homeInfo = { uid ->
                val now = active.incrementAndGet()
                peak.updateAndGet { max -> if (now > max) now else max }
                delay(60)
                active.decrementAndGet()
                info("n$uid")
            },
        )
        resolver.resolve((1..8).map { it.toString() }, batchSize = 8, concurrency = 4)
        // 4 人一组同时挂在 delay 上 ⇒ 观测到的峰值就是并发度（不是 8）。
        assertEquals(4, peak.get())
    }

    @Test
    fun `非数字 uid 与空昵称都不建行`() = runBlocking {
        val cache = FakeCache()
        val calls = mutableListOf<Long>()
        val batches = mutableListOf<List<String>>()
        val learned = resolver(cache, calls, onCall = { info("  ") }).resolve(
            uids = listOf("abc", "42"),
            onBatch = { rows -> batches += rows.map { it.gameUid } },
        )
        assertEquals(listOf(42L), calls)
        assertTrue(learned.isEmpty())
        assertTrue(cache.saved.isEmpty())
        assertTrue(batches.isEmpty())
    }

    @Test
    fun `单个 uid 失败不影响同批其他`() = runBlocking {
        val cache = FakeCache()
        val learned = resolver(cache, onCall = { uid ->
            if (uid == 1L) error("home_info boom") else info("n$uid")
        }).resolve(listOf("1", "2"))
        assertEquals(listOf("2"), learned.map { it.gameUid })
    }

    @Test
    fun `抓取时刻与 TTL 阈值按 nowMs 传入`() = runBlocking {
        val cache = FakeCache()
        val learned = resolver(cache, nowMs = { 5_555L }).resolve(listOf("1"))
        assertEquals(5_555L, learned.single().fetchedAt)
        assertEquals(5_555L - LocalRepository.PROFILE_METADATA_TTL_MS, cache.freshBeforeMs)
    }

    @Test
    fun `全部新鲜时不写库不回调`() = runBlocking {
        val cache = FakeCache(fresh = setOf("1", "2"))
        var called = false
        val learned = resolver(cache).resolve(listOf("1", "2"), onBatch = { called = true })
        assertTrue(learned.isEmpty())
        assertTrue(cache.batches.isEmpty())
        assertTrue(!called)
    }

    @Test
    fun `读不到新鲜名单时退化为全量补源 而不是整轮失败`() = runBlocking {
        val cache = FakeCache(throwOnFresh = true)
        val calls = mutableListOf<Long>()
        val learned = resolver(cache, calls).resolve(listOf("1", "2"))
        assertEquals(listOf(1L, 2L), calls)
        assertEquals(2, learned.size)
    }
}
