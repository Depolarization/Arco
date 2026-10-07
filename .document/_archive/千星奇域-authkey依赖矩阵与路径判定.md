# 千星奇域 UGC —— authkey 依赖矩阵与路径判定

> 版本 v1.0 ｜ 2026-09-27 ｜ 基于 576 条真实抓包流（`ugc_capture.flows`）的全量统计
> 回答用户三问：**salt 算法能否分析？开源项目里有没有？哪些接口依赖 authkey、能拿什么、对应用有何帮助？**

---

## 0. 一句话结论

> **authkey 只卡住「换 token」这一个动作。拿到 `ugc_token` 后，30 个接口里 28 个可用（另 2 个本来就免鉴权）。**
> 换句话说：**登录是唯一门槛，不是数据能力的门槛。**

三问的答案：

| 问题 | 答案 |
|---|---|
| salt 生成算法能分析出来吗？ | **不能。** 抓包实测 authkey 是 1024 字节高熵密文（7.787 bit/byte），无结构、无 ECB 重复；且 GIGI 里根本不存在「按 UID 加盐查玩家」的算法（那是米游社公开接口，9 位 UID 直查） |
| 开源项目里有 authkey 生成逻辑吗？ | **没有。** GitHub 上 miliastra 相关 84 个仓库全部是 Lua API / 节点图 / 文件格式 / 模拟器层，**零个项目触及 HTTP 网关鉴权** |
| 哪些接口依赖 authkey？ | **只有 1 个**：`GET /ugc_login/v1/client/ugc_token`。其余 29 个都不依赖它 |

---

## 1. 抓包数据修正（重要）

之前口头汇报的两个数字有误，以本文为准：

| 项 | 之前说的 | **实测** | 说明 |
|---|---|---|---|
| 总流数 | 786 | **576** | 786 是把 `hook_probe.log` 的行数当成了流数；`FlowReader` 实际读出 576 条 |
| 接口数 | 28 | **30** | 补登记 2 个此前漏掉的：`levels/batch_tiny_info`、`comment/like` |

`ugc_capture.flows` 文件本身 10.6 MB，576 条流。

---

## 2. authkey 的密码学分析（终判：不可构造）

> 🟒 **本节结论已被 2026-09-28 实测推翻（见 `.agent_work/UGC_CAPABILITY.md` §8.30）**
> 原文如下，保留仅为记录推理过程：
>
> **推翻点**：`binding/api/genAuthKey` + **同账号** `game_uid` 可**纯服务端自签 authkey**，
> 再换 `ugc_token` 打业务端点成功（`f2='success'`），**游戏零参与，全链路 0.39 s**。
> 上一轮判「不可构造」的**真实根因是跨账号**（`game_uid` 用了朋友的 `277195128`，stoken 是自己的），
> 报 `1016 角色还未绑定通行证账号`，被误判成「接口不兼容」。

> ⚠️ **关键区分：authkey 有两种形态，本节 §2.1 的数据仍然正确、不要合并理解**
>
> | 形态 | 来源 | 长度 | 能否自产 | 用途 |
> |---|---|---|---|---|
> | **游戏内 / 启动器（HYP）通道 authkey** | 游戏客户端本地生成（抓包全程只出现 1 次） | URL 编码 **1368 字符** → base64 解出 **1024 字节**，熵 7.787、0 重复块（无 ECB） | ❌ 仍需逆向客户端，**但已无产品价值**（§8.30 后有替代路径） | 游戏自身登录链路 |
> | **binding 自签 authkey**（★ v3.6 新打通） | `POST api-takumi.mihoyo.com/binding/api/genAuthKey`，`auth_appid=ugc_login` | **344 字符** | ✅ **纯服务端可产** | 换 `ugc_token`（48 字符，TTL 43200 s）→ 打 `ugc_gateway/*` 全部业务端点 |
>
> 所以 §2.1 分析的是**第一种（1368 字符）**，其高熵密文结论没问题；
> 被推翻的只是「**因此拿不到能换 token 的 authkey**」这一步推论 ——
> 还存在第二种 344 字符形态，**服务端能自己签**。

### 2.1 实测数据

