# -*- coding: utf-8 -*-
"""
天梯分模拟（与 Kotlin domain/rank 逐字对齐的参考实现）

用途：把 Supabase 里 arco_matches 的真实数据喂进来，产出「正式回填时会写成什么」，
      供主代理核对 + 交给用户过目。本脚本只做计算、不连库、不写库。

对齐来源（全部已读源码）：
  RankTables.kt      TIER_BASE=[0,400,800,1300,1800,2400,3000]
                     TIER_MAX_STAR=[3,3,4,4,5,5,999]
                     FIRST_TRACKED_SEASON_START_SCORE=0（2026-10-18 裁决，旧值 1100 已作废）
  RankLocate.kt      locate(score): tier=最后一个 TIER_BASE[i]<=score; star=(score-base)//100, 上限 MAX_STAR
                     scoreOfRankLowerBound(tier,star)=TIER_BASE[tier]+star*100
  RankInherit.kt     INHERIT_TABLE 33 条; tier==6 短路 -> Rank(2,3)
                     inheritedStartScore = lowerBound(inherit(locate(prev)))
  RankSimulation.kt  DELTA_WIN=80 / DELTA_LOSE=-20 / DELTA_UNFINISHED=-80
                     NEWBIE_PROTECT_SCORE=800, 仅 LOSE 且 currentScore<800 时 delta=0
                     逐局 score += matchDelta(result, score)（禁止计数求和）
  ScoreAfterMatch.kt 同源，赛季按 playStartSec 升序，首季 0（初程 0 星），后续季继承

result_raw 映射（LevelFieldMapping.kt）: 0=FINISHED / 1=WIN / 2=LOSE / 3=UNFINISHED
"""
import json
import sys

