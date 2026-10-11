// 段位徽章共享件（UI 设计 §3.4）：tier(0..6) → 官方徽章图 / 官方档位名。
// 🔴 全工程唯一一份映射：段位页历届行与首页个人信息卡共用；tier 一律由 domain/rank 的 locate 产出，本层不做分数换算。
package com.gimw.arco.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import com.gimw.arco.R
import com.gimw.arco.domain.rank.RankTables

private const val EM_DASH = "—"

/** 档位 → 小徽章图；tier 由 [com.gimw.arco.domain.rank.locate] 产出（0..6 全覆盖，越界退回初程）。 */
fun rankBadgeResOf(tier: Int): Int = when (RankTables.TIER_KEY_EN.getOrNull(tier)) {
    "nova" -> R.drawable.rank_badge_nova
    "backbone" -> R.drawable.rank_badge_backbone
    "elite" -> R.drawable.rank_badge_elite
    "grandmaster" -> R.drawable.rank_badge_grandmaster
    "master" -> R.drawable.rank_badge_master
    "legend" -> R.drawable.rank_badge_legend
    else -> R.drawable.rank_badge_rookie
}

/** 档位 → 官方中文名（[RankTables.TIER_NAME]，数据文档 §3.1 逐字表）；越界落「—」。 */
fun tierNameOf(tier: Int): String = RankTables.TIER_NAME.getOrNull(tier) ?: EM_DASH

@Composable
fun RankBadge(tier: Int, size: Dp, modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(id = rankBadgeResOf(tier)),
        contentDescription = null,
        modifier = modifier.size(size),
    )
}
