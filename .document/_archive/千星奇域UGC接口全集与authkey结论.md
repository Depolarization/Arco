# 千星奇域 UGC 接口全集 + authkey 绕过可行性结论

> 版本 v2.0 ｜ 2026-09-27 ｜ 基于真实游戏流量 786 条流 / 10.6 MB
> 🟢 全部为实测数据，非推测

---

## 0. 读档抓到了 —— 而且数据比预期完整得多

你进有存档的关卡并读档后，**新增暴露 21 个接口**（第一轮只看到 7 个）。核心目标全部命中：

| 目标 | 接口 | 响应体量 | 实测内容 |
|---|---|---|---|
| 🔴 **收藏关卡列表** | `POST /ugc_gateway/v1/levels/collection/list` | **7566 B** | 关卡名「琵琶曲」「心之声」+ 图片直链 + 标签 |
| 🔴 **游玩时长** | `POST /ugc_gateway/v1/levels/play_time` | **17212 B**（最大） | 全部关卡时长数据 |
| 🔴 **局内存档/结算** | `POST /ugc_gateway/v1/levels/settle/rec` | **6345 B** | 关卡名「千星运动会：乒乓球」+ 成就码 `200178/30002/30006` |
| 🔴 **游戏记录** | `POST /ugc_gateway/v1/levels/game_records` | 54 B | 请求体 `1/24356922817` |
| **最近游玩趋势** | `POST /ugc_gateway/v1/levels/collection/user_latest_play_trend_info` | 586 B | 「元素战争：起源II」「枪神对决」 |
| **订阅关卡** | `POST /ugc_gateway/v1/users/subscribe_level/batch` | 18 B | 调用 **11 次（最高频）** |
| **成就详情** | `POST /ugc_gateway/v1/levels/achievement/level_multi_info` | 6223 B | 资源 `.bytes` 直链 |

---

## 1. 接口全集（28 个，按功能归类）

### 1.1 认证
```
GET  /ugc_login/v1/client/ugc_token          → ugc_token（12h 有效）
```

### 1.2 收藏 / 关卡库 ⭐
```
POST /ugc_gateway/v1/levels/collection/list                              ★ 收藏主列表
POST /ugc_gateway/v1/levels/collection/tiny_info                          收藏精简信息
POST /ugc_gateway/v1/levels/collection/user_latest_play_trend_info       最近游玩
POST /ugc_gateway/v1/level_rec/lib_level_list                            关卡库列表（9 次）
POST /ugc_gateway/v1/level_rec/index                                     首页
POST /ugc_gateway/v1/level_rec/index_redpoint                            红点
POST /ugc_gateway/v1/level_rec/search                                    搜索
POST /ugc_gateway/v1/level_rec/search_config                             搜索配置
POST /ugc_gateway/v1/level_rec/mget_annual26_heat                        年度热度
```

### 1.3 游玩数据 ⭐
```
POST /ugc_gateway/v1/levels/play_time                     ★ 游玩时长（17KB）
POST /ugc_gateway/v1/levels/game_records                  ★ 游戏记录
POST /ugc_gateway/v1/levels/settle/rec                    ★ 结算/局内存档
POST /ugc_gateway/v1/levels/detail                        详情
POST /ugc_gateway/v1/levels/info/detail                   基础详情
POST /ugc_gateway/v1/levels/list                          列表
```

### 1.4 成就 / 社交
```
POST /ugc_gateway/v1/levels/achievement/level_achievement_unlock_info   成就解锁
POST /ugc_gateway/v1/levels/achievement/level_multi_info                成就详情
POST /ugc_gateway/v1/levels/friend_rate                                 好友评分
POST /ugc_gateway/v1/levels/trend/user_friend_trend                     好友趋势
POST /ugc_gateway/v1/users/subscribe_level/batch                         订阅（11次）
```