TIER_BASE = [0, 400, 800, 1300, 1800, 2400, 3000]
TIER_MAX_STAR = [3, 3, 4, 4, 5, 5, 999]
TIER_NAME = ["初程", "新星", "中坚", "菁英", "宗师", "巨匠", "传奇"]
FIRST_TRACKED_SEASON_START_SCORE = 0   # 2026-10-18 裁决：初程 0 星 = 0 分（原 1100 已作废）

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
    """seasons: [(season_key, play_start, play_end, whole_start, whole_end)]
       matches_by_uid: {uid: [(play_at, result_raw)]}
    返回 {uid: [ {season_key,start,delta,end,matches,last_play} ... ]}，按赛季升序。

    🔴 2026-10-18 裁决后的口径（与 RankSimulation.kt 同步）：
       ① 对局归属按 **whole 区间**（准备期起 ~ 展示期止）判定，不是游玩期。
          赛季无缝衔接（7.0.wholeEnd == 7.1.wholeStart），按游玩期取数会把
          展示期/准备期的对局丢进「无主区间」（线上实测 456 局丢 60 局）。
       ② 零对局赛季 **既不产出行、也不推进继承链**。
    """
    # 排序键用 whole（退化到 play）
    def w0(s):
        return s[3] if s[3] is not None else s[1]

    ordered_seasons = sorted(seasons, key=lambda s: (w0(s) is None, w0(s) or 0))
    out = {}
    for uid, matches in matches_by_uid.items():
        ordered_matches = sorted(matches, key=lambda m: m[0])
        rows = []
        prev_end = None
        for key, pstart, pend, wstart, wend in ordered_seasons:
            start = wstart if wstart is not None else pstart
            end = wend if wend is not None else pend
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
    seasons = [(s["season_key"], s["play_start"], s["play_end"],
                s.get("whole_start"), s.get("whole_end")) for s in payload["seasons"]]
    by_uid = {}
    for m in payload["matches"]:
        by_uid.setdefault(m["game_uid"], []).append((m["play_at"], m["result_raw"]))

    res = simulate_seasons(seasons, by_uid)

    # 只输出有对局的 (uid, season) 行（simulate 已保证零对局赛季不出行，这里再兜一层）
    rows = []
    for uid, srows in res.items():
        for r in srows:
            if r["matches"] > 0:
                rows.append((uid, r))

    rows.sort(key=lambda x: (x[1]["season_key"], -x[1]["end"]))

    import datetime

    def upd_of(r):
        return (datetime.datetime.utcfromtimestamp(r["last_play"]).strftime("%Y-%m-%d %H:%M")
                if r["last_play"] else "-")

    def w0(s):
        return s[3] if s[3] is not None else s[1]

    season_keys = [k for k, *_ in sorted(seasons, key=lambda s: (w0(s) is None, w0(s) or 0))]

    print("=" * 110)
    print("天梯回填预演（口径：首季 = 初程 0 星 = 0 分，对局按 whole 区间归属，零对局赛季不出行）")
    print("=" * 110)

    total = 0
    for sk in season_keys:
        sub = [(u, r) for u, r in rows if r["season_key"] == sk]
        sub.sort(key=lambda x: -x[1]["end"])
        print("\n" + "-" * 110)
        print("【%s】%d 行" % (sk, len(sub)))
        print("-" * 110)
        print("%-4s %-11s %5s %7s %8s %8s %-11s %-16s %s" % (
            "No", "game_uid", "n", "start", "delta", "end", "rank", "updated_at", "起点"))
        for i, (uid, r) in enumerate(sub, 1):
            origin = ("锚点 0（本季为最早参与赛季）" if r["start"] == FIRST_TRACKED_SEASON_START_SCORE
                      else "继承 %d" % r["start"])
            print("%-4d %-11s %5d %7d %+8d %8d %-11s %-16s %s" % (
                i, uid, r["matches"], r["start"], r["delta"], r["end"],
                fmt_rank(r["end"]), upd_of(r), origin))
        total += len(sub)

    print("\n" + "=" * 110)
    print("合计 %d 行 / distinct game_uid = %d / 赛季数 = %d" % (total, len(by_uid), len(season_keys)))

    # ---- 自检 1：继承起点不得超过中坚 3 星（1100）----
    bad = []
    for uid, srows in res.items():
        for r in srows:
            if r["start"] > 1100:
                bad.append((uid, r["season_key"], r["start"]))
    print("自检1 继承上限违例（start>1100）= %s" % (bad if bad else "0 ✅"))

    # ---- 自检 2：零对局赛季不产出行（按 whole 窗口判定）----
    zero_bad = []
    for uid, srows in res.items():
        got = {r["season_key"] for r in srows}
        allm = by_uid.get(uid, [])
        for key, pst, pen, wst, wen in seasons:
            st = wst if wst is not None else pst
            en = wen if wen is not None else pen
            if st is None or en is None:
                continue
            has = any(st <= pa <= en for pa, _ in allm)
            if has != (key in got):
                zero_bad.append((uid, key, has, key in got))
    print("自检2 零对局赛季一致性        = %s" % (zero_bad if zero_bad else "0 ✅"))

    # ---- 自检 2b：无对局被丢弃（每局必须恰好落进一个赛季窗口）----
    orphan = 0
    wins = []
    for key, pst, pen, wst, wen in seasons:
        st = wst if wst is not None else pst
        en = wen if wen is not None else pen
        if st is not None and en is not None:
            wins.append((st, en))
    for uid, ms in by_uid.items():
        for pa, _ in ms:
            if not any(st <= pa <= en for st, en in wins):
                orphan += 1
    print("自检2b 无赛季归属的对局数      = %d %s" % (orphan, "✅" if orphan == 0 else "🔴"))

    # ---- 自检 3：起点分布 ----
    from collections import Counter
    cnt = Counter(r["start"] for _, r in rows)
    print("自检3 起点分布                = %s" % dict(sorted(cnt.items())))

    # ---- 自检 4：逐 uid 的赛季连续性（后季 start 必须等于 inherit(前季 end)）----
    cont_bad = []
    for uid, srows in res.items():
        srows_sorted = sorted(srows, key=lambda r: r["season_key"])
        for i in range(1, len(srows_sorted)):
            expect = inherited_start_score(srows_sorted[i - 1]["end"])
            if srows_sorted[i]["start"] != expect:
                cont_bad.append((uid, srows_sorted[i]["season_key"],
                                 srows_sorted[i]["start"], expect))
    print("自检4 继承链连续性违例        = %s" % (cont_bad if cont_bad else "0 ✅"))


if __name__ == "__main__":
    main()
