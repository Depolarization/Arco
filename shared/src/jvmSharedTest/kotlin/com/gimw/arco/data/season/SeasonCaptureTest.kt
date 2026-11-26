package com.gimw.arco.data.season

import com.gimw.arco.data.local.entity.SeasonEntity
import com.gimw.arco.domain.ArcoConstants
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.ZonedDateTime

/**
 * 派单 §七.2 / §七.3：A1–A9 端到端（resources 里的真实 annlist / anncontent）+ 失败路径。
 *
 * 走的是**真解码链路**：资源 JSON 先经 `AnnouncementModels` 的 `@Serializable` 解出对象，
 * 再交给 `SeasonCapture`，所以这条测试同时钉住「字段名映射」和「A1–A9 语义」。
 * 存储用内存 Map（key = seasonKey）模拟 Room 的 `OnConflictStrategy.REPLACE`：
 * 同一个 seasonKey 反复 upsert ⇒ 行数不变，这就是 §七.2 要的幂等断言。
 */
class SeasonCaptureTest {

    private companion object {
        /** 取证时的真实 gameUid（`getAnnList` 必带 uid，PITFALLS A4）；只做请求参数断言，不联网。 */
        const val GAME_UID = "261958214"
        const val CALL_LIST = "annList:261958214:cn_gf01"
        const val CALL_CONTENT = "annContent:261958214:cn_gf01"
    }

    private class FakeHttp(
        private val listJson: String,
        private val contentJson: String,
        private val failWith: Throwable? = null,
    ) : AnnouncementHttp {
        val calls = mutableListOf<String>()

        // 与 OkHttpAnnouncementHttp 同一套解码口径
        private val json = Json { ignoreUnknownKeys = true }

        override suspend fun annList(gameUid: String, region: String): AnnListResponse {
            failWith?.let { throw it }
            calls += "annList:$gameUid:$region"
            return json.decodeFromString(AnnListResponse.serializer(), listJson)
        }

        override suspend fun annContent(gameUid: String, region: String): AnnContentResponse {
            calls += "annContent:$gameUid:$region"
            return json.decodeFromString(AnnContentResponse.serializer(), contentJson)
        }
    }

    private fun resource(name: String): String =
        checkNotNull(javaClass.classLoader?.getResourceAsStream(name)?.readBytes()) {
            "测试资源缺失：$name"
        }.toString(Charsets.UTF_8)

    private fun shEpoch(y: Int, mo: Int, d: Int, h: Int, mi: Int, s: Int = 0): Long =
        ZonedDateTime.of(y, mo, d, h, mi, s, 0, ArcoConstants.ZONE).toEpochSecond()

    /** 真解码：fake 直接吃 resources 里的原文，等于把 2026-10-08 的实证响应重放进 App。 */
    private fun fakeFromResources(failWith: Throwable? = null): FakeHttp =
        FakeHttp(
            listJson = resource("annlist.json"),
            contentJson = resource("anncontent.json"),
            failWith = failWith,
        )

    private fun build(http: AnnouncementHttp, store: MutableMap<String, SeasonEntity>) =
        SeasonCapture(http, upsertSeason = { store[it.seasonKey] = it }, nowMs = { 1_730_000_000_000L })