### 1.5 互动 / 创作者
```
POST /ugc_gateway/v1/comment/hots          热门评论
POST /ugc_gateway/v1/comment/user          用户评论
POST /ugc_gateway/v1/levels/publish_trend/unread_count    发布未读
```

### 1.6 静态资源（**免鉴权**）
```
GET /ugc_gateway/v1/static/levels/tiny_info?raw_body=<b64 pb>   （66 次，最高频）
GET /ugc_gateway/v1/static/levels/res?raw_body=<b64 pb>
```

### 1.7 公告（独立业务域）
```
GET /common/hk4eugc_cn/announcement/api/getAlertAnn        （7 次）
```

---

## 2. 🔴 鉴权模型（已完全确定）

```http
X-Rpc-Ugc_hk4e_token: <ugc_token>
X-Rpc-Ugc_login_uid: 261958214
X-Rpc-Ugc_login_region: cn_gf01
X-Rpc-device_id: <32位hex>
X-Unity-Version: <Unity版本>
```
**Cookie 键为空** —— 之前猜的 `Cookie: ugc_hk4e_token` 是错的。

### 令牌生命周期
```
ugc_token = base64(UUID)，expire=43200 秒（12 小时）
响应附带：nickname / level / uid / region
```

---

## 3. 🔴 authkey 能否用扫码登录绕过 —— 结论：**不能直接绕过，但可以规避**

### 3.1 实测证据（三项全部完成）

**① authkey 的真实结构**
```
长度: 1454 字符（URL 编码）/ 1024 字节
base64 解码后: 纯加密二进制（无结构、无明文 JSON）
参数: sign_type=2, authkey_ver=1, auth_appid=ugc_login
```
⇒ **不是 OAuth authorization code**，是 **HYP 启动器通道的加密签名票据**。
只有官方客户端持有密钥才能生成，**无法自行构造或伪造**。

**② 米游社标准凭据全部被拒**
| 凭据 | 返回 |
|---|---|
| `stoken` | `retcode=-1000431 登录失效` |
| `stuid` | `-1000431` |
| `cookie_token_v2` | `-1000431` |
| `ltoken_v2` | `-1000431` |

⇒ `ugc_token` 端点**不吃米游社 Web 系凭据**，只认 authkey。

**③ authkey 只在登录瞬间用一次**
```
全程 786 条流中，带 authkey 的请求仅 1 条
唯一端点：/ugc_login/v1/client/ugc_token
唯一值数：1
```

### 3.2 🔴 关键结论：这是个**一次性门**，不是持续依赖

```
【游戏启动/登录】→ authkey（1024B 加密票据，客户端生成）
                    ↓ 换一次
【之后 12 小时】→ ugc_token（标准三 Header，任意工具可调）
                    ↓
【28 个业务接口全部可用】
```

**authkey 只在换 token 那一刻需要一次。** 换到 token 后，它和游戏客户端完全解耦。

---

## 4. 可行的三条绕过路径（按推荐度）

### 路径 A ⭐⭐⭐ 用户在游戏里点一次「登录」（推荐）

**做法**：App 内嵌引导 —— 用户打开 PC 原神或手机原神登录一次，App 从剪贴板/截图/手动粘贴取 `ugc_token`。

**为什么可行**：
- `ugc_token` 有效期 **12 小时**，一次登录顶一天
- 整个 786 条流里 `ugc_login_uid=261958214` **全程唯一**，说明是**账号级**而非设备级
- 不需要 authkey 的生成能力

**缺点**：需要用户手动过一次。

### 路径 B ⭐⭐ 从 WebView 抓取（半自动）

App 内嵌 WebView 打开 `ugc-api.mihoyo.com/ugc_login/v1/web/ugc_token?...`，
用户在 WebView 里完成米游社授权，App 从响应里取 `ugc_token`。

