-- ============================================================================
-- Arco · arco_level_stats 服务端保留策略（每 (cloud_uid, game_uid) 只留最新 180 行）
-- ----------------------------------------------------------------------------
-- migration 名：arco_level_stats_retention
-- 环境        ：mw-mb1-d0g66zqrs01c46114（Supabase / PG 17）
-- 执行处      ：CloudBase 控制台 → 数据库 → SQL 编辑器（**以表属主身份执行**，见下方前提）
-- 幂等        ：CREATE OR REPLACE FUNCTION + DROP TRIGGER IF EXISTS ⇒ 可重复执行，
--               重复执行不报错、不重复建对象。
-- 回滚        ：见「§5 回滚」（只摘触发器 + 函数，不动数据、不动表结构）。
-- ----------------------------------------------------------------------------
-- 要解决的问题（2026-10-12 主代理线上实测取证）：
--   · 客户端每次云端同步往 arco_level_stats 上行 **1 行**，captured_at = 本次同步起始时刻
--     （CloudBaseGateway.kt:84 levelStat?.let { insertRows(...) }）⇒ 每次同步 +1 行、永不更新旧行。
--   · 客户端下行只读最近 180 条（同文件 :47 LEVEL_STATS_KEEP = 180，:108-112 order=captured_at.desc&limit=180）
--     ⇒ 第 181 条起是**只写不读的死数据**，无限累积（单行 96–104 B，但永不清理）。
--   ⇒ 服务端加保留闸：写入后立刻把超出 180 的历史行裁掉，让表规模自然收敛到 180×活跃配对数。
-- ----------------------------------------------------------------------------
-- 为什么做成 AFTER INSERT 语句级触发器：
--   · 保留量是「跨行计数」语义，RLS / CHECK 都表达不了；只有触发器能在写入路径上顺手裁。
--   · 语句级 + REFERENCING NEW TABLE ⇒ 一次同步一个转换表，逻辑与 p0-hardening 的 arco_guard_stmt 同构。
--   · 与既有 arco_level_stats_guard 共存：同为 AFTER INSERT FOR EACH STATEMENT，
--     触发器按名顺延（guard < retention_trg）⇒ 先校验后裁剪；即便顺序颠倒也无害
--     （guard 的每用户配额 50000 ≫ 180，裁剪不会反过来把配额闸「裁出漏网」）。
-- 为什么必须 SECURITY DEFINER（🔴 关键）：
--   · 四张表都**只有 SELECT / INSERT policy、没有 DELETE policy** ⇒ 普通角色（authenticated）
--     执行 DELETE 会被 RLS 挡成 0 行 ⇒ 触发器若 INVOKER 权限就是空转。
--   · SECURITY DEFINER 后以**函数属主**身份删；属主即表主（控制台 editor_role），
--     表主默认绕过 RLS ⇒ DELETE 真实生效。
--     ⚠️ 前提与 p0-hardening §0 同源：执行本文件的角色必须 == 表属主，且 arco_level_stats
--        未开 FORCE ROW LEVEL SECURITY。若不一致（editor_role 非属主且不 BYPASSRLS），
--        DELETE 会命中 0 行、表现为「函数跑了但一行都没删」——先按 p0 §0 的判读解决再执行。
-- 删除定位：用主键列 (cloud_uid, game_uid, captured_at) 做 USING 连接，不用 ctid
--   （ctid 在 VACUUM / HOT 更新后会漂，且跨分区表不可移植）。
-- ============================================================================


