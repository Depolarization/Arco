# Arco 1.2.0 / vc69 新关卡迁移 · 施工与真机验收记录（2026-12-13）

> 上游口径：`docs/ARCO-元素战争猛弓-新关卡迁移影响评估-2026-12-13.md`（v5，已冻结）。
> 本文件只记录**实际执行了什么、拿什么证据证明成立、还有什么没做**，不重复该报告的论证。
> 分支：`migrate/level-33023432589`（从 `master` 切出）。设备：Redmi K30 5G `2162f16c`。

---

## 1. 结论

新关卡 `33023432589`（元素战争：猛弓！）的客户端接线、热度读面切换、赛季数据源修正、`is_favorited`
停止上行，全部按冻结报告落地；**后端旧的 55 行热度已导出归档并清空，匿名只读视图 `arco_heat_public`
已上线，读 RPC 已删除，写 RPC 已参数化**。K30 真机从 vc68 覆盖安装到 vc69 后：新关卡 3 局正常入库、
新旧逐局按 playAt 合并、旧 `.arco` 备份导入无重复无丢数据、热度只剩新关卡 12-13 单点、赛季倒计时在
**展示期正确整段省略且不回退官方字段**、首页版式与 vc68 像素级一致、crash 缓冲区与安装前逐字节一致。

**唯一尚未完成的是必须由人/必须联网 GitHub 完成的三件事**：①`heat-sample.yml` 推到默认分支（此前热度
采样停摆但不污染）；②发版清单 `arco-update.json` + `.sig` + Release（需私钥签名）；③开闸三连
（`ARCO_MIN_BUILD=69`、轮换 JWT 签名密钥、`DROP COLUMN is_favorited`），三者必须在 vc69 真的能换票之后，
顺序反了会把线上 vc68 一起锁死。

---

## 2. 提交清单（本分支 7+1 个提交）

| # | 提交 | 内容 |
|---|---|---|
| 1 | `feat(level)` | `LEVEL_ID` → `33023432589`；`LEVEL_FIELD_MAPPINGS` 增新关卡；`LevelFullInfoClient` 改引用唯一常量；新增 `LevelFieldMappingTest` |
| 2 | `fix(sync)` | 删除 `play_probe` 的 90s 缓存复用；删 `PROBE_MIN_INTERVAL_MS`；`ProbeDecision` 注释修正（f5 可下降）+ 2 条测试 |
| 3 | `feat(heat)` | DAO 按 `levelId` 过滤 + `clearAll()`；`HeatRepository` 代际自愈 + 显式 levelId；读面改 `GET /arco_heat_public`；新增 `HeatRepositoryTest` |
| 4 | `feat(rank)` | 赛季倒计时主源 `SeasonEntity.playEnd`，官方字段仅 `>0` fallback，展示期置 null；5 条单测 |
| 5 | `chore(cloud)` | 停止上行 `is_favorited`（列保留，删列留下一步） |
| 6 | `feat(ui)` | `rate_pending`=「统计中」+`TrendCardScaffold.emptyTextRes`（**独立可 cherry-pick**） |
| 7 | `release` | `1.2.0 / vc69`；`heat-sample.yml` 改新 GUID + 传 `p_level_id` |
| 8 | `docs` | 本文件 + 后端切关回执 + 三份既有文档的赛季口径同步 |

`0` 处改动擦到 `RankScreen.kt`、`HomeScreen.kt` 或任何布局文件；`strings.xml` 只增 `rate_pending` 一条。

---

## 3. 后端切关（已执行并独立复验）

| 对象 | 变更 | 复验结果 |
|---|---|---|
| `arco_level_heat` | 55 行旧关卡数据先导出归档，再 `DELETE` | **1 行**，`level_id='33023432589'`，`level_id<>新关卡` 计数 0 |
| `arco_level_heat_bak_20261213` | `CREATE TABLE AS` 备份 + `REVOKE` | 55 行；anon 读取 **401 (42501)** |
| `arco_heat_public`（新视图） | 只暴露 `sampled_day / hot_score / good_rate_pct`，`GRANT SELECT TO anon` | anon GET **200** + 1 行；anon 读基表 **401** |
| `arco_heat_series`（读 RPC） | `DROP FUNCTION` | `pg_proc` 计数 0；anon POST **404 PGRST202** |
| `arco_sample_heat`（写 RPC） | `level_id` 由硬编码改为**必填参数** `p_level_id` | 只剩 6 参版本；模拟旧 workflow 的 5 参调用 → **404**，基表未被污染 |
| `arco_friend_level_reports` | 全量导出归档（该表无 `level_id` 列，不回灌） | 1,730 行 / 36 个 `cloud_uid` / 237 个 `friend_uid` |
| 写通路自证 | 抓取新关卡官方详情后调一次写 RPC | 新关卡 1 条采样：2026-12-13 / `hot_score=54` / `good_rate_pct=null`（官方 `--`，未写 0） |