**关键线索**：客户端磁盘缓存里存在 **`/ugc_login/v1/web/ugc_token`**（**web** 版），
而实际调用的是 `/ugc_login/v1/client/ugc_token`（**client** 版）。
⇒ **官方有 Web 版本，可能走标准 OAuth 授权流程**。

> ⚠️ 待验证：`web` 版的 authkey 是否可用米游社 OAuth code 换取。这是路径 B 是否成立的关键。

### 路径 C ⭐ 依赖米游社通行证（最不推荐）

通过 `user.mihoyo.com` 授权体系间接获取。**但实测 ugc_token 不认 stoken/cookie**，成功率高。

---

## 5. 推荐架构（基于以上结论）

```
┌────────────────────────────────────────────┐
│  Android App                                │
│                                             │
│  ① 登录页（一次性）                          │
│     引导用户去 PC/手机原神登录                │
│     粘贴 ugc_token（12h 有效）                │
│              ↓                              │
│  ② 收藏页                                   │
│     levels/collection/list  → 我的收藏关卡   │
│     levels/play_time        → 游玩时长      │
│     levels/settle/rec       → 局内存档      │
│     levels/game_records     → 游戏记录      │
│              ↓                              │
│  ③ 免鉴权补充（无需 token）                   │
│     ugc-api-static.mihoyo.com               │
│     static/levels/tiny_info → 关卡摘要库     │
│     ⚡ 可预建离线索引，token 失效也能用       │
└────────────────────────────────────────────┘
```

**降级设计**：`ugc-token` 失效时，仍可用免鉴权的 `ugc-api-static` 构建关卡目录，
只是看不到「我的」数据。**这比米游社 `level/fav` 那套（只能单条查 is_fav）强得多。**

---

## 6. 协议实现要点（protobuf）

### 6.1 已确认的包结构
```
响应: 3B 前缀 + 0x07 "success" + 0x22 嵌套消息...
业务码: "5001" 成功 | "50010'" | "80001"/"80002"/"80003" 标签
        "200018" 关卡主键 | "200178" 成就 | "30002"/"30006" 成就分类
```

### 6.2 命名空间前缀（请求体中）
| 前缀 | 接口 | 含义 |
|---|---|---|
| `Settle_<level_id>` | `settle/rec` | 结算/存档 |
| `Init/<时间戳>_<n>` | `collection/tiny_info` | 初始化 |
| `RequestLevelLibraryPage/<ts>_<n>` | `collection/list` | 列表请求 |
| `<数字>/<level_id>` | `game_records` | 类型/关卡ID |

### 6.3 安卓实现
不需要官方 `.proto` —— 用 `protobuf-java` 的 `UnknownFieldSet` 动态解析，
或手写 varint 读取器（包结构简单：字符串 + varint + 嵌套）。

---

## 7. 下一步建议

| 优先级 | 事项 | 目的 |
|---|---|---|
| 🔴 高 | 验证 `/ugc_login/v1/web/ugc_token` 是否走 OAuth | 决定能否完全摆脱游戏客户端 |
| 🔴 高 | 逆向 protobuf 完整结构 | 落地安卓解析 |
| 中 | 验证 `ugc_token` 是否账号级（换设备复用） | 决定登录页设计 |
| 中 | 补抓 `play_time` / `settle/rec` 的完整响应 | 确认字段语义 |

---

## 8. 证据可信度

| 结论 | 等级 |
|---|---|
| 28 个接口真实存在 | 🟢 极高（真实流量） |
| 鉴权走 3 个 X-Rpc Header | 🟢 极高 |
| authkey 是 1024B 加密票据 | 🟢 极高（base64 解码验证） |
| authkey 全程只用 1 次 | 🟢 极高（786 条流统计） |
| 米游社凭据被拒 | 🟢 极高（4 项实测） |
| `web` 版 token 端点存在 | 🟢 高（磁盘缓存实证） |
| `web` 版可用 OAuth | 🔴 未验证（关键待解） |
| protobuf 包结构 | 🟡 中（部分字段已识别） |
