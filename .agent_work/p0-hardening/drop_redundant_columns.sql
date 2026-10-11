-- 批2/A 数据架构修复 · 云侧 migration（幂等性由列存在性检查保证）
-- 前提（已现场核实 2026-10-11）：
--   * 三表无任何 PK 约束/CHECK/FK 引用 level_id 或资料列（PK 均为 unique index：cloud_uid/game_uid/…）
--   * arco_public_games 视图引用 a.nickname/a.avatar_type/a.avatar_thumb_key ⇒ 必须重建
--   * 三条 guard 触发器只做行数闸（arco_guard_stmt），不引用被删列 ⇒ 不动
--   * RLS policy 只用 current_setting jwt sub ⇒ 不动

-- 1) 先重建视图（视图依赖 arco_accounts 资料列，必须先解除依赖，否则 DROP COLUMN 报 2BP01）
CREATE OR REPLACE VIEW public.arco_public_games AS
SELECT m.play_at, m.game_uid, m.result
FROM public.arco_matches m;

-- 2) 去 level_id（全库恒 7027512957，纯冗余）
ALTER TABLE public.arco_matches      DROP COLUMN IF EXISTS level_id;
ALTER TABLE public.arco_level_stats  DROP COLUMN IF EXISTS level_id;

-- 2) arco_accounts 瘦身：资料不落库，展示按 UID 拉 creator/home_info
ALTER TABLE public.arco_accounts     DROP COLUMN IF EXISTS nickname;
ALTER TABLE public.arco_accounts     DROP COLUMN IF EXISTS avatar_type;
ALTER TABLE public.arco_accounts     DROP COLUMN IF EXISTS avatar_full_key;
ALTER TABLE public.arco_accounts     DROP COLUMN IF EXISTS avatar_thumb_key;

-- 3) 回归断言
DO $$
BEGIN
  IF EXISTS (SELECT 1 FROM information_schema.columns
             WHERE table_schema='public' AND column_name='level_id'
               AND table_name IN ('arco_matches','arco_level_stats'))
  THEN RAISE EXCEPTION 'level_id still present'; END IF;
  IF EXISTS (SELECT 1 FROM information_schema.columns
             WHERE table_schema='public' AND table_name='arco_accounts'
               AND column_name IN ('nickname','avatar_type','avatar_full_key','avatar_thumb_key'))
  THEN RAISE EXCEPTION 'account profile columns still present'; END IF;
  IF (SELECT count(*) FROM pg_views WHERE schemaname='public' AND viewname='arco_public_games'
      AND definition LIKE '%nickname%') > 0
  THEN RAISE EXCEPTION 'view still references nickname'; END IF;
END $$;
