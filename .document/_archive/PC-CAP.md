```
status: done
owner: PC-CAP
goal: 抓 PC 客户端原神游戏，拿到 rc != -1000433 的 ugc_gateway comment 请求，解锁 ugc_token 鉴权 + 改评论端点
updated: 2026-09-28 16:05
```

## 结论（一句话）

★ **头目标已达成，且不需要再开游戏**：`.agent_work/capture/ugc_capture.flows`（2026-09-27 17:52–17:59 真实 PC 客户端抓包，576 条 / 11.8 MB）里已经躺着一条 **游戏端 `rc=0 / "success"` 的 `POST /ugc_gateway/v1/comment/hots`**，含完整请求头 + protobuf 请求体 hex + 完整响应。本次只做**只读分析**，未启动游戏。

交付：`.agent_work/PC_CLIENT_API.md`（★核心，8 章）+ `.agent_work/pc_cap_result.json`（可解析）+ `.agent_work/pccap/`（脚本与中间产物）。

---

## 第 1 步（读旧脚本 + 定方案）已完成

| 发现 | 说明 |
|---|---|
| **游戏网络栈 = Unity，不是 Cronet** | UA `UnityPlayer/2017.4.30f1 (UnityWebRequest/1.0, libcurl/7.51.0-DEV)`，走 **系统代理 + Windows 受信根证书库** |
| **旧脚本方向错误** | `_scan_cronet.py` / `diag_cronet_real.py` / `diag_native.py` / `diag_mitmca.py` 全部针对**手机米游社 App**（adb + frida + cronet/ttnet），与 PC 游戏本体无关 ⇒ 直接沿用会白跑 |
| **无证书固定、无反抓包检测** | 2026-09-27 那次抓包成功即为实证：Unity 全量流量被 mitm 解开，未被 pinning 拒绝 |
| **代理冲突协议** | 绝不动 Clash Verge；mitm 用 `--mode upstream:http://127.0.0.1:7897` 串在 Clash 前面；自写脚本一律 `session.trust_env=False` 避免自己走代理 |

## ★ -1000433 卡点：前序假设被推翻

APK-RECON 推测「缺设备指纹 / `x-rpc-device_id` / DS / token-设备绑定」⇒ **8 组对照实验全部证伪**：

- device_id 53 位 / 32 位 / 缺失、去掉 uid、去掉 `X-Unity-Version`、随机伪造 token、打到 static 免鉴权域 ⇒ **全部 `-1000433 UGC_ERROR_UGC_TOKEN_INVALID`**
- **不需要 DS 头**
- 唯一决定因素 = **`ugc_token` 本身是否过期**
- 用抓到的 authkey 换新 token ⇒ `-1000431 登录失效` ⇒ **authkey 是一次性票据**，无法离线续期

> 🟒 **本条已被 2026-09-28 实测推翻（见 `.agent_work/UGC_CAPABILITY.md` §8.30）**
> 原文如下，保留仅为记录推理过程：
>
> - 「**authkey 是一次性票据**，无法离线续期」→ 🔴 **推翻**：抓到的那张（游戏内 1368 字符 / HYP 通道）确实换不动
>   （`-1000431` 按 §8.31 = **格式/签名不被 `ugc_login` 接受**，其实连「一次性」都没被证明，「已用过」是 `-1000432`），
>   但**根本不需要它** —— `binding/api/genAuthKey` 可纯服务端自签新的 **344 字符 authkey**（`auth_appid=ugc_login` + **同账号** `game_uid`）
>   ⇒ 换 `ugc_token` ⇒ 业务端点 `f2='success'`，**游戏零参与，全链路 0.39 s** ⇒ **离线可续期**。
> - 上一轮失败的**真实根因是跨账号**（`game_uid=277195128` 是朋友的，stoken 是自己的）
>   ⇒ `1016 角色还未绑定通行证账号`，被误判成「接口不兼容」。
> - 顺带修正：「唯一决定因素 = `ugc_token` 是否过期」也不完整 —— `-1000433` **缺任一必需头也报这个**，
>   排错必须先做头部分解（§8.31）。
> - 「要 rc=0 只能让游戏在跑」→ 🔴 同样作废，游戏不必在跑。

⇒ 「缺的不是头，是没过期的 token」。要 rc=0 只能让游戏在跑（token 有效期 43200 s = 12 h）。

## 「改自己评论」端点参数（第 6 章）

读→写链路已复现：`comment/user` 带锚点 `Settle_<level_id>` 取回自己那条评论（拿不到时返回 `UGC_COMMENT_COMMENT_NOT_FOUND`），从而得到 `edit`/`delete` 需要的 `comment_id`。
`edit` 的 protobuf 字段名仍为 🟡 推断 —— 米哈游用 `MHY\0` 加密了 `global-metadata.dat`，离线挖不出字段名。

排序实测：游戏发 `cursor={offset,size=20,sort}`；**sort=1（热度优先）与 sort=3（最新优先）在同一关卡上返回顺序不同**；响应带回楼层号 cursor，机制与网页版一致。

---

## 第 2 步（启动游戏抓包）**未执行** —— 按闸门要求先汇报

