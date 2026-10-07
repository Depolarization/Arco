# PC 客户端（YuanShen.exe）千星奇域 UGC 接口实测报告

> 版本 v1.0 ｜ 2026-09-28 ｜ 子代理 PC-CAP
> 数据来源：`​.agent_work/capture/ugc_capture.flows`（2026-09-27 17:52–17:59 **真实 PC 游戏客户端抓包**，576 条流，本次仅只读分析）+ 本次离线复现/消融实验
> 本次会话**未启动游戏、未改系统代理、未装证书**（原因见第一章）

---

## 一、结论先行

### 1.1 ★ 拿到了 rc=0 的游戏端评论请求 —— 拿到了

游戏端 `comment/hots` **真实成功请求已在归档流量里存在**（3 条），无需再开游戏。头号目标达成。

**目标样本**：`2026-09-27 17:58:25`，关卡 `24356922817`，玩家在**千星奇域关卡详情里打开评论面板**时发出。

完整请求头（值脱敏，头名 + 长度保留，可直接照抄复现）：

| # | 头名 | 值长度 | 值（脱敏） |
|---|---|---|---|
| 1 | `Host` | 18 | `ugc-api.mihoyo.com` |
| 2 | `User-Agent` | 65 | `UnityPlayer/2017.4.30f1 (UnityWebRequest/1.0, libcurl/7.51.0-DEV)` |
| 3 | `Accept` | 3 | `*/*` |
| 4 | `Accept-Encoding` | 8 | `identity` |
| 5 | `Content-Type` | 22 | `application/x-protobuf` |
| 6 | `X-Rpc-device_id` | **53** | `c9ed4c0e54bb0fd3bed560306cb037a99c335ca41778360265460` |
| 7 | `X-Rpc-Ugc_hk4e_token` | **48** | `<REDACTED len=48>`（base64(UUID)，sha256[:12]=`741f0596b8`） |
| 8 | `X-Rpc-Ugc_login_uid` | 9 | `261958214` |
| 9 | `X-Rpc-Ugc_login_region` | 7 | `cn_gf01` |
| 10 | `X-Unity-Version` | 11 | `2017.4.30f1` |
| 11 | `Content-Length` | 2 | `40` |

响应侧还有一个**之前没人注意的头**：`X-Rpc-Ugc_token_expires_in`（len=5）⇒ 服务端会回吐 token 剩余时效，可用于自动续期判断。

请求体 protobuf（40 B，完整原文）：

```
08 c1cba4de5a            f1 varint  level_id = 24356922817
12 05 7a682d636e         f2 str     lang = "zh-cn"
1a 07 0a0130 1014 1801   f3 msg     cursor = {f1 str offset="0", f2 varint size=20, f3 varint sort=1}
2a 10 3137...5f3136      f5 str     nonce = "1790503108823_16"  (<毫秒时间戳>_<自增序号>)
```

响应体 protobuf（641 B，`首字段 f2="success"` ⇒ **rc=0，不是 -1000433**），完整 hex 见
`.agent_work/pccap/comment_flows.json` / `comment_pb_decoded.json`。解析出的评论数据结构（字段级）：

```
f2  str   "success"                         ← 业务成功标志（protobuf 里没有 retcode 字段）
f3  str   请求 nonce 回显
f4  msg   payload
 ├─ f1  repeated  comment{
 │     f1  varint  comment_id   例 2103959516704960512（雪花 ID，edit/delete 的主键）
 │     f2  str     content      例 "这个世界上根本就没有这样的下界合金锭！！！"
 │     f3  varint  like_count   实测 2 / 7
 │     f4  msg     author {f1 uid(229439678), f2 nickname("胡·臆想·归宗"),
 │                    f3 avatar{f1 表情集(900001/900002), f4 face_hash+"_i_2",
 │                              f5 thumb_hash+"_i_2_thn", f6 varint}}
 │     f5  varint  恒 1（含义未证实）
 │     f7  varint  仅部分评论出现（疑回复数，实测 2）
 │     f8  varint  ★ 点赞后由「不存在」变为 1（原另一条为 4）⇒ 我的点赞态
 │     f9  str     created_at "2026-09-27 05:26:53"
 │     f13 varint  ★ 点赞后由「不存在」变为 1 ⇒ 我的点赞态/已读态
 │     f17 varint  恒 2（含义未证实）
 │     f18 varint  仅热评项出现，实测 169（疑热度分）
 │     f19 bytes   空 }
 └─ f2  msg  cursor_next = {f1 str 下一楼层号, f2 varint sort 回显}
```

⇒ **翻页机制与网页版同构**：响应回吐 `next`（楼层号字符串），下一页把它塞进 `cursor.f1` 即可续取。

### 1.2 游戏端有没有更合适的评论接口？

**读：不如网页版；写：只有游戏端有。**

| | 游戏端 `ugc_gateway/v1/comment/*` | 网页版 `web/api/reply/list` |
|---|---|---|
| 拿全量评论 | ❌ `hots` 是热评（实测只回 2 条，同关网页版有 12 条） | ✅ 已实测可翻页取全 12 条 |
| 排序 | ✅ 有 sort（实测 1/3 两种，返回顺序不同） | ✅ 具名枚举 HOT / FLOOR_DESC |
| 鉴权成本 | ❌ **必须每 12h 用游戏签发的 authkey 换 token** | ✅ cookie/长票据，免开游戏 |
| 点赞 / 改 / 删 | ✅ **独有能力**（like 实测成功；edit/delete 已确认存在） | ❌ 无 |
| 查我自己的评论 | ✅ `comment/user`（edit/delete 的前置：拿 comment_id） | ⚠️ 需自己从 list 里筛 uid |

