# SEASON-SYNC · 赛季自动维护（GitHub Actions + Python 解析器）

日期：2026-10-19
范围：只新建 3 个文件，**未改动任何既有文件**（`shared/` / `app/` / `desktop/` /
`.agent_work/season-authority.sql` 一律未碰）。

## 一、新建的文件

| 文件 | 行数 | 内容 |
|---|---|---|
| `.github/scripts/season_sync.py` | 618 | 解析器 + `parse` / `sync` 两个子命令，纯标准库 |
| `.github/scripts/test_season_sync.py` | 325 | 离线单测（unittest），29 个用例 |
| `.github/workflows/season-sync.yml` | 76 | cron `*/30 * * * *` + workflow_dispatch |

### season_sync.py 要点

- 解析层是 `SeasonHtmlParser.kt` 的**逐字移植**：
  `decode_entities`（`&amp;` 最后解码）→ `to_plain_text`（`<t>` 保留 inner，其余标签剥掉）
  → `extract_season_time_block`（「〓赛季时间〓」到下一个「〓」）
  → `classify_endpoint`（Absolute / OpenStart=`版本更新后` / OpenEnd=`版本结束`，只归类不填补）
  → `parse_wall_clock`（`\D` 分隔，年/月/日 与 年-月-日 共用一份）。
- `A7` 整段窗口 = **版本公告**（`type_id=2` 的「`「X」7.1版本更新说明`」）的
  `start_time` / `end_time`，与 Kotlin `SeasonCapture` 一致；开放式端点由它填补。
- 时区：Kotlin 用 `ZoneId.of("Asia/Shanghai")`，Python 侧写死 `timezone(+08:00)`
  （中国 1991 年后无夏令时 ⇒ 等价），**不依赖 zoneinfo/tzdata**，Windows 与 CI 都稳。
- `sync` 流程按派单：查最晚一季 `whole_end` → 早退（`now < whole_end - 6h` ⇒ 打印后 exit 0）
  → 抓列表 → 定位赛季公告（`type_id=26` 的「`「X」赛季开启公告说明`」）
  → 抓详情（服务端忽略 ann_id，按 id 索引）→ 解析 → 防御校验 → 调
  `POST /rest/v1/rpc/arco_admin_upsert_season`。
- 防御校验（服务端守卫之前先拦，报错更清楚）：
  `whole_start` 与云端 `whole_end` 之差 ±60s（实测 gap=0）；全长 20~70 天；
  `prep ≤ play ≤ show` 且整体落在 `whole` 内且六段非空；`ann_id` 非空。
  任一条不过 ⇒ 打印原因 + **全部解析字段** + `exit 1`。
- 退出码：0 = 已写入 / 本轮跳过 / 官方还没发公告（软失败，不刷红）；1 = 真异常。
- 密钥纪律：只打印变量名，**不打印 key 的任何片段，连长度都不打**；
  全文不 `print(html)`，只打印解析出的字段。

### 与 SQL 的参数对齐（`.agent_work/season-authority.sql` L116–L130）

13 个参数，PostgREST RPC body 用**带前缀的原名**（与既有 `heat-sample.yml` 的 `p_hot` 同惯例）：

```
p_season_key, p_name, p_version,
p_prep_start, p_prep_end, p_play_start, p_play_end,
p_show_start, p_show_end, p_whole_start, p_whole_end,
p_ann_id, p_parsed_by
```

`source` 与 `captured_at` 由 RPC 自己填（固定 `'OFFICIAL'` + `extract(epoch from now())`），
所以不在参数里。请求头：`apikey` 与 `Authorization: Bearer` 都用 service_role key。

## 二、🔴 ground truth 验收（硬指标）

用 `ann-21900-season-raw.html` 跑解析器（`python season_sync.py parse --file … --list …`），
实际输出：

```json
{
  "parsed": true,
  "season": {
    "season_key": "7.1-霄练赛季",
    "name": "霄练赛季",
    "version_label": "7.1",
    "prep_start": 1790118000,
    "prep_end": 1790215140,
    "play_start": 1790215200,
    "play_end": 1793649540,
    "show_start": 1793649600,
    "show_end": 1793743200,
    "whole_start": 1790118000,
    "whole_end": 1793743200,
    "ann_id": 21900,
    "source": "OFFICIAL",
    "parsed_by": 1
  }
}
```

| 要求 | 实测 | 结论 |
|---|---|---|
| `whole_start = 1790118000` | 1790118000 | ✅ 对上 |
| `whole_end = 1793743200` | 1793743200 | ✅ 对上 |
| `ann_id = 21900` | 21900 | ✅ 对上 |
| 名称含「霄练」 | `霄练赛季` | ✅ 对上 |

六段子窗口也与 Kotlin 侧 `SeasonCaptureTest`（L98–L103）的断言**逐秒一致**
（1790118000 / 1790215140 / 1790215200 / 1793649540 / 1793649600 / 1793743200），
即 A6 开放端点填补与绝对端点解析两条路径都对齐。

## 三、`python -m unittest` 真实输出（原文）

工作目录 `.github/scripts/`，命令 `python -m unittest discover`，本机 Python：

```
.............................

----------------------------------------------------------------------
Ran 29 tests in 0.262s

OK
```

