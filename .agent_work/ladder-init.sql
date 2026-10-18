-- ============================================================================
-- Arco · 端外天梯 **手动初始化**（ladder-init）：把 arco_matches 全量算成段位分写入 arco_ladder_scores
-- ----------------------------------------------------------------------------
-- 环境   ：Supabase 项目 auvlvmmvelfdovwbhlvv（PG）
-- 前置   ：① .agent_work/ladder.sql（v1）已上线（表已建）
--          ② .agent_work/ladder-v2.sql 已上线（visible 已是 smallint 01 状态码）
--          🔴 本文件**假定** arco_ladder_scores.visible 已是 smallint（v2 之后）；
--            若尚未应用 v2，本文件 §3 的 visible=1 / 写入会按 boolean 解释 ⇒ 结果等价但类型不同，
--            请先应用 v2 再跑本文件。
--
-- 用途   ：当前线上 arco_ladder_scores = **0 行**，而 arco_matches 已有 26 玩家共 5190 局，
--          全量可算 ⇒ 本文件做一次性/可重复的「手动初始化」回填。
--
-- 🔴 执行纪律
--   · 本文件由 L4-SQL 子代理编写，**未经任何线上执行**。
--   · §2 是**纯只读预演段**（一条 SELECT，不写任何东西）：**必须先跑它**，把结果贴给主代理过目。
--   · §3 是写入段（DO 块 + 末尾 ROLLBACK）：试跑法 = 整段单事务执行到底 ⇒ 净零。
--   · 正式回填：① 先在**独立事务**跑 §3.0（建临时备份表并提交）；② 再单事务跑 §3.1–§3.2 **COMMIT**；
--     ③ 失败回滚见 §4（用 §3.0 的备份表还原）。
--
-- 幂等   ：INSERT ... ON CONFLICT (game_uid, season_key) DO UPDATE SET score / updated_at
--         🔴 **不动 visible**：绝不把用户手动下榜（visible=0）的行覆盖回 1。
--         重复执行不新增行、不重复加分。
--
-- 与 ladder-v2.sql 的关系
--   · updated_at 口径**完全复用** ladder-v2 §2.1：= 该玩家 max(arco_matches.play_at)
--     （「最后一局对局的游玩时间」，用户 2026-10-18 19:12 定稿；无对局才回退 now()）。
--   · 🔴 本脚本是**一次性运维脚本**：只执行一次，跑完归档。
--     **不写入任何生产代码、不进 App 交付物、不进 shared/src**——回填依赖 arco_matches
--     全表（服务端视角，App 只能看到自己账号的本地 Room 数据，算不出别人的分）。
--
-- ============================================================================


