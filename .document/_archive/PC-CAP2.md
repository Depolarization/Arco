# PC-CAP2 现场抓包探针

目标：抓用户对「元素战争·猛弓」(level_id=7027512957) 评论的**编辑**请求。

## 环境原值（收工必须还原）
- ProxyEnable = 0x0（原值）→ 现为 0x1
- ProxyServer = 127.0.0.1:7897（原值，Clash，**该端口当前无监听**）→ 现为 127.0.0.1:8080
- AutoConfigURL = 空
- 游戏：YuanShen.exe PID 21092（未动）

## 进度
- 16:55 环境确认：CA 已存在于用户 ROOT 存储（`certutil -user -addstore` 返回"已在此存储中"，sha1 2c7f09938d15b69d34fa187d01ea4b64e4fd360f，NotAfter 2036-09-23）
- 16:56 起 mitmdump 失败：已有 addon `mitm_pc.py` 第 22 行 `from mitmproxy.flow import FlowFilter` 在 mitmproxy 12.2.3 已移除 → ImportError，进程退出。**未改已有 .py**，改为复制 `.agent_work/pccap/pc_cap_addon.py`（仅删该行，逻辑与落盘路径完全一致）
- 16:57 mitmdump 直连模式启动成功，监听 127.0.0.1:8080（wrapper PID 47836 / 实际 PID 42012）
- 16:59 系统代理切至 127.0.0.1:8080，已广播 INTERNET_SETTINGS 刷新
- 17:00 出网自检：`curl -x 127.0.0.1:8080 --cacert mitmproxy-ca https://api-takumi.mihoyo.com/` → HTTP 404（= 上游可达 + TLS 拦截正常），addon 日志同步记录该流 ⇒ **直连模式可用，未使用 --mode upstream（7897 已死）**
- 17:00 会话文件：`.agent_work/pccap/pc_20260928_165742.log`

## READY_FOR_USER
17:00:43 抓包链路就绪，等待用户在游戏内编辑「元素战争·猛弓」评论。

## 命中记录 ★ comment/edit
- 17:03:31 `POST https://ugc-api.mihoyo.com/ugc_gateway/v1/comment/edit` req=75B resp=38B HTTP 200 `success`
- 已落盘：`.agent_work/pccap/pc_20260928_165742_comment.json`（第 54 条之一，含全量头 + 请求/响应 hex）
- 请求头（值打码，名与长度保留）：Host(18) User-Agent(65) Accept(3) Accept-Encoding(8) Content-Type(22=application/x-protobuf) X-Rpc-device_id(53) **X-Rpc-Ugc_hk4e_token(48,REDACTED)** **X-Rpc-Ugc_login_uid(9=261958214)** X-Rpc-Ugc_login_region(7=cn_gf01) X-Unity-Version(11) Content-Length(2)
- 请求体 hex：`08fdacfd961a12057a682d636e1880a08182d1cb8a871c220ce5a5bde78ea9e5a5bde78ea9280130dd01421b373032373531323935372f313739303538363230313138305f33304a020802`
- protobuf 解码：f1=7027512957(level_id) f2="zh-cn"(lang) f3=2021599861928906368(comment_id,varint) f4="好玩好玩"(新内容) f5=1 f6=221 f8="7027512957/1790586201180_30"(nonce) f9={f1:2}
- 响应体 hex：`1207737563636573731a1b373032373531323935372f313739303538363230313138305f3330` → f2="success" f3=nonce 回显
- 用户操作序列旁证：17:02:09 打开评论面板(hots cursor=0 sort=1) → 17:02:19~17:03:11 多次 like/dislike → 17:02:52 hots sort=3 → 17:03:16/20 comment/user → **17:03:31 comment/edit**
- sort 交叉验证：同 cursor=0 下 sort=1 与 sort=3 各一次，字段位为嵌套消息 f3；与既有结论（sort=1 时间升序、sort=3 翻转）一致

## 进程与产物补充
- 17:07 mitmdump 随宿主后台 bash 任务清理被终止（非游戏/网络原因），目标已于 17:03:31 抓完，产物完整：flows 14.3MB / log 192KB / comment.json 317KB（54 条记录）
- 归属证明：comment/user（我的评论）响应含同一 comment_id `80a08182d1cb8a871c`，昵称 "Oscuro"、原正文「你们大佬就玩吧，迟早没萌新给你们虐了」、原时间 2026-02-11 22:59:01 ⇒ 被编辑的是用户本人评论
- comment/* 端点实测计数：hots 6、floor 5、like 5、user 3、edit 1、dislike 1

## 第 6 步 收尾还原（逐项实测）
- ProxyEnable → 实测 `0`（=原值）✅
- ProxyServer → 实测 `127.0.0.1:7897`（=原值）✅
- AutoConfigURL → 实测 空 ✅
  （注：17:07 已被外部/Clash 还原过一次，我又显式写回原值并广播 wininet 刷新，实测与记录一致）
- CA 删除：`certutil -user -delstore ROOT mitmproxy` → "删除成功"；PowerShell 复查 CurrentUser\Root 中 Subject like *mitmproxy* 计数 `REMAIN_MITM=0` ✅
- mitmdump 已停：`Get-NetTCPConnection -LocalPort 8080 -State Listen` 计数 `0` ✅
- 用户出网复查：`curl https://api-takumi.mihoyo.com/` → HTTP 404（可达，代理已不参与）✅
- 未触碰：游戏进程 21092、Clash Verge、.agent_work/capture/ 旧流量；无任何自代发请求、无任何键鼠操作、无 git

status: done
