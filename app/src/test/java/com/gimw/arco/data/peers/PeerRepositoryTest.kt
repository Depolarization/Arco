package com.gimw.arco.data.peers

import com.gimw.arco.data.cloud.CloudGateway
import com.gimw.arco.data.cloud.CloudSnapshot
import com.gimw.arco.data.cloud.CloudUploadResult
import com.gimw.arco.data.cloud.PublicGameRow
import com.gimw.arco.data.cloud.PublicGamesResult
import com.gimw.arco.data.local.entity.LevelStatEntity
import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.ProfileEntity
import com.gimw.arco.data.local.entity.SeasonEntity
import com.gimw.arco.domain.ArcoConstants
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 全 fake：不碰网络、不碰 Room。 */
class PeerRepositoryTest {

    private class FakeGateway(var result: PublicGamesResult) : CloudGateway {
        var calls = 0
        var lastGameUid: String? = null
        var lastFromSec: Long? = null
        var lastToSec: Long? = null

        override suspend fun uploadNew(
            matches: List<MatchEntity>,
            levelStat: LevelStatEntity?,
            profile: ProfileEntity?,
            seasons: List<SeasonEntity>,
        ): CloudUploadResult = CloudUploadResult(ok = true)

        override suspend fun downloadCloudData(gameUid: String): CloudSnapshot = CloudSnapshot.DISABLED

        override suspend fun fetchPublicGames(
            gameUid: String,
            fromSec: Long,
            toSec: Long,
        ): PublicGamesResult {
            calls++
            lastGameUid = gameUid
            lastFromSec = fromSec
            lastToSec = toSec
            return result
        }
    }

    private class RecordingStore : PeerStore {
        val matches = ArrayList<MatchEntity>()
        val profiles = ArrayList<ProfileEntity>()
        var matchCalls = 0
        var profileCalls = 0

        override suspend fun saveMatches(rows: List<MatchEntity>) {
            matchCalls++
            matches += rows
        }

        override suspend fun saveProfiles(rows: List<ProfileEntity>) {
            profileCalls++
            profiles += rows
        }
    }

    private fun row(
        uid: String,
        playAt: Long = 1_730_000_000L,
        result: String? = "WIN",
        nickname: String? = "昵称",
        avatarType: Int? = 1,
        avatarThumbKey: String? = "thumb-key",
    ) = PublicGameRow(playAt, uid, result, nickname, avatarType, avatarThumbKey)

    // ------------------------------------------------------------------ 拉取 + 落库

    @Test
    fun fetchAndStore_dropsOwnRows_andStoresEveryPeerMatch() = runTest {
        val gateway = FakeGateway(
            PublicGamesResult(
                ok = true,
                rows = listOf(
                    row(SELF_UID, playAt = 1_730_000_001L),
                    row("peer-a", playAt = 1_730_000_001L),
                    row("peer-b", playAt = 1_730_000_002L),
                ),
            ),
        )
        val store = RecordingStore()
        PeerRepository(gateway, store).fetchAndStore(SELF_UID, 1_730_000_000L, 1_730_086_399L)

        assertEquals(1, gateway.calls)
        assertEquals(SELF_UID, gateway.lastGameUid)
        assertEquals(1_730_000_000L, gateway.lastFromSec)
        assertEquals(1_730_086_399L, gateway.lastToSec)

        assertEquals(1, store.matchCalls)
        assertEquals(1, store.profileCalls)
        assertEquals(listOf("peer-a", "peer-b"), store.matches.map { it.gameUid })
        assertEquals(listOf("peer-a", "peer-b"), store.profiles.map { it.gameUid })
    }

    @Test
    fun fetchAndStore_peerWithNoProfileData_isNotStoredAsProfile() = runTest {
        val bare = row("peer-a", nickname = null, avatarType = null, avatarThumbKey = null)
        val gateway = FakeGateway(PublicGamesResult(ok = true, rows = listOf(bare, row("peer-b"))))
        val store = RecordingStore()
        PeerRepository(gateway, store).fetchAndStore(SELF_UID, 0L, 10L)

        assertEquals(2, store.matches.size)
        assertEquals(1, store.profiles.size)
        assertEquals("peer-b", store.profiles.single().gameUid)
    }

    @Test
    fun fetchAndStore_disabled_neverTouchesStore() = runTest {
        val gateway = FakeGateway(PublicGamesResult.DISABLED)
        val store = RecordingStore()
        PeerRepository(gateway, store).fetchAndStore(SELF_UID, 0L, 10L)

        assertEquals(1, gateway.calls)
        assertEquals(0, store.matchCalls)
        assertEquals(0, store.profileCalls)
    }

