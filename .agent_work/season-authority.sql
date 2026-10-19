-- =====================================================================
-- 赛季服务端权威化 · 第 1 阶段（2026-10-19）
-- 目标表：public.arco_seasons
--
-- 背景
--   arco_seasons 是**全局**表（不是 per-user），而此前 anon / authenticated 都持有
--   INSERT/UPDATE/DELETE/TRUNCATE ⇒ **任意登录用户可改掉所有人的赛季日历**（含清空）。
--   正确的终态是「单一写者」：GitHub Actions 用 service_role 写，其余角色只读。
--
-- 为什么分两阶段
--   赛季数据目前由**客户端**解析官方公告后上传（CloudBaseGateway.uploadNew 里的
--   eligibleSeasons）。如果现在直接收回 INSERT，每次上传都会因 42501 抛错，
--   而 matches 已经先在同一个事务单元里写进去了 ⇒ 上传返回 ok=false、pendingMatches 排不空，
--   反而把主同步链路搞坏；同时新赛季将无人写入（停在占位赛季）。
--   ⇒ 顺序必须是：①workflow 上线（service_role 写） → ②客户端停写 → ③收回 INSERT/UPDATE。
--
-- 本阶段做什么（安全、可立即上线、不破坏现有客户端）
--   ① 收回 DELETE / TRUNCATE / REFERENCES / TRIGGER（客户端从不删赛季，零功能影响）
--   ② 加 BEFORE INSERT OR UPDATE 守卫：窗口必须自洽、不许与其它赛季重叠、ann_id 不许回退、
--      season_key 不许改、不许凭空造一年后的赛季
--   ③ 预留 service_role 专用 RPC arco_admin_upsert_season（给 workflow 用）
--
-- 🔴 守卫函数是 SECURITY INVOKER（默认），这样 current_user = 真实调用角色；
--    若写成 SECURITY DEFINER，current_user 会变成函数属主，角色判断全部失效。
-- 🔴 触发器函数里的变量名一律加 v_ 前缀，表引用一律带别名 s —— plpgsql 变量会遮蔽列名的坑。
-- =====================================================================

-- ── ① 收回删除类权限 ────────────────────────────────────────────────
REVOKE DELETE, TRUNCATE, REFERENCES, TRIGGER ON public.arco_seasons FROM anon, authenticated;

-- ── ② 守卫函数 ──────────────────────────────────────────────────────
CREATE OR REPLACE FUNCTION public.arco_seasons_guard()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
  v_span  bigint;
  v_now   bigint := extract(epoch FROM now())::bigint;
BEGIN
  IF TG_OP = 'DELETE' THEN
    RAISE EXCEPTION 'arco_seasons: 赛季表禁止删除（只许前向新增/更新）' USING ERRCODE = '42501';
  END IF;

  -- 键不可改
  IF TG_OP = 'UPDATE' AND NEW.season_key IS DISTINCT FROM OLD.season_key THEN
    RAISE EXCEPTION 'arco_seasons: season_key 不可修改（% → %）', OLD.season_key, NEW.season_key
      USING ERRCODE = '23514';
  END IF;

  -- 整体窗口必须存在且长度合理（实测官方节奏 = 42 天，留 20~70 天容差）
  IF NEW.whole_start IS NULL OR NEW.whole_end IS NULL THEN
    RAISE EXCEPTION 'arco_seasons: whole_start / whole_end 不能为空' USING ERRCODE = '23514';
  END IF;
  v_span := NEW.whole_end - NEW.whole_start;
  IF v_span < 20 * 86400 OR v_span > 70 * 86400 THEN
    RAISE EXCEPTION 'arco_seasons: 赛季全长异常（% 秒，应 20~70 天）', v_span USING ERRCODE = '23514';
  END IF;

  -- 子区间必须落在整体窗口内、且前后有序（缺失段允许为 NULL）
  IF NEW.prep_start IS NULL OR NEW.prep_end IS NULL
     OR NEW.play_start IS NULL OR NEW.play_end IS NULL
     OR NEW.show_start IS NULL OR NEW.show_end IS NULL THEN
    RAISE EXCEPTION 'arco_seasons: prep/play/show 三段均不可为空' USING ERRCODE = '23514';
  END IF;
  IF NOT (NEW.whole_start <= NEW.prep_start
          AND NEW.prep_start <= NEW.prep_end
          AND NEW.prep_end   <= NEW.play_start
          AND NEW.play_start <= NEW.play_end
          AND NEW.play_end   <= NEW.show_start
          AND NEW.show_start <= NEW.show_end
          AND NEW.show_end   <= NEW.whole_end) THEN
    RAISE EXCEPTION 'arco_seasons: 子区间顺序非法（须 whole_start ≤ prep ≤ play ≤ show ≤ whole_end）'
      USING ERRCODE = '23514';
  END IF;

  -- 与其它赛季不得重叠（相邻无缝是合法的：whole_start == 对方 whole_end 不算重叠）
  IF EXISTS (
    SELECT 1 FROM public.arco_seasons s
    WHERE s.season_key <> NEW.season_key
      AND NEW.whole_start < s.whole_end
      AND NEW.whole_end   > s.whole_start
  ) THEN
    RAISE EXCEPTION 'arco_seasons: 窗口 % ~ % 与其它赛季重叠', NEW.whole_start, NEW.whole_end
      USING ERRCODE = '23514';
  END IF;

  -- 不许凭空造远期赛季（官方提前公告窗口以周计）
  IF NEW.whole_start > v_now + 90 * 86400 THEN
    RAISE EXCEPTION 'arco_seasons: whole_start 超前当前时间 90 天以上，拒绝写入' USING ERRCODE = '23514';
  END IF;

  -- ann_id 只能前进（防止用旧公告把已修正的赛季回滚）
  IF TG_OP = 'UPDATE' AND OLD.ann_id IS NOT NULL
     AND (NEW.ann_id IS NULL OR NEW.ann_id < OLD.ann_id) THEN
    RAISE EXCEPTION 'arco_seasons: ann_id 不许回退（% → %）', OLD.ann_id, NEW.ann_id
      USING ERRCODE = '23514';
  END IF;

  -- 声明来源为 OFFICIAL 就必须带公告 id
  IF NEW.source = 'OFFICIAL' AND NEW.ann_id IS NULL THEN
    RAISE EXCEPTION 'arco_seasons: source=OFFICIAL 必须带 ann_id' USING ERRCODE = '23514';
  END IF;

  RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_arco_seasons_guard ON public.arco_seasons;
