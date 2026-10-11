-- ============================================================================
-- Arco · 云侧 P0 加固（纯 SQL / 不依赖云函数 / 可回滚）
-- ----------------------------------------------------------------------------
-- 环境   ：mw-mb1-d0g66zqrs01c46114（PG 模式）
-- 执行处 ：CloudBase 控制台 → 数据库 → SQL 编辑器（按「段」执行，段间有 ==== 分隔）
-- 目的   ：抬高 T2（资源耗尽）的成本。
--          ⚠️ 本文件**不解决 T1（横向越权）** —— 盐仍是 release dex 里的明文
--             （已实测：classes.dex 中盐出现 1 次、环境 ID 出现 1 次），T1 只能靠 P1 关掉。
-- 幂等   ：可重复执行；重复执行不会报错、不会重复建对象。
-- 阈值   ：全部按「实测数据 × 大余量」定，余量表见 ARCO-云侧P0加固-执行清单.md §3。
-- 回滚   ：见文件末尾「§7 回滚」。
-- ============================================================================


-- ============================================================================
-- §0 预检：确认本环境 PG 支持语句级转换表触发器（§7-5 的现场验证）
--    期望 server_version >= 10（转换表是 PG 10 引入）
--    同时确认「守卫函数能否看到全表」——这决定全表硬闸是否有意义
-- ============================================================================
SELECT current_setting('server_version')                    AS pg_version,
       current_user                                          AS editor_role,
       (SELECT relowner::regrole::text FROM pg_class WHERE oid = 'public.arco_matches'::regclass)
                                                             AS matches_owner,
       (SELECT rolbypassrls FROM pg_roles WHERE rolname = current_user)
                                                             AS editor_bypassrls,
       (SELECT relforcerowsecurity FROM pg_class WHERE oid = 'public.arco_matches'::regclass)
                                                             AS matches_force_rls;
-- 🔴 判读：
--   · editor_role 与 matches_owner **相同**（且 matches_force_rls = false）
--     ⇒ 守卫函数（SECURITY DEFINER，属主即 editor_role）能绕过 RLS 看到全表 ⇒ 全表硬闸有效。
--   · 若两者**不同**且 editor_bypassrls = false ⇒ 全表硬闸会「只看得到自己那几行」而失效。
--     处置：改用表属主身份执行本文件，或给该角色加 BYPASSRLS。**先解决再往下走。**


-- ============================================================================
-- §1 建议（非必需）：服务端时间戳列
--   作用：① 取证（客户端上传的 synced_at 是**客户端时钟**，不可信）
--         ② 未来要加「每分钟写入速率」限流时，不必再改表结构
--   不加也能跑完 P0 的全部闸门。
-- ============================================================================
ALTER TABLE public.arco_matches
  ADD COLUMN IF NOT EXISTS arco_added_at bigint NOT NULL
  DEFAULT ((extract(epoch FROM now()) * 1000)::bigint);

ALTER TABLE public.arco_level_stats
  ADD COLUMN IF NOT EXISTS arco_added_at bigint NOT NULL
  DEFAULT ((extract(epoch FROM now()) * 1000)::bigint);


-- ============================================================================
-- §2 索引：RLS 与每用户配额都在 `WHERE cloud_uid = ?` 上做过滤，没有索引就是全表扫
--   —— 这既是性能问题，也是 T2a 的放大器（让攻击者用极低成本制造极昂贵查询）。
--   复合顺序 (cloud_uid, game_uid, play_at) 同时服务：
--     · RLS 过滤          : cloud_uid = ?
--     · 每用户配额计数     : cloud_uid = ?
--     · 下行分页查询       : cloud_uid=eq & game_uid=eq & order=play_at.asc
-- ============================================================================
CREATE INDEX IF NOT EXISTS arco_matches_cloud_uid_idx
  ON public.arco_matches (cloud_uid, game_uid, play_at);

