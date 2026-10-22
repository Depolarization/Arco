package com.gimw.arco.data.peers

import com.gimw.arco.data.cloud.CloudGateway
import com.gimw.arco.data.cloud.CloudSnapshot
import com.gimw.arco.data.cloud.CloudUploadResult
import com.gimw.arco.data.cloud.LadderRow
import com.gimw.arco.data.cloud.LadderSeasonStatus
import com.gimw.arco.data.cloud.PublicGameRow
import com.gimw.arco.data.cloud.PublicGamesResult
import com.gimw.arco.data.gateway.CreatorHomeInfo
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

        // 端外天梯四方法：本测试只关心同玩者查询，天梯路一律给「空/失败」占位（不参与断言）。
        override suspend fun submitLadderScore(gameUid: String, seasonKey: String, score: Long): Boolean = false

        override suspend fun setLadderVisibility(gameUid: String, visible: Int): Boolean = false

        override suspend fun fetchLadderVisibility(gameUid: String): Pair<String, Boolean>? = null

        override suspend fun fetchLadderRanking(
            seasonKey: String,
            limit: Int,
            beforeScore: Long?,
            beforeUid: String?,
            includeUid: String?,
        ): List<LadderRow> = emptyList()

        override suspend fun fetchLadderSeasonStatus(seasonKey: String?): LadderSeasonStatus? = null
    }

    private class RecordingStore : PeerStore {
        val matches = ArrayList<MatchEntity>()
        val profiles = ArrayList<ProfileEntity>()
        var matchCalls = 0
        var profileCalls = 0
        /** 🔴 语义 = 「**新鲜**且有昵称」的 uid（TTL 判据在 store 侧/DAO 侧算，接口保持无参）。 */
        var knownUids: Set<String> = emptySet()

        override suspend fun saveMatches(rows: List<MatchEntity>) {
            matchCalls++
            matches += rows
        }

        override suspend fun saveProfiles(rows: List<ProfileEntity>) {
            profileCalls++
            profiles += rows
        }

        override suspend fun knownProfileUids(): Set<String> = knownUids
    }

    private fun row(
        uid: String,
        playAt: Long = 1_730_000_000L,
        resultRaw: Int? = 1,
        nickname: String? = "昵称",
        avatarType: Int? = 1,
        avatarThumbKey: String? = "thumb-key",
    ) = PublicGameRow(playAt, uid, resultRaw, nickname, avatarType, avatarThumbKey)

    /** 精简后的视图形状：只有 (play_at, game_uid, result_raw)，资料一律靠 home_info 补。 */
    private fun bareRow(uid: String, playAt: Long = 1_730_000_000L) =
        PublicGameRow(playAt, uid, 1, null, null, null)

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
        PeerRepository(gateway, store).fetchAndStore(SELF_UID, setOf(SELF_UID), 1_730_000_000L, 1_730_086_399L)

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
    fun fetchAndStore_dropsAllLocalAccountRows_notOnlyCurrentOne() = runTest {
        // R11：selfUids 排除本机全部凭据账号——本机另一账号的同秒行不算同玩
        val gateway = FakeGateway(
            PublicGamesResult(
                ok = true,
                rows = listOf(
                    row(SELF_UID),
                    row(SELF_OTHER_UID),
                    row("peer-a"),
                ),
            ),
        )
        val store = RecordingStore()
        PeerRepository(gateway, store).fetchAndStore(SELF_UID, setOf(SELF_UID, SELF_OTHER_UID), 0L, 10L)

        assertEquals(listOf("peer-a"), store.matches.map { it.gameUid })
        assertEquals(listOf("peer-a"), store.profiles.map { it.gameUid })
    }

    @Test
    fun fetchAndStore_peerWithNoProfileData_isNotStoredAsProfile() = runTest {
        val bare = row("peer-a", nickname = null, avatarType = null, avatarThumbKey = null)
        val gateway = FakeGateway(PublicGamesResult(ok = true, rows = listOf(bare, row("peer-b"))))
        val store = RecordingStore()
        PeerRepository(gateway, store).fetchAndStore(SELF_UID, setOf(SELF_UID), 0L, 10L)

        assertEquals(2, store.matches.size)
        assertEquals(1, store.profiles.size)
        assertEquals("peer-b", store.profiles.single().gameUid)
    }

    @Test
    fun fetchAndStore_disabled_neverTouchesStore() = runTest {
        val gateway = FakeGateway(PublicGamesResult.DISABLED)
        val store = RecordingStore()
        PeerRepository(gateway, store).fetchAndStore(SELF_UID, setOf(SELF_UID), 0L, 10L)

        assertEquals(1, gateway.calls)
        assertEquals(0, store.matchCalls)
        assertEquals(0, store.profileCalls)
    }

    @Test
    fun fetchAndStore_gatewayFailure_neverTouchesStoreAndNeverThrows() = runTest {
        val gateway = FakeGateway(PublicGamesResult(ok = false, message = "云请求失败（HTTP 500）"))
        val store = RecordingStore()
        PeerRepository(gateway, store).fetchAndStore(SELF_UID, setOf(SELF_UID), 0L, 10L)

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
        PeerRepository(gateway, store, cloudEnabled = { _ -> false }).fetchAndStore(SELF_UID, setOf(SELF_UID), 0L, 10L)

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
            .fetchAndStore(SELF_UID, setOf(SELF_UID), 1_730_000_000L, 1_730_086_399L)

        assertEquals(SELF_UID, probedUid)
        assertEquals(1, gateway.calls)
        assertEquals(1, store.matchCalls)
        assertEquals(1, store.profileCalls)
        assertEquals(listOf("peer-a", "peer-b"), store.matches.map { it.gameUid })
    }

    // ------------------------------------------------------------------ peer 资料补源（home_info）

    @Test
    fun fetchAndStore_peersLackingLocalProfile_areFilledFromHomeInfo() = runTest {
        val gateway = FakeGateway(
            PublicGamesResult(ok = true, rows = listOf(bareRow("111"), bareRow("222"), bareRow("111"))),
        )
        val store = RecordingStore()
        val asked = ArrayList<Long>()
        PeerRepository(gateway, store, homeInfo = { uid ->
            asked += uid
            CreatorHomeInfo(uid, "昵称$uid", 900001, "full-key", "thumb-$uid")
        }).fetchAndStore(SELF_UID, setOf(SELF_UID), 0L, 10L)

        assertEquals("同一 peer 一页多局也只问一次", listOf(111L, 222L), asked)
        assertEquals(listOf("111", "222"), store.profiles.map { it.gameUid })
        assertEquals("昵称111", store.profiles.first().nickname)
        assertEquals("thumb-111", store.profiles.first().avatarThumbKey)
        assertNull("peer 资料绝不带 full_key", store.profiles.first().avatarFullKey)
        assertEquals("局数据照旧逐行落", 3, store.matches.size)
    }

    @Test
    fun fetchAndStore_peerAlreadyKnown_neverAsksHomeInfo() = runTest {
        val gateway = FakeGateway(PublicGamesResult(ok = true, rows = listOf(bareRow("111"), bareRow("222"))))
        val store = RecordingStore().apply { knownUids = setOf("111") }
        val asked = ArrayList<Long>()
        PeerRepository(gateway, store, homeInfo = { uid ->
            asked += uid
            CreatorHomeInfo(uid, "昵称", 900001, null, "thumb")
        }).fetchAndStore(SELF_UID, setOf(SELF_UID), 0L, 10L)

        assertEquals(listOf(222L), asked)
        assertEquals(listOf("222"), store.profiles.map { it.gameUid })
    }

    // ------------------------------------------------------------------ TTL（补源判据）

    @Test
    fun fetchAndStore_staleProfile_isAskedAgain_andOverwritesWithNewName() = runTest {
        // 🔴 2026-10-19：knownProfileUids 的语义已收紧为「**新鲜的**才算补过」。
        //    store 只把「仍在 TTL 内」的人报成 known ⇒ 过期/没抓过时刻的人不在集合里 ⇒ 会重问 home_info。
        val gateway = FakeGateway(PublicGamesResult(ok = true, rows = listOf(bareRow("111"), bareRow("222"))))
        val store = RecordingStore().apply { knownUids = setOf("111") }
        val asked = ArrayList<Long>()
        PeerRepository(gateway, store, homeInfo = { uid ->
            asked += uid
            CreatorHomeInfo(uid, "新昵称$uid", 900002, null, "thumb-$uid")
        }).fetchAndStore(SELF_UID, setOf(SELF_UID), 0L, 10L)

        assertEquals("只有不在新鲜集合里的 222 被重问", listOf(222L), asked)
        assertEquals("新昵称222", store.profiles.single().nickname)
    }

    @Test
    fun fetchAndStore_fetchedAtIsMilliseconds_whileSyncedAtStaysSeconds() = runTest {
        // 🔴 单位事故（2026-10-19 修）：fetchedAt 曾混用秒/毫秒 —— 本仓写秒、同步链与天梯页写毫秒。
        //    任何 TTL 比较都会被秒值骗成「一千倍以前」。断言两条线的口径各自成立。
        val gateway = FakeGateway(PublicGamesResult(ok = true, rows = listOf(bareRow("111"))))
        val store = RecordingStore()
        val beforeMs = System.currentTimeMillis()
        PeerRepository(gateway, store, homeInfo = { uid ->
            CreatorHomeInfo(uid, "昵称", 900001, null, "thumb")
        }).fetchAndStore(SELF_UID, setOf(SELF_UID), 0L, 10L)
        val afterMs = System.currentTimeMillis()

        val profile = store.profiles.single()
        assertTrue(
            "profile.fetchedAt 必须是毫秒（$beforeMs..$afterMs），实际 ${profile.fetchedAt}",
            profile.fetchedAt != null && profile.fetchedAt in beforeMs..afterMs,
        )
        val match = store.matches.single()
        assertTrue(
            "match.syncedAt 保持秒口径（~1.7e9），实际 ${match.syncedAt}",
            match.syncedAt < 100_000_000_000L && match.syncedAt > 1_700_000_000L,
        )
    }

    @Test
    fun fetchAndStore_rowAlreadyCarryingProfileFromView_isNotAskedAgain() = runTest {
        // row() 带昵称/头像（视图尚未瘦身的形状）：这一行已经建出 profile，就不该再问 home_info。
        val gateway = FakeGateway(PublicGamesResult(ok = true, rows = listOf(row("111"))))
        val store = RecordingStore()
        val asked = ArrayList<Long>()
        PeerRepository(gateway, store, homeInfo = { uid -> asked += uid; CreatorHomeInfo(uid, "X", 1, null, null) })
            .fetchAndStore(SELF_UID, setOf(SELF_UID), 0L, 10L)

        assertTrue(asked.isEmpty())
        assertEquals("只落视图那一次", 1, store.profileCalls)
    }

    @Test
    fun fetchAndStore_homeInfoFailure_skipsThatPeer_andNeverThrows() = runTest {
        val gateway = FakeGateway(PublicGamesResult(ok = true, rows = listOf(bareRow("111"), bareRow("222"))))
        val store = RecordingStore()
        PeerRepository(gateway, store, homeInfo = { uid ->
            if (uid == 111L) throw IllegalStateException("网关拒")
            else CreatorHomeInfo(uid, "昵称", 900002, null, "thumb-222")
        }).fetchAndStore(SELF_UID, setOf(SELF_UID), 0L, 10L)

        assertEquals(listOf("222"), store.profiles.map { it.gameUid })
        assertEquals("局数据不受补源失败影响", 2, store.matches.size)
    }

    @Test
    fun fetchAndStore_nonNumericUid_isSkippedWithoutRequest() = runTest {
        val gateway = FakeGateway(PublicGamesResult(ok = true, rows = listOf(bareRow("peer-a"))))
        val store = RecordingStore()
        var calls = 0
        PeerRepository(gateway, store, homeInfo = { calls++; CreatorHomeInfo(it, "X", 1, null, null) })
            .fetchAndStore(SELF_UID, setOf(SELF_UID), 0L, 10L)

        assertEquals(0, calls)
        assertTrue(store.profiles.isEmpty())
    }

    @Test
    fun fetchAndStore_homeInfoFills_cappedAtTwentyPerRound() = runTest {
        val gateway = FakeGateway(
            PublicGamesResult(ok = true, rows = (1..25).map { bareRow("${100 + it}") }),
        )
        val store = RecordingStore()
        var calls = 0
        PeerRepository(gateway, store, homeInfo = { uid ->
            calls++
            CreatorHomeInfo(uid, "昵称", 900001, null, "thumb")
        }).fetchAndStore(SELF_UID, setOf(SELF_UID), 0L, 10L)

        assertEquals("每轮上限 20，剩下的留待下轮", 20, calls)
        assertEquals(20, store.profiles.size)
        assertEquals(25, store.matches.size)
    }

    // ------------------------------------------------------------------ home_info → 实体

    @Test
    fun homeInfoToProfile_keysByViewUid_notByEchoedUid() {
        val profile = homeInfoToProfile("111", CreatorHomeInfo(999L, "昵称", 900003, "full", "thumb"), 42L)!!
        assertEquals("111", profile.gameUid)
        assertEquals("昵称", profile.nickname)
        assertEquals(900003, profile.avatarType)
        assertEquals("thumb", profile.avatarThumbKey)
        assertNull(profile.avatarFullKey)
        assertEquals(42L, profile.fetchedAt)
    }

    @Test
    fun homeInfoToProfile_nullNickname_isNotStored() {
        // 官方响应无 f4 的兜底分支（三样全空）：不建行——否则残行进 knownProfileUids，
        // 该 uid 被永久判为「已补过」，再也不会重问 home_info。
        assertNull(homeInfoToProfile("111", CreatorHomeInfo(111L, null, null, null, null), 42L))
    }

    @Test
    fun fetchAndStore_homeInfoWithoutNickname_storesNoProfileButStillRetriesNextRound() = runTest {
        val gateway = FakeGateway(PublicGamesResult(ok = true, rows = listOf(bareRow("111"))))
        val store = RecordingStore()
        val asked = ArrayList<Long>()
        PeerRepository(gateway, store, homeInfo = { uid ->
            asked += uid
            CreatorHomeInfo(uid, null, null, null, null)   // 官方无 f4 兜底
        }).fetchAndStore(SELF_UID, setOf(SELF_UID), 0L, 10L)

        assertEquals("问过一轮", listOf(111L), asked)
        assertTrue("残行不落库 ⇒ 不会毒化 knownProfileUids", store.profiles.isEmpty())

        // 第二轮：该 uid 仍不在已知集合里 ⇒ 继续补源（不会像残行那样被永久跳过）
        asked.clear()
        PeerRepository(gateway, store, homeInfo = { uid ->
            asked += uid
            CreatorHomeInfo(uid, "迟到昵称", 900001, null, "thumb-late")
        }).fetchAndStore(SELF_UID, setOf(SELF_UID), 0L, 10L)

        assertEquals("第二轮重问", listOf(111L), asked)
        assertEquals("迟到资料正常落库", "迟到昵称", store.profiles.single().nickname)
    }

    // ------------------------------------------------------------------ 行 → 实体

    @Test
    fun matchEntity_hasNullKda_emptyRawKv_andIsAlreadyCloudSynced() {
        val before = System.currentTimeMillis() / 1000L
        val entity = publicRowToMatchEntity(row("peer-a", playAt = 1_730_000_005L, resultRaw = 2), before)
        val after = System.currentTimeMillis() / 1000L

        assertEquals("peer-a", entity.gameUid)
        assertEquals(1_730_000_005L, entity.playAt)
        assertNull("公开视图不带 K/D/A", entity.kill)
        assertNull(entity.death)
        assertNull(entity.assist)
        assertEquals("LOSE", entity.result)
        assertEquals(2, entity.resultRaw)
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
        const val SELF_OTHER_UID = "277195128"
    }
}
