# -*- coding: utf-8 -*-
"""
天梯分模拟（与 Kotlin domain/rank 逐字对齐的参考实现）

用途：把 Supabase 里 arco_matches 的真实数据喂进来，产出「正式回填时会写成什么」，
      供主代理核对 + 交给用户过目。本脚本只做计算、不连库、不写库。

对齐来源（全部已读源码）：
  RankTables.kt      TIER_BASE=[0,400,800,1300,1800,2400,3000]
                     TIER_MAX_STAR=[3,3,4,4,5,5,999]
                     FIRST_TRACKED_SEASON_START_SCORE=1100
  RankLocate.kt      locate(score): tier=最后一个 TIER_BASE[i]<=score; star=(score-base)//100, 上限 MAX_STAR
                     scoreOfRankLowerBound(tier,star)=TIER_BASE[tier]+star*100
  RankInherit.kt     INHERIT_TABLE 33 条; tier==6 短路 -> Rank(2,3)
                     inheritedStartScore = lowerBound(inherit(locate(prev)))
  RankSimulation.kt  DELTA_WIN=80 / DELTA_LOSE=-20 / DELTA_UNFINISHED=-80
                     NEWBIE_PROTECT_SCORE=800, 仅 LOSE 且 currentScore<800 时 delta=0
                     逐局 score += matchDelta(result, score)（禁止计数求和）
  ScoreAfterMatch.kt 同源，赛季按 playStartSec 升序，首季 1100，后续季继承

result_raw 映射（LevelFieldMapping.kt）: 0=FINISHED / 1=WIN / 2=LOSE / 3=UNFINISHED
"""
import json
import sys

TIER_BASE = [0, 400, 800, 1300, 1800, 2400, 3000]
TIER_MAX_STAR = [3, 3, 4, 4, 5, 5, 999]
TIER_NAME = ["初程", "新星", "中坚", "菁英", "宗师", "巨匠", "传奇"]
FIRST_TRACKED_SEASON_START_SCORE = 1100

DELTA_WIN = 80
DELTA_LOSE = -20
DELTA_UNFINISHED = -80
NEWBIE_PROTECT_SCORE = 800

# RankInherit.INHERIT_TABLE 逐条照抄（键 = 继承前，值 = 继承后）
INHERIT_TABLE = {
    (0, 0): (0, 0), (0, 1): (0, 0), (0, 2): (0, 0), (0, 3): (0, 1),
    (1, 0): (0, 2), (1, 1): (0, 2), (1, 2): (0, 3), (1, 3): (0, 3),
    (2, 0): (1, 0), (2, 1): (1, 0), (2, 2): (1, 1), (2, 3): (1, 1), (2, 4): (1, 2),
    (3, 0): (1, 2), (3, 1): (1, 3), (3, 2): (1, 3), (3, 3): (2, 0), (3, 4): (2, 0),
    (4, 0): (2, 0), (4, 1): (2, 0), (4, 2): (2, 1), (4, 3): (2, 1), (4, 4): (2, 1), (4, 5): (2, 1),
    (5, 0): (2, 2), (5, 1): (2, 2), (5, 2): (2, 2), (5, 3): (2, 2), (5, 4): (2, 2), (5, 5): (2, 2),
    (6, 0): (2, 3), (6, 50): (2, 3), (6, 100): (2, 3),
}
assert len(INHERIT_TABLE) == 33, len(INHERIT_TABLE)


def locate(score):
    s = 0 if score < 0 else score
    tier = 0
    for i, base in enumerate(TIER_BASE):
        if base <= s:
            tier = i
        else:
            break
    raw_star = (s - TIER_BASE[tier]) // 100
    return tier, min(raw_star, TIER_MAX_STAR[tier])


def lower_bound(tier, star):
    return TIER_BASE[tier] + star * 100


def inherit(rank):
    tier, star = rank
    if tier == 6:
        return (2, 3)
    if rank not in INHERIT_TABLE:
        raise ValueError("inherit: 表外段位 %r" % (rank,))
    return INHERIT_TABLE[rank]


def inherited_start_score(prev_score):
    return lower_bound(*inherit(locate(prev_score)))