-- ============================================================================
-- §1 算分口径（与客户端 domain/rank 逐条对齐；改任何一条都必须同步改 Kotlin）
--
-- 【Kotlin 源】
--   shared/src/jvmSharedMain/kotlin/com/gimw/arco/domain/rank/RankSimulation.kt  （simulate / matchDelta）
--   shared/src/jvmSharedMain/kotlin/com/gimw/arco/domain/rank/RankInherit.kt     （inherit / inheritedStartScore）
--   shared/src/jvmSharedMain/kotlin/com/gimw/arco/domain/rank/RankLocate.kt      （locate / scoreOfRankLowerBound）
--   shared/src/jvmSharedMain/kotlin/com/gimw/arco/domain/rank/RankTables.kt      （TIER_BASE / TIER_MAX_STAR /
--                                                                                FIRST_TRACKED_SEASON_START_SCORE）
--
-- 【口径 1】赛季排序 = play_start **升序，NULL 排最前**（RankSimulation.kt L67 compareBy(nullsFirst())）
--   本文件：ORDER BY play_start ASC NULLS FIRST, season_key ASC
--   🔴 season_key 是**并列时的稳定 tiebreak**（Kotlin 的 sortedWith 是稳定排序、依赖入参顺序，
--      SQL 无稳定序 ⇒ 必须给确定性 tiebreak。当前两个赛季 play_start 不相同，tiebreak 不生效。）
--
-- 【口径 2】最早赛季 startScore = FIRST_TRACKED_SEASON_START_SCORE = **0（初程 0 星）**
--   🔴 2026-10-18 用户裁决改为 0，**旧值 1100 已作废**：本应用上线时 7.0 已过大半、
--      官方逐局只留 ~30 天，旧约定「所有人首个赛季统一按中坚 3 星（1100）」会让
--      一场未打的人凭空占榜；改为分赛季榜单后该约定不成立。
--      核实：RankTables.kt `const val FIRST_TRACKED_SEASON_START_SCORE: Int = 0`。
--   🔴 配套：**零对局赛季整季跳过**（不产出行、不推进继承链）——SQL 侧表现在
--      「该 uid 在该赛季窗口内一局都没有」时直接不进 ev，等价跳过。
--
-- 【口径 3】后续赛季 startScore = inheritedStartScore(locate(上赛季 endScore))
--   = locate: score<0 钳 0 → tier = 最后一个 TIER_BASE[i] <= score
--            → star = min((score - TIER_BASE[tier]) / 100 整除, TIER_MAX_STAR[tier])
--   = inherit: 33 条穷举表；tier=6（传奇）任意星 → Rank(2,3)
--   = 取分: scoreOfRankLowerBound(t2, s2) = TIER_BASE[t2] + s2 * 100
--
-- 【口径 4】逐局模拟（🔴 **禁止计数求和**：新手保护依赖「当前分」，与局序强相关）
--   只计入 play_start IS NOT NULL AND play_end IS NOT NULL 且
--         play_start <= play_at <= play_end（**闭区间**）的局，按 play_at **升序**。
--
-- 【口径 5】单局分值 matchDelta(result, currentScore) —— 四条分支逐条对应：
--   ┌──────────────────────┬─────────────────────────┬───────────────────────────────┐
--   │ Kotlin (RankSimulation L47-52)                  │ 本文件 SQL                    │ 备注                       │
--   ├──────────────────────┼─────────────────────────┼───────────────────────────────┤
--   │ MatchResults.WIN ("WIN")  → +80               │ result_raw = 1 → +80          │ DELTA_WIN = 80L            │
--   │ MatchResults.LOSE ("LOSE")→ current<800 ? 0 : -20│ result_raw = 2 → score<800 ? 0 : -20│ DELTA_LOSE=-20L, NEWBIE_PROTECT_SCORE=800L │
--   │ MatchResults.UNFINISHED   → -80               │ result_raw = 3 → -80          │ 🔴 新手保护**不**豁免       │
--   │ else（FINISHED/null/未知）→ 0                 │ result_raw NOT IN (1,2,3) → 0 │ 含 result_raw = 0 / NULL   │
--   └──────────────────────┴─────────────────────────┴───────────────────────────────┘
--
-- 【关于 result 取值】🔴 本脚本用 **result_raw**（整数），不用 result 文本列，理由：
--   · 2026-10-18 只读实测（PostgREST select=result → 400 "column arco_matches.result does not exist"）：
--     **线上 arco_matches 没有 result 文本列**（实际列 = cloud_uid, game_uid, play_at, kill, death,
--     assist, result_raw, schema_version, arco_added_at；也没有 level_id / raw_kv / synced_at）。
--   · 云侧只上传 result_raw（CloudBaseGateway.kt L364 `put("result_raw", m.resultRaw ?: 0)`），
--     文本 result 是**客户端本地**由 LevelFieldMapping.mapResult 按关卡映射算出来的。
--   · 映射权威：LevelFieldMapping.kt L23-29（唯一关卡映射 levelId=7027512957, schemaVersion=2）
--         0 → "FINISHED"，1 → "WIN"，2 → "LOSE"，3 → "UNFINISHED"，null → "FINISHED"
--     与派单给的 0=FINISHED/1=WIN/2=LOSE/3=UNFINISHED 一致。
--   · 线上实测 result_raw 分布（5190 行）：1→2243、2→1961、0→951、3→35（无 NULL、无越界值）。
--   · ⚠️ 该映射是**按关卡**的（recordResultMap 挂在 LevelFieldMapping 上），而云侧 arco_matches
--     没有 level_id 列 ⇒ 无法按关卡分派。实测样本 schema_version 全为 2，且 LEVEL_FIELD_MAPPINGS
--     只有一份（levelId 7027512957 / schemaVersion 2）⇒ 当前无歧义。
--     【待主代理核实】若将来新增第二个关卡映射，必须给 arco_matches 补 level_id 并按关卡分派映射。
-- ============================================================================


