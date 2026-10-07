# AUDIT1 探针
- 任务：GIMW 端点全集「文档覆盖审计」（**只读**）
- 产出：`.agent_work/ranking/AUDIT1.md`（37,395 B / 298 行 / 6 节齐备）
- 边界：不修改任何既有工程文件；不发起网络请求（仅本地读取既有抓包落盘产物）

## 步骤（全部 done）
- [x] 0 探针开工
- [x] 1 核对 `missing_in_gimw` 差集（人工去伪存真）
- [x] 2 逐端点定性（既有文档 + 本地重解 `gcg/hits.jsonl`）
- [x] 3 查证「获取我订阅的奇匠列表」入参 uid 来源链路
- [x] 4 查证「最新订阅动态」是否 = `levels/publish_trend/list` + `unread_count`
- [x] 5 写 `AUDIT1.md` 六节
- [x] 6 收工写 done

## 关键结论速记
1. `missing_in_gimw` 17 项**全部为真、0 假阳性**（含被怀疑的 `comment/hots` —— GIMW 全文 `hots`=0 命中）。
2. 但自动匹配器**漏判 9 项**（裸名子串误撞 list/detail/like/comment/reply/user/collect/status/ugc_token）。
3. **真实完全未覆盖 = 23 端点 / 128 次（25.5%）**；另 3 个 `levels/achievement/*` 被 L215 通配**空洞覆盖**。
4. **点名项 A**：HTTP 层**不存在**"我订阅的奇匠列表"端点；`subscribe_level/batch` 是**按 uid 查状态**，uid 来自客户端已有关卡作者的本地去重集合（18:32:55 的 9-uid 批次已复现，6/9 命中动态流作者）。
5. **点名项 B**：`publish_trend/list` 是**全站更新/首发动态流**（3 tab：`All`/`FirstPublish`/`Mine`），**与订阅无关**；`unread_count` 请求 0 字节、响应恒 `f4=''`（未读=0），是红点轮询。
6. 登记 **7 条矛盾**（C1–C7），**12 条未查到/待验证**。

## 只读合规验证
- `GIMW-产品设计报告.md` mtime = **2026-09-30 00:48:57**，`千星奇域-进度总览.md` = 00:49:39，`.agent_work/UGC_CAPABILITY.md` = 09-29 00:24:09
  ⇒ **全部早于本次会话首次写入（01:02:39）**，未被本代理触碰。
- 本代理仅写入 **2 个文件**：本探针 + `.agent_work/ranking/AUDIT1.md`。
- 临时解析脚本写在 `C:\Users\oscur\AppData\Local\Temp\opencode\a1_probe*.py`，**不在工程目录内**。
- 同目录 `s1..s14_*.py` / `api_dict.json` / `千星奇域-抓包接口全量字典.md` / `*.log` 等为**主代理与并发子代理**产物，非本代理写入。

**状态：done**
