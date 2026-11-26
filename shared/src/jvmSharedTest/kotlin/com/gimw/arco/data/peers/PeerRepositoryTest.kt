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
import com.gimw.arco.data.local.entity.MatchSource
import com.gimw.arco.data.local.entity.ProfileEntity
import com.gimw.arco.domain.ArcoConstants
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 全 fake：不碰网络、不碰 Room。
 *
 * 🔴 2026-10-31（F3）：`fetchAndStore` 现在会丢弃「非 9 位数字 uid」的公开行，本文件的
 *    `fetchAndStore_*` 夹具因此一律使用 9 位数字 uid（原名 peer-a/111 等已换成等价的数字串）。
 */
class PeerRepositoryTest {

    private class FakeGateway(var result: PublicGamesResult) : CloudGateway {
        var calls = 0
        var lastGameUid: String? = null
        var lastFromSec: Long? = null
        var lastToSec: Long? = null
        // P0-4 定向自愈通道的记录位
        var peerCalls = 0
        var lastPeerUid: String? = null
        var lastPeerFromSec: Long? = null
        var lastPeerLimit: Int? = null

        override suspend fun uploadNew(
            matches: List<MatchEntity>,
            levelStat: LevelStatEntity?,
            profile: ProfileEntity?,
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

        override suspend fun fetchPeerGames(
            gameUid: String,
            peerUid: String,
            fromSec: Long?,
            limit: Int,
        ): PublicGamesResult {
            peerCalls++
            lastGameUid = gameUid
            lastPeerUid = peerUid
            lastPeerFromSec = fromSec
            lastPeerLimit = limit
            return result
        }

        // 端外天梯四方法：本测试只关心同玩者查询，天梯路一律给「空/失败」占位（不参与断言）。
        override suspend fun submitLadderScore(gameUid: String, seasonKey: String, score: Long): Boolean = false
        override suspend fun submitFriendReports(gameUid: String, friendUids: List<String>): Boolean = false
        override suspend fun submitFriendReportDelta(
            gameUid: String,
            added: List<String>,
            removed: List<String>,
        ): Boolean = false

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
                    row(PEER_A, playAt = 1_730_000_001L),
                    row(PEER_B, playAt = 1_730_000_002L),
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
        assertEquals(listOf(PEER_A, PEER_B), store.matches.map { it.gameUid })
        assertEquals(listOf(PEER_A, PEER_B), store.profiles.map { it.gameUid })
    }

    // ---------------------------------------------------------- 定向自愈（P0-4，2026-11-14）

    @Test
    fun fetchPeerGames_incremental_passesWatermarkAndStoresRows() = runTest {
        val gateway = FakeGateway(
            PublicGamesResult(ok = true, rows = listOf(bareRow(PEER_A, playAt = 1_730_090_000L))),
        )
        val store = RecordingStore()
        val ok = PeerRepository(gateway, store).fetchPeerGames(SELF_UID, PEER_A, fromSec = 1_730_000_000L, limit = 200)

        assertTrue(ok)
        assertEquals(1, gateway.peerCalls)
        assertEquals(PEER_A, gateway.lastPeerUid)
        assertEquals(1_730_000_000L, gateway.lastPeerFromSec)
        assertEquals(200, gateway.lastPeerLimit)
        assertEquals(listOf(PEER_A), store.matches.map { it.gameUid })
    }

    @Test
    fun fetchPeerGames_firstPull_nullWatermark_requestsNewestWindow() = runTest {
        val gateway = FakeGateway(PublicGamesResult(ok = true, rows = emptyList()))
        val store = RecordingStore()
        val ok = PeerRepository(gateway, store).fetchPeerGames(SELF_UID, PEER_A, fromSec = null, limit = 200)

        assertTrue(ok)
        assertEquals(null, gateway.lastPeerFromSec)
        assertEquals(200, gateway.lastPeerLimit)
        assertEquals(0, store.matches.size)
    }

    @Test
    fun fetchPeerGames_gateOff_returnsFalse_andStoresNothing() = runTest {
        val gateway = FakeGateway(PublicGamesResult(ok = true, rows = listOf(bareRow(PEER_A))))
        val store = RecordingStore()
        val repo = PeerRepository(gateway, store, cloudEnabled = { false })

        assertFalse(repo.fetchPeerGames(SELF_UID, PEER_A, fromSec = null, limit = 200))
        assertEquals(0, gateway.peerCalls)
        assertEquals(0, store.matchCalls)
    }