-- ============================================================================
-- §2 只读预演段（**纯 SELECT，零写入**，可单独执行）
--   用递归 CTE 逐局游走出每个 game_uid × season_key 的 start / delta / end。
--   🔴 与 §3.1 的 plpgsql 循环是**两套独立实现**，§3.2 会把两者逐行比对（不一致即 RAISE ⇒ 回滚）。
--   🔴 updated_at 预演列 = 该玩家 max(arco_matches.play_at)（「最后一局对局的游玩时间」），
--      与 §3.1 的写入口径**完全一致**（同一表达式，非近似）。无对局的玩家显示 NULL。
-- ============================================================================
WITH RECURSIVE
-- 赛季序 + 归属窗口：🔴 用 **whole**（准备期起 ~ 展示期止），不是游玩期。
--   赛季无缝衔接：7.0.whole_end == 7.1.whole_start == 1790118000，gap = 0 秒。
--   按游玩期取数会把「展示期 + 下一季准备期」的对局丢进无主区间
--   （线上实测 456 局里丢 60 局，涉及 7 人，183375975 因此被误判成「7.0 没玩」）。
--   whole 缺失时退化到 play（老数据仍可算）。
se AS (
  SELECT s.season_key, s.play_start, s.play_end,
         coalesce(s.whole_start, s.play_start) AS w_start,
         coalesce(s.whole_end,   s.play_end)   AS w_end,
         row_number() OVER (ORDER BY coalesce(s.whole_start, s.play_start) ASC NULLS FIRST,
                                     s.season_key ASC)::int AS rn
    FROM public.arco_seasons s
),
uids AS (
  SELECT DISTINCT m.game_uid FROM public.arco_matches m
),
-- 逐局事件流：每个 (uid, season) 先有 1 行 k=0 的「赛季起始边界行」，
-- 再跟窗口内按 play_at 升序的 k=1..n 对局行。
-- 🔴 赛季 whole 区间互不重叠且首尾相接 ⇒ 一个 play_at 只会落进一个赛季，
--    且云侧 PK 为 (game_uid, play_at) ⇒ play_at 在同一玩家内唯一 ⇒ 排序无歧义。
-- 🔴 **k=0 只为「窗口内真有对局的 (uid, season)」生成**（2026-10-18 裁决，对齐
--    RankSimulation.kt 的「零对局赛季整季跳过」）：
--    旧写法 `uids CROSS JOIN se` 会给每个 uid × 每个赛季都塞一行 k=0，
--    ⇒ 上赛季一场没打的玩家也会产出一行「start=end=0」的榜记录、并继续推进继承链。
--    现在加 `EXISTS(窗口内有对局)` 过滤：零对局赛季根本不进 ev，
--    于是既不出行、也不参与继承（下一赛季走锚点 0 而不是继承 0）。
ev AS (
  -- k=0：仅当该 (uid, season) 窗口内至少有一局时才有边界行（零对局赛季跳过）
  SELECT u.game_uid, se.rn, se.season_key, 0::int AS k, NULL::int AS result_raw,
         NULL::bigint AS play_at
    FROM uids u
    CROSS JOIN se
   WHERE se.w_start IS NOT NULL
     AND se.w_end   IS NOT NULL
     AND EXISTS (
       SELECT 1 FROM public.arco_matches m
        WHERE m.game_uid  = u.game_uid
          AND m.play_at  >= se.w_start
          AND m.play_at  <= se.w_end
     )
  UNION ALL
  SELECT m.game_uid, se.rn, se.season_key,
         row_number() OVER (PARTITION BY m.game_uid, se.rn ORDER BY m.play_at ASC)::int,
         m.result_raw,
         m.play_at
    FROM public.arco_matches m
    JOIN se ON se.w_start IS NOT NULL
           AND se.w_end   IS NOT NULL
           AND m.play_at >= se.w_start
           AND m.play_at <= se.w_end
),
-- 🔴 每个 uid 的**首个参与赛季**编号（不一定是全表 rn=1）。
--   踩过：锚点写成 `e.rn = 1` 时，7.0 零局、7.1 才有局的账号（线上 11 人）
--   在 ev 里没有 rn=1 的 k=0 行 ⇒ walk 无锚点 ⇒ 递归 CTE 一行不产出，
--   而 §3.1 plpgsql 会为它们的 7.1 产出「初程 0 星」行 ⇒ §3.2 校验必然全量不一致。
first_rn AS (
  SELECT game_uid, min(rn) AS rn FROM ev WHERE k = 0 GROUP BY game_uid
),
-- 官方段位权威表（RankTables.kt L16 / L22，逐字）
tier_base (t, b) AS (VALUES (0,0),(1,400),(2,800),(3,1300),(4,1800),(5,2400),(6,3000)),
tier_max  (t, m) AS (VALUES (0,3),(1,3),(2,4),(3,4),(4,5),(5,5),(6,999)),
-- 继承表（RankInherit.kt L18-59）
--   前 30 条 = tier 0..5 的逐星穷举（与 Kotlin 逐条 1:1）；
--   第 31 条 = tier 6 传奇任意星 → Rank(2,3)（Kotlin 里是 3 条压缩行 0/50/100，
--   因 inherit() 对 tier==6 直接短路返回 (2,3)，故合并成一条区间行，语义完全等价）。
inh (t, s_min, s_max, t2, s2) AS (VALUES
  (0,0,0,0,0),(0,1,1,0,0),(0,2,2,0,0),(0,3,3,0,1),
  (1,0,0,0,2),(1,1,1,0,2),(1,2,2,0,3),(1,3,3,0,3),
  (2,0,0,1,0),(2,1,1,1,0),(2,2,2,1,1),(2,3,3,1,1),(2,4,4,1,2),
  (3,0,0,1,2),(3,1,1,1,3),(3,2,2,1,3),(3,3,3,2,0),(3,4,4,2,0),
  (4,0,0,2,0),(4,1,1,2,0),(4,2,2,2,1),(4,3,3,2,1),(4,4,4,2,1),(4,5,5,2,1),
  (5,0,0,2,2),(5,1,1,2,2),(5,2,2,2,2),(5,3,3,2,2),(5,4,4,2,2),(5,5,5,2,2),
  (6,0,999999,2,3)
),
-- 游走：score 逐局推进（口径 4/5）；跨赛季时按 口径 3 重置 start
walk (game_uid, rn, season_key, k, start_score, score) AS (
  -- 🔴 锚点 = **该 uid 自己的首个参与赛季**（first_rn，不一定是全表 rn=1）。
  --    踩过：写成 `e.rn = 1` 时，7.0 零局、7.1 才有局的账号（线上 11 人）
  --    在 ev 里根本没有 rn=1 的 k=0 行 ⇒ walk 无锚点 ⇒ 递归 CTE 一行都不产出，
  --    而 §3.1 的 plpgsql 会为它们的 7.1 产出「初程 0 星」行 ⇒ §3.2 校验必然全量不一致。
  SELECT e.game_uid, e.rn, e.season_key, e.k, 0::bigint, 0::bigint
    FROM ev e
    JOIN first_rn f ON f.game_uid = e.game_uid AND f.rn = e.rn
   WHERE e.k = 0
  UNION ALL
  -- 🔴 **只能有这一个递归分支**（PG 把多个 UNION ALL 左结合，三分支会被解析成
  --    「非递归项 = A UNION ALL B」，而 B 含 walk 引用 ⇒ 报
  --    42P19 recursive reference to query "walk" must not appear within its non-recursive term）。
  --    因此把「本赛季下一局」与「进入下一季起始行」合并成一个分支，用 e.k 区分：
  --      e.k > 0 ⇒ 单局推进（matchDelta 四分支，口径 5）
  --      e.k = 0 ⇒ 跨季起始行（inheritedStartScore(locate(上季末分))，口径 3）
  SELECT e.game_uid, e.rn, e.season_key, e.k,
         CASE WHEN e.k = 0 THEN ix.ns ELSE w.start_score END,
         CASE WHEN e.k = 0 THEN ix.ns
              ELSE w.score + CASE WHEN e.result_raw = 1 THEN 80
                                  WHEN e.result_raw = 2 THEN CASE WHEN w.score < 800 THEN 0
                                                                  ELSE -20 END
                                  WHEN e.result_raw = 3 THEN -80
                                  ELSE 0
                             END
         END
    FROM walk w
    JOIN ev e ON e.game_uid = w.game_uid
             AND ( (e.rn = w.rn AND e.k = w.k + 1)
                OR (e.rn = w.rn + 1 AND e.k = 0
                    AND w.k = (SELECT max(x.k) FROM ev x
                                WHERE x.game_uid = w.game_uid AND x.rn = w.rn)) )
    CROSS JOIN LATERAL (
      -- 上赛季末分 → 继承段位下界（只在 e.k = 0 时被采用）
      SELECT (SELECT tb2.b + i.s2 * 100
                FROM (SELECT greatest(w.score, 0)::bigint AS s,
                             (SELECT b.t FROM tier_base b
                               WHERE b.b <= greatest(w.score, 0)::bigint
                               ORDER BY b.b DESC LIMIT 1) AS tier) L
                JOIN tier_base tb ON tb.t = L.tier
                JOIN tier_max  tm ON tm.t = L.tier
                JOIN inh       i  ON i.t  = L.tier
                                 AND least(floor((L.s - tb.b) / 100.0)::int, tm.m)
                                     BETWEEN i.s_min AND i.s_max
                JOIN tier_base tb2 ON tb2.t = i.t2) AS ns
    ) ix
)
SELECT w.game_uid,
       w.season_key,
       w.start_score,
       w.score - w.start_score AS delta,
       w.score                 AS end_score,
       (SELECT count(*) FROM ev x
         WHERE x.game_uid = w.game_uid AND x.rn = w.rn AND x.k > 0) AS matches_in_season,
       (SELECT max(x.play_at) FROM ev x
         WHERE x.game_uid = w.game_uid AND x.rn = w.rn AND x.k > 0) AS last_play_at,
       to_timestamp((SELECT max(x.play_at) FROM ev x
         WHERE x.game_uid = w.game_uid AND x.rn = w.rn AND x.k > 0)::double precision) AS updated_at
  FROM walk w
 WHERE w.k = (SELECT max(x.k) FROM ev x WHERE x.game_uid = w.game_uid AND x.rn = w.rn)
 ORDER BY w.season_key, w.score DESC, w.game_uid;