CREATE INDEX IF NOT EXISTS arco_level_stats_cloud_uid_idx
  ON public.arco_level_stats (cloud_uid, game_uid, captured_at);

CREATE INDEX IF NOT EXISTS arco_accounts_cloud_uid_idx
  ON public.arco_accounts (cloud_uid);


-- ============================================================================
-- §3 闸 A1：单行体积上限（挡 T2c「超大 payload」）
--   实测余量：raw_kv 最大 93 B（保守取历次取样上界 105 B）⇒ 4096 有 ≈39× 余量
-- ============================================================================
ALTER TABLE public.arco_matches DROP CONSTRAINT IF EXISTS arco_matches_raw_kv_len;
ALTER TABLE public.arco_matches ADD  CONSTRAINT arco_matches_raw_kv_len
  CHECK (length(raw_kv) <= 4096);

ALTER TABLE public.arco_matches DROP CONSTRAINT IF EXISTS arco_matches_text_len;
ALTER TABLE public.arco_matches ADD  CONSTRAINT arco_matches_text_len
  CHECK (length(game_uid) <= 32
     AND length(level_id) <= 64
     AND length(coalesce(result, '')) <= 32);
-- 实测：game_uid 最长 9，level_id 最长 10，result 最长 8 ⇒ 余量均 ≥ 3×。


-- ============================================================================
-- §4 闸 A2/A3/A4：批量上限 + 每用户配额 + 全表硬闸
--   为什么用触发器：RLS 表达不了「计数上限」这种跨行约束；
--                   语句级触发器是 PG 里唯一能对「一次写入的规模」设硬闸的地方。
--   为什么 SECURITY DEFINER：函数里的 count(*) 必须看到**全表**（否则全表闸只看得到自己那几行）。
-- ============================================================================
CREATE OR REPLACE FUNCTION public.arco_guard_stmt() RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, pg_temp
AS $$
DECLARE
  -- TG_ARGV 由 CREATE TRIGGER 传入：0=单次批量上限 1=每用户行数配额 2=全表行数硬闸
  v_batch_max bigint := coalesce(nullif(TG_ARGV[0], ''), '500')::bigint;
  v_user_max  bigint := coalesce(nullif(TG_ARGV[1], ''), '50000')::bigint;
  v_table_max bigint := coalesce(nullif(TG_ARGV[2], ''), '5000000')::bigint;
  v_incoming  bigint;
  v_uids      int;
  v_one_uid   text;
  v_per_user  bigint;
  v_total     bigint;
BEGIN
  -- newtab = 本语句尝试写入的行（CREATE TRIGGER 里 REFERENCING NEW TABLE AS newtab）
  SELECT count(*), count(DISTINCT cloud_uid), min(cloud_uid)
    INTO v_incoming, v_uids, v_one_uid
    FROM newtab;

  -- 全为重复行（PostgREST 的 resolution=ignore-duplicates 全部落空）⇒ 无写入，直接放行
  IF v_incoming = 0 THEN
    RETURN NULL;
  END IF;

  IF v_incoming > v_batch_max THEN
    RAISE EXCEPTION 'arco_guard[%]: batch too large: % rows (max %)',
      TG_TABLE_NAME, v_incoming, v_batch_max
      USING ERRCODE = 'check_violation';
  END IF;

  IF v_uids <> 1 THEN
    RAISE EXCEPTION 'arco_guard[%]: batch must target exactly one cloud_uid (got %)',
      TG_TABLE_NAME, v_uids
      USING ERRCODE = 'check_violation';
  END IF;

  -- AFTER 语句级触发器：此时本批已可见，count 已含本批
  EXECUTE format('SELECT count(*) FROM public.%I WHERE cloud_uid = $1', TG_TABLE_NAME)
    INTO v_per_user USING v_one_uid;
  IF v_per_user > v_user_max THEN
    RAISE EXCEPTION 'arco_guard[%]: per-user quota exceeded: % rows for cloud_uid=% (max %)',
      TG_TABLE_NAME, v_per_user, v_one_uid, v_user_max
      USING ERRCODE = 'check_violation';
  END IF;

  EXECUTE format('SELECT count(*) FROM public.%I', TG_TABLE_NAME) INTO v_total;
  IF v_total > v_table_max THEN
    RAISE EXCEPTION 'arco_guard[%]: table hard cap exceeded: % rows (max %)',
      TG_TABLE_NAME, v_total, v_table_max
      USING ERRCODE = 'check_violation';
  END IF;

  RETURN NULL;
