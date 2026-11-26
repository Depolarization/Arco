# Arco · 工程记忆索引

> 工程 `D:\AndroidStudioProjects\Arco` —— 千星奇域「元素战争：猛弓」端外数据平台（Android + Windows）。
> 权威文档：**`ARCO-产品设计规格.md`**（v1.8）。
> 🔴 **动手前必读**：**`ARCO-接手必读-红线与事故档案.md`**（工程根目录）—— 授权边界矩阵 + 已付代价的事故清单。
> 权威层级：`用户最新指令 > 规格 > .document/ > GIGI/GIMW 等外部标杆`。引外部标杆前先问「本工程是否已有决策」，有则不得覆盖；**代码可移植 ≠ 设计可移植**。

## 🔴 十四条铁律（任何任务都适用，不必查分册）

1. **机制级结论必须先读权威文档/线上实测**，不得从邻近代码推断。
2. **「查不到」≠「不存在」**：`/rest/v1` 走 RLS，anon 返 `*/0`+200 是权限不是空表；查真实数据用 `mcp__supabase__execute_sql` 直连。
3. **否定性结论举证责任远高于肯定性**；被推翻的结论必须显式作废并留痕（含当时的错误推理）。
4. **子代理的自述一律当「未验证」**：只认产物 + 自己复算。勾选、总结、截图结论都要独立复测。
5. **闭源：代码永不 push 到 GitHub / 公网**（绝对红线，无例外）。**本地 commit 由冻结期开关控制**：冻结期内连 `git add`/`commit` 都不准、连提议都不许；解冻后允许本地 commit。状态看「速览」第一条，没写解冻=冻结。详见 `ARCO-接手必读-红线与事故档案.md` R1 / R1b。
6. **改常量要同步所有派生断言**（实现 / 单测 / 脚本 / SQL 里的字面量）。
7. **破坏性操作前先量基线**；「收紧权限会破坏功能」必须先实测再断言。
8. **真机验证才算验证**：桌面通过 ≠ Android 通过；只看代码/logcat 写「通过」= 无效冒烟。
9. **临时文件落 `D:/Agent/tmp`**；密钥、口令只从环境变量读，永不入库、永不打印。
10. **发版必附 SHA-256**；产物签名状态必须如实说明。
11. 🔴 **授权是任务级的，不是能力级的**：用户说「解决这个问题」只授权**调查+方案**，不等于允许改源码 / 编译 / 打包 / 动真机 / 发版。默认全否，逐项翻「是」需用户当轮原话。
12. 🔴 **版本冻结期客户端改动只进待办**：用户已多次明示「客户端已发布，本版本周期内暂不改」「别编译」「对客户端的修改写进待办」。冻结期内发现的客户端缺陷 → 写 `ARCO-待办清单.md`，不落 `.kt`。
13. 🔴 **`gradlew` 任意 task（含单测/lint）都算「编译」，需授权**；能只读验证（读代码 / 查日志 / 查库）就不要编译。
14. 🔴 **动真机（含 adb 读操作、截图、dump）需授权且必须点名设备**；本机常挂多台，禁止裸 `adb`。**交互前先验屏幕是否亮**：息屏下 `screencap` 是全白图，**且 WiFi 会断** ⇒ `cookie_token 派生失败 NETWORK_FAILED` ⇒ App 落扫码墙；此时得出的「网络故障 / 登录过期」结论全是假阴性。开工先 `svc power stayon true` + `KEYCODE_WAKEUP`，验 `mWakefulness=Awake` / `mScreenState=ON` 再动手（详见 `topics/04`「息屏 = 断网 = 掉登录」）。

## 分册索引（按「你现在要干什么」查，不要通读）

| 你要做的事 | 读这本 |
|---|---|
| **接手项目 / 想改任何东西 / 想编译或动设备** | 🔴 **`ARCO-接手必读-红线与事故档案.md`**（根目录，最高优先级） |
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