-- ============================================================================
-- §3 写入段
-- ============================================================================

-- ----------------------------------------------------------------------------
-- §3.0 备份（🔴 必须在**独立且已提交**的事务里先跑，否则 §3.1 末尾 ROLLBACK 会把备份表一起回滚掉）
--   线上现状 arco_ladder_scores = 0 行 ⇒ 备份表会是空的；本段是为了「将来已有数据时重跑」也能还原。
-- ----------------------------------------------------------------------------
-- CREATE TEMP TABLE IF NOT EXISTS _arco_ladder_init_backup AS
--   SELECT * FROM public.arco_ladder_scores;
-- SELECT count(*) AS backup_rows FROM _arco_ladder_init_backup;
-- COMMIT;

-- ----------------------------------------------------------------------------
-- §3.1 计算 + upsert（DO 块；plpgsql 逐局循环，与 §2 的递归 CTE 是两套独立实现）
--   · 数据量：26 玩家 × 5190 局 × 2 赛季，纯循环完全可接受。
--   · visible：新行默认 1（全部上榜）；🔴 ON CONFLICT 分支**不碰 visible**。
--   · 配额：本表每玩家行数 = 赛季数 ≤ 配额上限（seasons + 4），不触发限流。
-- ----------------------------------------------------------------------------
DO $init$
DECLARE
  -- ---- 段位权威常量（RankTables.kt） ----
  v_tier_base int[] := ARRAY[0,400,800,1300,1800,2400,3000];   -- TIER_BASE（索引 tier+1）
  v_tier_max  int[] := ARRAY[3,3,4,4,5,5,999];                 -- TIER_MAX_STAR
  c_first_start constant bigint := 0;                           -- FIRST_TRACKED_SEASON_START_SCORE（初程 0 星）
  -- ---- 继承表（RankInherit.kt 前 30 条：tier 0..5 逐星穷举；tier 6 单独短路为 (2,3)）----
  --   下标 = 各 tier 起始下标 + star：tier0 起 1、tier1 起 5、tier2 起 9、tier3 起 14、tier4 起 19、tier5 起 25
  v_inh_t int[] := ARRAY[
      0,0,0,1,        -- tier0 star0..3 → (0,0)(0,0)(0,0)(0,1)
      0,0,0,0,        -- tier1 star0..3 → (0,2)(0,2)(0,3)(0,3)
      1,1,1,1,1,      -- tier2 star0..4 → (1,0)(1,0)(1,1)(1,1)(1,2)
      1,1,1,2,2,      -- tier3 star0..4 → (1,2)(1,3)(1,3)(2,0)(2,0)
      2,2,2,2,2,2,    -- tier4 star0..5 → (2,0)(2,0)(2,1)(2,1)(2,1)(2,1)
      2,2,2,2,2,2];   -- tier5 star0..5 → (2,2)×6
  v_inh_s int[] := ARRAY[
      0,0,0,1,
      2,2,3,3,
      0,0,1,1,2,
      2,3,3,0,0,
      0,0,1,1,1,1,
      2,2,2,2,2,2];
  v_tier_off int[] := ARRAY[1,5,9,14,19,25];                    -- tier 0..5 在 v_inh_* 里的起始下标
  -- ---- 游标 ----
  v_uid       text;
  m           record;                 -- 单局游标（逐局模拟用）
  v_season    record;
  v_prev_end  bigint;
  v_start     bigint;
  v_score     bigint;
  v_s         bigint;
  v_tier      int;
  v_star      int;
  v_it        int;
  v_is        int;
  v_idx       int;
  v_last_play bigint;
  v_upd       timestamptz;
  v_n         bigint := 0;
  v_nm        bigint;                  -- 本季对局数（用于零对局跳过）
