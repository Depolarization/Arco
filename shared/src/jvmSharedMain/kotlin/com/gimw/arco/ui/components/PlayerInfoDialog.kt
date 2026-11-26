// 玩家信息对话框（2026-10-28 设计定稿 §2.4/§4.2）：对局详情与端外天梯**两个入口共用的唯一一份**。
// 只收纯 UI 参数（昵称/头像/uid/可选分数/同玩局数/最近战绩时刻），不 import DAO 或 ViewModel 类型——供数方式由调用方决定。
//
// 🔴 身份列只放昵称 + UID；段位独立为头像行下的整行，56dp 徽章仍固定头像行右侧。
//    score == null（本地无缓存 / 对方榜单隐身）⇒ 段位行与徽章都不渲染，不显示 loading 或「暂无段位」占位。
// 🔴 2026-10-29 v4：段位行数字两侧加空格（A 案，与「与该玩家同玩 N 局」同拍）；
//    新增「最近战绩」行 = 本机可见的该玩家最新一局，lastPlayAtSec == null ⇒ **整行不渲染**（同 score 纪律）；
//    头像可点 ⇒ 回调宿主打开头像下载弹层（本组件不发起任何网络请求）。
package com.gimw.arco.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.domain.rank.Rank
import com.gimw.arco.domain.rank.locate
import com.gimw.arco.shared.generated.Res
import com.gimw.arco.shared.generated.*
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.jetbrains.compose.resources.stringResource

@Composable
fun PlayerInfoDialog(
    nickname: String?,
    avatarType: Int?,
    avatarThumbKey: String?,
    gameUid: String,
    score: Long?,
    coPlayPlayed: Int,
    lastPlayAtSec: Long?,
    onAvatarClick: () -> Unit,
    onDismiss: () -> Unit,
) {
    // 分数与段位同生共死：有分才有段位行和徽章（score 是唯一真源，不再单独判断 tier 合法性）。
    val located: Rank? = score?.let { locate(it) }
    AlertDialog(
        onDismissRequest = onDismiss,
        // 🔴 固定 340dp（360dp 屏仍留边）；不固定宽度时内部 fillMaxWidth 会撑满全屏。
        modifier = Modifier.width(340.dp),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        title = { Text(stringResource(Res.string.player_info_title)) },
        text = {
            // 🔴 fillMaxWidth 必须挂：只靠内容内在宽度会让文本列塌缩（GIGI 同款教训）。
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(ArcoSpacing.lg),
            ) {
                // ① 身份头部：头像 56 + 纵列（昵称/UID）+ 徽章 56 固定在右。
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // 点头像 ⇒ 宿主打开头像下载弹层。点击只挂在头像上（文字列留给长按选择/复制按钮）。
                    ArcoAvatar(
                        avatarType = avatarType,
                        avatarThumbKey = avatarThumbKey,
                        size = 56.dp,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClickLabel = stringResource(Res.string.avatar_dialog_title)) { onAvatarClick() },
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = ArcoSpacing.sm),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = nickname?.takeIf { it.isNotBlank() } ?: gameUid,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            // 本版统一 1 行省略（原天梯是 3 行）：同名/长名玩家靠下方 UID 区分。
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = gameUid,
                            style = MaterialTheme.typography.bodyMedium.tabularNumbers(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (located != null) {
                        RankBadge(tier = located.tier, size = 56.dp)
                    }
                }
                // ② 段位独立整行；与同玩局数之间沿用统一行距。
                if (located != null) {
                    // located 由 score 派生 ⇒ 这里 score 必然非空。
                    TierLine(score = score, located = located)
                }
                // ③ 同玩局数：本地库 play_at 对齐口径；补拉落库后由调用方的 Flow 自动刷新。
                Text(
                    text = stringResource(Res.string.ladder_player_coplay, coPlayPlayed),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // ④ 最近战绩：本机可见的该玩家最新一局；没有他的任何本地行 ⇒ 整行不渲染（不编日期、不给占位）。
                if (lastPlayAtSec != null) {
                    LastPlayLine(epochSec = lastPlayAtSec)
                }
            }
        },
        confirmButton = {
            // 复制在对话框内部完成（调用方只管关闭）：CMP 双端同源剪贴板，复制即关闭本对话框。
            val clipboard = LocalClipboardManager.current
            TextButton(onClick = {
                clipboard.setText(AnnotatedString(gameUid))
                onDismiss()
            }) { Text(stringResource(Res.string.ladder_player_copy_uid)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.records_close)) }
        },
    )
}

