package com.gimw.arco.data.cloud

import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.domain.model.LEVEL_FIELD_MAPPINGS
import org.junit.Assert.assertEquals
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
                mapOf(
                    "gameUid" to "999",
                    "levelId" to "7027512957",
                    "playAt" to 1_700_000_000L,
                    "kill" to 5,
                    "death" to 3,
                    "assist" to 2,
                    "result" to "WIN",
                    "resultRaw" to 1,
                    "rawKv" to "[{\"k\":\"v\"}]",
                    "schemaVersion" to 2,
                )
            )
        )
        val result = CloudDataMapper.matches(snap, fallbackUid, nowMs)
        assertEquals(1, result.size)
        val m = result[0]
        assertEquals("999", m.gameUid)
        assertEquals("7027512957", m.levelId)
        assertEquals(1_700_000_000L, m.playAt)
        assertEquals(5, m.kill)
        assertEquals(3, m.death)
        assertEquals(2, m.assist)
        assertEquals("WIN", m.result)
        assertEquals(1, m.resultRaw)
        assertEquals("[{\"k\":\"v\"}]", m.rawKv)
        assertEquals(2, m.schemaVersion)
        assertEquals(nowMs, m.syncedAt)
        assertEquals(true, m.cloudSynced)
    }

    @Test
    fun `matches skips row when playAt missing`() {
        val snap = CloudSnapshot(matches = listOf(mapOf("gameUid" to "1", "kill" to 3)))
        val result = CloudDataMapper.matches(snap, fallbackUid, nowMs)
        assertTrue(result.isEmpty())
    }

    @Test
    fun `matches uses fallback gameUid when missing`() {
        val snap = CloudSnapshot(matches = listOf(mapOf("playAt" to 100L)))
        val result = CloudDataMapper.matches(snap, fallbackUid, nowMs)
        assertEquals(1, result.size)
        assertEquals(fallbackUid, result[0].gameUid)
    }

    @Test
    fun `matches uses default levelId when missing`() {
        val snap = CloudSnapshot(matches = listOf(mapOf("playAt" to 100L)))
        val result = CloudDataMapper.matches(snap, fallbackUid, nowMs)
        assertEquals(ArcoConstants.LEVEL_ID, result[0].levelId)
    }

    @Test
    fun `matches converts Int Long Double to Int`() {
        val snap = CloudSnapshot(
            matches = listOf(
                mapOf("playAt" to 1L, "kill" to 3),
                mapOf("playAt" to 2L, "kill" to 4L),
                mapOf("playAt" to 3L, "kill" to 5.0),
            )
        )
        val result = CloudDataMapper.matches(snap, fallbackUid, nowMs)
        assertEquals(3, result.size)
        assertEquals(3, result[0].kill)
        assertEquals(4, result[1].kill)
        assertEquals(5, result[2].kill)
    }

    @Test
    fun `matches converts Int Long Double to Long for playAt`() {
        val snap = CloudSnapshot(
            matches = listOf(
                mapOf("playAt" to 100),
                mapOf("playAt" to 200L),
                mapOf("playAt" to 300.0),
            )
        )
        val result = CloudDataMapper.matches(snap, fallbackUid, nowMs)
        assertEquals(3, result.size)
        assertEquals(100L, result[0].playAt)
        assertEquals(200L, result[1].playAt)
        assertEquals(300L, result[2].playAt)
    }

    @Test
    fun `matches rawKv defaults to empty array when missing`() {
        val snap = CloudSnapshot(matches = listOf(mapOf("playAt" to 1L)))
        val result = CloudDataMapper.matches(snap, fallbackUid, nowMs)
        assertEquals("[]", result[0].rawKv)
    }

    @Test
    fun `matches cloudSynced is always true`() {
        val snap = CloudSnapshot(matches = listOf(mapOf("playAt" to 1L)))
        val result = CloudDataMapper.matches(snap, fallbackUid, nowMs)
        assertTrue(result[0].cloudSynced)
    }

    @Test
    fun `matches schemaVersion falls back to default when missing`() {
        val expected = LEVEL_FIELD_MAPPINGS[ArcoConstants.LEVEL_ID]?.schemaVersion ?: 1
        val snap = CloudSnapshot(matches = listOf(mapOf("playAt" to 1L)))
        val result = CloudDataMapper.matches(snap, fallbackUid, nowMs)
        assertEquals(expected, result[0].schemaVersion)
    }

    // ── levelStats ──

    @Test
    fun `levelStats skips when capturedAt missing`() {
        val snap = CloudSnapshot(levelStats = listOf(mapOf("gameUid" to "1")))
        val result = CloudDataMapper.levelStats(snap, fallbackUid, nowMs)
        assertTrue(result.isEmpty())
    }

    @Test
    fun `levelStats maps nullable fields`() {
        val snap = CloudSnapshot(
            levelStats = listOf(
                mapOf(
                    "gameUid" to "123",
                    "levelId" to "456",
                    "capturedAt" to 999L,
                    "totalPlaySeconds" to 3600L,
                    "lastPlayAt" to 900L,
                    "officialTotalMatches" to 50L,
                    "isFavorited" to true,
                )
            )
        )
        val result = CloudDataMapper.levelStats(snap, fallbackUid, nowMs)
        assertEquals(1, result.size)
        val s = result[0]
        assertEquals("123", s.gameUid)
        assertEquals("456", s.levelId)
        assertEquals(999L, s.capturedAt)
        assertEquals(3600L, s.totalPlaySeconds)
        assertEquals(900L, s.lastPlayAt)
        assertEquals(50L, s.officialTotalMatches)
        assertEquals(true, s.isFavorited)
    }

    @Test
    fun `levelStats uses fallback gameUid and default levelId`() {
        val snap = CloudSnapshot(levelStats = listOf(mapOf("capturedAt" to 1L)))
        val result = CloudDataMapper.levelStats(snap, fallbackUid, nowMs)
        assertEquals(fallbackUid, result[0].gameUid)
        assertEquals(ArcoConstants.LEVEL_ID, result[0].levelId)
    }

    // ── seasons ──

    @Test
    fun `seasons skips when seasonKey missing`() {
        val snap = CloudSnapshot(seasons = listOf(mapOf("name" to "test")))
        val result = CloudDataMapper.seasons(snap, nowMs)
        assertTrue(result.isEmpty())
    }

    @Test
    fun `seasons skips when name missing`() {
        val snap = CloudSnapshot(seasons = listOf(mapOf("seasonKey" to "s1")))
        val result = CloudDataMapper.seasons(snap, nowMs)
        assertTrue(result.isEmpty())
    }

    @Test
    fun `seasons parsedBy defaults to 1 when missing`() {
        val snap = CloudSnapshot(
            seasons = listOf(mapOf("seasonKey" to "s1", "name" to "Season 1"))
        )
        val result = CloudDataMapper.seasons(snap, nowMs)
        assertEquals(1, result.size)
        assertEquals(1, result[0].parsedBy)
    }

    @Test
    fun `seasons capturedAt defaults to nowMs when missing`() {
        val snap = CloudSnapshot(
            seasons = listOf(mapOf("seasonKey" to "s1", "name" to "Season 1"))
        )
        val result = CloudDataMapper.seasons(snap, nowMs)
        assertEquals(nowMs, result[0].capturedAt)
    }

    @Test
    fun `seasons maps all fields correctly`() {
        val snap = CloudSnapshot(
            seasons = listOf(
                mapOf(
                    "seasonKey" to "4.2",
                    "name" to "Version 4.2",
                    "versionLabel" to "v4.2",
                    "prepStart" to 10L,
                    "prepEnd" to 20L,
                    "playStart" to 30L,
                    "playEnd" to 40L,
                    "showStart" to 50L,
                    "showEnd" to 60L,
                    "wholeStart" to 10L,
                    "wholeEnd" to 60L,
                    "annId" to 123L,
                    "source" to "official",
                    "parsedBy" to 2,
                    "capturedAt" to 70L,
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
        levelId = ArcoConstants.LEVEL_ID,
        playAt = playAt,
        kill = null,
        death = null,
        assist = null,
        result = null,
        resultRaw = null,
        rawKv = "[]",
        schemaVersion = 2,
        syncedAt = nowMs,
        cloudSynced = true,
    )
}