**为什么写 RPC 要做成「必填参数」而不是只把常量改掉**：本机到 `github.com` 不通，无法 disable/修改线上
workflow。若只改常量，仍在每天 05:05 UTC 跑的旧 workflow 会把**旧关卡的热度值写进新关卡行**（静默污染，
且次日才发现）。改成必填 `p_level_id` 后，旧调用直接 404、写不进去 —— **停摆优于污染**；等
`heat-sample.yml` 推到默认分支，采样自动恢复。

> 偏差登记：这是对冻结报告 §5.2「改硬编码常量，**或**改为从参数传入」中后一种的采用，理由如上。

---

## 4. 客户端六项改造与证据

| 项 | 实现要点 | 证据 |
|---|---|---|
| 关卡 GUID | 常量单源 + 新 mapping（f2=结果，kv 击杀/击败/阵亡/助攻）+ `LevelFieldMappingTest` | `sync_log`：12:50:29 起 `levelId=33023432589`，`fetched=3 / inserted=3 / ok=1`；逐局记录三行 K/D/A 与官方一致（2/4/6、9/1/4、7/3/2） |
| 首刷不被吞 | 删 90s 缓存复用，每次非 force 同步实发一次 `levels/play_time` | `play_probe` 单行已刷新为 (1797091706, 1268s)；官方 `played_cnt=3`、`totalPlaySeconds=1268` 已入库 |
| 热度自愈 | `heatCacheLevelId` 代际标记 → 不一致即 `clearAll()`；落库显式 levelId；DAO 按 levelId 过滤 | 真机 `level_heat` 表**只剩 1 行**（新关卡 12-13 / 54 / null），旧 55 行已物理清除；DataStore `arco_settings` 中 `heat_cache_level_id = "33023432589"`（bin:`…evel_id\x12\r*\x0b33023432589`），证明「清空 + 改写标记」这一次真的执行过 |
| 热度读面 | `GET /rest/v1/arco_heat_public?select=sampled_day,hot_score,good_rate_pct` | 首页热度趋势只画 12-13 单点、y 轴 54，摘要「记录以来热度 54。仅 1 天记录，暂无法对比变化。」；无 268 / 68 旧曲线 |
| 赛季数据源 | `playEnd` 主源 → 展示期 null → 官方 `>0` 才 fallback；不用 `wholeEnd` | 见 §5-C4（真机把 `playEnd` 拨到过去实测） |
| `is_favorited` | 停止上行；下行恒 null | 云端 `arco_level_stats` 最新一行（12:51:02，新客户端）`is_favorited=null`，旧行仍 `true`；3 条新关卡对局已落云（`play_at` 1797090652/124/706） |

---

## 5. K30 真机验收（高风险项逐条）

| 编号 | 期望 | 实测 | 证据 |
|---|---|---|---|
| **C1 后端健康** | 视图 200 且只有新关卡；RPC 404；anon 读不到基表 | 全部成立 | §3 表 + `backend_cutover_evidence.txt` |
| **C2 数据合并（云端/本地）** | 661 场（旧）+ 3 场（新）逐局共存，不互相覆盖 | 首页 **场次 664**、胜 345 / 败 316 / 未完成 3；DB `matches` 中 UID 2619****14 共 848 行（345 WIN / 316 LOSE / 184 FINISHED / 3 UNFINISHED） | `k30_post_06.png`、DB 取证 |
| **C3 旧备份导入合并** | 旧 GUID 下导出的 `.arco` 导入后不重复、不丢新数据 | 导入前后 `matches` 总数 10,901、该账号 848 行、分布完全一致；3 条新关卡对局仍在 | `arco_backup_7027512957_20261213.arco`、导入前后 DB 取证、`ui_importdlg.xml`（「该文件另含 3 个账号的数据，本次不会导入」多账号护栏生效） |
| **C4 赛季展示期** | `playEnd` 已过 ⇒ 整段省略，且**不回退**官方 140,819 秒 | 把 `playEnd` 拨到 1 小时前：`覆音赛季 · 7.2`（**「距赛季结束」整段消失**）；恢复后回到 `… · 距赛季结束 1 天` | `k30_season_showperiod.png` / `k30_season_restored.png` |
| **C5 新关卡曲线** | 新关卡独立曲线（或空态），不出现旧关卡形态 | 单点 12-13 = 54，x 轴从 12-13 起算 | `k30_post_09_heat3.png` |
| **C6 前端版式不变** | 与 vc68 首页一致；无「统计中」（RateCard 仍隐藏） | 总览 6 格 + 净胜/KDA + 总/场均 K/D/A + 胜负条布局与安装前一致；首页无新文案 | `k30_pre_02_home.png` vs `k30_post_06.png` |
| **C7 稳定性** | crash 缓冲区无新增；无 ANR | 安装前 0 B、安装后 0 B（逐字节一致） | `k30_crash_before.txt` / `k30_crash_final.txt` |
| **C8 版本** | 1.2.0 / vc69，同证书可覆盖安装 | `versionCode=69 versionName=1.2.0`，签名证书 `2a7a0b6e…0a9d80`（CN=Arco）；HEAD 构建 5,064,914 B / SHA-256 `7E29DC9B5C2326F9D7E22A04ECD6639DE8384318F88617EDEEF5CCA4768624E8`，装回设备后首页数字与 C2 完全一致、crash 缓冲区仍 0 B | `aapt2 dump badging` / `apksigner verify` |
| **C9 单测** | 全绿 | `:shared:desktopTest` **883** + `:app:testDebugUnitTest` **57** = **940 项，0 失败**（较 vc68 基线 923 增 17） | `gradle_test_2.log` |