/** 段位行：单串紧凑文案，整行统一次要色与等宽数字。 */
@Composable
private fun TierLine(score: Long, located: Rank) {
    Text(
        text = stringResource(
            Res.string.player_info_tier_compact,
            tierNameOf(located.tier),
            located.star,
            score.toString(),
        ),
        style = MaterialTheme.typography.bodyMedium.tabularNumbers(),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** 最近战绩行：与同玩局数同款式，数字等宽（串里同时含日期与局数两种数字，统一 tabular）。 */
@Composable
private fun LastPlayLine(epochSec: Long) {
    Text(
        text = stringResource(Res.string.player_info_last_play, lastPlayLabel(epochSec)),
        style = MaterialTheme.typography.bodyMedium.tabularNumbers(),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

// 🔴 本文件不 import ui.screens.records 的同族格式化函数（层序：components 在 screens 之下），
//    模式串与那边 `HH:mm` / `M/d HH:mm` 保持同一家族。
private val dialogClockLabel = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
private val dialogMonthDayLabel = DateTimeFormatter.ofPattern("M/d", Locale.US)
private val dialogYearMonthDayLabel = DateTimeFormatter.ofPattern("yyyy/M/d", Locale.US)

/**
 * 最近战绩的时刻标签。
 *
 * 🔴 阈值一律按 **Asia/Shanghai 本地日界**（`toEpochDay` 差值），不用滚动 24 小时：
 *    后者会让 23:59 打开显示「1 小时前」、00:01 打开就跳成「昨天」，而这两次看的是同一场局。
 * 档位：今天 `HH:mm` → 昨天 → 2..6 天 `N 天前` → ≥7 天同年 `M/d` → 跨年 `yyyy/M/d`。
 * `days <= 0` 归入「今天」档：设备时钟落后于数据时差值为负，宁可显钟点也不显示「-1 天前」。
 * 「昨天」「N 天前」复用既有通用串（home_preset_yesterday / account_last_sync_days），不新增文案。
 *
 * 🔴 2026-11-01 修：`Clock` 档原先写成 `date.format(dialogClockLabel)`，而 `date` 是 **LocalDate**
 *    （只有日期、没有时间字段），拿 `HH:mm` 去格式化它必抛 `Unsupported field: HourOfDay`，
 *    直接把应用带崩——触发条件只是「该玩家最近一局就在今天」，所以表现为「某些账号下看谁都闪退」
 *    （那个账号的同玩者恰好当天都打过）。钟点必须用带时间的 [ZonedDateTime] 格式化。
 */
@Composable
private fun lastPlayLabel(epochSec: Long): String {
    val today = LocalDate.now(ArcoConstants.ZONE)
    val tier = lastPlayTierOf(epochSec, today)
    // 需要格式化日期的三档走纯函数（可单测）；其余两档取资源串。
    formatLastPlayDate(epochSec, tier)?.let { return it }
    return when (tier) {
        LastPlayTier.Yesterday -> stringResource(Res.string.home_preset_yesterday)
        LastPlayTier.DaysAgo -> stringResource(
            Res.string.account_last_sync_days,
            (today.toEpochDay() - Instant.ofEpochSecond(epochSec).atZone(ArcoConstants.ZONE).toLocalDate().toEpochDay()).toInt(),
        )
        else -> stringResource(Res.string.home_preset_yesterday)
    }
}

/**
 * 「最近战绩」里需要拼日期的三档格式化（纯函数，脱离 Composition 可测）。
 *
 * 🔴 存在的意义就是钉死上面那个崩溃：**带 `HH:mm` 的格式只能喂带时间的对象**，
 *    `LocalDate` 喂进去必抛 `Unsupported field: HourOfDay`。这里把「哪档用哪个对象」定死在一处，
 *    并配 [LastPlayTierTest] 逐档跑一遍，避免同类错误再悄悄回来。
 *
 * @return 该档的日期文本；`Yesterday` / `DaysAgo` 走资源串，返回 null。
 */
internal fun formatLastPlayDate(epochSec: Long, tier: LastPlayTier): String? {
    val zoned = Instant.ofEpochSecond(epochSec).atZone(ArcoConstants.ZONE)
    return when (tier) {
        LastPlayTier.Clock -> zoned.format(dialogClockLabel)
        LastPlayTier.MonthDay -> zoned.toLocalDate().format(dialogMonthDayLabel)
        LastPlayTier.YearMonthDay -> zoned.toLocalDate().format(dialogYearMonthDayLabel)
        LastPlayTier.Yesterday, LastPlayTier.DaysAgo -> null
    }
}

/** 最近战绩的时刻档位（判定与取文案分离：判定是纯函数，可脱离 Composition 测试）。 */
internal enum class LastPlayTier { Clock, Yesterday, DaysAgo, MonthDay, YearMonthDay }

/** @param today 注入「今天」，日界/跨年边界在测试里逐档钉死（见 LastPlayTierTest）。 */
internal fun lastPlayTierOf(epochSec: Long, today: LocalDate): LastPlayTier {
    val date = Instant.ofEpochSecond(epochSec).atZone(ArcoConstants.ZONE).toLocalDate()
    val days = today.toEpochDay() - date.toEpochDay()
    return when {
        days <= 0L -> LastPlayTier.Clock
        days == 1L -> LastPlayTier.Yesterday
        days < 7L -> LastPlayTier.DaysAgo
        date.year == today.year -> LastPlayTier.MonthDay
        else -> LastPlayTier.YearMonthDay
    }
}