CREATE TRIGGER trg_arco_seasons_guard
  BEFORE INSERT OR UPDATE ON public.arco_seasons
  FOR EACH ROW EXECUTE FUNCTION public.arco_seasons_guard();

-- ── ③ 给 workflow 用的唯一写入口（service_role only）────────────────
-- workflow 用 service_role key 调它；不直接对表 INSERT，好处是：换实现时不用改 workflow。
-- 幂等：同一 season_key 重复写 = 覆盖（parsed_by 递增表示解析器版本）。
CREATE OR REPLACE FUNCTION public.arco_admin_upsert_season(
  p_season_key   text,
  p_name         text,
  p_version      text,
  p_prep_start   bigint,
  p_prep_end     bigint,
  p_play_start   bigint,
  p_play_end     bigint,
  p_show_start   bigint,
  p_show_end     bigint,
  p_whole_start  bigint,
  p_whole_end    bigint,
  p_ann_id       bigint,
  p_parsed_by    integer
) RETURNS text
LANGUAGE plpgsql
SET search_path = public, pg_temp
AS $$
BEGIN
  INSERT INTO public.arco_seasons (
    season_key, name, version_label,
    prep_start, prep_end, play_start, play_end, show_start, show_end,
    whole_start, whole_end, ann_id, source, parsed_by, captured_at
  ) VALUES (
    p_season_key, p_name, p_version,
    p_prep_start, p_prep_end, p_play_start, p_play_end, p_show_start, p_show_end,
    p_whole_start, p_whole_end, p_ann_id, 'OFFICIAL', p_parsed_by,
    extract(epoch FROM now())::bigint
  )
  ON CONFLICT (season_key) DO UPDATE SET
    name          = EXCLUDED.name,
    version_label = EXCLUDED.version_label,
    prep_start    = EXCLUDED.prep_start,
    prep_end      = EXCLUDED.prep_end,
    play_start    = EXCLUDED.play_start,
    play_end      = EXCLUDED.play_end,
    show_start    = EXCLUDED.show_start,
    show_end      = EXCLUDED.show_end,
    whole_start   = EXCLUDED.whole_start,
    whole_end     = EXCLUDED.whole_end,
    ann_id        = EXCLUDED.ann_id,
    source        = EXCLUDED.source,
    parsed_by     = EXCLUDED.parsed_by,
    captured_at   = EXCLUDED.captured_at;

  RETURN 'ok:' || p_season_key;
END;
$$;

-- 🔴 权限：先撤 PUBLIC 再撤角色（PUBLIC 默认 EXECUTE，只撤角色会静默无效）
REVOKE ALL ON FUNCTION public.arco_admin_upsert_season(
  text, text, text, bigint, bigint, bigint, bigint, bigint, bigint, bigint, bigint, bigint, integer
) FROM PUBLIC;
REVOKE ALL ON FUNCTION public.arco_admin_upsert_season(
  text, text, text, bigint, bigint, bigint, bigint, bigint, bigint, bigint, bigint, bigint, integer
) FROM anon, authenticated;

-- ── 校验（人工核对用；DO 块 + RAISE EXCEPTION 才能看到中间值）──────────
DO $$
DECLARE
  v_anon_del boolean;
  v_auth_ins boolean;
  v_has_trg  boolean;
BEGIN
  SELECT has_table_privilege('anon',  'public.arco_seasons', 'DELETE') INTO v_anon_del;
  SELECT has_table_privilege('authenticated', 'public.arco_seasons', 'INSERT') INTO v_auth_ins;
  SELECT EXISTS (
    SELECT 1 FROM pg_trigger WHERE tgname = 'trg_arco_seasons_guard' AND NOT tgisinternal
  ) INTO v_has_trg;
  RAISE EXCEPTION 'CHECK anon_del=% auth_ins=% trg=%', v_anon_del, v_auth_ins, v_has_trg;
END $$;
