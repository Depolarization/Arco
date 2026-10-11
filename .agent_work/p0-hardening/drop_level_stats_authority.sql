-- 批2/C · arco_level_stats 再瘦身：官方总时长/总局数不落云端（用户裁决）
-- 本地保留（展示 + 同步哨兵）；展示层读本地 level_stats（同步链刷新）。
ALTER TABLE public.arco_level_stats DROP COLUMN IF EXISTS total_play_seconds;
ALTER TABLE public.arco_level_stats DROP COLUMN IF EXISTS official_total_matches;

DO $$
BEGIN
  IF EXISTS (SELECT 1 FROM information_schema.columns
             WHERE table_schema='public' AND table_name='arco_level_stats'
               AND column_name IN ('total_play_seconds','official_total_matches'))
  THEN RAISE EXCEPTION 'level_stats authority columns still present'; END IF;
END $$;
