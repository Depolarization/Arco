package com.gimw.arco.data.season

import com.gimw.arco.data.local.entity.SeasonEntity
import com.gimw.arco.data.season.SeasonHtmlParser.ScheduleEndpoint
import com.gimw.arco.domain.ArcoConstants

/**
 * 赛季捕获流水线 A1–A9（规格 §7.3 逐字 / 派单 §四）。
 *
 * 🔴 赛季的唯一来源就是这条流水线（§7.4，无兜底、不编造）；
 * 任一步失败只返回 [SeasonCaptureResult.Failed]，**不抛、不覆盖既有赛季**（§7.3 降级）。
 *
 * 依赖只有两样：[http]（可换 fake，单测不碰外网）与 [upsertSeason]（写 seasons）。
 * 没有直接收 `LocalRepository`：它是 final class，而这条链路只需要「能写一条赛季」。
 */
class SeasonCapture(
    private val http: AnnouncementHttp,
    private val upsertSeason: suspend (SeasonEntity) -> Unit,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {

    companion object {
        /** 游戏公告分组：版本更新说明在这里，版本起止时间取它。 */
        const val TYPE_ID_GAME = 2

        /** 千星奇域分组：赛季开启公告在这里。 */
        const val TYPE_ID_QIANXING = 26

        /** §7.4：本期唯一取值，字段保留只是给将来留位。 */
        const val SOURCE_OFFICIAL = "OFFICIAL"

        /** 解析器实现版本（改了 §7.3 的解析口径就 +1，便于回溯哪些赛季是旧口径解析的）。 */
        const val PARSED_BY = 1

        /** A3：`「霄练赛季」赛季开启公告说明` → 赛季名。 */
        val SEASON_TITLE = Regex("「(.+?)」\\s*赛季开启公告说明")

        /** A3：`「往冥府的安魂歌」7.1版本更新说明` → 版本标号。 */
        val VERSION_TITLE = Regex("「.+?」\\s*(\\d+\\.\\d+)\\s*版本更新说明")
    }

    /** 一条赛季都没捕获到时也走 [Failed]；本方法自己**不抛**（§7.3 降级）。 */
    suspend fun capture(gameUid: String, region: String = ArcoConstants.PLAYER_REGION): SeasonCaptureResult =
        try {
            captureInternal(gameUid, region)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            SeasonCaptureResult.Failed("未预期异常 ${e.javaClass.simpleName}: ${e.message?.take(120)}")
        }

    private suspend fun captureInternal(gameUid: String, region: String): SeasonCaptureResult {
        // A1
        val list = http.annList(gameUid, region)
        val groups = list.data?.list ?: return SeasonCaptureResult.Failed("A1 getAnnList 无 data.list")

        // A2
        val seasonGroup = groups.firstOrNull { it.typeId == TYPE_ID_QIANXING }
            ?: return SeasonCaptureResult.Failed("A2 缺少 type_id=$TYPE_ID_QIANXING 分组")

        // A3 赛季公告
        val seasonHit = seasonGroup.list.firstNotNullOfOrNull { ann ->
            SEASON_TITLE.find(ann.title)?.groupValues?.get(1)?.let { ann to it }
        } ?: return SeasonCaptureResult.Failed("A3 千星奇域分组内没有赛季开启公告")
        val (seasonAnn, seasonName) = seasonHit

        // A3 版本公告（同一份列表里，不额外请求）
        val versionHit = groups.firstOrNull { it.typeId == TYPE_ID_GAME }
            ?.list
            ?.firstNotNullOfOrNull { ann ->
                VERSION_TITLE.find(ann.title)?.groupValues?.get(1)?.let { ann to it }
            } ?: return SeasonCaptureResult.Failed("A3 游戏公告分组内没有版本更新说明")
        val (versionAnn, versionLabel) = versionHit
        val versionStart = SeasonHtmlParser.parseWallClock(versionAnn.startTime)
        val versionEnd = SeasonHtmlParser.parseWallClock(versionAnn.endTime)

        // A4 + A5
        val content = http.annContent(gameUid, region)
            .data?.list
            ?.firstOrNull { it.annId == seasonAnn.annId }
            ?: return SeasonCaptureResult.Failed("A5 正文里缺少 annId=${seasonAnn.annId}")
        val parsed = SeasonHtmlParser.parse(content.content)
            ?: return SeasonCaptureResult.Failed("A5 annId=${seasonAnn.annId} 解析不出赛程块")

        // A6 开放式端点用版本公告填；填补后仍缺 → null（照实存，不编造）
        fun resolve(endpoint: ScheduleEndpoint?): Long? = when (endpoint) {
            is ScheduleEndpoint.Absolute -> endpoint.epochSec
            ScheduleEndpoint.OpenStart -> versionStart
            ScheduleEndpoint.OpenEnd -> versionEnd
            null -> null
        }

        val prepStart = resolve(parsed.prep?.start)
        val prepEnd = resolve(parsed.prep?.end)
        val playStart = resolve(parsed.play?.start)
        val playEnd = resolve(parsed.play?.end)
        val showStart = resolve(parsed.show?.start)
        val showEnd = resolve(parsed.show?.end)

        // ── A10 版本号一致性闸（2026-11-02）──────────────────────────────
        // 🔴 事故：官方「赛季开启公告」比「版本更新说明」先发，本类却把两者**独立取列表第一条**
        //    再拼成 season_key = versionLabel。于是新赛季名被嫁接到**上一个版本号**上：
        //    7.2 的覆音赛季公告 + 仍停在 7.1 的版本说明 ⇒ seasonKey 仍是 "7.1"，
        //    而 seasons 主键就是 seasonKey、写入策略是 REPLACE ⇒ **霄练赛季那行被覆音覆盖**
        //    （用户看到「7.1 覆音赛季」，且 play 区间被换成 11-05~12-15，与 whole 自相矛盾）。
        // 🔴 判据：赛季游玩起点必须落在**同一代**版本公告的起止区间内。
        //    正常赛季恒成立（实测霄练 play 09-24 10:00 ∈ 7.1 的 [09-23 07:00, 11-04 06:00]；
        //    覆音 play 11-05 10:00 ∉ 同区间）。跨代时直接跳过写入、**保留既有赛季行**，
        //    等版本说明发布后本轮自然通过闸门，届时 versionLabel 已是新版本号、写成新行。
        // 🔴 play 缺失时不拦（判不了就照实存），宁可少拦也不让赛季数据永久缺失。
        if (playStart != null && versionStart != null && versionEnd != null &&
            playStart !in versionStart..versionEnd
        ) {
            return SeasonCaptureResult.Failed(
                "A10 赛季「$seasonName」游玩起点 $playStart 不在版本公告「$versionLabel」" +
                    "区间 $versionStart..$versionEnd 内（赛季公告已发、版本更新说明未发）⇒ 跳过写入"
            )
        }

        // A8 / A9
        val season = SeasonEntity(
            seasonKey = versionLabel,
            name = seasonName,
            versionLabel = versionLabel,
            prepStart = prepStart,
            prepEnd = prepEnd,
            playStart = playStart,
            playEnd = playEnd,
            showStart = showStart,
            showEnd = showEnd,
            // A7：整段赛季 = 版本公告起止
            wholeStart = versionStart,
            wholeEnd = versionEnd,
            annId = seasonAnn.annId,
            source = SOURCE_OFFICIAL,
            parsedBy = PARSED_BY,
            capturedAt = nowMs(),
        )
        upsertSeason(season)
        return SeasonCaptureResult.Captured(season)
    }
}

/** A 链路的产出：成功给出落库的那条赛季，失败给出原因（只进日志，不进 UI 文案）。 */
sealed interface SeasonCaptureResult {
    data class Captured(val season: SeasonEntity) : SeasonCaptureResult
    data class Failed(val reason: String) : SeasonCaptureResult
}