BEGIN
  FOR v_uid IN SELECT DISTINCT mm.game_uid FROM public.arco_matches mm ORDER BY 1 LOOP
    -- ---- updated_at 口径（与 ladder-v2 §2.1 完全一致：最后一局对局的游玩时间）----
    --   🔴 别名必须用 mm，不能用 m：本块声明了 `m record`（逐局游标），
    --      plpgsql 会把 `m.play_at` 解析成那个未赋值的 record 变量 ⇒
    --      55000 record "m" is not assigned yet（实测）。
    SELECT max(mm.play_at) INTO v_last_play
      FROM public.arco_matches mm WHERE mm.game_uid = v_uid;
    IF v_last_play IS NOT NULL AND v_last_play > 0 THEN
      v_upd := to_timestamp(v_last_play::double precision);
    ELSE
      v_upd := now();                          -- 无对局兜底（本循环内不会发生）
    END IF;

    v_prev_end := NULL;
    -- 口径 1：按 **whole**（准备期起）升序、NULL 最前；season_key 为确定性 tiebreak
    FOR v_season IN
      SELECT s.season_key, s.play_start, s.play_end,
             coalesce(s.whole_start, s.play_start) AS w_start,
             coalesce(s.whole_end,   s.play_end)   AS w_end
        FROM public.arco_seasons s
       ORDER BY coalesce(s.whole_start, s.play_start) ASC NULLS FIRST, s.season_key ASC
    LOOP
      -- ---- 归属窗口缺失（whole 与 play 都缺）的赛季直接跳过 ----
      CONTINUE WHEN v_season.w_start IS NULL OR v_season.w_end IS NULL;

      -- ---- 🔴 零对局赛季整季跳过（2026-10-18 裁决，对齐 RankSimulation.kt）----
      --   不产出行、**也不推进继承链**（v_prev_end 保持原值）。
      --   语义 = 「上赛季没玩就是没玩」：本季若真有对局，从初程 0 星起算（v_prev_end IS NULL 分支）。
      --   🔴 统计窗口用 **whole**：含准备期与展示期，否则这部分对局会被丢掉。
      SELECT count(*) INTO v_nm
        FROM public.arco_matches mm
       WHERE mm.game_uid = v_uid
         AND mm.play_at >= v_season.w_start
         AND mm.play_at <= v_season.w_end;
      CONTINUE WHEN v_nm = 0;

      -- ---- 赛季初分（口径 2 / 3）----
      IF v_prev_end IS NULL THEN
        v_start := c_first_start;                       -- 初程 0 星 = 0 分
      ELSE
        v_s := greatest(v_prev_end, 0);
        -- 🔴 必须是 g.i - 1：v_tier_base 是 1-based 数组，tier 0 落在下标 1。
        --    踩过：原写法 `SELECT t INTO v_tier FROM generate_subscripts(...) g(i)`
        --    会报 42703 column "t" does not exist（t 只在 §2 的 VALUES 别名里存在）。
        SELECT g.i - 1 INTO v_tier FROM generate_subscripts(v_tier_base, 1) g(i)
         WHERE v_tier_base[g.i] <= v_s
         ORDER BY g.i DESC LIMIT 1;                     -- 最后一个 TIER_BASE[i] <= score
        v_star := least(floor((v_s - v_tier_base[v_tier + 1]) / 100.0)::int,
                        v_tier_max[v_tier + 1]);
        IF v_tier = 6 THEN
          v_it := 2; v_is := 3;                         -- 传奇任意星 → 中坚 3 星
        ELSE
          v_idx := v_tier_off[v_tier + 1] + v_star;
          v_it := v_inh_t[v_idx];
          v_is := v_inh_s[v_idx];
        END IF;
        v_start := v_tier_base[v_it + 1] + v_is * 100;
      END IF;

      -- ---- 逐局模拟（口径 4/5）----
      --   走到这里保证 窗口非 NULL（上面 CONTINUE 挡掉了）且 v_nm >= 1（零对局已跳过）。
      --   🔴 取局窗口同样是 **whole**，与上面的 count / §2 递归 CTE 完全一致。
      v_score := v_start;
      FOR m IN
        SELECT mm.result_raw
          FROM public.arco_matches mm
         WHERE mm.game_uid = v_uid
           AND mm.play_at >= v_season.w_start
           AND mm.play_at <= v_season.w_end
         ORDER BY mm.play_at ASC
      LOOP
        IF m.result_raw = 1 THEN
          v_score := v_score + 80;                              -- WIN  → +80
        ELSIF m.result_raw = 2 THEN
          IF v_score < 800 THEN v_score := v_score;             -- LOSE  → 新手保护（<800 不扣）
          ELSE v_score := v_score - 20; END IF;                -- LOSE  → -20
        ELSIF m.result_raw = 3 THEN
          v_score := v_score - 80;                              -- UNFINISHED → -80（不豁免新手保护）
        ELSE
          v_score := v_score;                                   -- FINISHED / NULL / 未知 → 0
        END IF;
      END LOOP;

      -- ---- 落库（幂等；visible 不动）----
      INSERT INTO public.arco_ladder_scores (game_uid, season_key, score, visible, updated_at)
      VALUES (v_uid, v_season.season_key, v_score, 1, v_upd)
      ON CONFLICT (game_uid, season_key) DO UPDATE
         SET score      = EXCLUDED.score,
             updated_at = EXCLUDED.updated_at;
      -- 🔴 刻意不写 visible：绝不能把用户手动下榜的状态覆盖回 1。
      v_n := v_n + 1;

      -- 本赛季末分 = 下一赛季的继承输入（口径 3）
      v_prev_end := v_score;
    END LOOP;
  END LOOP;
  RAISE NOTICE 'LADDER-INIT-PASS: 计算并 upsert % 行（% 玩家 × % 赛季）',
    v_n, (SELECT count(DISTINCT m.game_uid) FROM public.arco_matches m),
    (SELECT count(*) FROM public.arco_seasons s);