-- ============================================================================
-- §1 保留函数
--   算法（v_keep = TG_ARGV[0]，默认 180，与客户端 LEVEL_STATS_KEEP 对齐）：
--     1) 空批先放行：PostgREST 带 resolution=ignore-duplicates 的重试全落空时，
--        转换表为空 ⇒ 必须 RETURN NULL（与 arco_guard_stmt 同条铁律，否则 count 出 0 个 uid 会误报）。
--     2) 取本批 DISTINCT (cloud_uid, game_uid) 作为「受影响配对」集合（客户端一次同步只碰自己的 uid，
--        但配对维度是 game_uid ⇒ 每个 game_uid 各自保 180，互不影响）。
--     3) 对每个受影响配对，cutoff = 该配对按 captured_at DESC 的第 v_keep 行（OFFSET v_keep-1）。
--        删 captured_at **<** cutoff 的行 —— 即「比第 180 新还旧的全部」。
--          · 插 185 行 ⇒ cutoff=第 6 旧 ⇒ 删最旧 5 行 ⇒ 剩 180（min 恰为第 6 旧）
--          · 恰好 180 行 ⇒ 第 180 行是 cutoff 本身 ⇒ 一行不删
--          · 不足 v_keep 行 ⇒ 子查询返回空 ⇒ coalesce(...,0)；captured_at 是 epoch 毫秒恒正
--            ⇒ `captured_at < 0` 命中 0 行 ⇒ 绝不删（禁止写成会把不足量用户裁空的形态）
--          · 同配对出现 captured_at 并列 ⇒ 并列行全部保留（宁可少裁，不可多删）
-- ============================================================================
CREATE OR REPLACE FUNCTION public.arco_level_stats_retention() RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_temp
AS $$
DECLARE
  v_keep    bigint := coalesce(nullif(TG_ARGV[0], ''), '180')::bigint;
  v_pruned  bigint;
BEGIN
  -- 空批（整批 ON CONFLICT DO NOTHING 落空）⇒ 无写入，直接放行
  IF NOT EXISTS (SELECT 1 FROM newtab) THEN
    RETURN NULL;
  END IF;

  WITH affected AS (
    SELECT DISTINCT cloud_uid, game_uid FROM newtab
  ),
  bound AS (
    SELECT a.cloud_uid,
           a.game_uid,
           (SELECT s.captured_at
              FROM public.arco_level_stats s
             WHERE s.cloud_uid = a.cloud_uid
               AND s.game_uid  = a.game_uid
             ORDER BY s.captured_at DESC
             OFFSET v_keep - 1
             LIMIT 1) AS keep_floor
      FROM affected a
  )
  DELETE FROM public.arco_level_stats t
    USING bound b
   WHERE t.cloud_uid   = b.cloud_uid
     AND t.game_uid    = b.game_uid
     AND t.captured_at < coalesce(b.keep_floor, 0);

  GET DIAGNOSTICS v_pruned = ROW_COUNT;
  IF v_pruned > 0 THEN
    RAISE DEBUG 'arco_retention[%]: pruned % row(s), keep=% per (cloud_uid,game_uid)',
      TG_TABLE_NAME, v_pruned, v_keep;
  END IF;

  RETURN NULL;
END $$;


-- ============================================================================
-- §2 触发器：挂在 arco_level_stats 的 AFTER INSERT（语句级 + 转换表）
--   只挂 INSERT：客户端对该表只有写、没有改（captured_at 单调新增），UPDATE/DELETE 不在路径上。
-- ============================================================================
DROP TRIGGER IF EXISTS arco_level_stats_retention_trg ON public.arco_level_stats;
CREATE TRIGGER arco_level_stats_retention_trg
  AFTER INSERT ON public.arco_level_stats
  REFERENCING NEW TABLE AS newtab
  FOR EACH STATEMENT
  EXECUTE FUNCTION public.arco_level_stats_retention('180');


