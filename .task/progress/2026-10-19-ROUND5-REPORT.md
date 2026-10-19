# 第五轮报告 · 1.0.3 发版 + 赛季双兜底 + 记忆重构（2026-10-19 19:37–20:05）

## 一句话结论

**1.0.3 已发版并交付到桌面**（Android 真机验过、Windows 启动验过）；
**赛季自动维护已真跑通**（GitHub Actions run 成功，且真实查到线上库）；
**长期记忆已拆成索引 + 7 本分册**。

## 三件交付物

### 1. 版本 1.0.3 / versionCode 9

四处同步：`app/build.gradle.kts`（权威）· `PlatformEnv.desktop.kt` 两个常量 · `desktop/build.gradle.kts` 的 `arcoVersionName` · `DesktopPlatformEnvTest` 的两条断言。

交付到 `C:\Users\oscuro\Desktop\Arco-Windows\`：

| 文件 | 大小 | SHA-256 |
|---|---|---|
| `Arco-1.0.3.apk` | 4,582,046 B | `db00a4c4e61f94dc05475131f750f37da97a5c28f75484ff40dbb6df6961e263` |
| `Arco-1.0.3-windows-x64-20261019.zip` | 71,665,288 B | `3cfb435f3a6a35261eca7cad18aefe75f1a9c99112d709e9470ff4f019a469b1` |
| `Arco/Arco.exe`（解包目录） | — | `9063ae8a169811fc5863d17d78c722790930098c3c4da06c5b367bb889b4205a` |

旧的解包目录已改名为 `Arco-1.0.2` 保留。

### 2. 赛季双兜底

- **自动侧**：`.github/workflows/season-sync.yml` + `.github/scripts/season_sync.py`（纯标准库，一比一移植 `SeasonHtmlParser`）+ 30 个离线用例。
  每 30 分钟一轮；`now < 最晚一季 whole_end − 6h` 直接早退（不刷红，30 分钟后必重来，所以不会「拉早了就永不再拉」）；公告没发也 `exit 0` 等下一轮。
- **玩家侧**：客户端上报**保留**。两侧写同一张 `arco_seasons`，靠 `ON CONFLICT` 幂等；非法写入由守卫触发器拒掉。
- **写入只走** `arco_admin_upsert_season`（PUBLIC / anon / authenticated 全撤，仅 `service_role`）。

### 3. 记忆重构

`MEMORY.md`（15 KB 平铺）→ **索引 + 十条铁律 + 状态速览**（约 3.5 KB），正文拆成 `topics/` 七本：
`00-数据源与鉴权` `01-天梯与段位` `02-云侧数据库` `03-云侧安全` `04-真机与冒烟` `05-Windows打包与签名` `06-工程卫生与环境` `07-GitHub与运维`。
索引按「你要干什么 → 读哪本」组织；每本开头写「什么时候读我」；维护规则里写明**新分册没有索引条目等于不存在**。

## 线上端到端证据（不是推断）

- `GET /actions/workflows` 已列出 `arco-season-sync`。
- run `39248232937`：`Ran 30 tests` → `解析口径自检通过（ground truth 1790118000 / 1793743200 / 21900）` → `云端最晚一季 whole_end=1793743200` → `距赛季结束还有 370.1 小时…本轮跳过`。
  ⇒ **secrets 可用、REST 路径正确、早退判据生效**，全部实测。
- `arco-update.json.sig` 已发布到 `main`；`UpdateManifestLiveFixtureTest` 用**线上真实字节**验签通过，篡改 1 bit 后验不过。

## 1.0.3 真机冒烟（带截图）

覆盖安装保登录态（`pm install -r -t`），`dumpsys` 确认 `versionCode=9 / versionName=1.0.3`。

- 首页：Oscuro / UID 261958214 / 传奇 8660 分，登录态未掉。
- **端外天梯：段位文字右边缘全部 = 937px**（改前随「传奇 72 星 / 传奇 9 星」长度漂移），徽章统一在右侧、32dp。
- 我的页：云端备份描述 =「数据自动备份到云端，可跨设备恢复。」
- 关于页：`版本 1.0.3`；点「检查更新」→「当前已是最新版本（1.0.3）」。
- `logcat -b crash` 为空；Windows 版启动后 `Responding=True`。
- 截图：`D:/Agent/tmp/smoke103/`

## 🔴 我这一轮犯的两个错（已修，留痕）

1. **上一轮说「`arco_admin_upsert_season` 已上线」是错的。**
   我把 `CREATE FUNCTION` 和末尾 `DO $$ … RAISE EXCEPTION … $$` 写在**同一个 query 字符串**里，`execute_sql` 视作一个隐式事务 ⇒ RAISE 把整批（含建函数）**回滚**，而报错里的权限值是回滚前的瞬时值。
   本轮查 `pg_proc` 得 0 行才发现。已单独重建并复核 13 个参数名 + 权限。
   ⇒ 纪律：**DDL 不得与 RAISE EXCEPTION 校验同批**。
2. **workflow 首跑失败**（run 39247722588）：运维线 `main` **没有源码树**，单测却去 `shared/.../resources/` 读夹具。
   已把夹具打包进 `.github/scripts/fixtures/`，脚本与单测双位置查找，并加一致性断言。

## 仍需你决定的一件事

`arco-update.json` 里仍写 **1.0.0**，所以 1.0.3 用户点检查更新只会看到「已是最新」，**老用户收不到 1.0.3 的提示**。
要让老用户看到更新，需要把 APK 传成 GitHub Release 并把清单升到 1.0.3（我可以做，但要你点头——这一步会让所有 1.0.0/1.0.2 用户收到升级提示）。