END $init$;


-- ----------------------------------------------------------------------------
-- §3.2 交叉校验（DO 块）：把 §3.1 的 plpgsql 结果与 §2 的递归 CTE 结果**逐行**比对
--   不一致（任一方向 EXCEPT 非空）⇒ RAISE EXCEPTION ⇒ 整事务回滚 = 零污染。
--   这是「两套独立实现互证」：§2 的递归 CTE 是逐字复刻 Kotlin 的口径，§3.1 是逐局循环实现。
-- ----------------------------------------------------------------------------
DO $verify$
DECLARE
  v_diff_a bigint;
  v_diff_b bigint;
  v_bad    bigint;
BEGIN
  WITH RECURSIVE
  se AS (
    SELECT s.season_key, s.play_start, s.play_end,
           coalesce(s.whole_start, s.play_start) AS w_start,
           coalesce(s.whole_end,   s.play_end)   AS w_end,
           row_number() OVER (ORDER BY coalesce(s.whole_start, s.play_start) ASC NULLS FIRST,
                                       s.season_key ASC)::int AS rn
      FROM public.arco_seasons s
  ),
  uids AS (SELECT DISTINCT m.game_uid FROM public.arco_matches m),
  ev AS (
    -- k=0 仅为窗口内真有对局的 (uid, season) 生成（零对局赛季跳过，与 §2 一致）
    SELECT u.game_uid, se.rn, se.season_key, 0::int AS k, NULL::int AS result_raw,
           NULL::bigint AS play_at
      FROM uids u CROSS JOIN se
     WHERE se.w_start IS NOT NULL AND se.w_end IS NOT NULL
       AND EXISTS (
         SELECT 1 FROM public.arco_matches m
          WHERE m.game_uid = u.game_uid
            AND m.play_at >= se.w_start
            AND m.play_at <= se.w_end
       )
    UNION ALL
    SELECT m.game_uid, se.rn, se.season_key,
           row_number() OVER (PARTITION BY m.game_uid, se.rn ORDER BY m.play_at ASC)::int,
           m.result_raw,
           m.play_at
      FROM public.arco_matches m
      JOIN se ON se.w_start IS NOT NULL AND se.w_end IS NOT NULL
             AND m.play_at >= se.w_start AND m.play_at <= se.w_end
  ),
  -- 与 §2 同：每个 uid 自己的首个参与赛季
  first_rn AS (
    SELECT game_uid, min(rn) AS rn FROM ev WHERE k = 0 GROUP BY game_uid
  ),
  tier_base (t, b) AS (VALUES (0,0),(1,400),(2,800),(3,1300),(4,1800),(5,2400),(6,3000)),
  tier_max  (t, m) AS (VALUES (0,3),(1,3),(2,4),(3,4),(4,5),(5,5),(6,999)),
  inh (t, s_min, s_max, t2, s2) AS (VALUES
    (0,0,0,0,0),(0,1,1,0,0),(0,2,2,0,0),(0,3,3,0,1),
    (1,0,0,0,2),(1,1,1,0,2),(1,2,2,0,3),(1,3,3,0,3),
    (2,0,0,1,0),(2,1,1,1,0),(2,2,2,1,1),(2,3,3,1,1),(2,4,4,1,2),
    (3,0,0,1,2),(3,1,1,1,3),(3,2,2,1,3),(3,3,3,2,0),(3,4,4,2,0),
    (4,0,0,2,0),(4,1,1,2,0),(4,2,2,2,1),(4,3,3,2,1),(4,4,4,2,1),(4,5,5,2,1),
    (5,0,0,2,2),(5,1,1,2,2),(5,2,2,2,2),(5,3,3,2,2),(5,4,4,2,2),(5,5,5,2,2),
    (6,0,999999,2,3)
  ),
  walk (game_uid, rn, season_key, k, start_score, score) AS (
    -- 锚点 = 该 uid 自己的首个参与赛季（同 §2，不能用全表 rn=1）
    SELECT e.game_uid, e.rn, e.season_key, e.k, 0::bigint, 0::bigint
      FROM ev e
      JOIN first_rn f ON f.game_uid = e.game_uid AND f.rn = e.rn
     WHERE e.k = 0
    UNION ALL
    -- 与 §2 同：只能有一个递归分支（多 UNION ALL 会被左结合 ⇒ 42P19）
    SELECT e.game_uid, e.rn, e.season_key, e.k,
           CASE WHEN e.k = 0 THEN ix.ns ELSE w.start_score END,
           CASE WHEN e.k = 0 THEN ix.ns
                ELSE w.score + CASE WHEN e.result_raw = 1 THEN 80
                                    WHEN e.result_raw = 2 THEN CASE WHEN w.score < 800 THEN 0
                                                                    ELSE -20 END
                                    WHEN e.result_raw = 3 THEN -80
                                    ELSE 0
                               END
           END
      FROM walk w
      JOIN ev e ON e.game_uid = w.game_uid
               AND ( (e.rn = w.rn AND e.k = w.k + 1)
                  OR (e.rn = w.rn + 1 AND e.k = 0
                      AND w.k = (SELECT max(x.k) FROM ev x
                                  WHERE x.game_uid = w.game_uid AND x.rn = w.rn)) )
      CROSS JOIN LATERAL (
        SELECT (SELECT tb2.b + i.s2 * 100
                  FROM (SELECT greatest(w.score, 0)::bigint AS s,
                               (SELECT b.t FROM tier_base b
                                 WHERE b.b <= greatest(w.score, 0)::bigint
                                 ORDER BY b.b DESC LIMIT 1) AS tier) L
                  JOIN tier_base tb ON tb.t = L.tier
                  JOIN tier_max  tm ON tm.t = L.tier
                  JOIN inh       i  ON i.t  = L.tier
                                   AND least(floor((L.s - tb.b) / 100.0)::int, tm.m)
                                       BETWEEN i.s_min AND i.s_max
                  JOIN tier_base tb2 ON tb2.t = i.t2) AS ns
      ) ix
  ),
  expect AS (
    SELECT w.game_uid, w.season_key, w.score AS end_score
      FROM walk w
     WHERE w.k = (SELECT max(x.k) FROM ev x
                   WHERE x.game_uid = w.game_uid AND x.rn = w.rn)
  ),
  actual AS (
    SELECT s.game_uid, s.season_key, s.score AS end_score
      FROM public.arco_ladder_scores s
      JOIN uids u ON u.game_uid = s.game_uid
     WHERE s.season_key IN (SELECT season_key FROM se)
  )
  -- 🔴 三个校验必须**在同一条语句**里算：`WITH` 只装饰紧随其后的那一条语句，
  --    拆成多条 SELECT INTO 时后续语句看不到 CTE（实测 42P01 relation "actual"/"uids" does not exist）。
  SELECT (SELECT count(*) FROM (SELECT * FROM expect EXCEPT SELECT * FROM actual) d1),
         (SELECT count(*) FROM (SELECT * FROM actual EXCEPT SELECT * FROM expect) d2),
         (SELECT count(*) FROM public.arco_ladder_scores s
           WHERE s.season_key IN (SELECT season_key FROM se)
             AND (s.score < 0 OR s.score > 1000000))
    INTO v_diff_a, v_diff_b, v_bad;

  IF v_diff_a <> 0 OR v_diff_b <> 0 THEN
    RAISE EXCEPTION 'LADDER-INIT-FAIL: plpgsql 循环与递归 CTE 不一致（期望有表无 % 行 / 表有期望无 % 行）',
      v_diff_a, v_diff_b;
  END IF;

  -- CHECK 边界：score 必须在 0..1000000（表约束是最后一道，这里提前给可读信息）
  IF v_bad <> 0 THEN
    RAISE EXCEPTION 'LADDER-INIT-FAIL: % 行 score 越界（期望 0；表 CHECK 会兜底但先拦）', v_bad;
  END IF;

  RAISE NOTICE 'LADDER-INIT-VERIFY-PASS: plpgsql 循环与递归 CTE 逐行一致（% 玩家 × % 赛季 = % 行）',
    (SELECT count(*) FROM uids), (SELECT count(*) FROM se),
    (SELECT count(*) FROM actual);
