package com.gimw.arco.data.season

import com.gimw.arco.domain.ArcoConstants
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * 赛季公告正文（HTML）→ 三段赛程的**纯解析**（派单 §三 / 规格 §7.3 A5–A6）。
 *
 * 🔴 零 Android 依赖，全部纯函数，可 JVM 单测；时区只取 [ArcoConstants.ZONE]（PITFALLS B5）。
 * 本层**只归类、不填补**：开放式端点在这里是 [ScheduleEndpoint.OpenStart] / [ScheduleEndpoint.OpenEnd]
 * 两个标记，具体 epoch 由 capture 层用版本公告的 start/end 填（A6）。
 */
object SeasonHtmlParser {

    /** 赛程块起止标记（规格 §7.3 A5c）。 */
    private const val TIME_MARKER = "〓赛季时间〓"
    private const val MARKER_CHAR = '〓'

    /** `<t ...>inner</t>` 是被转义进正文的高亮锚点，inner 要留下（A5a）。 */
    private val T_TAG = Regex("<t\\b[^>]*>(.*?)</t>", RegexOption.DOT_MATCHES_ALL)

    /** 其余所有标签（`<p>` / `<span>` 等）一律剥掉。 */
    private val ANY_TAG = Regex("<[^>]+>")

    /** 逐段匹配：`赛季(准备|游玩|展示)期：A ~ B`。 */
    private val SEGMENT = Regex(
        "赛季(准备|游玩|展示)期：\\s*(.+?)\\s*~\\s*(.+?)(?=\\s*赛季(?:准备|游玩|展示)期：|\\r?\\n|$)"
    )

    private val KIND_BY_LABEL = mapOf("准备" to Kind.PREP, "游玩" to Kind.PLAY, "展示" to Kind.SHOW)

    /** 墙上时间：年/月/日 与 年-月-日 都吃，秒可选（正文与公告字段共用一份实现）。 */
    private val WALL_CLOCK = Regex("""(\d{4})\D(\d{1,2})\D(\d{1,2})[ T](\d{1,2}):(\d{2})(?::(\d{2}))?""")


    /** 开放式端点的官方措辞（规格 §7.3 A6）。 */
    private const val OPEN_START_TEXT = "版本更新后"
    private const val OPEN_END_TEXT = "版本结束"

    enum class Kind { PREP, PLAY, SHOW }

    /**
     * 一个端点的归类结果。
     * - [Absolute]：公告里写死的墙上时间，已按 [ArcoConstants.ZONE] 折成 epoch 秒。
     * - [OpenStart]：形如「7.1版本更新后」⇒ 起点跟随版本更新，用版本公告 `start_time` 填。
     * - [OpenEnd]：形如「7.1版本结束」⇒ 终点跟随版本结束，用版本公告 `end_time` 填。
     */
    sealed interface ScheduleEndpoint {
        data class Absolute(val epochSec: Long) : ScheduleEndpoint
        data object OpenStart : ScheduleEndpoint
        data object OpenEnd : ScheduleEndpoint
    }

    data class Segment(val start: ScheduleEndpoint?, val end: ScheduleEndpoint?)

    /**
     * 三段赛程。缺段（公告里没写某一段）用 null；段内端点无法解析用 null（填补后仍缺也存 null，A6）。
     */
    data class ParsedSchedule(
        val prep: Segment?,
        val play: Segment?,
        val show: Segment?,
    ) {
        fun segment(kind: Kind): Segment? = when (kind) {
            Kind.PREP -> prep
            Kind.PLAY -> play
            Kind.SHOW -> show
        }

        /** 三段全缺 ⇒ 公告结构不认识，交给上层按失败处理。 */
        val isEmpty: Boolean get() = prep == null && play == null && show == null
    }

    /**
     * 公告正文 → 三段赛程。
     *
     * @param content 官方 `getAnnContent` 返回的 `content`（HTML）。
     * @return 解析不到赛程块或三段全缺时返回 null（🔴 不返回「空但成功」）。
     */
    fun parse(content: String): ParsedSchedule? {
        val block = extractSeasonTimeBlock(toPlainText(content)) ?: return null
        val segments = SEGMENT.findAll(block).associateBy(
            { KIND_BY_LABEL.getValue(it.groupValues[1]) },
            { Segment(classifyEndpoint(it.groupValues[2]), classifyEndpoint(it.groupValues[3])) },
        )
        if (segments.isEmpty()) return null
        return ParsedSchedule(segments[Kind.PREP], segments[Kind.PLAY], segments[Kind.SHOW])
    }

    /** A5a + A5b：实体解码 → `<t>` 保留 inner → 剥其余标签。 */
    fun toPlainText(content: String): String {
        val decoded = decodeEntities(content)
        val unwrapped = T_TAG.replace(decoded) { it.groupValues[1] }
        return ANY_TAG.replace(unwrapped, "")
    }

    /**
     * HTML 实体解码。🔴 `&amp;` 必须**最后**替换：先换会把 `&amp;lt;` 二次解码成 `<`，
     * 把正文里的字面量当成标签（本接口正文里确实同时存在两类写法）。
     */
    fun decodeEntities(text: String): String =
        text.replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")

    /** A5c：截「〓赛季时间〓」到下一个「〓」之间；没有闭合标记时取到正文末尾。 */
    fun extractSeasonTimeBlock(
        text: String,
        marker: String = TIME_MARKER,
    ): String? {
        val from = text.indexOf(marker)
        if (from < 0) return null
        val start = from + marker.length
        val next = text.indexOf(MARKER_CHAR, start)
        return if (next < 0) text.substring(start) else text.substring(start, next)
    }

    /** A6：端点归类（只标 Open，不填值）；空或解析不出 → null。 */
    fun classifyEndpoint(raw: String, zone: ZoneId = ArcoConstants.ZONE): ScheduleEndpoint? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.contains(OPEN_START_TEXT)) return ScheduleEndpoint.OpenStart
        if (trimmed.contains(OPEN_END_TEXT)) return ScheduleEndpoint.OpenEnd
        val epochSec = parseWallClock(trimmed, zone) ?: return null
        return ScheduleEndpoint.Absolute(epochSec)

    }

    /**
     * 墙上时间串 -> epoch 秒；空串或凑不出时间 -> null。
     *
     * 分隔符走 `\D`：赛程正文里是「年/月/日」，公告 JSON 的 start_time/end_time 里是「年-月-日」，
     * 两者是同一种东西 => 只留这一份实现，capture 层不再另写一套（换算口径一漂移就过不了 §11.2）。
     */
    fun parseWallClock(text: String?, zone: ZoneId = ArcoConstants.ZONE): Long? {
        val matched = WALL_CLOCK.find(text?.trim().orEmpty()) ?: return null
        val parts = matched.groupValues
        val year = parts[1].toIntOrNull() ?: return null
        val month = parts[2].toIntOrNull() ?: return null
        val day = parts[3].toIntOrNull() ?: return null
        val hour = parts[4].toIntOrNull() ?: return null
        val minute = parts[5].toIntOrNull() ?: return null
        val second = parts[6].toIntOrNull() ?: 0
        return runCatching {
            LocalDateTime.of(year, month, day, hour, minute, second).atZone(zone).toEpochSecond()
        }.getOrNull()
    }
}
