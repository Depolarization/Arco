-- Arco PG 模式建表（环境 mw-mb1-d0g66zqrs01c46114）
CREATE TABLE public.arco_matches (
  game_uid text NOT NULL,
  level_id text NOT NULL,
  play_at bigint NOT NULL,
  kill integer,
  death integer,
  assist integer,
  result text,
  result_raw integer,
  raw_kv text NOT NULL DEFAULT '[]',
  schema_version integer,
  synced_at bigint,
  cloud_uid varchar(64) NOT NULL,
  PRIMARY KEY (game_uid, level_id, play_at)
);
ALTER TABLE public.arco_matches ENABLE ROW LEVEL SECURITY;
GRANT SELECT, INSERT, UPDATE, DELETE ON public.arco_matches TO authenticated;
CREATE POLICY arco_matches_select_own ON public.arco_matches FOR SELECT TO authenticated USING (cloud_uid = (current_setting('request.jwt.claims', true)::json->>'sub'));
CREATE POLICY arco_matches_insert_own ON public.arco_matches FOR INSERT TO authenticated WITH CHECK (cloud_uid = (current_setting('request.jwt.claims', true)::json->>'sub'));
CREATE TABLE public.arco_level_stats (
  game_uid text NOT NULL,
  level_id text NOT NULL,
  captured_at bigint NOT NULL,
  total_play_seconds bigint,
  last_play_at bigint,
  official_total_matches bigint,
  is_favorited boolean,
  cloud_uid varchar(64) NOT NULL,
  PRIMARY KEY (game_uid, level_id, captured_at)
);
ALTER TABLE public.arco_level_stats ENABLE ROW LEVEL SECURITY;
GRANT SELECT, INSERT, UPDATE, DELETE ON public.arco_level_stats TO authenticated;
CREATE POLICY arco_level_stats_select_own ON public.arco_level_stats FOR SELECT TO authenticated USING (cloud_uid = (current_setting('request.jwt.claims', true)::json->>'sub'));
CREATE POLICY arco_level_stats_insert_own ON public.arco_level_stats FOR INSERT TO authenticated WITH CHECK (cloud_uid = (current_setting('request.jwt.claims', true)::json->>'sub'));
CREATE TABLE public.arco_accounts (
  game_uid text PRIMARY KEY,
  nickname text,
  avatar_type integer,
  avatar_full_key text,
  avatar_thumb_key text,
  fetched_at bigint,
  cloud_uid varchar(64) NOT NULL
);
ALTER TABLE public.arco_accounts ENABLE ROW LEVEL SECURITY;
GRANT SELECT, INSERT, UPDATE, DELETE ON public.arco_accounts TO authenticated;
CREATE POLICY arco_accounts_select_own ON public.arco_accounts FOR SELECT TO authenticated USING (cloud_uid = (current_setting('request.jwt.claims', true)::json->>'sub'));
CREATE POLICY arco_accounts_insert_own ON public.arco_accounts FOR INSERT TO authenticated WITH CHECK (cloud_uid = (current_setting('request.jwt.claims', true)::json->>'sub'));
CREATE TABLE public.arco_seasons (
  season_key text PRIMARY KEY,
  name text NOT NULL,
  version_label text,
  prep_start bigint,
  prep_end bigint,
  play_start bigint,
  play_end bigint,
  show_start bigint,
  show_end bigint,
  whole_start bigint,
  whole_end bigint,
  ann_id bigint,
  source text NOT NULL DEFAULT '',
  parsed_by integer NOT NULL DEFAULT 1,
  captured_at bigint NOT NULL
);
ALTER TABLE public.arco_seasons ENABLE ROW LEVEL SECURITY;
GRANT SELECT, INSERT ON public.arco_seasons TO authenticated;
CREATE POLICY arco_seasons_select_all ON public.arco_seasons FOR SELECT TO authenticated USING (true);
CREATE POLICY arco_seasons_insert_official ON public.arco_seasons FOR INSERT TO authenticated WITH CHECK (ann_id IS NOT NULL AND parsed_by >= 1);
-- 验证
SELECT tablename FROM pg_tables WHERE schemaname='public' ORDER BY tablename;