### 已知环境坑（下次别重踩）

- `adb shell input` 被 ROM 拒绝（`INJECT_EVENTS`）⇒ 必须 `su -c 'input tap x y'`。
- 屏幕会自行熄灭，screencap 得到的是 10,197B 纯白图；**每次截屏前 `su -c 'input keyevent KEYCODE_WAKEUP'` + 等 400–700ms**，或先看 `dumpsys power | grep mWakefulness`。
- `adb install` 报 `INSTALL_FAILED_USER_RESTRICTED` ⇒ 用 `adb push` + `su -c 'pm install -r -d'`。
- SAF 导入的「下载内容」根目录报「暂时无法加载内容」⇒ 点左上「显示根目录」→「Redmi K30 5G」→ 内部存储 → `Download`。
- 设备无 `sqlite3`；查 DB 用 `su -c cp` 到 `/sdcard` 再 `adb pull`，本机 Python `sqlite3` 打开（连同 `-wal` 一起拉）。

---

## 6. 未完成（需要人或需要 GitHub 网络）

1. **`heat-sample.yml` 推到默认分支** —— 在此之前热度采样停摆（写入被 404 挡住，不会污染）。这是恢复每日采样的唯一动作。
2. **发版清单与签名** —— `arco-update.json`（`1.2.0 / 69 / force=true`）+ `.sig` 需 K1 私钥签名，`.sig` 先推。本次**未改**这两个文件，避免出现无签名/错签名的清单把线上更新打坏。
3. **开闸三连（顺序不可反）** —— ①确认 vc69 能换票；②`ARCO_MIN_BUILD=69` + 轮换 JWT 签名密钥（旧版换票 503、旧票 401）；③`ALTER TABLE public.arco_level_stats DROP COLUMN is_favorited`（此时旧版已写不进来）。
4. **备份表清理** —— `arco_level_heat_bak_20261213` 确认无需回滚后再删。

---

## 7. 回滚

- 客户端：`git revert` 上述提交即可；DB 未做 Room 版本迁移（`level_heat` / `matches` schema 未变），旧版 APK 可直接覆盖安装、数据不丢。
- 后端：`arco_level_heat` 从 `arco_level_heat_bak_20261213` 回灌（`INSERT ... SELECT`），`heat-sample.yml`/写 RPC 改回即可；`arco_heat_series` 若旧版仍需读，按下例重建：

```sql
CREATE OR REPLACE FUNCTION public.arco_heat_series(p_days integer DEFAULT 30)
RETURNS TABLE (sampled_day date, hot_score integer, good_rate_pct numeric)
LANGUAGE sql SECURITY DEFINER SET search_path TO 'public','pg_temp' AS $$
  SELECT sampled_day, hot_score, good_rate_pct FROM public.arco_level_heat
  WHERE sampled_day >= current_date - greatest(p_days, 1) ORDER BY sampled_day ASC;
$$;
GRANT EXECUTE ON FUNCTION public.arco_heat_series(integer) TO anon;
```

---

## 8. 证据清单（绝对路径）

导出与运维留档（`.agent_work/` 已 gitignore）：

- `D:\AndroidStudioProjects\Arco\.agent_work\m1\20261213\heat_7027512957_20261213.csv` / `.json`（55 行）
- `D:\AndroidStudioProjects\Arco\.agent_work\m1\20261213\friend_topology_7027512957_20261213.json`（1,730 行）
- `D:\AndroidStudioProjects\Arco\.agent_work\m1\20261213\arco_backup_7027512957_20261213.arco`（旧 GUID 下的导出，SHA-256 `1DA41580…57F4C72`）
- `D:\AndroidStudioProjects\Arco\.agent_work\m1\20261213\backend_cutover.sql` / `backend_cutover_evidence.txt`
- `D:\AndroidStudioProjects\Arco\.agent_work\m1\20261213\gradle_test_2.log`（940 项全绿）

真机截图（同名目录）：`k30_pre_02_home.png`（迁移前）、`k30_final_home.png`（HEAD APK 首页）、`k30_post_09_heat3.png`（热度）、`k30_post_10_records.png`（新关卡 3 局）、`k30_post_11_rank.png`（赛季倒计时）、`k30_season_showperiod.png` / `k30_season_restored.png`（展示期）、`k30_logcat_after_install.txt`、`k30_crash_before.txt` / `k30_crash_head.txt`（均 0 B）、`settings.pb`（DataStore 代际标记）。

> ⚠️ 冒烟所用 APK = 本分支 + **上一轮尚未提交的 v11 换票下放改动**（工作区已有、未由本次提交）。
> 复现同一 APK 需连同那批改动一起构建。