END $$;

-- 触发器本身不因调用者角色而跳过；显式授权以免不同 PG 版本的 EXECUTE 检查差异
GRANT EXECUTE ON FUNCTION public.arco_guard_stmt() TO authenticated;

-- ---- 挂到三张可写表（arco_seasons 是全局表，已有 ann_id 约束，且增长受真实赛季限制，不挂）----
DROP TRIGGER IF EXISTS arco_matches_guard ON public.arco_matches;
CREATE TRIGGER arco_matches_guard
  AFTER INSERT ON public.arco_matches
  REFERENCING NEW TABLE AS newtab
  FOR EACH STATEMENT
  EXECUTE FUNCTION public.arco_guard_stmt('500', '50000', '5000000');

DROP TRIGGER IF EXISTS arco_level_stats_guard ON public.arco_level_stats;
CREATE TRIGGER arco_level_stats_guard
  AFTER INSERT ON public.arco_level_stats
  REFERENCING NEW TABLE AS newtab
  FOR EACH STATEMENT
  EXECUTE FUNCTION public.arco_guard_stmt('500', '50000', '5000000');

DROP TRIGGER IF EXISTS arco_accounts_guard ON public.arco_accounts;
CREATE TRIGGER arco_accounts_guard
  AFTER INSERT ON public.arco_accounts
  REFERENCING NEW TABLE AS newtab
  FOR EACH STATEMENT
  EXECUTE FUNCTION public.arco_guard_stmt('10', '100', '1000000');

-- 说明：UPDATE / DELETE 无需挂闸 —— 现有 RLS 只有 SELECT / INSERT 策略，
--       且没有对应策略 ⇒ UPDATE / DELETE 影响 0 行（写不进去、也删不掉别人的）。


-- ============================================================================
-- §5 落地核对（期望：3 个触发器 + 2 个 CHECK + 3 个索引）
-- ============================================================================
SELECT t.tgname, t.tgrelid::regclass::text AS tbl, t.tgenabled, p.proname AS fn
  FROM pg_trigger t JOIN pg_proc p ON p.oid = t.tgfoid
 WHERE NOT t.tgisinternal
 ORDER BY 2, 1;

SELECT c.conname, c.conrelid::regclass::text AS tbl, pg_get_constraintdef(c.oid) AS def
  FROM pg_constraint c
 WHERE c.conname IN ('arco_matches_raw_kv_len', 'arco_matches_text_len')
 ORDER BY 1;

SELECT indexname, tablename FROM pg_indexes
 WHERE schemaname = 'public' AND indexname LIKE 'arco_%_cloud_uid_idx'
 ORDER BY 1;

-- 现有数据必须全部满足新约束（期望 0 行 = 没有任何存量行违规）
SELECT 'matches raw_kv' AS chk, count(*) FROM public.arco_matches WHERE length(raw_kv) > 4096
UNION ALL
SELECT 'matches text', count(*) FROM public.arco_matches
 WHERE length(game_uid) > 32 OR length(level_id) > 64 OR length(coalesce(result,'')) > 32;