- 🔴 **2026-11-19 最新（v10.1 方案 B 已执行）**：天梯闸 / 绑定表 / usage 表 / usage 盐全部移除，
  `arco-auth` v11 纯签名机 ACTIVE（build 闸 63 保留，1.0.5/vc63 兼容）；**所有 UID 自动解锁天梯提交**。
  1.0.6/vc64 真机冒烟通过（210888556 云端榜分 2600→2740、切号同步正常、crash=0）。
  **D-3 + rawKv 移除均已完成，1.1.0/vc66 真机闭环**：`matches` 删 rawKv、新增 source/fetchedByUid、
  Room v9；v8→v9 真机迁移 8105 行逐行 0 不一致（cloud 705 / official 1172 / peer 6229），
  首页/记录/天梯正常，crash=0；备份 schema 升至 2（兼容导入 v1）。
  APK（sha256 `bc4e31a2…a29a`）待用户发布清单签名与上传。
  详见 `topics/00-数据源与鉴权.md` 与 `docs/ARCO-v10.1-后端复查与运维决策-2026-11-19.md` §7.5–§7.7。
- 🟢🟢 **已解冻（用户 2026-10-22 17:03 原话：「解冻。加载技能qoder-cli-ops，开始派单执行代办清单」）**。
  解冻后**恢复**：改客户端 `.kt`、编译、跑单测、本地 `git add`/`commit`、动真机（需点名设备）。
  🔴 **仍然绝对禁止**：`git push` / 建 tag 到 GitHub / 任何把源码送公网的路径（闭源红线，与冻结期无关）。
  冻结期状态机：进入=用户说「进入冻结期」；解除=用户说「解冻 / 开始下个版本」；**没写解冻就按冻结处理**。