END $verify$;


-- ----------------------------------------------------------------------------
-- §3.99 试跑收尾
--   🔴 试跑（§3.1–§3.2 单事务执行）到此为止：**ROLLBACK** ⇒ 净零。
--   🔴 正式回填时：把本行换成 **COMMIT**。
-- ----------------------------------------------------------------------------
ROLLBACK;


-- ============================================================================
-- §4 回滚段
--   · 首选：用 §3.0 的备份表（临时表，需与 §3.1 同一会话）还原：
--       DELETE FROM public.arco_ladder_scores s
--        WHERE NOT EXISTS (SELECT 1 FROM _arco_ladder_init_backup b
--                           WHERE b.game_uid = s.game_uid AND b.season_key = s.season_key);
--       UPDATE public.arco_ladder_scores s
--          SET score = b.score, updated_at = b.updated_at
--         FROM _arco_ladder_init_backup b
--        WHERE b.game_uid = s.game_uid AND b.season_key = s.season_key;
--   · 兜底（线上当前是 0 行，全新回填失败后的最简回滚）：
--       DELETE FROM public.arco_ladder_scores
--        WHERE (game_uid, season_key) IN (
--              SELECT DISTINCT m.game_uid, s.season_key
--                FROM public.arco_matches m CROSS JOIN public.arco_seasons s);
-- ============================================================================

-- ============================================================================
-- §5 应用后核对（纯 SELECT）
-- ============================================================================
SELECT season_key, count(*) AS rows, min(score) AS min_score, max(score) AS max_score,
       count(*) FILTER (WHERE visible = 1) AS visible_1,
       count(*) FILTER (WHERE visible = 0) AS visible_0
  FROM public.arco_ladder_scores
 GROUP BY season_key
 ORDER BY season_key;

SELECT game_uid, season_key, score, visible, updated_at
  FROM public.arco_ladder_scores
 ORDER BY season_key, score DESC, game_uid
 LIMIT 30;