（`python -m unittest discover -v` 同样 29 项全 ok；本机 PowerShell 控制台对中文
docstring 的 stdout 有编码乱码，属控制台问题，不影响断言。）

用例覆盖（全部真跑过）：

1. `SeasonParseTest`（12 项）：whole_start / whole_end / ann_id / 名称含「霄练」四条 ground truth；
   season_key=`7.1-霄练赛季`、version=`7.1`、source/parsed_by；六段子窗口逐秒对齐；
   同一份正文走 `anncontent.json` 里的 ann_id 结果一致（并断言两个夹具正文逐字相同）；
   版本公告缺 start/end ⇒ `whole_*` 为 null 且被校验拒；`WALL_CLOCK` 两种分隔符；
   `&amp;` 最后解码的顺序断言；`<t>` 保留 inner / 其余标签剥掉；软失败两例。
2. `AnnouncementLookupTest`（3 项）：列表 JSON 取出赛季公告 `ann_id=21900` 与名称；
   版本公告标号 `7.1` 及其起止 1790118000 / 1793743200；缺分组返回 None。
3. `ValidationTest`（8 项）：**故意让 `whole_start` ≠ `latest.whole_end` ⇒ 抛「不衔接」**；
   **故意把窗口改成 100 天 ⇒ 抛「全长异常」**；±60s 容差放行；20 天通过 / 19 天拒绝；
   `ann_id` 空拒绝；子段空拒绝；子区间乱序拒绝；ground truth 自身必须过校验（防止测试失效）。
4. `SkipGateTest`（3 项）：早退判据边界（结束前 7h 跳 / 5h 不跳 / 赛季结束后不跳 / 表空不跳）。
5. `RpcPayloadTest`（1 项）：13 个 `p_*` 键名与数量、URL、请求头、`p_whole_start/end/ann_id` 取值
   （用假 `http_post_json` 截获，**不联网**）。
6. `CliTest`（2 项）：`parse` 子进程真跑并解析其 stdout JSON 的 ground truth；
   `sync` 缺 `SUPABASE_URL` ⇒ exit 1 且日志里搜不到密钥片段。

## 四、workflow 要点

- `on.schedule.cron: "*/30 * * * *"` + `workflow_dispatch`；`permissions: contents: read`；
  单 job `ubuntu-latest`、`timeout-minutes: 10`；`actions/checkout@v4` + `actions/setup-python@v5`(3.12)。
- 步骤顺序：`python -m unittest discover -v`（**红了 steps 直接失败 ⇒ 后面的 sync 不会跑**）
  → `python season_sync.py sync`，环境变量由 `${{ secrets.SUPABASE_URL }}` /
  `${{ secrets.SUPABASE_SERVICE_ROLE_KEY }}` 注入（secret 名未改）。
- 顶部注释写清：为什么每 30 分钟（官方发公告时点不可预测，30 分钟 ⇒ 赛季开始后最迟半小时入库）、
  早退判据是什么、为什么早退不会「拉早了就再也不拉」（cron 每 30 分钟再来一次）、
  以及与客户端上报的双兜底关系。
- 额外加了 `concurrency: season-sync`（上一轮没跑完不开新一轮，避免重复写）。

## 五、🔴 没验证到的边界（如实列出）

1. **未联网**：整个 `sync` 的联网路径（getAnnList / getAnnContent / PostgREST 列表查询 /
   RPC 写入）**一次都没跑过**，按纪律不做联网验证。已验证的只是纯函数与 CLI 形状。
2. **未跑过 Actions**：workflow 未在 GitHub 上触发过；YAML 也**没有用 YAML 解析器校验过**
   （本机无 `pyyaml`/`yamllint`），只做了人工核对缩进与键名。
3. **RPC 参数名未与服务端实跑对账**：13 个 `p_*` 键名是照 `.agent_work/season-authority.sql`
   的签名抄的（并与 `heat-sample.yml` 既有惯例一致），没有对真实 PostgREST 发过一次调用。
   首次线上运行若报参数名不匹配，需按 PostgREST 报错改名。
4. **official 页面结构变更**未覆盖：夹具是 2026-10-08 的 7.1 公告。若官方改标题
   （`「X」赛季开启公告说明` / `「X」7.1版本更新说明`）或赛程块标记，解析会走**软失败**
   （打印「公告尚未更新，等待下一轮」exit 0）——🔴 代价是**静默不更新**，不会报错。
   这条是设计取舍（不刷红），但确实意味着「官方改版 ⇒ 静默停更」，只能靠人工察觉。
5. **`season_key` 冲突**未验证：新版本若与旧版本同号（如官方复用 7.1），会撞已有
   `season_key` 被覆盖。守卫不拦这个（键不可改只约束 UPDATE 时的改键）。未跑过此场景。
6. **表为空**（`fetch_latest_whole_end` 返回 None）路径只做了纯函数级早退测试，
   没有对真实空表跑过 REST。
7. `parse` 子命令不带 `--list` 时会回退到仓库夹具 `annlist.json`（并打印来源）；
   这条回退在仓库外执行时会走「找不到夹具 ⇒ whole_* 为 null」的分支，
   该分支**未写单测**（只在 CLI 手工路径上没被触发）。