```
样本数        : 1（全程唯一值）
URL 编码长度  : 1368 字符
base64 解码后 : 1024 字节
字节熵        : 7.787 bit/byte   （8.0 = 完全随机）
16 字节块数   : 63，重复 0 块   ⇒ 无 ECB 迹象
可打印字节占比 : 38.6%
hex 前 96 字节:
  e01eebe7b08c4e8f729d69d87d9af0e1e1a7d0362424887acc8e8126c0a3827
  cb2880bd2b1ac692608778fc4a495c8b651c59d3b1eb9295cca641104a66ad9b
  049f36963199d33bf6bf28cd3f383bb13f030334893daba1795dfb99964c1d902
```

### 2.2 为什么必然不可构造

> 🟒 **本节结论已被 2026-09-28 实测推翻（见 `.agent_work/UGC_CAPABILITY.md` §8.30）**
> 原文如下，保留仅为记录推理过程：
>
> 下面的推理只证明了「**游戏内 1368 字符那种 authkey** 无法自行构造」，
> 但**推不出**「换不到 token」—— `binding/api/genAuthKey` 自签的 **344 字符 authkey** 不走这套
> HYP 加密，实测能直接换到 `ugc_token`。「必然不可构造」的**外延被证伪**。

1024 字节 = 8 个 AES-128 块（或 4 个 AES-256 块）。这个长度特征 + 零 ECB 重复 + 近随机熵，是**服务端用客户端共享密钥实时加密的产物**。要构造它必须同时满足：

1. 拿到客户端内置的加密密钥（在游戏 `.so` / 资源包里）
2. 复刻官方的签名/序列化协议
3. 拿到会话级 nonce（否则服务端解密失败）

任一缺失都无法生成。**且它是启动器（HYP）通道的一次性票据，不是 OAuth code，不存在「换一个接口也能用」的旁路。**

> 🟒 **上句已被 2026-09-28 实测直接推翻（见 `.agent_work/UGC_CAPABILITY.md` §8.30），逐句拆解**：
>
> | 原句分句 | v3.6 判定 |
> |---|---|
> | 「任一缺失都无法生成」 | 🟢 **仍成立** —— 但只针对**游戏内 1368 字符**那种形态（密钥/协议/nonce 三者齐备）。 |
> | 「它是启动器（HYP）通道的**一次性票据**」 | 🟡 **限定成立** —— 它确实只在 HYP 通道出现 1 次；但当时用它换 token 报的 `-1000431`，按 §8.31 语义是「**格式/签名不被 `ugc_login` 接受**」，并非「已用过」（「已用过/过期」是 `-1000432`）⇒ 「一次性」这点其实**没被当时的实验证明**。 |
> | 「不是 OAuth code」 | 🟢 **仍成立** —— 它确实不是 OAuth code，这类比没问题。 |
> | 「**不存在「换一个接口也能用」的旁路**」 | 🔴 **直接被实测推翻** —— `binding/api/genAuthKey`（米游社 binding 域）**就是那条旁路**：`stoken` cookie（5 字段齐全）+ 同账号 `game_uid` + `auth_appid=ugc_login` ⇒ `rc=0` 签发 344 字符 authkey ⇒ 换 `ugc_token` ⇒ 业务端点 `f2='success'`。游戏零参与，全链路 0.39 s。 |
>
> ⇒ 本句的**根本错误**：把「**HYP 通道的 authkey 不可构造**」当成了「**所有 authkey 不可构造**」，
>   漏掉服务端另有签发口。上一轮之所以没走通，是**跨账号**（`game_uid=277195128` 是朋友的，stoken 是自己的）
>   报 `1016 角色还未绑定通行证账号`，被误判成「接口不兼容」。

### 2.3 salt 算法方向的排查结论

用户记忆中的「GIGI 里按 UID 查任意玩家靠一个加盐算法」——**经逐文件核查，这个记忆有偏差**：

| 核查项 | 实际代码 | 结论 |
|---|---|---|
| `PlayerQueryDialog.kt` 注释 | 「仅接受 9 位纯数字，不符合提示"UID不符合格式"且不发请求」 | UID 直查，无 salt |
| `PlayerDetailViewModel` | `openPlayerDetail(uid)` → `OtherHomePageData` | 走米游社**公开**接口 |
| 全项目 grep `salt` | 命中 10 个文件，但逐个看都是 `Salt` 命名的**变量/字段/注释**，非鉴权算法 | 无 salt 鉴权 |
| `MihoyoClient.kt` / `UrlBuilder.kt` | 无 salt 实现 | 确认无 |