- 版本：**1.0.1 / versionCode 19 是在架正式版**（Release `v1.0.1`，apk + windows zip；tag 指向运维线 `21fa834`，源码未泄露）。
  🟡 **1.0.2 / versionCode 29 已构建并双包交付（2026-10-26，含头像下载工具 + 审计修法）+ 真机 root 推包与双通道冒烟通过，尚未发布**；
  交付落点见 `topics/05-Windows打包与签名.md`（zip→桌面根 / 解包→`Desktop\Arco-Windows\Arco\` / APK→`Arco-Windows\`）。
  发布前需补 `arco-update.json` + 打 tag，全部要用户确认版本号后才做。🔴 `versionCode` 不要按 versionName 推算：1.0.1=24，1.0.2 取 26，本轮 27→28（每次构建递增）。
  1.0.0 / code 3 是上一正式版。版本登记与 changelog 见 `ARCO-版本与发布.md`。
- 云侧：天梯分「可达上下界钳位」已上线 · 赛季表守卫已上线 · `arco_admin_upsert_season` 已上线（仅 service_role）· 更新清单 ECDSA 验签已上线且 `.sig` 已发布 · **天梯赛季状态接口 `arco_ladder_season_status` 已上线**（只读、anon 可调，区分「赛季未知」与「真空榜」，兼作客户端兜底赛季来源）· ✅ **`arco-auth` v6 已上线（线上 version 8）**：上游预算 22s→13s（＜客户端 readTimeout 20s，503 终于送得到客户端）· 错误码按「谁能修」分层（上游故障→503，不再误报「凭据失效」）· 失败不缓存 · auth_fail 带 uid_hash。**部署一律用 Supabase CLI**（MCP 工具的 files 数组参数不稳）；🟢 **PAT 已在 Windows 用户级环境变量 `SUPABASE_ACCESS_TOKEN`**（注册表 `HKCU\Environment`，非明文文件），新进程自动继承。详见 `ARCO-部署说明-arco-auth-v6.md`
- 运维：`arco-season-sync` 已上线（run 48232937 success），与客户端上报双兜底
- 待办：`arco-update.json` 仍写 1.0.0（老用户收不到新版提示，需用户点头才发 Release）· `.arco` PBKDF2 提到 60 万轮 · 本机账号 `261958214` 云端 `visible=0` 且 401 写不回去，需重新扫码
- 新功能 brainstorming 中：头像下载工具（「我的」页「工具」卡片，UID 输入 → 千星/大世界 toggle → 保存相册）。大世界数据源已实测官方赛事域可达（无需二次扫码，推翻旧否定结论，详见 `topics/00-数据源与鉴权.md`），待用户在 D 官方赛事域 / B Enka / C 暂缓 中重选；**设计未批准前不动代码**。
- 头像下载工具：🟢 **代码已全部落地（2026-10-25 实现轮，#75–#79 完成）**：`data/avatar`（UidCode + WorldAvatarClient，AuthHttp +3 主机/getBytes）、`ui/album`（ImageAlbum expect/actual，二维码三件套未动）、My 页 ToolsCard/AvatarUidDialog/AvatarToolSheet + MyScreen 接线；27 条新单测全绿，双目标编译通过。🔴 **未做**：真机冒烟（需点名设备）、桌面冒烟、commit（未授权不提议）。文案 17 键 + 规格 §8.4.1 豁免段已落（`ARCO-文案审批记录-2026-10-25.md`）。
- 好友拓扑调研：`ARCO-好友关系拓扑-可行性报告-2026-10-26.md`（🟡 待裁决）——队友/对手=同 play_at 第一方 result 比对（arco_matches 全第一方行、半边制 4/4 实证）；好友列表=friend_rate 既有接口；🔴 唯一待拍板=云端持久化好友 uid 的 PII 纪律变更。
- **扫码授权（2026-11-01，code 51 已出包+装机）**：我的页标题栏扫码 → **相机取景页（主形态，Camera2 自写）**，「从相册选择」是页内次要入口（取消回取景页，不退出）→ 解码 → 内容路由（米哈游登录码=形态 A 确认接力 / `arco-broker:v1?n=`=形态 B 凭据授权）。
  🔴 端点实证：官方三段 **create → scanQRLogin → confirmQRLogin**，body `{ticket, token_types:[n]}` + DS2 覆盖 body；**跳过 scan 或漏 `token_types` 都是 `-3001`**。
  🔴 相机坑①：Y 平面 `rowStride` 带补齐，整块读会错行 ⇒ 已抽 `QrLuminanceDecoder` + 单测。
  🔴 相机坑②：**预览变换必须按「旋转后尺寸」配对 scale**，横屏 Camera2Basic 的配方（bufferRect 交换 + `max(vh/h, vw/w)`）搬到竖屏会让画面被裁 74% ⇒ 已抽 `PreviewGeometry` + 11 条单测。
  🔴 相机坑③：`pm revoke`/`pm grant` 不清 appops，`Uid mode: CAMERA: ignore` 会让相机恒 `ERROR_CAMERA_DISABLED`；清法 `appops set --uid <包名> CAMERA allow`。
  详见 `docs/ARCO-扫码授权-头脑风暴与可行性-2026-11-01.md` §6-§8 与 `docs/ARCO-扫码取景显示与扫码页UI-2026-11-01.md` §1-§9。
- 周报：数据源 = Supabase（战绩）+ **Windows 桌面库 `%APPDATA%\Arco\arco.db`**（昵称，实测 28/28）；
  🔴 **不要再 adb 拉真机库**（无人值守任务不依赖设备）。缺口由**桌面版自己补**（开天梯榜页 / 逐局记录翻天），
  🔴 **不要**让周报侧自持 stoken 走 `home_info`（已否决：多一份凭据 + 会过期）。
  🟢 skill 在**项目级** `.workbuddy-ai/skills/arco-weekly-report/`（SKILL.md + assets 三脚本 + state.json 完整；
  2026-10-25 核验。不在 D:\Agent\skill —— 别再查错地方）。

## 记忆维护规则

- **过程叙事、一次性排障** → 写当日流水 `.workbuddy-ai/memory/YYYY-MM-DD.md`（append-only）。
- **跨会话仍成立的规则/常量/坑** → 写进对应分册，并**在分册里只留结论 + 一句理由**，细节留流水。
- **新增分册**：先在索引表加一行「要做什么 → 读哪本」，再建文件。**没有索引条目的分册等于不存在。**
- 单本分册超过 ~2.5KB 就拆，不要把新内容硬塞。
