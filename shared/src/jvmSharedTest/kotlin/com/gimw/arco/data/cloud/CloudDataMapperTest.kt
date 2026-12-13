package com.gimw.arco.data.cloud

import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.MatchSource
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.domain.model.LEVEL_FIELD_MAPPINGS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudDataMapperTest {

    private val fallbackUid = "221445043"
    private val nowMs = 1_700_000_000_000L

    // ── matches ──

    @Test
    fun `matches maps all fields correctly`() {
        val snap = CloudSnapshot(
            matches = listOf(
                // 🔴 2026-10-14 云侧精简（R10）：云端行只有 result_raw 数字态，无 result/原始 kv 键
                mapOf(
                    "game_uid" to "999",
                    "play_at" to 1_700_000_000L,
                    "kill" to 5,
                    "death" to 3,
                    "assist" to 2,
                    "result_raw" to 1,
                    "schema_version" to 2,
                )
            )
        )
        val result = CloudDataMapper.matches(snap, fallbackUid, nowMs)
        assertEquals(1, result.size)
        val m = result[0]
        assertEquals("999", m.gameUid)
        assertEquals(1_700_000_000L, m.playAt)
        assertEquals(5, m.kill)
        assertEquals(3, m.death)
        assertEquals(2, m.assist)
        assertEquals("WIN", m.result)
        assertEquals(1, m.resultRaw)
        assertEquals(MatchSource.CLOUD, m.source)
        assertNull(m.fetchedByUid)
        assertEquals(2, m.schemaVersion)
        assertEquals(nowMs, m.syncedAt)
        assertEquals(true, m.cloudSynced)
    }

    @Test
    fun `matches maps result_raw 0 to FINISHED`() {
        // 数字状态表：0=FINISHED（缺省显式化）/1=WIN/2=LOSE/3=UNFINISHED（官方 f2 兼容）
        val snap = CloudSnapshot(
            matches = listOf(
                mapOf("play_at" to 1L, "result_raw" to 0),
                mapOf("play_at" to 2L, "result_raw" to 3),
            )
        )
        val result = CloudDataMapper.matches(snap, fallbackUid, nowMs)
        assertEquals(2, result.size)
        assertEquals("FINISHED", result[0].result)
        assertEquals(0, result[0].resultRaw)
        assertEquals("UNFINISHED", result[1].result)
        assertEquals(3, result[1].resultRaw)
    }

    @Test
    fun `matches result_raw missing maps result null without crashing`() {
        // 恢复行缺 result_raw（不应发生，防御）：result 为 null，其余字段照常
        val snap = CloudSnapshot(matches = listOf(mapOf("play_at" to 1L, "kill" to 2)))
        val result = CloudDataMapper.matches(snap, fallbackUid, nowMs)
        assertEquals(1, result.size)
        assertNull(result[0].result)
        assertNull(result[0].resultRaw)
        assertEquals(MatchSource.CLOUD, result[0].source)
    }

    @Test
    fun `matches skips row when play_at missing`() {
        val snap = CloudSnapshot(matches = listOf(mapOf("game_uid" to "1", "kill" to 3)))
        val result = CloudDataMapper.matches(snap, fallbackUid, nowMs)
        assertTrue(result.isEmpty())
    }

    @Test
    fun `matches uses fallback game_uid when missing`() {
        val snap = CloudSnapshot(matches = listOf(mapOf("play_at" to 100L)))
        val result = CloudDataMapper.matches(snap, fallbackUid, nowMs)
        assertEquals(1, result.size)
        assertEquals(fallbackUid, result[0].gameUid)
    }

    @Test
    fun `matches converts Int Long Double to Int`() {
        val snap = CloudSnapshot(
            matches = listOf(
                mapOf("play_at" to 1L, "kill" to 3),
                mapOf("play_at" to 2L, "kill" to 4L),
                mapOf("play_at" to 3L, "kill" to 5.0),
            )
        )
        val result = CloudDataMapper.matches(snap, fallbackUid, nowMs)
        assertEquals(3, result.size)
        assertEquals(3, result[0].kill)
        assertEquals(4, result[1].kill)
        assertEquals(5, result[2].kill)
    }

    @Test
    fun `matches converts Int Long Double to Long for play_at`() {
        val snap = CloudSnapshot(
            matches = listOf(
                mapOf("play_at" to 100),
                mapOf("play_at" to 200L),
                mapOf("play_at" to 300.0),
            )
        )
        val result = CloudDataMapper.matches(snap, fallbackUid, nowMs)
        assertEquals(3, result.size)
        assertEquals(100L, result[0].playAt)
        assertEquals(200L, result[1].playAt)
        assertEquals(300L, result[2].playAt)
    }

    @Test
    fun `matches source is cloud when raw kv absent`() {
        val snap = CloudSnapshot(matches = listOf(mapOf("play_at" to 1L)))
        val result = CloudDataMapper.matches(snap, fallbackUid, nowMs)
        assertEquals(MatchSource.CLOUD, result[0].source)
        assertNull(result[0].fetchedByUid)
    }

    @Test
    fun `matches cloudSynced is always true`() {
        val snap = CloudSnapshot(matches = listOf(mapOf("play_at" to 1L)))
        val result = CloudDataMapper.matches(snap, fallbackUid, nowMs)
        assertTrue(result[0].cloudSynced)
    }

    @Test
    fun `matches schema_version falls back to default when missing`() {
        val expected = LEVEL_FIELD_MAPPINGS[ArcoConstants.LEVEL_ID]?.schemaVersion ?: 1
        val snap = CloudSnapshot(matches = listOf(mapOf("play_at" to 1L)))
        val result = CloudDataMapper.matches(snap, fallbackUid, nowMs)
        assertEquals(expected, result[0].schemaVersion)
    }

    // ── levelStats ──

    @Test
    fun `levelStats skips when captured_at missing`() {
        val snap = CloudSnapshot(levelStats = listOf(mapOf("game_uid" to "1")))
        val result = CloudDataMapper.levelStats(snap, fallbackUid, nowMs)
        assertTrue(result.isEmpty())
    }

    @Test
    fun `levelStats maps nullable fields`() {
        val snap = CloudSnapshot(
            levelStats = listOf(
                mapOf(
                    "game_uid" to "123",
                    "captured_at" to 999L,
                    // 云侧已瘦身：这两键即使残留在旧行里也不许再进本地（官方量只认本机现拉的那一行）
                    "total_play_seconds" to 3600L,
                    "last_play_at" to 900L,
                    "official_total_matches" to 50L,
                    "is_favorited" to true,
                )
            )
        )
        val result = CloudDataMapper.levelStats(snap, fallbackUid, nowMs)
        assertEquals(1, result.size)
        val s = result[0]
        assertEquals("123", s.gameUid)
        assertEquals(999L, s.capturedAt)
        assertNull(s.totalPlaySeconds)
        assertEquals(900L, s.lastPlayAt)
        assertNull(s.officialTotalMatches)
        // 🔴 2026-12-13：云端 `is_favorited` 已停止上行 ⇒ 下行恒 null（旧行残留也不许读回本地）。
        assertNull(s.isFavorited)
    }

    @Test
    fun `levelStats uses fallback game_uid when missing`() {
        val snap = CloudSnapshot(levelStats = listOf(mapOf("captured_at" to 1L)))
        val result = CloudDataMapper.levelStats(snap, fallbackUid, nowMs)
        assertEquals(fallbackUid, result[0].gameUid)
    }

    // ── seasons ──

    @Test
    fun `seasons skips when season_key missing`() {
        val snap = CloudSnapshot(seasons = listOf(mapOf("name" to "test")))
        val result = CloudDataMapper.seasons(snap, nowMs)
        assertTrue(result.isEmpty())
    }

    @Test
    fun `seasons skips when name missing`() {
        val snap = CloudSnapshot(seasons = listOf(mapOf("season_key" to "s1")))
        val result = CloudDataMapper.seasons(snap, nowMs)
        assertTrue(result.isEmpty())
    }

    @Test
    fun `seasons parsed_by defaults to 1 when missing`() {
        val snap = CloudSnapshot(
            seasons = listOf(mapOf("season_key" to "s1", "name" to "Season 1"))
        )
        val result = CloudDataMapper.seasons(snap, nowMs)
        assertEquals(1, result.size)
        assertEquals(1, result[0].parsedBy)
    }

    @Test
    fun `seasons captured_at defaults to nowMs when missing`() {
        val snap = CloudSnapshot(
            seasons = listOf(mapOf("season_key" to "s1", "name" to "Season 1"))
        )
        val result = CloudDataMapper.seasons(snap, nowMs)
        assertEquals(nowMs, result[0].capturedAt)
    }

    @Test
    fun `seasons maps all fields correctly`() {
        val snap = CloudSnapshot(
            seasons = listOf(
                mapOf(
                    "season_key" to "4.2",
                    "name" to "Version 4.2",
                    "version_label" to "v4.2",
                    "prep_start" to 10L,
                    "prep_end" to 20L,
                    "play_start" to 30L,
                    "play_end" to 40L,
                    "show_start" to 50L,
                    "show_end" to 60L,
                    "whole_start" to 10L,
                    "whole_end" to 60L,
                    "ann_id" to 123L,
                    "source" to "official",
                    "parsed_by" to 2,
                    "captured_at" to 70L,
                )
            )
        )
        val result = CloudDataMapper.seasons(snap, nowMs)
        assertEquals(1, result.size)
        val s = result[0]
        assertEquals("4.2", s.seasonKey)
        assertEquals("Version 4.2", s.name)
        assertEquals("v4.2", s.versionLabel)
        assertEquals(10L, s.prepStart)
        assertEquals(20L, s.prepEnd)
        assertEquals(30L, s.playStart)
        assertEquals(40L, s.playEnd)
        assertEquals(50L, s.showStart)
        assertEquals(60L, s.showEnd)
        assertEquals(10L, s.wholeStart)
        assertEquals(60L, s.wholeEnd)
        assertEquals(123L, s.annId)
        assertEquals("official", s.source)
        assertEquals(2, s.parsedBy)
        assertEquals(70L, s.capturedAt)
    }

    // ── missingPlayats ──

    @Test
    fun `missingPlayats returns only entries not in local`() {
        val cloud = listOf(
            matchEntity(playAt = 100L),
            matchEntity(playAt = 200L),
            matchEntity(playAt = 300L),
        )
        val local = setOf(100L, 300L)
        val result = CloudDataMapper.missingPlayats(cloud, local)
        assertEquals(1, result.size)
        assertEquals(200L, result[0].playAt)
    }

    @Test
    fun `missingPlayats returns all when local is empty`() {
        val cloud = listOf(matchEntity(playAt = 1L), matchEntity(playAt = 2L))
        val result = CloudDataMapper.missingPlayats(cloud, emptySet())
        assertEquals(2, result.size)
    }

    @Test
    fun `missingPlayats returns empty when all present locally`() {
        val cloud = listOf(matchEntity(playAt = 1L), matchEntity(playAt = 2L))
        val result = CloudDataMapper.missingPlayats(cloud, setOf(1L, 2L))
        assertTrue(result.isEmpty())
    }

    private fun matchEntity(playAt: Long) = MatchEntity(
        gameUid = fallbackUid,
        playAt = playAt,
        kill = null,
        death = null,
        assist = null,
        result = null,
        resultRaw = null,
        source = MatchSource.CLOUD,
        schemaVersion = 2,
        syncedAt = nowMs,
        cloudSynced = true,
    )
}