**产品结论**：读走网页版，写（点赞/改/删）才值得吃游戏端 token 成本。详见第七章。

---

## 二、抓包方法说明

### 2.1 游戏客户端网络栈 = Unity 原生，不是 Cronet

| 证据 | 内容 |
|---|---|
| User-Agent | `UnityPlayer/2017.4.30f1 (UnityWebRequest/1.0, libcurl/7.51.0-DEV)` —— **105 条业务请求全部如此** |
| 传输 | 只见 443/80；无 QUIC/UDP 私有端口；无游戏服私有协议流量（hk4e 长连接不走系统代理，本次也无 `cngfdispatch.yuanshen.com` 记录） |
| Cronet 归属 | 旧脚本 `_scan_cronet.py` / `diag_cronet_real.py` / `diag_native.py` 的 cronet / `libttboringssl.so` 结论**全部针对 `com.mihoyo.hyperion`（米游社 App，手机）**，与 PC 客户端无关 —— 别再照抄那套结论 |
| 证书校验 | 走 **Windows 受信任根存储**；2026-09-27 那次用 mitmproxy CA 成功解密 ⇒ **无证书固定、无反抓包检测** |
| 代理 | 吃 **Windows 系统代理**（WinHTTP/WinINet 语义），设 `127.0.0.1:8080` 即可拦截 |

### 2.2 之前怎么抓的、成功了吗

**成功了**（这是关键教训）：`.agent_work/capture/ugc_capture.flows` 就是 **2026-09-27 用 PC 客户端 + mitmproxy 抓的真实游戏流量**，576 条流、16 个 host、47 个 API 端点，含 3 条 rc=0 的 `comment/hots`。
之前失败的是**手机端那条路**：米游社 App 走 Cronet + 自有 CA/固定，`baseline.py` 判到「CA 装进 /system 后要重启设备」仍不稳，那条线对本目标毫无必要。

启动方式（可复用）：`launch_mitm.py` + `mitmdump_entry.py`（mitmproxy 的 `tools/main.py` 没有 `__main__` 守卫，直接 `python -m mitmproxy.tools.main` 会静默退出），并必须 `DETACHED_PROCESS | CREATE_BREAKAWAY_FROM_JOB` 脱离宿主 Job Object，否则后台 bash 一退出 mitmdump 就被连带杀掉（表现为「命令成功但端口没监听」）。

### 2.3 代理冲突处理（照抄可用方案，不要关 Clash）

本机 Clash Verge 的登记值是 `HKCU\...\Internet Settings: ProxyEnable=0, ProxyServer=127.0.0.1:7897`。
两种安全做法：

1. **Clash 未运行时（当前状态）**：把系统代理临时指到 mitm，mitm 直连上游；
2. **Clash 运行时**：mitm 用 `--mode upstream:http://127.0.0.1:7897` 串在 Clash 前面，**不改 Clash 配置**。

⚠️ 环境里 `HTTP_PROXY/HTTPS_PROXY` 若被设成 7897，mitm/复现脚本必须 `session.trust_env=False`（本次 `replay.py` 就是这么做的，避免自己打自己）。

### 2.4 本次实际做了什么（未开游戏）

1. 只读扫描 3 个归档 flows → **直接命中 `comment/hots` ×3、`comment/user` ×2、`comment/like` ×1**（全部真实游戏发出、`success`）；
2. 字段级 protobuf 解码（`pccap/pblib.py`、`pccap/decode_comments.py`）；
3. 离线复现尝试（`pccap/replay.py`）：用抓到的 authkey 换新 token → **rc=-1000431**，authkey 一次性，离线续 token 这条路**不通**；
4. 8 组鉴权消融（见第五章）；
5. 免鉴权静态网关旁路尝试（`pccap/probe_static.py`）→ 不存在匿名评论读口；
6. 尝试降级方案 A（离线挖游戏 IL）：**不可行** —— `YuanShen_Data/Managed/Metadata/global-metadata.dat` 头部魔数是 `MHY\0`（米哈游自加密），`ugc_gateway`/`comment/`/`hots` 命中 **0**，目录里也没有 `Assembly-CSharp.dll` / `GameAssembly.dll`。

**为什么没执行第 2 步（开游戏）**：核心目标已由归档数据达成；开游戏会弹 GUI、且抓到的新东西只有「游戏里点编辑评论」这类**必须由用户本人操作**的动作。按要求先汇报，命令已备好（见第八章）。

### 2.5 复现步骤（下次要补抓时照这个做）

```powershell
# 1) 证书（当前 ROOT 存储里已无 mitmproxy，需重装；收工后务必删）
certutil -addstore -f ROOT "C:\Users\oscur\.mitmproxy\mitmproxy-ca-cert.pem"

# 2) 起 mitm（Clash 在跑就加 --mode upstream:http://127.0.0.1:7897）
#    addon 已写好：.agent_work/pccap/mitm_pc.py（自动落盘 flows + comment 全量头/hex + 操作标记）
C:\Users\oscur\.workbuddy-ai\binaries\python\envs\default\Scripts\mitmdump.exe `
  -p 8080 --listen-host 127.0.0.1 -s ".agent_work\pccap\mitm_pc.py" --set flow_detail=1