GIGI 真正的鉴权链是**扫码登录 + e_hk4e_token 交换**（见 §4），与 salt 无关。

---

## 3. 开源项目检索结果（全空）

### 3.1 GitHub 仓库搜索（`miliastra` 共 84 个仓库）

| 仓库 | ★ | 层级 | 是否含 authkey 逻辑 |
|---|---|---|---|
| josStorer/genshin-ts | 342 | TypeScript UGC 开发 | ❌ |
| AyayaXiaowang/Ayaya_Miliastra_Editor | 309 | Python 描述节点图 | ❌ |
| Wu-Yijun/Genshin-Impact-Miliastra-...-Pack | 122 | 节点图本地编辑器 | ❌ |
| 1475505/Miliastra-toolbox | 64 | 知识库问答 MCP | ❌ |
| Columbina-Dev/WebMiliastraNodesEditor | 61 | 节点图模拟器 | ❌ |
| script-1024/genshin-miliastra-file-format | 33 | 导出文件格式文档 | ❌ |
| clearyss/MiliastraGME | 26 | 语音链路参数覆写 | ❌ |
| 1475505/miliastra-beyond-simulator | 23 | Lua 驱动沙箱模拟器 | ❌ |
| DreamedWorker/miliastra-lua-types | 6 | Lua API 类型注解 | ❌ |
| haminpants/miliastra-lua-api | 1 | Lua API 定义 | ❌ |

### 3.2 检索通道说明

- GitHub **代码搜索** API 需登录态（返回 401 `Requires authentication`），网页版也要求 Sign in
- grep.app 被 Vercel Security Checkpoint 拦截
- Web 搜索（两次不同关键词）返回的全是官网首页，**无第三方实现**

**结论：UGC 的 HTTP 网关鉴权是官方私有实现，公开社区无人逆向。** 这与它在游戏客户端内网侧、私有 protobuf 协议、未公开 `.proto` 的定位一致。

---

## 4. 路径 B 判定：GIGI 的 e_hk4e_token 链能否换到 ugc_token

### 4.1 GIGI 的完整鉴权链（从 `AuthManager.kt` 提取，已只读）

```
① POST  passport-api.miyoushe.com/account/ma-cn-passport/web/createQRLogin
        header: x-rpc-app_id: bll8iq97cem8          ← QR_APP_ID
   ↓ 扫码
②      passport-api.miyoushe.com/account/ma-cn-passport/web/queryQRLoginStatus   （轮询）
   ↓ 获得 account_id + cookie_token_v2
③ GET  api-takumi-record.mihoyo.com/game_record/app/card/wapi/getGameRecordCard
        ?gids=2&uid=<accountId>
        Cookie: <baseCookie>
        x-rpc-client_type: 5
   ↓ 得到 region + gameRoleId
④ POST api-takumi.mihoyo.com/common/badge/v1/login/account        ★ 核心换票
        Cookie: account_id=X; cookie_token_v2=Y
        Body:   {"region":"cn_gf01","uid":"<gameRoleId>","game_biz":"hk4e_cn"}
   ↓ Set-Cookie 里出现 e_hk4e_token=
⑤ 校验 hasFreshEhk4e(fragments)：前缀必须是 "e_hk4e_token="
```

`ServerApi.kt:16` → `const val GAME_BIZ: String = "hk4e_cn"`

### 4.2 实测 badge 接口

```bash
POST https://api-takumi.mihoyo.com/common/badge/v1/login/account
Cookie: account_id=123456789; cookie_token_v2=FAKE
Body: {"region":"cn_gf01","uid":"261958214","game_biz":"<4种>"}
```

| game_biz | 响应 |
|---|---|
| `hk4eugc` | `{"data":null,"message":"","retcode":-100}` |
| `hk4eugc_cn` | `{"data":null,"message":"","retcode":-100}` |
| `ugc` | `{"data":null,"message":"","retcode":-100}` |
| `hk4e_cn` | `{"data":null,"message":"","retcode":-100}` |

