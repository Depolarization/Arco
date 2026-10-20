-- 2026-10-20 · 旧格式赛季键兼容（服务端兜底，无需改客户端）
--
-- 背景：season_key 由 `7.1-霄练赛季` 改为 `7.1` 后，老客户端（在架的 1.0.0）本地 seasons 表
-- 仍可能是旧键。它把旧键当 p_season 传上来：
--   · `arco_ladder_ranking`：`WHERE season_key = p_season` 匹配不到任何行，
--     PostgREST 返回 **200 + []** ⇒ 用户看到「空榜但不报错」（用户真机复现的现象）。
--   · `arco_submit_ladder_score`：被格式 CHECK 拒掉（23514）⇒ 老用户永远上不了榜。
--
-- 修法：两个函数入口都把 p_season 归一化到第一个 `-` 之前。新键不含 `-`，不受影响。
--
-- 实测（anon，与客户端同姿势）：
--   7.1 → 26 行；7.1-霄练赛季 → 26 行；7.0 → 17 行；7.0-幻演赛季 → 17 行。

-- ① 读榜
CREATE OR REPLACE FUNCTION public.arco_ladder_ranking(p_season text, p_limit integer DEFAULT 100, p_before_score bigint DEFAULT NULL::bigint, p_before_uid text DEFAULT NULL::text, p_include_uid text DEFAULT NULL::text)
 RETURNS TABLE(game_uid text, score bigint, updated_at timestamp with time zone)
 LANGUAGE sql STABLE SECURITY DEFINER SET search_path TO 'public', 'pg_temp'
AS $function$
  with params as (
    select case when position('-' in coalesce(p_season, '')) > 0
                then split_part(p_season, '-', 1)
                else p_season end as season_key
  ),
  rank_page as (
    select s.game_uid, s.score, s.updated_at
      from public.arco_ladder_scores s, params p
     where s.season_key = p.season_key and s.visible = 1
       and (p_before_score is null or (s.score, s.game_uid) < (p_before_score, coalesce(p_before_uid, '')))
     order by s.score desc, s.game_uid asc
     limit least(greatest(coalesce(p_limit, 100), 1), 100)
  ), page as (
    select q.game_uid, q.score, q.updated_at from rank_page q
    union all
    select e.game_uid, e.score, e.updated_at
      from public.arco_ladder_scores e, params p
     where e.season_key = p.season_key and e.visible = 1
       and e.game_uid = p_include_uid
       and not exists (select 1 from rank_page r where r.game_uid = e.game_uid)
  )
  select pg.game_uid, pg.score, pg.updated_at from page pg;
$function$;

-- ② 提交分数（在既有格式校验之前归一化）
--    仅追加一行，其余与 ladder-v3-clamp.sql 相同：
--    p_season := CASE WHEN position('-' in coalesce(p_season,'')) > 0
--                     THEN split_part(p_season,'-',1) ELSE p_season END;