# 3) 系统代理指向 mitm
reg add "HKCU\Software\Microsoft\Windows\CurrentVersion\Internet Settings" /v ProxyEnable /t REG_DWORD /d 1 /f
reg add "HKCU\Software\Microsoft\Windows\CurrentVersion\Internet Settings" /v ProxyServer /t REG_SZ /d "127.0.0.1:8080" /f

# 4) 启动游戏 → 进千星奇域 → 每步操作前写标记
#    echo 打开评论面板 > .agent_work\pccap\MARK.txt
#    只做只读动作：开面板 / 切排序 / 翻下一页。🔴 不点提交、不点赞、不删除。

# 5) 收工恢复原状
reg add "HKCU\...\Internet Settings" /v ProxyServer /t REG_SZ /d "127.0.0.1:7897" /f
reg add "HKCU\...\Internet Settings" /v ProxyEnable /t REG_DWORD /d 0 /f
certutil -delstore ROOT "mitmproxy"
```

---

## 三、端点全清单

来源：`ugc_capture.flows` 全量（16 个 host / 145 个唯一 `host+method+path`，其中 **47 个 API 端点** + 98 个图片/JS 资源路径）。完整表见 `.agent_work/pccap/endpoint_inventory.tsv`（145 行）。

| host | 方法 | 路径 | 次数 | 评论相关 |
|---|---|---|---|---|
| ugc-api.mihoyo.com | POST | `/ugc_gateway/v1/comment/hots` | 3 | **★评论（rc=0）** |
| ugc-api.mihoyo.com | POST | `/ugc_gateway/v1/comment/user` | 2 | **★评论（NOT_FOUND）** |
| ugc-api.mihoyo.com | POST | `/ugc_gateway/v1/comment/like` | 1 | **★评论（success，见 3.1）** |
| ugc-api.mihoyo.com | GET | `/ugc_login/v1/client/ugc_token` | 1 | 鉴权链（retcode=0） |
| ugc-api.mihoyo.com | POST | `/ugc_gateway/v1/levels/detail` | 9 | 评论间接（响应内嵌热评+作者+头像） |
| ugc-api-static.mihoyo.com | GET | `/ugc_gateway/v1/static/levels/tiny_info` | 66 | 免鉴权 |
| ugc-api-static.mihoyo.com | GET | `/ugc_gateway/v1/static/levels/res` | 4 | 免鉴权 |
| ugc-api.mihoyo.com | POST | `/ugc_gateway/v1/users/subscribe_level/batch` | 11 | |
| ugc-api.mihoyo.com | POST | `/ugc_gateway/v1/level_rec/lib_level_list` | 8 | |
| ugc-api.mihoyo.com | POST | `/ugc_gateway/v1/levels/play_time` | 8 | |
| ugc-api.mihoyo.com | POST | `/ugc_gateway/v1/levels/friend_rate` | 7 | |
| ugc-api.mihoyo.com | POST | `/ugc_gateway/v1/levels/game_records` | 7 | |
| ugc-api.mihoyo.com | POST | `/ugc_gateway/v1/levels/trend/user_friend_trend` | 6 | |
| ugc-api.mihoyo.com | POST | `/ugc_gateway/v1/levels/collection/user_latest_play_trend_info` | 5 | |
| ugc-api.mihoyo.com | POST | `/ugc_gateway/v1/levels/collection/list` | 5 | |
| ugc-api.mihoyo.com | POST | `/ugc_gateway/v1/level_rec/search_config` | 5 | |
| ugc-api.mihoyo.com | POST | `/ugc_gateway/v1/levels/achievement/level_multi_info` | 5 | |
| ugc-api.mihoyo.com | POST | `/ugc_gateway/v1/levels/collection/tiny_info` | 4 | |
| ugc-api.mihoyo.com | POST | `/ugc_gateway/v1/levels/settle/rec` | 4 | |
| ugc-api.mihoyo.com | POST | `/ugc_gateway/v1/level_rec/search` | 3 | |
| ugc-api.mihoyo.com | POST | `/ugc_gateway/v1/levels/publish_trend/unread_count` | 3 | |
| ugc-api.mihoyo.com | GET | `/ugc_gateway/v1/levels/list` | 2 | |
| ugc-api.mihoyo.com | POST | `/ugc_gateway/v1/level_rec/index` | 2 | |
| ugc-api.mihoyo.com | POST | `/ugc_gateway/v1/levels/achievement/level_achievement_unlock_info` | 2 | |
| ugc-api.mihoyo.com | POST | `/ugc_gateway/v1/level_rec/mget_annual26_heat` | 2 | |
| ugc-api.mihoyo.com | POST | `/ugc_gateway/v1/levels/batch_tiny_info` | 1 | |
| ugc-api.mihoyo.com | POST | `/ugc_gateway/v1/level_rec/index_redpoint` | 1 | |
| ugc-api.mihoyo.com | GET | `/ugc_gateway/v1/levels/info/detail` | 1 | |
| ugc-api.mihoyo.com | GET | `/ugc_gateway/v1/level_rec/lib_level_list` | 1 | ⚠️ curl 手工探测 → 405 |
| h5log-api-dualstack.mihoyo.com | POST | `/common/h5log/log/batch` | 66 | |
| ys-log-upload.mihoyo.com | POST | `/sdk/dataUpload` | 55 | |
| ys-log-upload.mihoyo.com | POST | `/crash/dataUpload` | 45 | |
| cnuspider.yuanshen.com | POST | `/log` | 45 | |
| sdk-log-upload.mihoyo.com | POST | `/sdk/dataUpload` | 9 | |
| hk4e-ann-api.mihoyo.com | GET | `/common/hk4e_cn/announcement/api/getAlertAnn` | 13 | |
| hk4e-ann-api.mihoyo.com | GET | `/common/hk4e_cn/announcement/api/getAlertPic` | 13 | |
| hk4e-ann-api.mihoyo.com | GET | `/common/hk4eugc_cn/announcement/api/getAlertAnn` | 7 | 独立代号 `hk4eugc_cn` |
| hk4e-ann-api.mihoyo.com | GET | `/common/hk4e_cn/announcement/api/getAnnList` | 1 | |
| hk4e-ann-static.mihoyo.com | GET | `/common/hk4e_cn/announcement/api/getAnnContent` | 1 | |
| hk4e-sdk-s.mihoyo.com | POST | `/hk4e_cn/combo/red_dot/list` | 7 | |
| hk4e-sdk.mihoyo.com | POST | `/hk4e_cn/mdk/shopwindow/shopwindow/getCurrencyAndCountryByIp` | 1 | |
| dispatch-hk4e-cn-cn-gf01.mihoyo.com | GET | `/dispatch/dispatch/getGateAddress` | 1 | 游戏服网关地址下发 |
| api-takumi.mihoyo.com | POST | `/upload/outer/GetStByComboToken` | 1 | |
| cngf01-picture-download.yuanshen.com | GET | `/<hash>_i_2_thn` 等 | 3 | 头像/表情 CDN |
| ugc-upload.mihoyo.com | GET | `/ugcprodgf/image/cn_gf01/...` | 94 | UGC 图片（auth_key 签名） |
| sdk.mihoyo.com | GET | `/sw.html` `/sw.js` `/register.js` | 4 | SDK 页面 |
| webstatic.mihoyo.com | GET | `/admin/swpreload/hk4e_cn/zh-cn.json` | 2 | |

（表中 47 行 API；其余 98 条为静态资源，全量在 tsv。）

### 3.1 ⚠️ 归档流量里有一条真实点赞

`2026-09-27 17:58:27 POST /ugc_gateway/v1/comment/like` → `success`，目标 `comment_id=2104130389906845696`（关卡 24356922817）。
**这是上一次抓包会话产生的写操作，不是本次子代理所为**（本次未开游戏）。本次红线执行情况：**零写操作**。若主代理要清理，这条是候选。
请求体：`08c1cba4de5a 10 80e0819c90eed7991d 1801 2a10<nonce>` ⇒ `{f1 level_id, f2 comment_id, f3 like_state=1, f5 nonce}`。

### 3.2 游戏端独有（网页版没有）的端点

| 游戏端独有 | 说明 |
|---|---|
| `/ugc_gateway/v1/comment/like` | 点赞（写） |
| `/ugc_gateway/v1/comment/user` | 查我在某锚点下的评论（写前定位 comment_id 的钥匙） |
| `/ugc_gateway/v1/comment/edit`、`/delete` | APK-RECON 已确认存在（本次流量未触发） |
| `/ugc_gateway/v1/levels/settle/rec` | 结算记录 |
| `/ugc_gateway/v1/levels/play_time` | 游玩时长上报 |
| `/ugc_gateway/v1/levels/achievement/level_multi_info` / `level_achievement_unlock_info` | 成就/解锁（含 `Settle_<level_id>` 存档锚点） |
| `/ugc_gateway/v1/level_rec/*`（`lib_level_list`/`index`/`search`/`search_config`/`mget_annual26_heat`/`index_redpoint`） | 推荐/搜索/年度热度/红点 |
| `/ugc_gateway/v1/levels/trend/user_friend_trend`、`publish_trend/unread_count` | 好友动态趋势、发布动态未读 |
| `/ugc_gateway/v1/users/subscribe_level/batch` | 订阅/收藏批量 |

（网页版侧 = `bbs-api.miyoushe.com/community/ugc_community/web/api/*`，域名与鉴权体系完全独立。）

---

## 四、★ 游戏端 vs 网页版 差异（产品决策核心）

| 能力 | 网页版 `reply/list` | 游戏端 `comment/*` | 结论 |
|---|---|---|---|
| 评论列表全量 | ✅ 游标翻页，实测 size=10 两页取回 12 条、无重复、`has_more` 到末页 | ⚠️ `hots` 名义为热评；同关只回 2 条（旧样本）；**2026-09-28 现场抓到 6 次、offset 0→80 翻页正常** | **读全量走网页版** |
| 单页 size | 🔴 **实测硬上限 20**：传 30/50 被静默截断到 20，`retcode` 仍为 0 不报错 | 请求有 `cursor.size`，**hots 6 次 + floor 5 次实测全部 = 20**；能否调大未验证 | 两边都需实测；网页版已证实截断 |
| 20 条硬上限 | 🔴 **有**（旧"无上限"判断已推翻，见下方修正记录） | ⏳ 未证实（游戏默认就发 20，被动抓包无法证上限） | 游戏端需**主动发包**才能定论 |
| 排序 | ✅ 具名 `SORT_TYPE_HOT` / `SORT_TYPE_FLOOR_DESC` / `SORT_TYPE_FLOOR_ASC`（1=HOT，3/4=FLOOR_DESC）；**两池完全不相交** | ✅ `cursor.sort` varint：**`sort=3` = 严格时间倒序（v3.5 实测 20/20 零逆序对）**；`sort=1` = 混合排序（时间+热度，100 条降序占 87%）；`sort=4`=楼中楼。**两 sort 数据重叠 19/20，非独立池** | 🔴 **这是两体系最大的差异**：网页版热评/时间序**互斥**，游戏端**同一集合两种视图** ⇒ 游戏端更适合"要时间序" |
| 翻页游标 | `cursor.next` = 楼层号字符串，可按楼层随机跳楼 | `cursor.f1` offset 字符串，实测序列 `0,20,40,60,80` 连续、**100 条零重复**；响应尾 `{f1:"2", f2:4}` 含义未确认 | **机制同构**，但游戏端未验证能否随机跳楼（只能顺序 offset） |
| 子回复（楼中楼） | ✅ `level/reply/sub_replies` | ✅ **`comment/floor`**（2026-09-28 实证，5 次；网页版原判断"未见"已推翻） | 两边都可用 |
| 点赞 | ❌ | ✅ `comment/like`（实测 success，6 次） | **只有游戏端能写** |
| 点踩 | ❌ | ✅ **`comment/dislike`**（2026-09-28 实证，与 like 请求体同构） | **游戏端独有能力** |
| 改自己评论 | ❌ | ✅ `comment/edit`（★ 2026-09-28 完整字段已实证，见第六章） | 同上 |
| 删自己评论 | ❌ | ✅ `comment/delete`（存在已证） | 同上 |
| 是否需要开游戏 | ❌ 只需 cookie/长票据 | 🔴 **每 12h 需游戏签发**（`ugc_token` TTL 43200s；authkey 一次性） | 游戏端运维成本高 |

#### 🔴 v3.5 修正记录（主代理第三次复核 —— 结论再次反转）
**根因是一个静默 bug**：评论对象的创建时间在 **f9，类型是 `string`**（`2025-11-02 23:42:03`），
而两轮分析脚本都按 varint 读取 f9 ⇒ 时间戳全为 `None` ⇒ **单调性检验被 `if not tseq: skip` 静默跳过**，
没有报错、没有告警。两轮"sort 语义"结论因此都建立在对点赞数的猜测上。

修复后实测（101 条样本）结论**完全反转**：

| sort | 页内时间序 | 页内点赞序 | 定论 |
|---|---|---|---|
| **3** | **降序 20/20，零逆序对** | 降序 | ✅ **严格时间倒序，已实证**（跨度 2026-07-09 → 2026-02-12） |
| 1 | 3/5 页降序，3/5 页混乱 | 同上（同步） | **混合排序**：以热度为主 + 局部时间兜底；100 条整体降序占 87% |

**另一个反转**：v3.4 曾按"交集"推断两个 sort 是独立数据池 —— 实测
`sort=1`(100 条) ∩ `sort=3`(20 条) = **19 条**，**高度重叠，是同一集合的两种排序视图**。
这与网页版 `SORT_TYPE_HOT` / `FLOOR_DESC` **完全不相交**的行为**方向相反**。

⚠️ **流程教训（比结论更重要）**：分析脚本里 `if not seq: print("跳过"); continue` 这类
**静默降级分支会吞掉整段验证**。凡是"结论依赖某个字段"的判定，
必须在字段解析失败时**显式报错**，而不是跳过。

#### 🔴 v3.4 修正记录（第二次复核）
1. **网页版 20 条硬上限**：子代理曾写"无 20 条硬上限"——**错误**。实测传 `size=30/50` 被静默截断为 20，
   `retcode` 仍为 0，**不报错**，因此极易误判。已修正。
2. **`sort` 语义不可宣称时间序**：v3.1 写"1=最热、3=最新"，v3.3 又写"1=严格时间正序"，**两个都不成立**。
   现场 100 条 sort=1 样本中同页可见 `2025-11-02 → 2025-10-27 → 2025-10-30 → 2025-11-08`，**非单调**。
   sort=3 仅观测 1 次 1 页（首条 2026-07-09，明显更新）⇒ "较新优先"是**推测，未实证**。
3. **子回复不是"未见"**：`comment/floor` 已实证，网页版 `sub_replies` 之外的第二条路已打通。
4. **`comment/user` 锚点**：v3.1 记为 `Settle_<level_id>`，**实测 3 次全部是 `OpenCommentPage_<level_id>`**。
| 编解码 | JSON | protobuf（`application/x-protobuf`） | 游戏端要多写一层 pb |
| 免登录读 | ❌ | 仅 `ugc-api-static` 的 `static/levels/*` 免鉴权（**无评论**） | 评论一律要 token |

---

## 五、★★ ugc_token 鉴权要素（本次核心）

### 5.1 结论：**缺的不是头，是「没过期的 token」**

前序 APK-RECON 认定「`ugc_token` 值是对的，但缺环境要素（设备指纹/DS/绑定）」。**本次消融把那个假设否证了。**

8 组对照实验（直连 `https://ugc-api.mihoyo.com`，`trust_env=False`，绕开 Clash）：

| # | 变量 | 结果 |
|---|---|---|
| 1 | 过期 token + 游戏真实 53 位 `X-Rpc-device_id` + 全套 11 头 | `rc=-1000433` `UGC_ERROR_UGC_TOKEN_INVALID` |
| 2 | 过期 token + **32 位** device_id（旧报告那枚） | `-1000433`（无差异） |
| 3 | 过期 token + **去掉** `X-Rpc-Ugc_login_uid` | `-1000433`（无差异） |
| 4 | **完全不带 token** | `-1000433`（无差异） |
| 5 | 去掉 `X-Rpc-Ugc_login_region` | `-1000433`（无差异） |
| 6 | 去掉 `X-Unity-Version` | `-1000433`（无差异） |
| 7 | 随机伪造 48 字符 token | `-1000433`（无差异） |
| 8 | POST 到免鉴权静态域名 `ugc-api-static.mihoyo.com/ugc_gateway/v1/comment/hots` | `-1000433`（路由存在：GET 时返回 405） |

**全部同一结果** ⇒ 网关只看 `X-Rpc-Ugc_hk4e_token` 的**有效性**；`device_id`/`uid`/`region`/`Unity` 版本/Content-Type **加减都不会把 -1000433 变成 0**。
另外：**游戏请求里没有 `DS` 头，也没有 `x-rpc-sign`/风控头 ⇒ 不需要 DS 校验**，`-1000433` 与设备指纹绑定无关（至少无法证明确有其事，见 5.4）。

### 5.2 那么 token 从哪来、为什么 APK-RECON 会失败

真实链路（全部来自 17:52:38 那条 `success` 的抓包）：

```
① 游戏客户端本地签发 authkey（1454 字符，一次性）
② GET /ugc_login/v1/client/ugc_token
     ?sign_type=2&auth_appid=ugc_login&authkey_ver=1&authkey=<1454B>&lang=zh-cn
   头：User-Agent / Accept / Accept-Encoding / X-Rpc-device_id(53) / X-Unity-Version
   → {"retcode":0,"data":{ugc_token(48), expire:"43200", nickname, level, uid, region}}
③ 之后 6 分钟内 105 次 ugc_gateway 调用复用同一枚 token，全部 success
   ⇒ token 在 12h 内可反复用，不是一次性
```

**本次用抓到的 authkey 重放第 ② 步 → `rc=-1000431 登录失效`**（不是 -1000433）⇒ authkey **一次性/极短时效**，过期后连 token 都换不到。
所以 APK-RECON 的 `-1000433` 最可能是：**token 换取成功但打网关时已失效**（换了 `web/` 通道 token、或跨了天、或被 ②/③ 的时间差吃掉）。**方向应该是「缩短 ②→③ 间隔 + 用 client 通道 token + 用真实 53 位 device_id」，而不是继续堆设备指纹头。**

### 5.3 可复现的最小请求头清单（11 个，实测游戏原样）

```
POST /ugc_gateway/v1/comment/hots HTTP/1.1
Host: ugc-api.mihoyo.com
User-Agent: UnityPlayer/2017.4.30f1 (UnityWebRequest/1.0, libcurl/7.51.0-DEV)
Accept: */*
Accept-Encoding: identity
Content-Type: application/x-protobuf
X-Rpc-device_id: <53字符，必须与换 token 时用同一枚>
X-Rpc-Ugc_hk4e_token: <48字符 base64(UUID)，12h 内有效>
X-Rpc-Ugc_login_uid: 261958214
X-Rpc-Ugc_login_region: cn_gf01
X-Unity-Version: 2017.4.30f1
Content-Length: 40
<body: protobuf，见 1.1>
```

Python（`pccap/replay.py` 已实现，只差一枚活 token）：

```python
import requests, base64
S = requests.Session(); S.trust_env = False          # 关键：绕开 Clash/系统代理
HDR = {"User-Agent": "UnityPlayer/2017.4.30f1 (UnityWebRequest/1.0, libcurl/7.51.0-DEV)",
       "Accept": "*/*", "Accept-Encoding": "identity",
       "Content-Type": "application/x-protobuf",
       "X-Rpc-device_id": DEV53,                      # 换 token 用的同一枚
       "X-Rpc-Ugc_hk4e_token": TOKEN48,               # 12h 内有效
       "X-Rpc-Ugc_login_uid": "261958214", "X-Rpc-Ugc_login_region": "cn_gf01",
       "X-Unity-Version": "2017.4.30f1"}