# ---- result_raw -> 语义 ----
RAW_FINISHED, RAW_WIN, RAW_LOSE, RAW_UNFINISHED = 0, 1, 2, 3


def match_delta(result_raw, current_score):
    if result_raw == RAW_WIN:
        return DELTA_WIN
    if result_raw == RAW_LOSE:
        return 0 if current_score < NEWBIE_PROTECT_SCORE else DELTA_LOSE
    if result_raw == RAW_UNFINISHED:
        return DELTA_UNFINISHED
    return 0  # FINISHED / 未知


def simulate_seasons(seasons, matches_by_uid):
    """seasons: [(season_key, play_start, play_end)]，matches_by_uid: {uid: [(play_at, result_raw)]}
    返回 {uid: [ {season_key,start,delta,end,matches,last_play} ... ]}，按赛季升序。

    🔴 2026-10-18 裁决后的口径（与 RankSimulation.kt 同步）：
       零对局赛季 **既不产出行、也不推进继承链**。
       旧口径「每季无条件产一行」会让新用户起点从 1100 被 inherit 拉到 500。
    """
    ordered_seasons = sorted(seasons, key=lambda s: (s[1] is None, s[1] if s[1] is not None else 0))
    out = {}
    for uid, matches in matches_by_uid.items():
        ordered_matches = sorted(matches, key=lambda m: m[0])
        rows = []
        prev_end = None
        for key, start, end in ordered_seasons:
            if start is None or end is None:
                continue
            season_matches = [(pa, r) for pa, r in ordered_matches if start <= pa <= end]
            if not season_matches:
                continue  # 🔴 零对局：整季跳过
            start_score = FIRST_TRACKED_SEASON_START_SCORE if prev_end is None else inherited_start_score(prev_end)
            score = start_score
            last_play = None
            for pa, r in season_matches:
                score += match_delta(r, score)
                last_play = pa
            rows.append({
                "season_key": key,
                "start": start_score,
                "delta": score - start_score,
                "end": score,
                "matches": len(season_matches),
                "last_play": last_play,
            })
            prev_end = score
        out[uid] = rows
    return out


def fmt_rank(score):
    t, s = locate(score)
    return "%s%d星" % (TIER_NAME[t], s)


def main():
    payload = json.load(open(sys.argv[1], encoding="utf-8"))
    seasons = [(s["season_key"], s["play_start"], s["play_end"]) for s in payload["seasons"]]
    by_uid = {}
    for m in payload["matches"]:
        by_uid.setdefault(m["game_uid"], []).append((m["play_at"], m["result_raw"]))

    res = simulate_seasons(seasons, by_uid)

    # 只输出有对局的 (uid, season) 行
    rows = []
    for uid, srows in res.items():
        for r in srows:
            if r["matches"] > 0:
                rows.append((uid, r))

    rows.sort(key=lambda x: (x[1]["season_key"], -x[1]["end"]))

    print("%-12s %-14s %6s %6s %7s %7s %7s  %-12s %s" % (
        "game_uid", "season", "n", "start", "delta", "end", "rank", "updated_at", "评"))
    for uid, r in rows:
        import datetime
        upd = datetime.datetime.utcfromtimestamp(r["last_play"]).strftime("%Y-%m-%d %H:%M") if r["last_play"] else "-"
        note = "" if r["start"] == 1100 else ("继承初分%d(上季末%d)" % (r["start"], r["start"]))
        print("%-12s %-14s %6d %6d %+7d %7d %7s  %-12s %s" % (
            uid, r["season_key"], r["matches"], r["start"], r["delta"], r["end"], fmt_rank(r["end"]), upd, note))

    print("\n合计 %d 行（uid x 有对局的赛季）" % len(rows))
    print("distinct uid 总数 =", len(by_uid))

    # 单调性自检：同 uid 相邻赛季，后季初分应 <= 1100
    bad = []
    for uid, srows in res.items():
        for i in range(1, len(srows)):
            if srows[i]["matches"] > 0 and srows[i]["start"] > 1100:
                bad.append((uid, srows[i]["season_key"], srows[i]["start"]))
    print("继承上限违例 =", bad if bad else "0（全部 <= 1100，符合中坚3星上限）")


if __name__ == "__main__":
    main()