-- ============================================================================
-- §6 正/负向测试（**在克隆表上跑，零污染**；测完自删）
--   克隆表用 CREATE TABLE (LIKE ... INCLUDING ALL) ⇒ 连新加的 CHECK 一起复制；
--   守卫函数按 TG_TABLE_NAME 动态取表名 ⇒ 同一函数在克隆表上照样工作。
--   看输出：控制台 SQL 编辑器下方的「消息 / Messages」里找 P0-PASS-xx / P0-FAIL-xx。
--   🔴 只要出现任何一条 P0-FAIL，就是闸门没生效，**不要继续**。
-- ============================================================================

-- ---- 6.0 建三个克隆表，配额分别调小以便观察 ----
--   ⚠️ 用 INCLUDING DEFAULTS INCLUDING CONSTRAINTS，**不能用 INCLUDING ALL**：
--      INCLUDING ALL 会连索引一起复制，而索引名在同一 schema 内必须唯一
--      ⇒ 会撞上 arco_matches 既有的 `arco_matches_pkey` / `arco_matches_cloud_uid_idx` 而报错。
--      本测试只需要 DEFAULTS + CHECK 约束（6.4 要验的正是 CHECK）。
DROP TABLE IF EXISTS public._p0test_m, public._p0test_q, public._p0test_c;

CREATE TABLE public._p0test_m (LIKE public.arco_matches INCLUDING DEFAULTS INCLUDING CONSTRAINTS);
CREATE TABLE public._p0test_q (LIKE public.arco_matches INCLUDING DEFAULTS INCLUDING CONSTRAINTS);
CREATE TABLE public._p0test_c (LIKE public.arco_matches INCLUDING DEFAULTS INCLUDING CONSTRAINTS);

CREATE TRIGGER _p0test_m_guard AFTER INSERT ON public._p0test_m
  REFERENCING NEW TABLE AS newtab FOR EACH STATEMENT
  EXECUTE FUNCTION public.arco_guard_stmt('500', '1000000', '1000000');

CREATE TRIGGER _p0test_q_guard AFTER INSERT ON public._p0test_q
  REFERENCING NEW TABLE AS newtab FOR EACH STATEMENT
  EXECUTE FUNCTION public.arco_guard_stmt('500', '5', '1000000');

CREATE TRIGGER _p0test_c_guard AFTER INSERT ON public._p0test_c
  REFERENCING NEW TABLE AS newtab FOR EACH STATEMENT
  EXECUTE FUNCTION public.arco_guard_stmt('500', '1000000', '3');

-- ---- 6.1 负向：501 行批量必须被拒 ----
DO $$
BEGIN
  BEGIN
    INSERT INTO public._p0test_m (game_uid, level_id, play_at, cloud_uid)
    SELECT '__t__', '7027512957', 9000000000000 + g, '__t__' FROM generate_series(1, 501) g;
    RAISE EXCEPTION 'P0-FAIL-A1: 501 行批量竟然被接受（批量闸未生效）';
  EXCEPTION WHEN check_violation THEN
    RAISE NOTICE 'P0-PASS-A1: 批量闸生效 -> %', SQLERRM;
  END;
END $$;

-- ---- 6.2 正向：500 行批量必须被接受（证明闸门没设得过紧）----
DO $$
DECLARE n int;
BEGIN
  INSERT INTO public._p0test_m (game_uid, level_id, play_at, cloud_uid)
  SELECT '__t__', '7027512957', 9100000000000 + g, '__t__' FROM generate_series(1, 500) g;
  GET DIAGNOSTICS n = ROW_COUNT;
  RAISE NOTICE 'P0-PASS-A2: 500 行批量被接受（实际插入 % 行）', n;
EXCEPTION WHEN check_violation THEN
  RAISE EXCEPTION 'P0-FAIL-A2: 500 行批量被误拒 -> %', SQLERRM;
END $$;