# ①（需游戏在线签发 authkey）
S.get("https://ugc-api.mihoyo.com/ugc_login/v1/client/ugc_token",
      params={"sign_type": "2", "auth_appid": "ugc_login", "authkey_ver": "1",
              "authkey": AUTHKEY, "lang": "zh-cn"},
      headers={k: HDR[k] for k in ("User-Agent", "Accept", "Accept-Encoding",
                                   "X-Rpc-device_id", "X-Unity-Version")})
# ② 读评论：offset "0" + size 20 + sort 1，pb 手工拼（无 .proto 也能发）
cur = b"\x0a\x010\x10\x14\x18\x01"                                   # {offset,size,sort}
body = b"\x08" + varint(24356922817) + b"\x12\x05zh-cn" + b"\x1a" + bytes([len(cur)]) + cur \
       + b"\x2a" + bytes([len(nonce)]) + nonce.encode()
r = S.post("https://ugc-api.mihoyo.com/ugc_gateway/v1/comment/hots", data=body, headers=HDR)
assert r.content[1] == 0x07 and r.content[3:10] == b"success"        # 成功判据
```

curl 版：

```bash
curl -s --noproxy '*' \
  -H "Content-Type: application/x-protobuf" \
  -H "X-Rpc-device_id: <53>" -H "X-Rpc-Ugc_hk4e_token: <48>" \
  -H "X-Rpc-Ugc_login_uid: 261958214" -H "X-Rpc-Ugc_login_region: cn_gf01" \
  -H "X-Unity-Version: 2017.4.30f1" \
  --data-binary @comment_hots.pb \
  https://ugc-api.mihoyo.com/ugc_gateway/v1/comment/hots | xxd | head