    @Test
    fun fetchPeerGames_failedResult_returnsFalse_andStoresNothing() = runTest {
        val gateway = FakeGateway(PublicGamesResult(ok = false, message = "boom"))
        val store = RecordingStore()

        assertFalse(PeerRepository(gateway, store).fetchPeerGames(SELF_UID, PEER_A, fromSec = null, limit = 200))
        assertEquals(0, store.matchCalls)
    }

    @Test
    fun fetchPeerGames_plausibilityGate_stillApplies_dropsFutureRows() = runTest {
        // 「最近战绩」取 MAX(playAt) ⇒ 一条未来行就能把它永久顶到「刚刚」——定向通道必须同闸。
        val gateway = FakeGateway(
            PublicGamesResult(
                ok = true,
                rows = listOf(
                    bareRow(PEER_A, playAt = 9_999_999_999L), // 远超 now+1h ⇒ 丢
                    bareRow(PEER_A, playAt = 1_730_090_000L),
                ),
            ),
        )
        val store = RecordingStore()

        assertTrue(PeerRepository(gateway, store).fetchPeerGames(SELF_UID, PEER_A, fromSec = null, limit = 200))
        assertEquals(listOf(1_730_090_000L), store.matches.map { it.playAt })
    }

    @Test
    fun fetchAndStore_dropsAllLocalAccountRows_notOnlyCurrentOne() = runTest {
        // 账号池口径：池内（含已登出）账号不落 peer 占位行 —— 这是私人数据归属，
        // 与同玩判定无关（同玩展示只看 play_at 同秒，读路径在 RecordsContract）。
        val gateway = FakeGateway(
            PublicGamesResult(
                ok = true,
                rows = listOf(
                    row(SELF_UID),
                    row(SELF_OTHER_UID),
                    row(PEER_A),
                ),
            ),
        )
        val store = RecordingStore()
        PeerRepository(gateway, store).fetchAndStore(SELF_UID, setOf(SELF_UID, SELF_OTHER_UID), 0L, 10L)

        assertEquals(listOf(PEER_A), store.matches.map { it.gameUid })
        assertEquals(listOf(PEER_A), store.profiles.map { it.gameUid })
    }

    @Test
    fun fetchAndStore_peerWithNoProfileData_isNotStoredAsProfile() = runTest {
        val bare = row(PEER_A, nickname = null, avatarType = null, avatarThumbKey = null)
        val gateway = FakeGateway(PublicGamesResult(ok = true, rows = listOf(bare, row(PEER_B))))
        val store = RecordingStore()
        PeerRepository(gateway, store).fetchAndStore(SELF_UID, setOf(SELF_UID), 0L, 10L)

        assertEquals(2, store.matches.size)
        assertEquals(1, store.profiles.size)
        assertEquals(PEER_B, store.profiles.single().gameUid)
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
            PublicGamesResult(ok = true, rows = listOf(row(PEER_A), row(PEER_B))),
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
                    row(PEER_A, playAt = 1_730_000_001L),
                    row(PEER_B, playAt = 1_730_000_002L),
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
        assertEquals(listOf(PEER_A, PEER_B), store.matches.map { it.gameUid })
    }

    // ------------------------------------------------------------------ 公开行合理性闸（F3）

    @Test
    fun fetchAndStore_implausibleRows_areDroppedBeforeStore() = runTest {
        // 伪造行：形状越界 uid（非数字 / 不足 6 位）+ 未来 play_at —— 一律不落库，也不触发 home_info 补源。
        val future = System.currentTimeMillis() / 1000L + 86_400L
        val gateway = FakeGateway(
            PublicGamesResult(
                ok = true,
                rows = listOf(
                    bareRow("peer-a"),
                    bareRow("12345"),
                    bareRow(PEER_A, playAt = future),
                    bareRow(PEER_B),
                ),
            ),
        )
        val store = RecordingStore()
        var homeCalls = 0
        PeerRepository(gateway, store, homeInfo = { homeCalls++; CreatorHomeInfo(it, "X", 1, null, null) })
            .fetchAndStore(SELF_UID, setOf(SELF_UID), 0L, future + 3600L)

        assertEquals(listOf(PEER_B), store.matches.map { it.gameUid })
        assertEquals(1, homeCalls)
    }

