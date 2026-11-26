// 段位徽章共享件（UI 设计 §3.4）：tier(0..6) → 官方徽章图 / 官方档位名。
// 🔴 全工程唯一一份映射：段位页历届行与首页个人信息卡共用；tier 一律由 domain/rank 的 locate 产出，本层不做分数换算。
//
// 🔴 2026-10-15 资源重制（用户反馈「个人信息卡段位图标模糊」）：
//    官方**小徽章**原图只有 54×54 px，而显示尺寸 36dp 在 440dpi 设备上需要 ≈99 px
//    ⇒ 被放大 1.83 倍，必然发虚（平板更糊）。
//    修复：用官方同图案的 **270×270 大卡图**为源，**按档位归一化留白**（对齐原小徽章的
//    有效填充率，保证换图后视觉大小不变）重制为 **144×144**（覆盖至 4x 密度）写回
//    `rank_badge_*.png`；源卡图仍留给段位页大图用（rank_card_*）。
package com.gimw.arco.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import com.gimw.arco.domain.rank.RankTables
import com.gimw.arco.shared.generated.Res
import com.gimw.arco.shared.generated.*
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.imageResource

private const val EM_DASH = "—"

/** 档位 → 徽章图（144×144 重制版，见文件头说明）；tier 由 [com.gimw.arco.domain.rank.locate] 产出（0..6 全覆盖，越界退回初程）。 */
fun rankBadgeResOf(tier: Int): DrawableResource = when (RankTables.TIER_KEY_EN.getOrNull(tier)) {
    "nova" -> Res.drawable.rank_badge_nova
    "backbone" -> Res.drawable.rank_badge_backbone
    "elite" -> Res.drawable.rank_badge_elite
    "grandmaster" -> Res.drawable.rank_badge_grandmaster
    "master" -> Res.drawable.rank_badge_master
    "legend" -> Res.drawable.rank_badge_legend
    else -> Res.drawable.rank_badge_rookie
}

/** 档位 → 官方中文名（[RankTables.TIER_NAME]，数据文档 §3.1 逐字表）；越界落「—」。 */
fun tierNameOf(tier: Int): String = RankTables.TIER_NAME.getOrNull(tier) ?: EM_DASH

/**
 * 档位色（§3.4 + F2 项2.1）：只用于段位名等文本强调，不铺大面积底色（§6）。
 * 新星、中坚、宗师三档官方 `tier_color` 未取到，色值由图标像素反推，属近似值。
 * F2 对比度修正：亮/暗两套调色，选档按当前 colorScheme.surface 亮度判定，不引新常量。
 * （2026-10-28 自 RankScreen.kt 提升为共享：天梯玩家详情对话框的段位名同源着色。）
 */
private val TierColorsLight: List<Color> = listOf(
    Color(0xFF355FB8), // 初程（旧 0xFF6F9AFF 对比 2.09，加深保色相）
    Color(0xFF2C63B8), // 新星（旧 0xFF3E7AD9 对比 3.25）
    Color(0xFFA03349), // 中坚（旧 0xFFB0475A 对比 4.16）
    Color(0xFF9A5014), // 菁英（旧 0xFFFF954A 对比 1.68）
    Color(0xFFA93F28), // 宗师（旧 0xFFC7593E 对比 3.29）
    Color(0xFF6A35C7), // 巨匠（旧 0xFFA36AFF 对比 2.67）
    Color(0xFFA62EAA), // 传奇（旧 0xFFDD54DD 对比 2.54）
)

private val TierColorsDark: List<Color> = listOf(
    Color(0xFF9DBBFF), // 初程
    Color(0xFF85B0F0), // 新星
    Color(0xFFF093A6), // 中坚
    Color(0xFFFFB784), // 菁英
    Color(0xFFF2A48D), // 宗师
    Color(0xFFC6A8FF), // 巨匠
    Color(0xFFEC9BEA), // 传奇
)

@Composable
fun tierColorOf(tier: Int): Color {
    val palette = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) TierColorsDark else TierColorsLight
    return palette.getOrNull(tier) ?: Color.Unspecified
}

@Composable
fun RankBadge(tier: Int, size: Dp, modifier: Modifier = Modifier) {
    // 🔴 W4：imageResource 换 org.jetbrains.compose.resources 版（资源已入 CMP，AndroidX 通路无此资源）。
    //    原显式 filterQuality=High 与 Image() 的默认值一致 ⇒ 删除该实参不改变渲染结果。
    Image(
        bitmap = imageResource(rankBadgeResOf(tier)),
        contentDescription = null,
        modifier = modifier.size(size),
    )
}