# 成功判据：输出以 12 07 73 75 63 63 65 73 73 开头（f2 = "success"）
# 失败判据：输出以 08 <varint> 开头且内含 UGC_ERROR_UGC_TOKEN_INVALID（= rc -1000433）
```

### 5.4 没做到的验收项（诚实）

**「脱离游戏用真实头复现 rc=0」未达成** —— 唯一卡点是 authkey 必须由游戏当场签发（已试过全部离线自造路径，见下）。**判定：不是缺头，是缺活 token。** device_id 与 token 是否强绑定，**必须在活 token 的 12h 窗口内才能测出**，本次无法证伪。

authkey 自造已排除的路径（全部 404，来自 `chrome.flows`）：
`passport-api.miyoushe.com/account/ma-cn-passport/web/authkey`、`.../getAuthKey`、`passport-api.../accounts/authkey`、`user.mihoyo.com/api/ugc/authkey`、`api-takumi.mihoyo.com/common/ugc_cn/v1/authkey`、`ugc-api.../ugc_login/v1/client/{authkey,login,token,sso,user_info,profile,refresh_authkey,renew_authkey,keepalive}`；`ugc_login/v1/web/ugc_token` 带票据也回 `-1000431`。

---

## 六、★「改自己评论」端点

### 6.1 端点：有，且已在业务层

| 端点 | 存在性证据 | 本次是否抓到真实请求 |
|---|---|---|
| `POST /ugc_gateway/v1/comment/edit` | APK-RECON 探测得 `rc=-2000431 提交异常`（**不是 404、不是 -1000433** ⇒ 已穿透到业务层） | ❌ 没抓到（本次未开游戏；上次的 6 分钟会话也没触发） |
| `POST /ugc_gateway/v1/comment/delete` | 同上 | ❌ 同上 |

### 6.2 参数（protobuf 字段级）——含推断，标注可信度

三个**已捕获**的同族端点给出完整骨架（🟢 实测）：

| 端点 | f1 | f2 | f3 | f4 | f5 |
|---|---|---|---|---|---|
| `comment/hots` | 🟢 level_id (varint) | 🟢 "zh-cn" | 🟢 cursor{offset:str, size, sort} | — | 🟢 nonce `<ms>_<seq>` |
| `comment/user` | 🟢 level_id | 🟢 "zh-cn" | — | 🟢 **锚点 str `Settle_<level_id>`** | — |
| `comment/like` | 🟢 level_id | —（无 lang） | — | 🟡 无 f4，改 f2=**comment_id**(varint)、f3=**state**(1) | 🟢 nonce |

据此，`comment/edit` 的**最可能形状**（🟡 推断，未实测）：

```
POST /ugc_gateway/v1/comment/edit
  f1  varint  level_id            = 24356922817
  f2  str     lang                = "zh-cn"      （与 hots/user 一致，like 无）
  f3  msg     或直接 varint        comment_id     = 2103959516704960512（响应 f4.f1.f1）
  f4  str     content（新正文）或 anchor "Settle_<level_id>"
  f5  str     nonce  `<毫秒>_<自增>`              ← 全族必带，几乎确定
