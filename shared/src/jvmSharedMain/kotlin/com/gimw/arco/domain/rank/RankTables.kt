package com.gimw.arco.domain.rank

/**
 * 段位身份：tier 0..6 七档 + 星数（数据文档 §3.1 / §3.2）。
 * 🔴 全工程的「分数 → 段位展示」只许由 [locate] 产出本类，禁止各处手写 if-else。
 */
data class Rank(val tier: Int, val star: Int)

/**
 * 官方段位权威常量表（数据文档 §3，逐字实现，不得自创）。
 * 零 Android 依赖，JVM 单测可直接使用。
 */
object RankTables {

    /** 各档分数起点（§3.1 / §3.2）。 */
    val TIER_BASE: List<Int> = listOf(0, 400, 800, 1300, 1800, 2400, 3000)

    /** 各档中文名（§3.1）。 */
    val TIER_NAME: List<String> = listOf("初程", "新星", "中坚", "菁英", "宗师", "巨匠", "传奇")

    /** 各档最大星数（§3.1 / §3.2）；传奇按 100 分一星细分至 999。 */
    val TIER_MAX_STAR: List<Int> = listOf(3, 3, 4, 4, 5, 5, 999)

    /** 英文档别 key：供资源命名对齐（徽章文件等），UI 任务使用。 */
    val TIER_KEY_EN: List<String> =
        listOf("rookie", "nova", "backbone", "elite", "grandmaster", "master", "legend")

    /**
     * 最早被追踪赛季的赛季初分（§6.2 约定）= 继承上限「中坚 3 星」区间下界。
     * 官方无明文；若后续发现偏差，改这一个常量即可调整初值。
     */
    const val FIRST_TRACKED_SEASON_START_SCORE: Int = 1100
}