-- ---- 6.3 负向：一次批量跨两个 cloud_uid 必须被拒 ----
DO $$
BEGIN
  BEGIN
    INSERT INTO public._p0test_m (game_uid, level_id, play_at, cloud_uid) VALUES
      ('__t__', '7027512957', 9200000000001, '__u1__'),
      ('__t__', '7027512957', 9200000000002, '__u2__');
    RAISE EXCEPTION 'P0-FAIL-A3: 跨 cloud_uid 批量竟然被接受';
  EXCEPTION WHEN check_violation THEN
    RAISE NOTICE 'P0-PASS-A3: 单 uid 约束生效 -> %', SQLERRM;
  END;
END $$;

-- ---- 6.4 负向：4097 字节 raw_kv 必须被拒（CHECK 生效）----
DO $$
BEGIN
  BEGIN
    INSERT INTO public._p0test_m (game_uid, level_id, play_at, raw_kv, cloud_uid)
    VALUES ('__t__', '7027512957', 9300000000001, repeat('x', 4097), '__t__');
    RAISE EXCEPTION 'P0-FAIL-A4: 4097 字节 raw_kv 竟然被接受';
  EXCEPTION WHEN check_violation THEN
    RAISE NOTICE 'P0-PASS-A4: raw_kv 长度闸生效 -> %', SQLERRM;
  END;
END $$;

-- ---- 6.5 负向：超出每用户配额（克隆表配额=5，插 6 行）必须被拒 ----
DO $$
BEGIN
  BEGIN
    INSERT INTO public._p0test_q (game_uid, level_id, play_at, cloud_uid)
    SELECT '__q__', '7027512957', 9400000000000 + g, '__q__' FROM generate_series(1, 6) g;
    RAISE EXCEPTION 'P0-FAIL-A5: 超出每用户配额(5) 竟然被接受';
  EXCEPTION WHEN check_violation THEN
    RAISE NOTICE 'P0-PASS-A5: 每用户配额闸生效 -> %', SQLERRM;
  END;
END $$;

-- ---- 6.6 负向：超出全表硬闸（克隆表上限=3，插 4 行）必须被拒 ----
DO $$
BEGIN
  BEGIN
    INSERT INTO public._p0test_c (game_uid, level_id, play_at, cloud_uid)
    SELECT '__c__', '7027512957', 9500000000000 + g, '__c__' FROM generate_series(1, 4) g;
    RAISE EXCEPTION 'P0-FAIL-A6: 全表硬闸未生效';
  EXCEPTION WHEN check_violation THEN
    RAISE NOTICE 'P0-PASS-A6: 全表硬闸生效 -> %', SQLERRM;
  END;
END $$;

-- ---- 6.7 清理并确认零残留 ----
DROP TABLE IF EXISTS public._p0test_m, public._p0test_q, public._p0test_c;

SELECT count(*) AS residual_test_rows_should_be_0
  FROM public.arco_matches WHERE cloud_uid LIKE '\_\_%'
UNION ALL
SELECT count(*) FROM public.arco_level_stats WHERE cloud_uid LIKE '\_\_%';


-- ============================================================================
-- §7 回滚（把闸门全部摘掉，恢复到 P0 之前）
-- ============================================================================
-- DROP TRIGGER IF EXISTS arco_matches_guard     ON public.arco_matches;
-- DROP TRIGGER IF EXISTS arco_level_stats_guard ON public.arco_level_stats;
-- DROP TRIGGER IF EXISTS arco_accounts_guard    ON public.arco_accounts;
-- DROP FUNCTION IF EXISTS public.arco_guard_stmt();
-- ALTER TABLE public.arco_matches DROP CONSTRAINT IF EXISTS arco_matches_raw_kv_len;
-- ALTER TABLE public.arco_matches DROP CONSTRAINT IF EXISTS arco_matches_text_len;
-- DROP INDEX IF EXISTS public.arco_matches_cloud_uid_idx;
-- DROP INDEX IF EXISTS public.arco_level_stats_cloud_uid_idx;
-- DROP INDEX IF EXISTS public.arco_accounts_cloud_uid_idx;
-- -- arco_added_at 列可保留（无害，且是未来限流的钩子）
-- ============================================================================


