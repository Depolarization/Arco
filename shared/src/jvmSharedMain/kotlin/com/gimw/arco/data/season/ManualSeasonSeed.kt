package com.gimw.arco.data.season

import com.gimw.arco.data.local.LocalRepository
import com.gimw.arco.data.local.entity.SeasonEntity
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * 历史赛季人工补录（数据文档 §5.3.1 / §6.3，用户裁决：历史赛季靠人工补录 1 条）。
 *
 * 🔴 幂等：先按主键 getSeason，已存在直接返回；重复执行产出逐字节一致
 * （capturedAt 用固定常量，不取 System.currentTimeMillis）。
 * 🔴 epoch 秒一律由 [ZonedDateTime] 常量计算，禁止手写 magic 秒数。
 */
object ManualSeasonSeed {

    private const val SEASON_KEY = "7.0" // 🔴 2026-10-19：season_key 只记版本号（原 "7.0-幻演赛季" 已作废），赛季名单独存 name 字段

    private const val NAME = "幻演赛季"
    private const val VERSION_LABEL = "7.0"
    private const val SOURCE = "manual_seed"

    private val ZONE: ZoneId = ZoneId.of("Asia/Shanghai")

    // ── 赛程边界常量（Asia/Shanghai；§5.3.1 表格逐字）──
    private val PREP_START = zdt(2026, 8, 12, 6, 0)
    private val PREP_END = zdt(2026, 8, 13, 9, 59)
    private val PLAY_START = zdt(2026, 8, 13, 10, 0)   // 🔴 唯一计分窗口起
    private val PLAY_END = zdt(2026, 9, 22, 3, 59)     // 🔴 唯一计分窗口止
    private val SHOW_START = zdt(2026, 9, 22, 4, 0)
    private val SHOW_END = zdt(2026, 9, 23, 7, 0)
    private val WHOLE_START = zdt(2026, 8, 12, 6, 0)
    private val WHOLE_END = zdt(2026, 9, 23, 7, 0)

    private fun zdt(year: Int, month: Int, day: Int, hour: Int, minute: Int): ZonedDateTime =
        ZonedDateTime.of(LocalDateTime.of(year, month, day, hour, minute, 0), ZONE)

    /** 幂等补录 7.0 赛季（season_key 只存版本号）。已存在 ⇒ 直接返回。 */
    suspend fun ensureHuanYan(local: LocalRepository) {
        if (local.getSeason(SEASON_KEY) != null) return

        val wholeStartSec = WHOLE_START.toEpochSecond()
        val season = SeasonEntity(
            seasonKey = SEASON_KEY,
            name = NAME,
            versionLabel = VERSION_LABEL,
            prepStart = PREP_START.toEpochSecond(),
            prepEnd = PREP_END.toEpochSecond(),
            playStart = PLAY_START.toEpochSecond(),
            playEnd = PLAY_END.toEpochSecond(),
            showStart = SHOW_START.toEpochSecond(),
            showEnd = SHOW_END.toEpochSecond(),
            wholeStart = wholeStartSec,
            wholeEnd = WHOLE_END.toEpochSecond(),
            annId = null,
            source = SOURCE,
            parsedBy = 0,
            // 固定常量 ⇒ 重复执行逐字节一致。
            capturedAt = wholeStartSec * 1000,
        )
        local.upsertSeason(season)
    }
}
