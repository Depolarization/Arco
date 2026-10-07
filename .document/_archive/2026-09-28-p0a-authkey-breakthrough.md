---
name: qixing-authkey-server-side-selfsign
description: 千星奇域 authkey 已证实可纯服务端自签（binding/genAuthKey + game_uid），并给出 UGC 网关 protobuf 调用规范
metadata:
  type: project
---

# 千星奇域 authkey 纯服务端自签（2026-09-28 P0-A/B 决定性突破）

## 核心结论

**authkey 无需游戏参与即可签发**，历史判定「服务端离线续签 ⛔ 不可行」已推翻。

完整链路（实测总耗时 <1s）：

```
stoken cookie（米游社扫码登录产物，TTL 48h）
  → POST api-takumi.mihoyo.com/binding/api/genAuthKey
       body: {game_biz:"hk4e_cn", game_uid:"<游戏uid>", region:"cn_gf01", auth_appid:"ugc_login"}
       ⚠️ game_uid 必须是【同一账号】的游戏 uid，跨账号会报 1016
       ⚠️ cookie 必须 5 字段齐全：stoken / mid / stuid / account_mid_v2 / account_id
       ⚠️ 不要加 x-rpc-verify_* (DS) 头，加了反而 -502
       → rc=0，authkey 344 字符
  → GET ugc-api.mihoyo.com/ugc_login/v1/client/ugc_token
       ?sign_type=2&auth_appid=ugc_login&authkey_ver=1&authkey=<ak>&lang=zh-cn
       → rc=0，token 48 字符，TTL 43200s
  → POST ugc-api.mihoyo.com/ugc_gateway/v1/<endpoint>
       → f2='success' + 真实数据
```

## UGC 网关调用规范（实测二分会确定）

**必需请求头**（去掉任一即 `-1000433 UGC_TOKEN_INVALID`）：
- `X-Rpc-device_id`
- `X-Rpc-Ugc_hk4e_token`（注意：token 走**头**，不在 query）
- `X-Rpc-Ugc_login_uid`
- `X-Rpc-Ugc_login_region`

**不需要**：`User-Agent` / `Accept` / `Content-Type` / `X-Unity-Version` / `x-rpc-app_id` / `x-rpc-game_biz`

**请求体是 protobuf**（`Content-Type: application/x-protobuf`），不是 JSON。
`levels/detail` 的 body 结构：`f1=level_id(varint) f2=2(varint) f3="zh-cn" f5="<ms时间戳>_<序号>"`

## 错误码语义（四层，已实证）

| 码 | 枚举名 | 含义 |
|---|---|---|
| `-1000431` | — | authkey 格式/签名不被接受 |
| `-1000432` | — | authkey 结构被接受，但已过期/已用过 |
| `-1000433` | `UGC_ERROR_UGC_TOKEN_INVALID` | token 无效（缺必需头也会报这个，**极具误导性**） |
| `-1000430` | `UGC_ERROR_INVALID_PARAM` | 参数缺失 |
| `-2000431` | `UGC_ERROR_LEVEL_ID_INVALID` | level_id 非法 |

⚠️ `-1000433` 不代表 token 过期 —— 缺 `X-Rpc-device_id` 等头时也报这个码。

## authkey 结构（三种形态）

| 来源 | 长度 | base64 解码 | 说明 |
|---|---:|---:|---|
| 游戏内 ugc_token 参数 | 1368 | 1024 B，熵 7.83 | 8×AES-128 块，服务端共享密钥实时加密 |
| binding/genAuthKey 自签 | 344 | 256 B | ★ 可用，已证实 |
| account/genAuthKey | 344 | 256 B | 可签发但 `game_biz` 只接受 `bbs_cn`（`hk4e_cn` 报 1002） |

`auth_appid` 枚举（签发端全部 rc=0）：`ugc_login` / `ugc` / `beyond` / `hk4e` / `webview` /
`webview_gacha` / `miliastra` / `miliastra_wonderland` / `ugc_login2` / `game_records`
⇒ **只有 `auth_appid=ugc_login` 签发产物能换到 ugc_token**，其余换 token 得 -1000431。

## 三个必须避开的坑

1. **`requests` 必须 `S.trust_env = False`** —— 系统代理指向 mitm 时，官方域名 SSL 校验必失败
2. **cookie 提取必须按账号配对** —— 一次抓包含两个账号时，`app/exchange` 先跑的是先登录那个
3. **PowerShell 5.1 按 GBK 解码无 BOM 的 .ps1** —— 脚本里任何中文注释/字符串都会炸解析器

## 冷启动抓包（P0-A）副产品

- `api-takumi.mihoyo.com/upload/outer/GetStByComboToken` = 阿里云 OSS 临时凭证（日志上传用），**不是 authkey**
- `cngfdispatch/query_cur_region` 响应 = `{content: 8536B base64→6400B 密文, sign: 344 base64→256B = RSA-2048 签名}`
  两个账号 content 逐字符相同率仅 1.73% ⇒ 绑定账号，但不是 authkey（authkey 1024B 装不下 6400B 的容器里且全量扫描无 1368 串）
- 上轮漏检根因：扫长 base64 阈值设成 >=800，把 344 档过滤掉了 ⇒ **扫密文长度阈值必须降到 300**

证据文件：`.agent_work/pccap/p0a/`（p0b2_cookies.py / p0c_verify.py / p0h_final.py / p0i_final.py）
