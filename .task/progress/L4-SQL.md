status: done
owner: L4-SQL
files: [.agent_work/ladder-v2.sql, .agent_work/ladder-init.sql]
evidence:
  - "行数：ladder-v2.sql = 893 行 / ladder-init.sql = 492 行（python 二进制计数，LF 无 CRLF）"
  - "静态检查（.agent_work/l4_sqlcheck.py）：ladder-v2 dollar-tag $mig$/$nn$/$chk$/$t$ 各 2 次、$$ 8 次（偶数）；括号平衡 ( = 0、[ = 0；ladder-init $init$/$verify$ 各 2 次，括号平衡。'无分号行' 全部为续行/DO 块内部语句，人工核对无缺分号的语句。"
  - "算分四分支对齐（写在 ladder-init.sql §1 对照表 + §3.1 注释 + §2/§3.2 递归 CTE）：WIN=result_raw 1→+80；LOSE=2→score<800?0:-20；UNFINISHED=3→-80；其他/NULL→0"
  - "FIRST_TRACKED_SEASON_START_SCORE 已核实 = 1100（RankTables.kt L32）"
  - "TIER_BASE=[0,400,800,1300,1800,2400,3000]、TIER_MAX_STAR=[3,3,4,4,5,5,999]、继承表 30 条逐星穷举 + tier6 短路(2,3)（RankTables.kt L16/L22、RankInherit.kt L18-71、RankLocate.kt L17-32）"
  - "🔴 线上只读实测（PostgREST，零写入）：arco_matches **无 result / 无 synced_at / 无 level_id / 无 raw_kv 列**，实际列 = cloud_uid,game_uid,play_at,kill,death,assist,result_raw,schema_version,arco_added_at ⇒ ladder-init 改用 result_raw；ladder-v2 §2.1 的 ① synced_at 用动态 SQL + EXCEPTION undefined_column 守卫（否则每次上报都 42703）"
  - "🔴 result_raw 分布（5190 行全量）：1=2243, 2=1961, 0=951, 3=35（无 NULL、无越界）；映射权威 LevelFieldMapping.kt L23-29"
  - "grep 确认 visible 谓词：ladder-v2 全部为 = 1 / = 0 / IN (0,1)（L135 索引、L353/L367 ranking、L543 断言、L691 造数），无裸布尔用法；仅迁移段 L91 USING (CASE WHEN visible THEN 1 ELSE 0 END) 与 L103/L106 IS NULL 兜底保留布尔语义（迁移前/迁移中，合理）。ladder-init 仅 L328 写入 1、L483/484 FILTER = 1/= 0。"
  - "参考实现交叉验证（.agent_work/l4_sim_ref.py，只读拉取 5190 行 + Python 复刻 Kotlin 逐局模拟）：应产出 26 玩家 × 2 赛季 = 52 行；冠军 7.1 榜首 107521984 end=10620（start 500/delta 10120），最低 220425281 end=660；全部落在 CHECK 0..1000000 内；26 个 game_uid 与 arco_accounts 完全一一对应"
blockers: []
summary: 交付 ladder-v2.sql（visible→smallint 01 码 + boolean 兼容重载 + updated_at 三级回退 + 11 组自测）与 ladder-init.sql（result_raw 口径逐局模拟 52 行回填 + 只读预演段 + 两套实现交叉校验）。无写操作，v1 未动。
updated: 2026-10-18T20:05:00

## 🔴 待主代理核实
1. **arc_matches 无 synced_at 列**（派单假设有）⇒ ① 号回退在线上不可用，实际全部走 ② accounts.fetched_at。已按派单实现并加列存在性守卫。**反对意见**：fetched_at 是「账号档案被取到」的时刻，与「对局上传时间」无因果关系，可能早也可能晚；云侧 `arco_matches.arco_added_at`（毫秒，服务端入库时刻）语义更贴。建议 v3 改用 max(arco_added_at)/1000，或给对局行加显式 uploaded_at 列。
2. arco_matches 无 result 文本列、也无 level_id ⇒ result_raw 映射按唯一关卡映射（levelId 7027512957 / schemaVersion 2）套用。若将来新增第二个关卡映射，必须先给 arco_matches 补 level_id。
3. 未确认：arco_matches 主键是否为 (game_uid, play_at)（脚本按 play_at 在玩家内唯一来定排序；两赛季窗口不重叠，故一局只属一个赛季）。
4. 两个赛季 play_start 不相同 ⇒ 口径 1 的 season_key tiebreak 当前不生效（仅保证确定性）。
5. 未确认 live visible 列当前类型（PostgREST 无法读系统目录）⇒ §6 只读预检段需主代理执行确认。
6. ladder-init §3.0 备份段需在**独立已提交事务**里跑（临时表会被末尾 ROLLBACK 一起回滚）。
