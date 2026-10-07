status: done
owner: PC-CAP3
goal: 还原系统代理 + 全量端点普查（找此前未知的端点）
updated: 2026-09-28 17:22

## 第 1 步（最优先）还原系统代理 —— 已实测完成，且先于任何分析
- 还原前实测：`ProxyEnable = 0x1`、`ProxyServer = 127.0.0.1:8080`
- 先验证 flows 是否还在涨（不能提前停 mitmdump）：
  - 17:06:55 `13,132,117 B` → 17:07:06 `13,429,462 B`（仍在涨，故只改注册表不改别的）
  - 改完注册表后：17:07:31 `14,324,383 B`，17:08:26 隔 5 s 两次 `stat` 均 `14,324,383 B` ⇒ **已停止增长**
- 执行：`reg add ... /v ProxyEnable /t REG_DWORD /d 0 /f` →「操作成功完成」；`reg add ... /v ProxyServer /t REG_SZ /d "127.0.0.1:7897" /f` →「操作成功完成」
- 还原后 `reg query` 实测：`ProxyEnable REG_DWORD 0x0` ✅ / `ProxyServer REG_SZ 127.0.0.1:7897` ✅ / `AutoConfigURL` 「系统找不到指定的注册表项或值」（空）✅ / `ProxyOverride` 保持原值未动
- `certutil -user -delstore ROOT mitmproxy` → `0x80092004 CRYPT_E_NOT_FOUND`（PC-CAP2 收尾已删）；复查 `certutil -user -store ROOT | grep -ic mitm` = **0** ✅
- mitmdump：PID `47836`（pc_mitm_pid.txt）与 `42012` 均已不存在（`tasklist`：没有运行的任务匹配指定标准），无需本代理动手——17:07 已随宿主后台 bash 清理退出
- `netstat` 8080：**LISTENING 计数 = 0**（只剩 TIME_WAIT 残连在自然消散）✅
- 用户出网实测：`https://api-takumi.mihoyo.com/` → **HTTP 404 / 0.287 s**（可达，代理已不参与）；`https://www.baidu.com/` → **HTTP 200** ✅
- 未触碰：游戏 PID **21092（YuanShen.exe，4,827,188 K，仍在运行）**、Clash Verge、已抓 flows / comment.json；无 git；**本代理未发出任何写请求**

## 第 2 步 全量普查（453 flow / 21 host / 折叠后 57 端点）
数据源 `pc_20260928_165742.flows` **14,324,383 B（不是任务书写的 6.2 MB）**，窗口 **17:00:33 → 17:07:31**（比 17:05 多出尾部约 2 分钟）。
mitmproxy 12.2.3 实测坑：`FlowReader.stream()` 不传 decode ✅；`mitmproxy.http` 里**没有 `Flow`**，类名是 **`HTTPFlow`**；`flow.timestamp` **不存在**，时间要取 **`HTTPFlow.timestamp_start`**。453 条**全是 HTTPFlow，无 TCP/WS/DNS**。

### ★★ 此前未知的新端点（brief 基线外，已剔除 log/static）——共 6 条有业务价值
1. **`POST /ugc_gateway/v1/comment/floor`** ×5，17:02:10 —— **楼中楼**。`f1=level_id f2=lang f3=cursor{offset,size,sort} f4=父comment_id f6=nonce`；**5 次全是 offset="0" / size=20 / sort=4**（sort=4 是该端点独有的新值）。响应 `f4.f2={f1:'<子回复总数 str>', f2:4}`。5 个父 id 全在 `hots sort=1 offset=0` 首页 ⇒ 客户端打开评论区时**对首屏每条评论并行预取子回复**。**★★★★★ 补齐评论树唯一缺口**
2. **`POST /ugc_gateway/v1/comment/dislike`** ×1，17:02:25，`comment_id=1987075746400706560` —— **点踩**，与 like 字段完全同构。**★★★★**
3. **`POST /ugc_gateway/v1/level_rec/hot_list`** ×2，17:06:13 —— **热门关卡榜**，resp 29,894 B。请求 `f3=<53位hex>` **逐字等于头 `X-Rpc-device_id`** ⇒ 不是游标，重放可直接复用。**★★★★**
4. **`POST /ugc_gateway/v1/levels/get_lang_data`** ×1，17:06:02 —— 关卡多语言文案包（`f1=24384250074 f2=7 f4="24384250074_7"`）。**★★★**
5. **`POST .../levels/achievement/user_level_max_achievement_count`** ×1，17:03:48 —— 用户该关卡最高成就数。**★★★**
6. **`POST /ugc_gateway/v1/users/subscribe_level/batch`** ×5，17:04:03–17:06:42 —— packed varint 键是 **UID**（`112417538/289285471/261958214`，其中 `261958214` == 头 `X-Rpc-Ugc_login_uid`），**不是 level_id**；响应仅回显同 UID。读写性质**待定**（红线禁止重放验证）。★★☆
新 host（DOC 未见）6 个：`sdk-static` / `public-data-api` / `passport-api` / `data-abtest-api` / `dispatchcnglobal` / `log-upload-v6` —— **全部落在 17:07:01–17:07:31 的冷启动握手段**，对 UGC 能力无增量（顺带补全了 CAP2 缺的 `login/v2/login → session verify/exchange → getFp → getGateAddress → ugc_token` 全链）。

