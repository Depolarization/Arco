-- 补录「7.0-幻演赛季」（ManualSeasonSeed 逐字节同构，幂等 ON CONFLICT）
-- 边界出处：ARCO-段位系统-数据获取技术文档.md §5.3.1（官方公告 miyoushe/ys/article/77349672）
INSERT INTO arco_seasons
  (season_key, name, version_label, prep_start, prep_end, play_start, play_end,
   show_start, show_end, whole_start, whole_end, ann_id, source, parsed_by, captured_at)
VALUES
  ('7.0-幻演赛季', '幻演赛季', '7.0',
   1786485600, 1786586340, 1786586400, 1790020740,
   1790020800, 1790118000, 1786485600, 1790118000,
   NULL, 'manual_seed', 0, 1786485600000)
ON CONFLICT (season_key) DO NOTHING;