-- ============================================================================
-- §3 ACL（🔴 T17 踩坑教训：撤销必须逐条显式撤 anon / authenticated / public，
--          并以 pg_proc.proacl 实测为准，不能假定「默认 PUBLIC 授权不存在」）
--   · authenticated：触发器由写入路径自动执行，调用者需要 EXECUTE ⇒ 保留。
--   · anon：不该有任何理由执行保留函数 ⇒ 显式撤（即使它只是隐含的 PUBLIC 成员）。
--   · PUBLIC：PG 默认给函数 owner 之外的 PUBLIC 授 EXECUTE ⇒ 必须撤掉，
--     否则 anon 照样能间接跑到它。
--   本函数**无 OUT 参数、且体内引用转换表 newtab** ⇒ 离开触发器上下文时 newtab 不存在，
--   无法被 PostgREST RPC 安全调用（即便授出去也只会报错，但仍然撤干净）。
-- ============================================================================
GRANT EXECUTE ON FUNCTION public.arco_level_stats_retention() TO authenticated;
REVOKE EXECUTE ON FUNCTION public.arco_level_stats_retention() FROM anon;
REVOKE EXECUTE ON FUNCTION public.arco_level_stats_retention() FROM public;

-- 落地核对（期望：tgname 一行、proacl 里有 authenticated=X 且没有 anon / 裸 =X 条目）
SELECT t.tgname,
       t.tgrelid::regclass::text AS tbl,
       t.tgenabled,
       p.proname   AS fn,
       p.prosecdef AS security_definer,
       pg_get_functiondef(p.oid) LIKE '%newtab%' AS reads_newtab
  FROM pg_trigger t
  JOIN pg_proc   p ON p.oid = t.tgfoid
 WHERE t.tgname = 'arco_level_stats_retention_trg';

SELECT proname, proacl
  FROM pg_proc
 WHERE proname = 'arco_level_stats_retention';


-- ============================================================================
-- §4 正/负向测试说明（**不在控制台跑**，由 .agent_work/db-fix/validate_level_stats_retention.py
--    在嵌入式真 PG 上复现：先灌 pg-ddl.sql，再执行本文件，随后全部用例走
--    SET ROLE authenticated + set_config('request.jwt.claims', ...) 的真路径）
--   T1 正向裁剪   ：同一 (cloud_uid,game_uid) 插 185 行（captured_at 互不相同）
--                   ⇒ 剩 180 行，且删掉的正是最旧 5 行（min(captured_at) = 第 6 旧的输入值）。
--   T2 保留量边界 ：只插 179 行 ⇒ 一行不删（证明闸没设过紧、coalesce(...,0) 分支正确）。
--   T3 空批放行   ：把 T1 用户已存在的行用 ON CONFLICT DO NOTHING 原样重插
--                   ⇒ 不报错、行数仍是 180（转换表为空 ⇒ 必须早退）。
--   T4 多配对隔离 ：一条 INSERT 同时写两个 game_uid 各 185 行（同一 cloud_uid）
--                   ⇒ 各自裁到 180、互不影响。
--   T5 与 guard 共存：正常量插入应成功；501 行批量应仍被 arco_guard_stmt 拒（'batch too large'），
--                   证明两条 AFTER INSERT 语句级触发器互不打扰。
--   T6 RLS 真路径 ：插入全部由 authenticated 完成；并做反向对照 —— 同一上下文里
--                   authenticated 直接 DELETE 既有行 ROW_COUNT = 0（无 DELETE policy），
--                   这正是本函数必须 SECURITY DEFINER 的原因。
--   T7 零污染     ：测试只动 arco_level_stats；收尾核对 arco_matches / arco_accounts /
--                   arco_seasons 行数与灌入 pg-ddl.sql 后一致。
--   T8 ACL        ：pg_proc.proacl 实测 anon 无 EXECUTE、authenticated 有 EXECUTE。
--   幂等          ：本文件整体执行第二遍不得报错。
-- ============================================================================


-- ============================================================================
-- §5 回滚（把保留策略摘掉，回到「行只增不清」的现状；已裁掉的历史行不追回）
-- ============================================================================
-- DROP TRIGGER IF EXISTS arco_level_stats_retention_trg ON public.arco_level_stats;
-- DROP FUNCTION IF EXISTS public.arco_level_stats_retention();
-- -- 触发器摘除后 authenticated 无需 EXECUTE，但留着也无害（函数已不存在）
-- ============================================================================