### 排除清单（不混进业务端点）
log 109 次（`ys-log-upload sdk|crash|ys_custom/dataUpload`、`h5log-api-dualstack common/h5log/log/batch`、`sdk-log-upload`、`cnuspider /log`、`log-upload-v6 loginsdk/dataUpload`）+ static 190 次（`ugc-upload` 103、`cngf01-picture-download` 81、`webstatic` 6）= **299/453 = 66.0 %**。`*.hoyoverse.com` 本次 **0 次**。

### comment/* 专项 —— ★★ 反证旧结论
6 次 `comment/hots` sort = **1,1,1,1,1,3**（sort=1 用 offset 0/20/40/60/80 翻 5 页；sort=3 offset 归 0）。时间**以响应 `f9` 权威串判定**（不用雪花推断）：
- `sort=1`：6 页中 **0 页时间升序**（2 页降序、3 页乱序），100 条拼接后时间/点赞都不单调 ⇒ **「sort=1 = 时间升序」不被本次证据支持**；首页 `f7`(回复数) 呈非增 `35,14,13,5,4,4,2,1,1,1,—,1…` ⇒ 更像**热度加权序**
- `sort=3`：首页**严格时间降序**（同时也严格点赞降序）⇒ 与「翻转」**不矛盾**
- A/B 干净：同 level_id、同 `offset="0"`、同 `size=20`，只有 sort 变
- 建议：**要时间线用 sort=3；别把 sort=1 当最旧在前**。单关卡单会话反证，改判需补 2–3 关卡复测
`comment/floor` **实测 5 次（brief 说 6 次）**，cursor 全为 `offset="0"/size=20/sort=4`。`comment/user` ×3 锚点确认是 `OpenCommentPage_7027512957`（非 `Settle_`）。`comment/delete` **0 次**。

### 写操作汇总（全部是用户本人在客户端所为）
**共 9 条，比 brief 预期（like×5/dislike×1/edit×1 = 7）多 2 条**：
like `#40 17:02:19 →1982829831527772160`、`#41 17:02:20 →1983804860419678208`、`#126 17:03:09 →2053484224677412864`、`#127 17:03:10 →2053659697394999296`、`#129 17:03:11 →2075085936894468096`；dislike `#46 17:02:25 →1987075746400706560`；edit `#137 17:03:31 →2021599861928906752 正文「好玩好玩」f8=7027512957/1790586201180_30`；**额外 `#236 17:04:21 collection/collect` + `#242 17:04:36 collection/uncollect`（对 7027512957 收藏后取消，f5=5）**。全部 HTTP 200。

### 附加（余力项，未强求）
`cngfdispatch.yuanshen.com/query_cur_region`：明文 query（`version=CNRELWin7.1.0&lang=2&platform=3&binary=1&time=<随机>&account_type=1&dispatchSeed=dfa443553f36a383&key_id=4&aid=<9位，两次不同>`），**无任何鉴权头**，响应 8,905 B = `{"content":"<8.8KB base64 密文>"}` ⇒ 服务端多密钥 AES + 客户端 keyring。**判定：拿的是游戏 gate 地址，与 UGC 数据无关，破解 ROI 低，不建议继续**（未破解）。

## 产物（只写独占路径）
- `.agent_work/pccap/endpoint_census.md`（普查正文，9 节）
- `.agent_work/pccap2_result.json`（39,166 B，21 个顶层键）
- `.agent_work/pccap/census_{scan,scan2,scan3,agg,diff,final,extra,hots,hots2,build,mkresult}.py`
- `.agent_work/pccap/census_{raw,raw2,headers,endpoints,tables,comment_detail,hots_order}.json`
- `.agent_work/pccap/census_{endpoints_all,hosts}.tsv`
- 未修改：`UGC_CAPABILITY.md` / `PC_CLIENT_API.md` / `pc_cap_result.json` / 任何已有 .py / flows / comment.json
- **旁证留档**：核查 mtime 时看到 `PC_CLIENT_API.md 17:24:38` 与 `UGC_CAPABILITY.md 17:24:06` 在本次运行期间被改动 —— **不是本代理所为**（本代理对这两个文件零写入，仅只读 grep）。我方写入仅限上面列出的 `census_*` / `endpoint_census.md` / `pccap2_result.json` / 本探针。`pblib.py`(15:51) / `endpoints_table.md`(15:54) / `flows`(17:07:31) / `comment.json`(17:06:42) mtime 均早于或等于抓包结束，未被改动。

结论：新增 6 条 UGC 端点，floor/dislike 最有价值；sort=1 非时间升序。
