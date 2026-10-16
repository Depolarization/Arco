package com.gimw.arco.domain.rank

/**
 * 赛季重置继承（数据文档 §3.3，官方规则，逐字实现）。
 *
 * 🔴 继承上限 = 中坚 3 星（1100–1199）：无论上赛季多高，新赛季最高只落到「中坚 3 星」；
 *    继承后取分数区间**下界**（= 1100）是**约定**（§3.3 / §6.2，非官方明文），
 *    与「从最高的重置后分数开始」的口径自洽。
 *
 * 本表共 **33 条**穷举：官方 28 行中「巨匠 0–5 星」展开为 6 条（−1+6 ⇒ 33）；
 * 传奇三行为区间压缩行（0–49 / 50–99 / 100–999，三行同果 Rank(2,3)），
 * 以各区间起点 Rank(6,0)/Rank(6,50)/Rank(6,100) 作为代表键；
 * [inherit] 对任意传奇星数（tier=6）统一返回 Rank(2,3)，故三条压缩行对任意星都成立。
 */
object RankInherit {

    /** 33 条穷举继承常量表（键 = 继承前，值 = 继承后）。 */
    val INHERIT_TABLE: Map<Rank, Rank> = linkedMapOf(
        // ── 初程（4 条）──
        Rank(0, 0) to Rank(0, 0),
        Rank(0, 1) to Rank(0, 0),
        Rank(0, 2) to Rank(0, 0),
        Rank(0, 3) to Rank(0, 1),
        // ── 新星（4 条）──
        Rank(1, 0) to Rank(0, 2),
        Rank(1, 1) to Rank(0, 2),
        Rank(1, 2) to Rank(0, 3),
        Rank(1, 3) to Rank(0, 3),
        // ── 中坚（5 条）──
        Rank(2, 0) to Rank(1, 0),
        Rank(2, 1) to Rank(1, 0),
        Rank(2, 2) to Rank(1, 1),
        Rank(2, 3) to Rank(1, 1),
        Rank(2, 4) to Rank(1, 2),
        // ── 菁英（5 条；注意官方列序：0→新星2，1→新星3，2→新星3，3/4→中坚0）──
        Rank(3, 0) to Rank(1, 2),
        Rank(3, 1) to Rank(1, 3),
        Rank(3, 2) to Rank(1, 3),
        Rank(3, 3) to Rank(2, 0),
        Rank(3, 4) to Rank(2, 0),
        // ── 宗师（6 条）──
        Rank(4, 0) to Rank(2, 0),
        Rank(4, 1) to Rank(2, 0),
        Rank(4, 2) to Rank(2, 1),
        Rank(4, 3) to Rank(2, 1),
        Rank(4, 4) to Rank(2, 1),
        Rank(4, 5) to Rank(2, 1),
        // ── 巨匠 0–5 星（官方 1 行压缩，此处展开为 6 条；→ 中坚 2 星）──
        Rank(5, 0) to Rank(2, 2),
        Rank(5, 1) to Rank(2, 2),
        Rank(5, 2) to Rank(2, 2),
        Rank(5, 3) to Rank(2, 2),
        Rank(5, 4) to Rank(2, 2),
        Rank(5, 5) to Rank(2, 2),
        // ── 传奇（3 条区间压缩行，代表键；任意星均 → 中坚 3 星）──
        Rank(6, 0) to Rank(2, 3),    // 传奇 0–49 星
        Rank(6, 50) to Rank(2, 3),   // 传奇 50–99 星
        Rank(6, 100) to Rank(2, 3),  // 传奇 100–999 星
    )

    init {
        require(INHERIT_TABLE.size == 33) { "继承表必须为 33 条，实际 ${INHERIT_TABLE.size}" }
    }
}

/**
 * 查继承表：[previous] 为上赛季最终段位（由 [locate] 产出），返回新赛季初始段位。
 * 传奇任意星 → Rank(2,3)；其余按 33 条穷举表查表。
 */
fun inherit(previous: Rank): Rank {
    if (previous.tier == 6) return Rank(2, 3)
    return RankInherit.INHERIT_TABLE[previous]
        ?: error("inherit: 表外段位 $previous（入参必须由 locate() 产出）")
}

/**
 * 继承后的赛季初分（§3.3 约定）：继承段位取区间下界。
 * 如传奇任意星 → 中坚 3 星 → 1100；巨匠 → 中坚 2 星 → 1000。
 */
fun inheritedStartScore(previous: Rank): Long {
    val inherited = inherit(previous)
    return scoreOfRankLowerBound(inherited.tier, inherited.star)
}