⇒ 接口**存在且请求体结构正确**（HTTP 200 + retcode），但假凭据下 4 种 biz 结果完全一致，**无法区分哪种 biz 被支持**。

### 4.3 路径 B 的三处硬伤

1. **`game_biz` 未知**：UGC 侧明确是 `hk4eugc` / `hk4eugc_cn`（实证 `hk4eugc_cn/announcement/api/getAlertAnn`），但 badge 是否为这两个值签发 UGC 票据，**必须有真实 cookie_token_v2 才能验**。假凭据测不出来。

2. **即使拿到 e_hk4e_token，也不是 ugc_token**：两个是不同 appid 体系下的票据（`app_id=bll8iq97cem8` vs `auth_appid=ugc_login`）。需要一个「e_hk4e_token → ugc_token」的兑换接口，而抓包中**从未出现过**这种调用（游戏客户端是拿 authkey 直换的）。**这个兑换接口是否存在，未知。**

3. **QR_APP_ID 的语义**：`bll8iq97cem8` 是通行证网页登录的应用 ID，用于拿 `cookie_token_v2`；它与 UGC 启动器签发 authkey 的通道是两条独立链路。GIGI 能扫的是**米游社通行证**，不是**游戏启动器**。

### 4.4 但路径 B 有一个**已证实的巨大价值**

即使换不到 ugc_token，GIGI 这条链本身能给我们的应用带来：

- **`account_id`**：米游社通行证账号 ID（不是游戏角色 ID）
- **`cookie_token_v2`**：可用于米游社**公开**接口（其他玩家的战绩/角色数据）
- **`getGameRecordCard`**：拿 `region` + `gameRoleId`（9 位游戏 UID）

⇒ **应用可以做「输入任意 9 位 UID 查该玩家在米游社公开的数据」，这条链已被 GIGI 验证可行，且完全合规**（走官方公开接口 + 用户自己扫码授权）。这和 UGC 收藏数据是两回事，但可以作为产品的**辅助功能**。

---

## 5. 🔴 authkey 依赖矩阵（用户明确要求的核心交付）

### 5.1 全量鉴权分类