    @Test
    fun `A1-A9 captures the live season announcement`() = runTest {
        val store = mutableMapOf<String, SeasonEntity>()
        val result = build(fakeFromResources(), store).capture(GAME_UID)

        assertTrue("捕获失败：$result", result is SeasonCaptureResult.Captured)
        assertEquals(1, store.size)
        val season = store.values.single()

        // A3 / A8
        assertEquals(21_900L, season.annId)
        assertEquals("霄练赛季", season.name)
        assertEquals("7.1", season.versionLabel)
        assertEquals("7.1", season.seasonKey)
        // §7.4 本期唯一取值
        assertEquals("OFFICIAL", season.source)
        assertEquals(1, season.parsedBy)
        assertEquals(1_730_000_000_000L, season.capturedAt)

        // A7：整段 = 版本公告起止
        assertEquals(shEpoch(2026, 9, 23, 7, 0, 0), season.wholeStart)
        assertEquals(shEpoch(2026, 11, 4, 6, 0, 0), season.wholeEnd)
        assertEquals(1_790_118_000L, season.wholeStart)
        assertEquals(1_793_743_200L, season.wholeEnd)

        // A6：开放端点被版本值填补，绝对端点保持公告原值
        assertEquals(shEpoch(2026, 9, 23, 7, 0, 0), season.prepStart)
        assertEquals(shEpoch(2026, 9, 24, 9, 59), season.prepEnd)
        assertEquals(shEpoch(2026, 9, 24, 10, 0), season.playStart)
        assertEquals(shEpoch(2026, 11, 3, 3, 59), season.playEnd)
        assertEquals(shEpoch(2026, 11, 3, 4, 0), season.showStart)
        assertEquals(shEpoch(2026, 11, 4, 6, 0, 0), season.showEnd)
    }

    @Test
    fun `upsert is idempotent - two runs keep one row`() = runTest {
        val store = mutableMapOf<String, SeasonEntity>()
        val uid = GAME_UID
        val first = build(fakeFromResources(), store).capture(uid)
        val firstSeason = (first as SeasonCaptureResult.Captured).season
        val second = build(fakeFromResources(), store).capture(uid)
        val secondSeason = (second as SeasonCaptureResult.Captured).season

        assertEquals(1, store.size)
        assertEquals(firstSeason.copy(capturedAt = secondSeason.capturedAt), secondSeason)
        assertEquals(firstSeason, secondSeason)
    }

    @Test
    fun `request carries the real gameUid and region to both endpoints`() = runTest {
        val store = mutableMapOf<String, SeasonEntity>()
        val http = fakeFromResources()
        build(http, store).capture(GAME_UID, "cn_gf01")
        assertEquals(listOf(CALL_LIST, CALL_CONTENT), http.calls)
    }

    @Test
    fun `http failure returns Failed and never touches existing seasons`() = runTest {
        val store = mutableMapOf<String, SeasonEntity>()
        val existing = SeasonEntity(
            seasonKey = "6.9-旧赛季",
            name = "旧赛季",
            versionLabel = "6.9",
            prepStart = null, prepEnd = null,
            playStart = null, playEnd = null,
            showStart = null, showEnd = null,
            wholeStart = null, wholeEnd = null,
            annId = 1L, source = "OFFICIAL", parsedBy = 1, capturedAt = 0L,
        )
        store[existing.seasonKey] = existing

        val result = build(FakeHttp("", "", failWith = IOException("network down")), store)
            .capture(GAME_UID)

        assertTrue(result is SeasonCaptureResult.Failed)
        // 🔴 §7.3 降级：失败不覆盖、不新增，既有赛季原样保留
        assertEquals(1, store.size)
        assertEquals(existing, store.values.single())
    }

    @Test
    fun `missing season group degrades to Failed without writing`() = runTest {
        val store = mutableMapOf<String, SeasonEntity>()
        // 只有游戏公告分组：A2 就该收口成 Failed
        val listOnly = """{"retcode":0,"data":{"list":[{"type_id":2,"type_label":"游戏公告","list":[]}]}}"""
        val http = FakeHttp(listJson = listOnly, contentJson = """{"retcode":0,"data":{"list":[]}}""")

        val result = build(http, store).capture(GAME_UID)

        assertTrue((result as SeasonCaptureResult.Failed).reason.startsWith("A2"))
        assertEquals(0, store.size)
        assertEquals(listOf(CALL_LIST), http.calls)
    }

