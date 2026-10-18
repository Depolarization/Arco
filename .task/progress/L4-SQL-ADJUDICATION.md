# L4-SQL · 主代理裁决（2026-10-18 19:12，用户确认）

> 本文件独立于探针，探针被覆盖也不会丢。**优先级高于派单原文**，冲突时以本文件为准。

## 裁决 1 · `updated_at` 口径改为 `play_at`（派单 §2 作废）

**派单原文那套三段回退（`max(synced_at)` → `arco_accounts.fetched_at` → `now()`）全部作废。**

原因（主代理已用 DB 直连核实）：
- `arco_matches` **实际只有 9 列**：`cloud_uid, game_uid, play_at, kill, death, assist, result_raw, schema_version, arco_added_at`
- **没有 `result`、没有 `synced_at`、没有 `level_id`、没有 `raw_kv`**（`ARCO-云侧数据精简方案-2026-10-14.md` 已 DROP 掉）
- `arco_added_at` 是**服务端入库时刻**（`p0-hardening.sql:42` `DEFAULT (extract(epoch FROM now())*1000)`，毫秒），
  同一个 10 分钟上行批次里所有行**共享同一时刻** ⇒ 它衡量的是「上传批次」，不是「最后一场对局」。

**新口径（用户 2026-10-18 明示）：**

> `updated_at` = 「该玩家**最后一局对局记录的游玩时间**」= `max(arco_matches.play_at)`（epoch **秒**，转 timestamptz）

用户原话：「由于玩家最后上传时间缺失，所以将其上传的对局数据中，最后一局对局记录的游玩时间用于填充最后更新时间，应用内判断同玩者的机制依赖的就是时间戳，所以每一场对局必定是有对应的时间的，按这个时间即可。」

实现要点：
- `arco_submit_ladder_score` 内：
  ```sql
  SELECT max(m.play_at) INTO v_last_play
    FROM public.arco_matches m WHERE m.game_uid = v_uid;
  -- v_last_play 为 NULL（该玩家尚无对局）⇒ 回退 now()
  INSERT ... updated_at = COALESCE(to_timestamp(v_last_play), now())
  ON CONFLICT ... DO UPDATE SET score = EXCLUDED.score,
                                updated_at = EXCLUDED.updated_at
  ```
- 🔴 **`ON CONFLICT` 的 `WHERE s.updated_at <= now()` 单调条件保留但要重新推敲**：
  新语义下 `updated_at` 是 `play_at`（过去时刻），不再是到达时刻。
  若保留「只允许更新到更晚的 updated_at」会导致**分数更新被丢弃**（旧 play_at 永远小于新 play_at 的可能是常态，但同一批次相等时 `<=` 成立）。
  ⇒ 改为：**分数总是覆盖，`updated_at` 取 `GREATEST(旧值, 新的 max(play_at))`**，并在注释里写明为何不再用时间单调来判权重。
- `arco_set_ladder_visibility` 仍然**不碰 `updated_at`**（v1 的既有裁决，继续遵守）。

## 裁决 2 · 初始化脚本的定位（用户确认）

`ladder-init.sql` 是**一次性运维脚本**，不是产品交付物：
- 头部注释必须写明「本脚本只执行一次，跑完归档；**不写入任何生产代码、不进 App 交付物**」
- 回填数据源 = `arco_matches` 全表（服务端视角，App 拿不到别人的分，所以回填只能在服务端做）
- `updated_at` 同样按裁决 1 用 `max(play_at)`

## 裁决 3 · `arco_added_at` 可以留作参考，但不得用于 `updated_at`

若你想在只读预演段里**并列展示** `max(arco_added_at)`，用于主代理核对「入库时刻 vs 游玩时刻差多少」，可以。
但**写入 `updated_at` 的必须且只能是 `max(play_at)`**。

## 已有事实（勿再查证）

- `arco_matches` 5190 行，`arco_added_at` 无 NULL，范围 1791911847655 ~ 1792289299716（毫秒）
- `play_at` 范围 1789483229 ~ 1792261412（秒）
- `result_raw` 分布：1=WIN 2243 / 2=LOSE 1961 / 0=FINISHED 951 / 3=UNFINISHED 35
- `FIRST_TRACKED_SEASON_START_SCORE = 1100`（`RankTables.kt:32`，已核实）
- 两个赛季：`7.0-幻演赛季` play_start=1786586400 play_end=1790020740；`7.1-霄练赛季` play_start=1790215200 play_end=1793649540
- ⚠️ 注意：`7.0` 的 `play_end=1790020740` **早于** `arco_matches` 的 `min(play_at)=1789483229`？不，1789483229 < 1790020740，落在区间内。
  但 `play_at` 最大值 1792261412 属于 `7.1`（区间 1790215200~1793649540）⇒ 两个赛季都有数据。
  **你必须自己核一遍每个赛季的行数分布，写进预演段。**