未执行原因：① 头目标已从归档流量取得，开游戏不再是达标必要项；② 任务书明写「第 1 步结束时先在探针写方案，等主代理看过再执行第 2 步（启动游戏不可逆、耗时、会弹 GUI 干扰用户，**必须先汇报**）」。

**若主代理仍要一次全新抓包**（唯一还值得抓的是：token 12 h 有效窗口内重做鉴权对照，以及 `levels/*` 完整响应），已备好命令，**等指令再跑**：

```bash
# 1. 装 mitm 根证书到当前用户受信根库（无需 root）
certutil -addstore -user ROOT .agent_work/pccap/mitmproxy-ca-cert.cer
# 2. 串在 Clash 后面起 mitmdump（不关闭 Clash）
python .agent_work/mitmdump_entry.py -s .agent_work/pccap/mitm_pc.py \
       --mode upstream:http://127.0.0.1:7897 --listen-host 127.0.0.1 --listen-port 8080
# 3. 系统代理指向 8080（记下原 ProxyEnable/ProxyServer 以便恢复）
# 4. 启动 YuanShen.exe → 进千星奇域 → 只读浏览（见下方红线动作表）
# 5. 收工：删证书 + 恢复代理 + 保留 .flows
```

动作表（全部只读）：开评论面板 → 切排序（热度/最新）→ 翻第二页 → 看自己评论。（唯一例外：**由用户本人**改一次自己的评论才能被捕获，抓完须撤销并在探针记「用户操作，已恢复」；子代理绝不可自行点提交。）

---

## 红线合规

- ✅ **本次零写操作**：未点赞、未评论、未回复、未删除、未编辑
- ✅ **未启动游戏**（不弹 GUI、不干扰用户、无风控暴露）
- ⚠️ **主动披露**：归档流量里存在一条**真实成功的 `comment/like`**（2026-09-27 17:58:27，对 `comment_id 2104130389906845696` 点赞），系**上一次抓包会话**产生、非本代理操作 ⇒ 主代理若需清理请知悉
- ✅ 未修改 Clash Verge 配置；未删除/覆盖 `.agent_work/capture/` 旧流量（仅只读）
- ✅ 未改 `UGC_CAPABILITY.md` / `PERF_STRATEGY.md` / `SORT_CAPABILITY.md` / `.workbuddy-ai/**` / 任何已有 .py
- ✅ 无 git 操作（本工程非 git 仓库）
- ✅ 日志/报告内 token / cookie / authkey 一律 `<REDACTED len=N>` / `authkey=<len=1454>` + sha256[:12] 指纹，**头名与头长度保留**；曾发现一处 authkey 明文泄漏（截断正则只留 200 字符），已修复重写并用 grep 验证特征串命中 0 个文件

## 环境恢复核验（收工实测）

| 项 | 期望 | 实测 |
|---|---|---|
| 系统代理 `ProxyEnable` | 保持原状 | `0x0` ✅ 未改 |
| 系统代理 `ProxyServer` | 保持原状 | `127.0.0.1:7897`（Clash）✅ 未改 |
| ROOT 存储 mitmproxy 证书 | 不存在 | `0x80090011 NTE_NOT_FOUND` ✅ 从未安装 |
| 8080/8081 监听 | 无 | netstat 无命中 ✅ |
| Clash Verge | 不动 | ✅ 未碰 |
| `.agent_work/capture/` 旧流量 | 不删 | ✅ 仅只读，576 条完好 |

⇒ 本次**没有产生需要恢复的临时状态**（没装证书、没改代理）。

## 闸门

- `md5sum -c .task/evidence/PC-CAP_pre.md5` → `PERF_STRATEGY.md: OK` / `UGC_CAPABILITY.md: OK`，exit 0 ✅

## 验收对照

| # | 门槛 | 状态 |
|---|---|---|
| ① | result json 可解析 | ✅ 11,623 B |
| ② | 端点清单 ≥30 | ✅ 47 条 API（`pccap/endpoints_table.md`） |
| ③ | 游戏端 vs 网页版对照表 | ✅ 第 4 章 |
| ④ | 「改自己评论」端点参数定论 | ✅ 链路+字段级；pb 字段名诚实标 🟡（metadata 加密） |
| ⑤ | md5 闸门 | ✅ 全 OK |
| ⑥ | 代理/证书复原 | ✅ 见上表 |
| ⑦ | 探针唯一 done | ✅ 本文件仅 1 条 |
| ★加分 | 抓到 rc≠-1000433 的 comment 请求 | ✅ 游戏端真实 rc=0 |
| ☆加分 | `replay.py` 脱游戏复现 rc=0 | ❌ **blocked**：authkey 一次性，离线无法续期 token（非方法问题，是凭据问题） |

## 未解决 / 待办

1. rc=0 脱游戏复现 —— 需一个 12 h 内新鲜 authkey
2. token ↔ device_id 是否绑定 —— 须在 token 有效窗口内重做 8 组对照
3. 是否存在「一次拉全量」的评论端点（未见，仅游标分页）
4. `sort` 完整枚举、`size` 上限
5. `cngfdispatch.yuanshen.com` 私有协议（本次未解）
6. `edit` 请求 protobuf 字段名（需一次真实编辑流量，或由用户本人操作）