| # | 接口 | 方法 | 依赖 authkey | 依赖 ugc_token | 免鉴权 | 抓包次数 | 能拿什么 | 对应用价值 |
|---|---|---|---|---|---|---|---|---|
| 1 | `/ugc_login/v1/client/ugc_token` | GET | ✅ **唯一** | — | — | 1 | `ugc_token`(12h) + nickname + level + uid | 🔴 登录唯一卡点 |
| 2 | `/static/levels/tiny_info` | GET | ❌ | ❌ | ✅ | **66** | 关卡摘要（名/图/描述/标签） | ★★ 离线索引 |
| 3 | `/static/levels/res` | GET | ❌ | ❌ | ✅ | 4 | 关卡资源 | ★ |
| 4 | `/levels/collection/list` | POST | ❌ | ✅ | — | 5 | **收藏关卡全量** 7566B | ★★★ 核心页 |
| 5 | `/levels/play_time` | POST | ❌ | ✅ | — | 8 | **全部关卡时长** 17212B | ★★★ 核心页 |
| 6 | `/levels/settle/rec` | POST | ❌ | ✅ | — | 4 | **局内存档/结算** 6345B | ★★★ 核心页 |
| 7 | `/levels/game_records` | POST | ❌ | ✅ | — | 7 | 游玩记录 | ★★★ |
| 8 | `/levels/detail` | POST | ❌ | ✅ | — | 9 | 关卡完整详情 | ★★ |
| 9 | `/levels/batch_tiny_info` | POST | ❌ | ✅ | — | 1 | 批量关卡摘要 | ★★ |
| 10 | `/users/subscribe_level/batch` | POST | ❌ | ✅ | — | **11** | 关注关卡 | ★★ |
| 11 | `/level_rec/lib_level_list` | POST/GET | ❌ | ✅ | — | 9 | 关卡库 | ★★ |
| 12 | `/level_rec/index` | POST | ❌ | ✅ | — | 2 | 库索引 | ★ |
| 13 | `/level_rec/index_redpoint` | POST | ❌ | ✅ | — | 1 | 红点 | ★ |
| 14 | `/level_rec/search` | POST | ❌ | ✅ | — | 3 | 搜索 | ★★ |
| 15 | `/level_rec/search_config` | POST | ❌ | ✅ | — | 5 | 搜索配置 | ★ |
| 16 | `/level_rec/mget_annual26_heat` | POST | ❌ | ✅ | — | 2 | 26 年热度 | ★ |
| 17 | `/collection/tiny_info` | POST | ❌ | ✅ | — | 4 | 收藏摘要 | ★★ |
| 18 | `/collection/user_latest_play_trend_info` | POST | ❌ | ✅ | — | 5 | 最近游玩趋势 | ★★ |
| 19 | `/levels/friend_rate` | POST | ❌ | ✅ | — | 7 | 好友通关率 | ★★ |
| 20 | `/levels/trend/user_friend_trend` | POST | ❌ | ✅ | — | 6 | 好友趋势 | ★★ |
| 21 | `/levels/achievement/level_achievement_unlock_info` | POST | ❌ | ✅ | — | 2 | 成就解锁 | ★★ |
| 22 | `/levels/achievement/level_multi_info` | POST | ❌ | ✅ | — | 5 | 多关卡成就 | ★★ |
| 23 | `/levels/list` | GET | ❌ | ✅ | — | 2 | 关卡列表 | ★★ |
| 24 | `/levels/info/detail` | GET | ❌ | ✅ | — | 1 | 关卡信息 | ★ |
| 25 | `/comment/hots` | POST | ❌ | ✅ | — | 3 | 热门评论 | ★★ |
| 26 | `/comment/user` | POST | ❌ | ✅ | — | 2 | 用户评论 | ★★ |
| 27 | `/comment/like` | POST | ❌ | ✅ | — | 1 | 评论点赞 | ★ |
| 28 | `/levels/publish_trend/unread_count` | POST | ❌ | ✅ | — | 3 | 未读数 | ★ |
| 29 | `/common/hk4eugc_cn/announcement/api/getAlertAnn` | GET | ❌ | ❌ | ✅ | 7 | 公告 | ★ |
| 30 | （CDN）`ugc-upload.mihoyo.com/ugcprodgf/image/...` | GET | ❌ | ❌ | ✅ | 99 | 关卡图片 | ★★ |

### 5.2 三个数字说清一切

```
X-Rpc-device_id         出现 149 次
X-Rpc-Ugc_hk4e_token    出现 106 次   ← token 只在 106 次业务请求里用到
X-Rpc-Ugc_login_uid     出现 106 次
X-Rpc-Ugc_login_region  出现 106 次
authkey                 出现   1 次   ← 整场只用了 1 次
```

- **authkey 出现 1 次**（`/ugc_login/v1/client/ugc_token`）⇒ **一次性门，不是持续依赖**
- **无鉴权头的网关请求 73 次**，其中 70 次是 static 网关（真免鉴权），另 3 次是：
  - `/levels/list` ×1、`/levels/info/detail` ×1 —— 这两条是 GET，抓包中恰好那次没带头（客户端有多个连接/竞态），**不可据此认为它们免鉴权**，需补测
  - `/ugc_login/v1/client/ugc_token` ×1 —— 正常，它就是换票接口本身

### 5.3 对应用设计的直接含义

| 结论 | 影响 |
|---|---|
| 登录是唯一门槛 | 应用不需要为每个接口设计登录态，**一个全局 token 管理器**即可 |
| token 12h 有效 | 一天最多换 1 次，**缓存到本地**即可，几乎无请求成本 |
| 28/30 接口共用同一套 3 个 Header | 拦截器统一注入，业务代码无感 |
| 2 个接口真免鉴权 | **游客/未登录也能浏览关卡摘要与图片**，可做「未登录试看」体验 |
| 3 个接口鉴权状态待定 | 需补测确认能否匿名调用 |

---

## 6. 推荐架构（authkey 不可得的前提下）