    @Test
    fun `unfillable open endpoints stay null instead of being invented`() = runTest {
        // 版本公告没有时间字段时，开放端点填不出 ⇒ 照实存 null（不编造、不拿别的值凑）
        val list = """
            {"retcode":0,"data":{"list":[
              {"type_id":2,"type_label":"游戏公告","list":[{"ann_id":1,"title":"「X」7.2版本更新说明","start_time":null,"end_time":null}]},
              {"type_id":26,"type_label":"千星奇域","list":[{"ann_id":7,"title":"「测试赛季」赛季开启公告说明"}]}
            ]}}
        """.trimIndent()
        val content = """
            {"retcode":0,"data":{"list":[{"ann_id":7,"title":"t","content":"<p>〓赛季时间〓</p><p>赛季游玩期：7.2版本更新后 ~ 7.2版本结束</p>"}]}}
        """.trimIndent()
        val store = mutableMapOf<String, SeasonEntity>()
        val http = FakeHttp(list, content)

        val result = SeasonCapture(http, upsertSeason = { store[it.seasonKey] = it })
            .capture(GAME_UID)

        val season = (result as SeasonCaptureResult.Captured).season
        assertEquals("7.2", season.seasonKey)
        assertNull(season.wholeStart)
        assertNull(season.wholeEnd)
        assertNull(season.playStart)
        assertNull(season.playEnd)
    }

    // ── A10 版本号一致性闸（2026-11-02 事故回归）──────────────────────────
    // 事故：官方「赛季开启公告」比「版本更新说明」先发 ⇒ 新赛季名被嫁接到旧版本号上，
    //       seasonKey 不变 ⇒ Room REPLACE ⇒ 既有赛季行被覆盖（7.1 霄练 → 覆音）。

    /**
     * 最小公告样本：版本公告区间 [versionStart, versionEnd]，赛季公告赛程由 [playStart]/[playEnd] 给出。
     * 两端都传字符串（原样塞进 JSON），便于逐条卡边界。
     */
    private fun minimalHttp(
        versionStart: String,
        versionEnd: String,
        playStart: String,
        playEnd: String,
    ): FakeHttp {
        val list = """
            {"retcode":0,"data":{"list":[
              {"type_id":2,"type_label":"游戏公告","list":[
                {"ann_id":1,"title":"「X」7.1版本更新说明","start_time":"$versionStart","end_time":"$versionEnd"}]},
              {"type_id":26,"type_label":"千星奇域","list":[
                {"ann_id":7,"title":"「测试赛季」赛季开启公告说明"}]}
            ]}}
        """.trimIndent()
        val content = """
            {"retcode":0,"data":{"list":[{"ann_id":7,"title":"t",
              "content":"<p>〓赛季时间〓</p><p>赛季游玩期：$playStart ~ $playEnd</p>"}]}}
        """.trimIndent()
        return FakeHttp(list, content)
    }

    /** 把实证响应改造成「覆音赛季公告 + 仍停在 7.1 的版本说明」——线上真实事故的复刻。 */
    private fun crossGeneration(): FakeHttp = FakeHttp(
        listJson = resource("annlist.json").replace("「霄练赛季」", "「覆音赛季」"),
        // 覆音赛季实际赛程：游玩期 2026/11/05 10:00 ~ 2026/12/15 03:59（官方 21993）
        contentJson = resource("anncontent.json")
            .replace("2026/09/24 10:00", "2026/11/05 10:00")
            .replace("2026/11/03 03:59", "2026/12/15 03:59"),
    )