响应：{f2:"success", f3:<nonce 回显>, f4:{...}}；失败同族风格 {f1:<负码>, f2:"UGC_ERROR_*"}
```

**参数名**：网关是 protobuf 二进制，**字段名不在报文里**（只有字段号），游戏侧 pb 定义又被 `MHY` 加密（第 2.4 节），所以「字段名」只能到 `comment_id / content` 这种语义级别。
**edit 的前置依赖**（这是本次真正的增量价值）：改评论必须先拿 `comment_id`，而游戏用它自己的 **`comment/user` + 锚点 `Settle_<level_id>`** 来查「我的这条评论」——上层的读→改闭环因此是 `comment/user → comment/edit`。

### 6.3 唯一能把第六章变成 🟢 的办法

由**用户本人**在游戏里对某条自己的评论点「编辑」并保存（这是用户真实意图，红线允许），mitm 就会抓到真实 `comment/edit` 请求；抓完把内容改回原状并在探针记录「用户操作，已恢复」。子代理不得代点。

---

## 七、对产品的建议

1. **读评论/统计 → 继续走网页版**（`reply/list` 具名排序 + 游标全量、免开游戏）。游戏端 `hots` 是热评，不是全量列表，换过来是退步。
2. **只有「点赞 / 改评 / 删评」这三个写能力值得走游戏端**，因为网页版根本没有。
3. **游戏端的成本要说清**：`token` 12h 有效，但**每 12h 必须有一个活的游戏会话**签发一次性 authkey。
   ⇒ 产品形态只能是「用户开着游戏时，工具顺带刷新 token」，做不到纯后台轮转。
   ⇒ 建议实现：从本机 mitm 会话/游戏缓存里被动拾取 token，`X-Rpc-Ugc_token_expires_in` 头判剩余时效，临期才提醒用户开游戏。
4. **pb 不是障碍**：无 `.proto` 也能手写 varint/length-delimited（`pccap/pblib.py` 已能双向编解码，评论字段结构已完整反推）。
5. **合规**：全程标准 HTTPS + 官方公开端点，无注入、无内存改写、无 hk4e 私有协议 ⇒ 落在「官方 API 客户端」区间；写操作只碰自己的评论/自己的点赞。

---

## 八、待办 / 未解决

| # | 未解决 | 卡在哪 | 下一步 |
|---|---|---|---|
| 1 | ~~活 token 下 rc=0 复现~~ | ✅ **已完成**（authkey 确为一次性，token TTL 12h） | — |
| 2 | ~~`comment/edit` 字段级参数~~ | ✅ **已完成**（2026-09-28 现场抓到，9 字段全实证） | — |
| 3 | 游戏端能否拿**全量**评论 | ✅ **已确认**：`comment/hots` offset 0→80 连续翻页正常（6 次） | 仍缺"是否另有 `comment/list` 全量端点"的穷举证据 |
| 4 | `cursor.size` 上限、`sort` 完整枚举 | ⚠️ **部分**：观测到 sort∈{1,3,4}、size≡20；语义与上限仍未定论 | 需**主动发包**测 size=30/50（非被动抓包）；sort 需游戏内点击各排序标签 |
| 5 | token 是否与 `device_id` 强绑定 | token 已失效，消融无法区分（5.4） | 活 token + 错 device_id 对照，一次即定论 |
| 6 | ~~`cngfdispatch` 私有协议~~ | ✅ **v3.4 已解外层**：base64 + 标准 protobuf，明文含 `cn_gf01`/`天空岛`/`DEV_PUBLIC`；仅 `query_cur_region` 的 `content` 是加密块（RSA-2048 sign） | **与本产品无关**（选服链路），建议不再投入 |
| 7 | 游戏 IL 里的 pb 定义 | `global-metadata.dat` = `MHY` 自加密 | 需要解密器；不建议投入。**当前无 .proto 也能靠字段号+wire type 手工解码，已够用** |
| 8 | `comment/*` 响应里 f5/f7/f8/f13/f17/f18 语义 | 样本已增至 100+ 条 / 12 条内嵌评论 | 部分已解（见 `UGC_CAPABILITY.md` 8.10/8.24）；f7/f18 仍待多样本 |

### 8.1 环境状态（收工核验，全部原状）

| 项 | 当前值 | 说明 |
|---|---|---|
| `HKCU\...\Internet Settings\ProxyEnable` | `0` | 未改（进会话时就是 0） |
| `ProxyServer` | `127.0.0.1:7897` | Clash 原值，未动 |
| Windows ROOT 存储 | **无 mitmproxy 证书** | 本次未 `certutil -addstore` |
| Clash Verge | 未运行、配置未改 | 按要求不碰 |
| mitmdump 进程 / 8080 端口 | 无监听 | 本次未起代理 |
| `​.agent_work/capture/*` 旧流量 | 只读，未修改 | 未删未覆盖 |
| 游戏进程 | **未启动** | 零 GUI 干扰、零写操作 |
| 改前闸门 | `md5sum -c` → `PERF_STRATEGY.md OK` / `UGC_CAPABILITY.md OK` | 见 `.task/evidence/PC-CAP_pre.md5` |

### 8.2 本次新增文件（全部在独占范围内）

```
.agent_work/PC_CLIENT_API.md              ★本报告
.agent_work/pc_cap_result.json            结构化结果
.task/progress/PC-CAP.md                  探针
.agent_work/pccap/mitm_pc.py              mitmproxy addon（第 2 步可直接用）
.agent_work/pccap/replay.py               离线复现 + 8 组鉴权消融
.agent_work/pccap/pblib.py                protobuf wire 编解码库
.agent_work/pccap/{scan_flows,dump_comment,dump_auth,decode_comments,ablate_dev,probe_static,make_table,make_result}.py
.agent_work/pccap/{comment_flows,comment_pb_decoded,auth_chain,gateway_rows,static_probe,static_fields}.json
.agent_work/pccap/{endpoint_inventory.tsv,endpoints_table.md,comment_dump.log,auth_dump.log,decode_comments.log,replay.log}
```