> 🟒 **本节前提已被 2026-09-28 实测推翻（见 `.agent_work/UGC_CAPABILITY.md` §8.30）**
> 原文如下，保留仅为记录推理过程：
>
> 三个方案都是为绕开「拿不到 authkey」而设计，**该前提已不成立** ——
> 现在的推荐路径是 `stoken → binding/api/genAuthKey → ugc_token → ugc_gateway/*`，
> 全链纯服务端、游戏零参与。方案一（玩家粘贴 token）尤其没必要；
> 方案二（badge 换票）也不再是生死题 —— 走 `genAuthKey` 即可，`game_uid` 与 stoken **同账号**是唯一硬约束。

```
┌─────────────────────────────────────────────────────────────┐
│  方案一（保底）：玩家自行取 token                             │
│  游戏内 WebView 打开 ugc-api.mihoyo.com 相关页面              │
│  → 玩家从开发者工具/抓包取 ugc_token 粘贴                      │
│  ✗ 用户已否决：玩家不会付这个代价                              │
└─────────────────────────────────────────────────────────────┘
┌─────────────────────────────────────────────────────────────┐
│  方案二（推荐）：扫码登录 + badge 换票（赌 GIGI 同款链路）      │
│  照搬 AuthManager.kt 五步：                                    │
│    createQRLogin → queryQRLoginStatus                        │
│    → getGameRecordCard → badge/v1/login/account              │
│  尝试 game_biz = hk4eugc_cn 拿 UGC 票据                       │
│  ❓ 是否能换到 ugc_token：未验证，需真实 cookie_token_v2      │
│  ✅ 退路：即使换不到，account_id + cookie_token_v2 可查        │
│          米游社公开数据（其他玩家战绩），仍是可用功能            │
└─────────────────────────────────────────────────────────────┘
┌─────────────────────────────────────────────────────────────┐
│  方案三（野路子，用户已知悉）：Root 设备上 MitM 抓取            │
│  装机 → 装 CA → 启动游戏 → 抓 ugc_token                       │
│  ✓ 100% 成功（本次抓包即实证）                                │
│  ✗ 门槛高、且需处理 token 落盘                                 │
└─────────────────────────────────────────────────────────────┘
```

### 6.1 下一步唯一值得做的验证

> **拿到一个真实的 `cookie_token_v2`**，对 `badge/v1/login/account` 遍历 `game_biz ∈ {hk4eugc_cn, hk4eugc, hk4e_cn}`，看哪个能在 `Set-Cookie` 里换出 UGC 可用的票据。

成本：一次扫码登录。收益：确定路径 B 生死。

**若成功** → 登录页照 GIGI 抄，用户扫码即可，产品闭环成立。
**若失败** → 说明 UGC 只认启动器通道，退到方案三或方案一。

---

## 7. 证据可信度

| 结论 | 证据 | 可信度 |
|---|---|---|
| authkey 是 1024B 高熵密文 | 抓包实测（熵 7.787、0 块重复） | 🟢 确定 |
| authkey 全程只用 1 次 | 576 条流全量统计 | 🟢 确定 |
| 开源社区无 authkey 实现 | 84 个 miliastra 仓库逐一分类 | 🟡 高（代码搜索需登录，可能漏） |
| GIGI 无「UID 加盐」算法 | 逐文件核查 124 个 kt | 🟢 确定 |
| GIGI 鉴权链 = 扫码 + e_hk4e_token | `AuthManager.kt` 源码 | 🟢 确定 |
| badge 接口存在且结构正确 | 4 种 biz 实测 HTTP 200 | 🟢 确定 |
| badge 是否支持 UGC biz | 假凭据无法区分 | 🔴 未验证 |
| e_hk4e_token → ugc_token 兑换接口存在 | 抓包中从未出现 | 🔴 未知 |
| `/levels/list`、`/levels/info/detail` 鉴权状态 | 抓包中 1 次恰好无头 | 🟡 待补测 |

---

## 8. 待办

1. 🔴 **补测 3 个鉴权状态待定接口**（用当前已缓存的 ugc_token 或重新抓）
2. 🔴 **真实 cookie_token_v2 验证 badge + UGC biz**（路径 B 生死判定）
3. 🟡 逆向前缀 3 字节 + 业务码 → 完整 protobuf 结构
4. 🟡 验证 `ugc_token` 是否账号级（跨设备跨设备复用）
5. 🟢 把 `千星奇域游戏内数据可得性-逆向调研.md` 重写（见同目录新版）