    @Test
    fun `A10 cross-generation season is rejected and the existing row survives untouched`() = runTest {
        // 既有行：7.1 = 霄练赛季（事故前用户本地就是这一行）
        val existing = SeasonEntity(
            seasonKey = "7.1",
            name = "霄练赛季",
            versionLabel = "7.1",
            prepStart = shEpoch(2026, 9, 23, 7, 0),
            prepEnd = shEpoch(2026, 9, 24, 9, 59),
            playStart = shEpoch(2026, 9, 24, 10, 0),
            playEnd = shEpoch(2026, 11, 3, 3, 59),
            showStart = shEpoch(2026, 11, 3, 4, 0),
            showEnd = shEpoch(2026, 11, 4, 6, 0),
            wholeStart = shEpoch(2026, 9, 23, 7, 0),
            wholeEnd = shEpoch(2026, 11, 4, 6, 0),
            annId = 21_900L, source = "OFFICIAL", parsedBy = 1, capturedAt = 1L,
        )
        val store = mutableMapOf(existing.seasonKey to existing)

        val result = build(crossGeneration(), store).capture(GAME_UID)

        // ① 收口为 Failed（best-effort：上层只记日志，不影响本次同步成功）
        assertTrue("应被 A10 拦下，实际 $result", result is SeasonCaptureResult.Failed)
        assertTrue((result as SeasonCaptureResult.Failed).reason.startsWith("A10"))
        // ② 关键：既有的「7.1 霄练赛季」**逐字段未变**（事故正是这行被覆音覆盖）
        assertEquals(1, store.size)
        assertEquals(existing, store["7.1"])
        assertEquals("霄练赛季", store["7.1"]!!.name)
        assertEquals(21_900L, store["7.1"]!!.annId)
    }

    @Test
    fun `A10 keeps writing when the season sits inside the version window`() = runTest {
        // 正常赛季：霄练 play 09-24 10:00 落在 7.1 的 [09-23 07:00, 11-04 06:00] 内
        val store = mutableMapOf<String, SeasonEntity>()
        val result = build(fakeFromResources(), store).capture(GAME_UID)

        assertTrue("闸误伤了正常赛季：$result", result is SeasonCaptureResult.Captured)
        assertEquals(1, store.size)
        assertEquals("霄练赛季", store.values.single().name)
    }

    @Test
    fun `A10 treats the version window as inclusive on both ends`() = runTest {
        val vStart = "2026-09-23 07:00:00"
        val vEnd = "2026-11-04 06:00:00"

        // 起点 == versionStart ⇒ 放行
        run {
            val store = mutableMapOf<String, SeasonEntity>()
            val http = minimalHttp(vStart, vEnd, "2026-09-23 07:00", "2026-10-01 00:00")
            val result = build(http, store).capture(GAME_UID)
            assertTrue("起点等于 versionStart 应放行：$result", result is SeasonCaptureResult.Captured)
        }
        // 起点 == versionEnd ⇒ 放行
        run {
            val store = mutableMapOf<String, SeasonEntity>()
            val http = minimalHttp(vStart, vEnd, "2026-10-01 00:00", "2026-11-04 06:00")
            val result = build(http, store).capture(GAME_UID)
            assertTrue("起点等于 versionEnd 应放行：$result", result is SeasonCaptureResult.Captured)
        }
        // 起点 == versionEnd 后 1 秒 ⇒ 拦截
        run {
            val store = mutableMapOf<String, SeasonEntity>()
            val http = minimalHttp(vStart, vEnd, "2026-11-04 06:01", "2026-12-15 03:59")
            val result = build(http, store).capture(GAME_UID)
            assertTrue("越界 1 分钟应拦截：$result", result is SeasonCaptureResult.Failed)
            assertEquals(0, store.size)
        }
    }

    @Test
    fun `A10 does not block when the play segment is missing`() = runTest {
        // 判不了就照实存：宁可少拦，也不让赛季数据永久缺失
        val content = resource("anncontent.json").replace("赛季游玩期：", "赛季休整期：")
        val store = mutableMapOf<String, SeasonEntity>()

        val result = build(FakeHttp(resource("annlist.json"), content), store).capture(GAME_UID)

        val season = (result as SeasonCaptureResult.Captured).season
        assertEquals("7.1", season.seasonKey)
        assertNull(season.playStart)
        assertNull(season.playEnd)
        // 其余段照常落库
        assertEquals(shEpoch(2026, 9, 24, 9, 59), season.prepEnd)
        assertEquals(shEpoch(2026, 11, 3, 4, 0), season.showStart)
    }
}
