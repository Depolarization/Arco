// 窗口解析的共享入口（规格 §7.2 默认三规则）：把「显式选择 + 赛季 + 最早记录 + 分界小时」解析成实际 TimeWindow。
// 🔴 首页与段位页共用同一口径 —— 保证两处窗口型指标（如「最长连胜」）由构造一致，不各算各的。
package com.gimw.arco.data.window

import com.gimw.arco.data.local.entity.SeasonEntity
import com.gimw.arco.domain.model.TimeWindow
import com.gimw.arco.domain.time.gameDay

/** 实体 → 纯函数入参（赛季窗口只关心 key + 四个端点，Room 类型到此为止）。 */
fun SeasonEntity.toSeasonShape(): SeasonShape =
    SeasonShape(seasonKey, wholeStart, wholeEnd, playStart, playEnd)

/**
 * 由「显式选择 + 赛季形状 + 最早记录 + 分界小时 + 当前秒」解析出实际 TimeWindow。
 * 与首页 HomeViewModel 同一套规则：effectiveSelection（默认三规则）→ resolveWindow。
 *
 * @param nowSec 当前 epoch 秒（调用方给，便于测试注入）。
 */
fun resolveEffectiveWindow(
    explicit: WindowSelection?,
    seasons: List<SeasonShape>,
    earliestEpochSecond: Long?,
    boundaryHour: Int,
    nowSec: Long,
): TimeWindow {
    val today = gameDay(nowSec, boundaryHour)
    val selection = effectiveSelection(explicit, seasons, today, boundaryHour)
    val picked = seasons.firstOrNull { it.seasonKey == selection.seasonKey }
    return resolveWindow(selection, today, earliestEpochSecond, picked, boundaryHour)
}