    @Test
    fun fetchAndStore_gatewayFailure_neverTouchesStoreAndNeverThrows() = runTest {
        val gateway = FakeGateway(PublicGamesResult(ok = false, message = "云请求失败（HTTP 500）"))
        val store = RecordingStore()
        PeerRepository(gateway, store).fetchAndStore(SELF_UID, 0L, 10L)

        assertEquals(0, store.matchCalls)
        assertEquals(0, store.profileCalls)
    }

    @Test
    fun fetchAndStore_cloudDisabled_neverTouchesGateway() = runTest {
        // 「永不」档：即使网关数据 ok=true，也必须一个云端请求都不发。
        val gateway = FakeGateway(
            PublicGamesResult(ok = true, rows = listOf(row("peer-a"), row("peer-b"))),
        )
        val store = RecordingStore()
        PeerRepository(gateway, store, cloudEnabled = { _ -> false }).fetchAndStore(SELF_UID, 0L, 10L)

        assertEquals(0, gateway.calls)
        assertEquals(0, store.matchCalls)
        assertEquals(0, store.profileCalls)
        assertTrue("闸门下不得有任何行", store.matches.isEmpty() && store.profiles.isEmpty())
    }

    @Test
    fun fetchAndStore_cloudEnabled_stillFetches() = runTest {
        val gateway = FakeGateway(
            PublicGamesResult(
                ok = true,
                rows = listOf(
                    row(SELF_UID, playAt = 1_730_000_001L),
                    row("peer-a", playAt = 1_730_000_001L),
                    row("peer-b", playAt = 1_730_000_002L),
                ),
            ),
        )
        val store = RecordingStore()
        // 判据必须拿到自己的 UID（换库后「云通道是否可用」是按 UID 探测的，不能传空）。
        var probedUid: String? = null
        PeerRepository(gateway, store, cloudEnabled = { uid -> probedUid = uid; true })
            .fetchAndStore(SELF_UID, 1_730_000_000L, 1_730_086_399L)

        assertEquals(SELF_UID, probedUid)
        assertEquals(1, gateway.calls)
        assertEquals(1, store.matchCalls)
        assertEquals(1, store.profileCalls)
        assertEquals(listOf("peer-a", "peer-b"), store.matches.map { it.gameUid })
    }

    // ------------------------------------------------------------------ 行 → 实体

    @Test
    fun matchEntity_hasNullKda_emptyRawKv_andIsAlreadyCloudSynced() {
        val before = System.currentTimeMillis() / 1000L
        val entity = publicRowToMatchEntity(row("peer-a", playAt = 1_730_000_005L, result = "LOSE"), before)
        val after = System.currentTimeMillis() / 1000L

        assertEquals("peer-a", entity.gameUid)
        assertEquals(ArcoConstants.LEVEL_ID, entity.levelId)
        assertEquals(1_730_000_005L, entity.playAt)
        assertNull("公开视图不带 K/D/A", entity.kill)
        assertNull(entity.death)
        assertNull(entity.assist)
        assertEquals("LOSE", entity.result)
        assertNull(entity.resultRaw)
        assertEquals("", entity.rawKv)
        assertEquals(ArcoConstants.MAPPING_SCHEMA_VERSION, entity.schemaVersion)
        assertTrue(entity.cloudSynced)
        assertTrue("syncedAt 取当前秒", entity.syncedAt in before..after)
    }

    @Test
    fun profileEntity_keepsOnlyWhatTheViewCarries() {
        val profile = publicRowToProfile(
            row("peer-a", nickname = null, avatarType = 7, avatarThumbKey = null),
            1_730_000_999L,
        )
        assertNotNull(profile)
        val stored = profile!!
        assertEquals("peer-a", stored.gameUid)
        assertNull(stored.nickname)
        assertEquals(7, stored.avatarType)
        assertNull(stored.avatarThumbKey)
        assertNull("peer 资料绝不能带 full_key", stored.avatarFullKey)
        assertEquals(1_730_000_999L, stored.fetchedAt)

        val bare = publicRowToProfile(row("peer-a", nickname = null, avatarType = null, avatarThumbKey = null), 1L)
        assertNull(bare)
    }

    private companion object {
        const val SELF_UID = "261958214"
    }
}
