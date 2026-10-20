# Arco · 工程记忆索引

> 工程 `D:\AndroidStudioProjects\Arco` —— 千星奇域「元素战争：猛弓」端外数据平台（Android + Windows）。
> 权威文档：**`ARCO-产品设计规格.md`**（v1.8）。
> 权威层级：`用户最新指令 > 规格 > .document/ > GIGI/GIMW 等外部标杆`。引外部标杆前先问「本工程是否已有决策」，有则不得覆盖；**代码可移植 ≠ 设计可移植**。

## 🔴 十条铁律（任何任务都适用，不必查分册）

1. **机制级结论必须先读权威文档/线上实测**，不得从邻近代码推断。
2. **「查不到」≠「不存在」**：`/rest/v1` 走 RLS，anon 返 `*/0`+200 是权限不是空表；查真实数据用 `mcp__supabase__execute_sql` 直连。
3. **否定性结论举证责任远高于肯定性**；被推翻的结论必须显式作废并留痕（含当时的错误推理）。
4. **子代理的自述一律当「未验证」**：只认产物 + 自己复算。勾选、总结、截图结论都要独立复测。
5. **`git log` 是进度的最终 ground truth**；每区块完成即 commit；commit 前跑密钥自检且必须输出空。
6. **改常量要同步所有派生断言**（实现 / 单测 / 脚本 / SQL 里的字面量）。
7. **破坏性操作前先量基线**；「收紧权限会破坏功能」必须先实测再断言。
8. **真机验证才算验证**：桌面通过 ≠ Android 通过；只看代码/logcat 写「通过」= 无效冒烟。
9. **临时文件落 `D:/Agent/tmp`**；密钥、口令只从环境变量读，永不入库、永不打印。
10. **发版必附 SHA-256**；产物签名状态必须如实说明。

## 分册索引（按「你现在要干什么」查，不要通读）

| 你要做的事 | 读这本 |
|---|---|
| 改天梯积分 / 段位 / 赛季归属 / 榜单 | [`topics/01-天梯与段位.md`](topics/01-天梯与段位.md) |
| 动云侧表结构 / RPC / RLS / 写 SQL | [`topics/02-云侧数据库.md`](topics/02-云侧数据库.md) |
| 审权限 / 怀疑被绕过 / 备份加密 | [`topics/03-云侧安全.md`](topics/03-云侧安全.md) |
| 装机、点屏、截图、派冒烟单 | [`topics/04-真机与冒烟.md`](topics/04-真机与冒烟.md) |
| 打 Windows 包 / 发版 / 签名 | [`topics/05-Windows打包与签名.md`](topics/05-Windows打包与签名.md) |
| 构建报错 / 混淆 / 本机环境怪癖 | [`topics/06-工程卫生与环境.md`](topics/06-工程卫生与环境.md) |
| 改 GitHub Actions / 推送运维线 | [`topics/07-GitHub与运维.md`](topics/07-GitHub与运维.md) |
| 发版本 / 改 update.json / 建 Release / 查某版内容 | [`topics/08-版本与发布.md`](topics/08-版本与发布.md)（权威事实在 `ARCO-版本与发布.md`） |
| 登录态 / 凭据 / 官方数据接口 | [`topics/00-数据源与鉴权.md`](topics/00-数据源与鉴权.md) |

## 硬约束（最高优先级，违背即返工）

- 只做猛弓一关（`level_id=7027512957`）；默认 `cn_gf01`；不做 i18n / 系统通知。
- 包名 `com.gimw.arco`（装机后不可改）；JDK 21 `C:/Users/oscur/.jdks/ms-21.0.12.1`。
- DB **不存登录凭据**、**存全量游玩历史**、**跨设备自动同步到本地**。
- 头像必须用千星头像；关于页反馈 = B 站 `space.bilibili.com/560719483`（`ACTION_VIEW`，禁 WebView）。
- 签名口令只从环境变量读（`ARCO_STORE_PASSWORD`/`ARCO_KEY_PASSWORD`/`ARCO_KEY_ALIAS`，**无回退**）；keystore 不入 git、必须备份。
- release 必开 R8 混淆 + 资源裁剪。

## 当前状态速览（每次收尾更新这几行）

- 版本：**1.0.1 / versionCode 19 已正式发布**（Release `v1.0.1`，apk + windows zip；tag 指向运维线 `21fa834`，源码未泄露）。
  1.0.0 / code 3 是上一正式版。版本登记与 changelog 见 `ARCO-版本与发布.md`。
- 云侧：天梯分「可达上下界钳位」已上线 · 赛季表守卫已上线 · `arco_admin_upsert_season` 已上线（仅 service_role）· 更新清单 ECDSA 验签已上线且 `.sig` 已发布
- 运维：`arco-season-sync` 已上线（run 48232937 success），与客户端上报双兜底
- 待办：`arco-update.json` 仍写 1.0.0（老用户收不到新版提示，需用户点头才发 Release）· `.arco` PBKDF2 提到 60 万轮 · 本机账号 `261958214` 云端 `visible=0` 且 401 写不回去，需重新扫码

## 记忆维护规则

- **过程叙事、一次性排障** → 写当日流水 `.workbuddy-ai/memory/YYYY-MM-DD.md`（append-only）。
- **跨会话仍成立的规则/常量/坑** → 写进对应分册，并**在分册里只留结论 + 一句理由**，细节留流水。
- **新增分册**：先在索引表加一行「要做什么 → 读哪本」，再建文件。**没有索引条目的分册等于不存在。**
- 单本分册超过 ~2.5KB 就拆，不要把新内容硬塞。