    // ------------------------------------------------------------------ peer 资料补源（home_info）

    @Test
    fun fetchAndStore_peersLackingLocalProfile_areFilledFromHomeInfo() = runTest {
        val gateway = FakeGateway(
            PublicGamesResult(ok = true, rows = listOf(bareRow(PEER_A), bareRow(PEER_B), bareRow(PEER_A))),
        )
        val store = RecordingStore()
        val asked = ArrayList<Long>()
        PeerRepository(gateway, store, homeInfo = { uid ->
            asked += uid
            CreatorHomeInfo(uid, "昵称$uid", 900001, "full-key", "thumb-$uid")
        }).fetchAndStore(SELF_UID, setOf(SELF_UID), 0L, 10L)

        assertEquals("同一 peer 一页多局也只问一次", listOf(PEER_A_LONG, PEER_B_LONG), asked)
        assertEquals(listOf(PEER_A, PEER_B), store.profiles.map { it.gameUid })
        assertEquals("昵称$PEER_A_LONG", store.profiles.first().nickname)
        assertEquals("thumb-$PEER_A_LONG", store.profiles.first().avatarThumbKey)
        assertNull("peer 资料绝不带 full_key", store.profiles.first().avatarFullKey)
        assertEquals("局数据照旧逐行落", 3, store.matches.size)
    }

    @Test
    fun fetchAndStore_peerAlreadyKnown_neverAsksHomeInfo() = runTest {
        val gateway = FakeGateway(PublicGamesResult(ok = true, rows = listOf(bareRow(PEER_A), bareRow(PEER_B))))
        val store = RecordingStore().apply { knownUids = setOf(PEER_A) }
        val asked = ArrayList<Long>()
        PeerRepository(gateway, store, homeInfo = { uid ->
            asked += uid
            CreatorHomeInfo(uid, "昵称", 900001, null, "thumb")
        }).fetchAndStore(SELF_UID, setOf(SELF_UID), 0L, 10L)

        assertEquals(listOf(PEER_B_LONG), asked)
        assertEquals(listOf(PEER_B), store.profiles.map { it.gameUid })
    }

    // ------------------------------------------------------------------ TTL（补源判据）

    @Test
    fun fetchAndStore_staleProfile_isAskedAgain_andOverwritesWithNewName() = runTest {
        // 🔴 2026-10-19：knownProfileUids 的语义已收紧为「**新鲜的**才算补过」。
        //    store 只把「仍在 TTL 内」的人报成 known ⇒ 过期/没抓过时刻的人不在集合里 ⇒ 会重问 home_info。
        val gateway = FakeGateway(PublicGamesResult(ok = true, rows = listOf(bareRow(PEER_A), bareRow(PEER_B))))
        val store = RecordingStore().apply { knownUids = setOf(PEER_A) }
        val asked = ArrayList<Long>()
        PeerRepository(gateway, store, homeInfo = { uid ->
            asked += uid
            CreatorHomeInfo(uid, "新昵称$uid", 900002, null, "thumb-$uid")
        }).fetchAndStore(SELF_UID, setOf(SELF_UID), 0L, 10L)

        assertEquals("只有不在新鲜集合里的第二个 peer 被重问", listOf(PEER_B_LONG), asked)
        assertEquals("新昵称$PEER_B_LONG", store.profiles.single().nickname)
    }

    @Test
    fun fetchAndStore_fetchedAtAndSyncedAt_areBothMilliseconds() = runTest {
        // 🔴 单位事故（2026-10-19 修 fetchedAt；2026-11-16 T25 修 syncedAt）：
        //    syncedAt 曾在本仓写秒、在同步链/云恢复写毫秒 ⇒ 副本判据跨账号比较必然失真。
        //    现两条线统一毫秒口径，本断言同时钉住。
        val gateway = FakeGateway(PublicGamesResult(ok = true, rows = listOf(bareRow(PEER_A))))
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
            "match.syncedAt 必须是毫秒（$beforeMs..$afterMs），实际 ${match.syncedAt}",
            match.syncedAt in beforeMs..afterMs,
        )
    }

