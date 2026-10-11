# T17 阶段 4 · 真机端到端验收实录（2026-10-11）

环境：Redmi K30 5G（2162f16c，root 安装）· debug 包 `com.gimw.arco.debug`（SHA256 d38230c7… 与本地构建一致）
真实账号 gameUid **261958214**（Oscuro）· 凭据由用户 16:29 重新扫码刷新

## 已 PASS

| # | 项 | 证据 |
|---|---|---|
| ① | 换票链路 | function_edge_logs：16:29:26 `[arco-auth] verify ok uid=c1edea6a` → **POST 200**；exp=1791750566（12h TTL）✓ |
| ② | 上行落库 | REST 以 `sub=u261958214` 读：arco_accounts 1 行（昵称 Oscuro、千星头像 900002）/ arco_matches 5 行（kv/四态正确）/ arco_level_stats 1 行（total_play_seconds=1409324），cloud_uid 全部 =u261958214 |
| ③ | RLS 写隔离 | 跨 uid INSERT（A 的票写 u9999999999 的行）→ **403 42501** RLS 拒；自己 uid INSERT → 201（哨兵行已用 Management API 清除） |
| ⑧ | 凭据失效口径 | cookie_token 过期 → 401 → app 日志「云登录凭据无效（需重新扫码登录）」✓；重新扫码后无需重启即恢复 ✓（Disabled 不冷却） |
| — | 档位闸推进 | `cloud_sync_at_261958214` = 16:30:11（同步全成功才推进，之后 16:30:45 起不再打云端 ✓） |
| — | 档位默认值 | DataStore 实读 `cloud_sync_interval_days = 7` ✓ |

## 疑似 BUG（C4 派单调查中）

- 🔴 **失败冷却在 token() 路径疑似失效**：16:28:12/17/22 三个 401 仅隔 5s（应为 60s 冷却）。
  单测「失败 3 次只 1 次网络」通过但真机 3 连发 ⇒ 场景差异待定位（C4 候选假设 ①–⑤）。

## 待做

| # | 项 | 依赖 |
|---|---|---|
| ④ | 401 重取封顶 | 等 C4 修复后真机复验 |
| ⑤ | 到期自动重取（12h） | 单测覆盖 expiresAt-300s；真机长等不现实 → 记「以单测为准，上线后观察」 |
| ⑥ | 同玩好友拉取 | 需有同玩对局的公开数据（本轮无） |
| ⑦ | 下行恢复 | 🔴 需清 App 数据（会清本地战绩）→ 必须用户确认后做 |
| ⑨ | 多账号切换 | 需第二个米哈游账号 |
| ⑩ | Content-Range 口径 | 下次上行时抓响应头确认回退路径 |
| ⑪ | 「永不」零请求 | UI 切档 + function_edge_logs 计数（待 C4 后派执行棒） |
| ⑫ | release R8 混淆冒烟 + APK 盐字串消失 | 待 C4 后构建 release |
| ⑬ | logcat 全程脱敏扫描 | 待 C4 后派执行棒 |

updated: 2026-10-11 16:40