-- ============================================================================
-- §8 DDL 报 InternalError 时的通用包装模板（控制台专用）
--
--   官方文档（CloudBase PG · ExecutePGSql）指出：部分 DDL（CREATE / ALTER / DROP /
--   GRANT / REVOKE / TRUNCATE）**直接执行可能返回 InternalError**，需包装成匿名
--   代码块重试。本文件 §1–§4 的语句全部属于这一类。
--
--   🔴 关键技巧：外层用 $w$、内层用 $s$（**两个不同的 dollar tag**）
--      ⇒ 内层语句可以**逐字粘贴，零转义**。
--      官方示例的 `EXECUTE '...'` 写法要求把内层单引号写成 ''，
--      而 §4 的 CREATE FUNCTION 体内本来就含 '' 与 $$ ⇒ 手工转义极易出错。
--
--   §8.1 是模板；§8.2 是**在真 PG 上跑通的演示**（跑在 `_p0demo_t` 上，零污染），
--   用来证明 $w$ / $s$ / $body$ 三层 dollar tag 不冲突、可直接粘。
--   包装成功时只返回 DO（无结果集），然后回到 §5 核对落地结果。
-- ============================================================================

-- ---- 8.1 模板：把「报错的那一条」原样放进 $s$ ... $s$ 之间 ----
--   DO $w$ BEGIN EXECUTE $s$
--     <这里粘贴报错的那条 DDL>
--   $s$; END $w$;
--   （$w$ 与 $s$ 是任意两个**不同**的 dollar tag；内层无需任何转义。）

-- ---- 8.2 演示：证明该模板在真 PG 上可用（跑在临时表上，零污染）----
DROP TABLE IF EXISTS public._p0demo_t;
CREATE TABLE public._p0demo_t (
  cloud_uid text NOT NULL,
  game_uid  text NOT NULL,
  play_at   bigint NOT NULL,
  raw_kv    text NOT NULL DEFAULT '[]',
  PRIMARY KEY (cloud_uid, game_uid, play_at)
);

-- 演示 A：含单引号字面量的 CHECK（对应 §3 的写法）
DO $w$ BEGIN EXECUTE $s$
  ALTER TABLE public._p0demo_t ADD CONSTRAINT _p0demo_text_len
    CHECK (length(coalesce(raw_kv, '')) <= 4096)
$s$; END $w$;

-- 演示 B：体内自带 $$ 的函数（对应 §4 最难包的一条；三层 tag：$w$ / $s$ / $body$）
DO $w$ BEGIN EXECUTE $s$
  CREATE OR REPLACE FUNCTION public._p0demo_fn() RETURNS trigger
  LANGUAGE plpgsql AS $body$
  BEGIN
    RETURN NULL;
  END $body$;
$s$; END $w$;

-- 演示 C：带 REFERENCING 的语句级触发器（对应 §4）
DO $w$ BEGIN EXECUTE $s$
  CREATE TRIGGER _p0demo_guard
    AFTER INSERT ON public._p0demo_t
    REFERENCING NEW TABLE AS newtab
    FOR EACH STATEMENT
    EXECUTE FUNCTION public._p0demo_fn()
$s$; END $w$;

-- ============================================================================
-- §8.3 核对（期望：三行，n 均为 1）
-- ============================================================================
SELECT 'constraint' AS what, count(*) AS n FROM pg_constraint WHERE conname = '_p0demo_text_len'
UNION ALL
SELECT 'function', count(*) FROM pg_proc WHERE proname = '_p0demo_fn'
UNION ALL
SELECT 'trigger',  count(*) FROM pg_trigger WHERE tgname = '_p0demo_guard';

-- ============================================================================
-- §8.4 清理（零残留）
-- ============================================================================
DROP TABLE IF EXISTS public._p0demo_t;
DROP FUNCTION IF EXISTS public._p0demo_fn();
-- ============================================================================