    @Test
    fun fetchAndStore_rowAlreadyCarryingProfileFromView_isNotAskedAgain() = runTest {
        // row() 带昵称/头像（视图尚未瘦身的形状）：这一行已经建出 profile，就不该再问 home_info。
        val gateway = FakeGateway(PublicGamesResult(ok = true, rows = listOf(row(PEER_A))))
        val store = RecordingStore()
        val asked = ArrayList<Long>()
        PeerRepository(gateway, store, homeInfo = { uid -> asked += uid; CreatorHomeInfo(uid, "X", 1, null, null) })
            .fetchAndStore(SELF_UID, setOf(SELF_UID), 0L, 10L)

        assertTrue(asked.isEmpty())
        assertEquals("只落视图那一次", 1, store.profileCalls)
    }

    @Test
    fun fetchAndStore_homeInfoFailure_skipsThatPeer_andNeverThrows() = runTest {
        val gateway = FakeGateway(PublicGamesResult(ok = true, rows = listOf(bareRow(PEER_A), bareRow(PEER_B))))
        val store = RecordingStore()
        PeerRepository(gateway, store, homeInfo = { uid ->
            if (uid == PEER_A_LONG) throw IllegalStateException("网关拒")
            else CreatorHomeInfo(uid, "昵称", 900002, null, "thumb-$PEER_B")
        }).fetchAndStore(SELF_UID, setOf(SELF_UID), 0L, 10L)

        assertEquals(listOf(PEER_B), store.profiles.map { it.gameUid })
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
            PublicGamesResult(ok = true, rows = (1..25).map { bareRow("${100_000_000 + it}") }),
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
        val gateway = FakeGateway(PublicGamesResult(ok = true, rows = listOf(bareRow(PEER_A))))
        val store = RecordingStore()
        val asked = ArrayList<Long>()
        PeerRepository(gateway, store, homeInfo = { uid ->
            asked += uid
            CreatorHomeInfo(uid, null, null, null, null)   // 官方无 f4 兜底
        }).fetchAndStore(SELF_UID, setOf(SELF_UID), 0L, 10L)

        assertEquals("问过一轮", listOf(PEER_A_LONG), asked)
        assertTrue("残行不落库 ⇒ 不会毒化 knownProfileUids", store.profiles.isEmpty())

        // 第二轮：该 uid 仍不在已知集合里 ⇒ 继续补源（不会像残行那样被永久跳过）
        asked.clear()
        PeerRepository(gateway, store, homeInfo = { uid ->
            asked += uid
            CreatorHomeInfo(uid, "迟到昵称", 900001, null, "thumb-late")
        }).fetchAndStore(SELF_UID, setOf(SELF_UID), 0L, 10L)

        assertEquals("第二轮重问", listOf(PEER_A_LONG), asked)
        assertEquals("迟到资料正常落库", "迟到昵称", store.profiles.single().nickname)
    }

    // ------------------------------------------------------------------ 行 → 实体

    @Test
    fun matchEntity_hasNullKda_peerSource_andIsAlreadyCloudSynced() {
        val before = System.currentTimeMillis()
        val entity = publicRowToMatchEntity(row("peer-a", playAt = 1_730_000_005L, resultRaw = 2), before)
        val after = System.currentTimeMillis()

        assertEquals("peer-a", entity.gameUid)
        assertEquals(1_730_000_005L, entity.playAt)
        assertNull("公开视图不带 K/D/A", entity.kill)
        assertNull(entity.death)
        assertNull(entity.assist)
        assertEquals("LOSE", entity.result)
        assertEquals(2, entity.resultRaw)
        assertEquals(MatchSource.PEER, entity.source)
        assertNull(entity.fetchedByUid)
        assertEquals(ArcoConstants.MAPPING_SCHEMA_VERSION, entity.schemaVersion)
        assertTrue(entity.cloudSynced)
        assertTrue("syncedAt 取当前毫秒（T25 统一口径）", entity.syncedAt in before..after)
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
        const val PEER_A = "100000001"
        const val PEER_B = "100000002"
        const val PEER_A_LONG = 100_000_001L
        const val PEER_B_LONG = 100_000_002L
    }
}
