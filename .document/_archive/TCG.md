# 任务：调查「七圣召唤」（原神 TCG / Invokation）全部相关接口并产出报告

## 背景（你必须先懂这个，否则会查错方向）

用户在做**原神「千星奇域 / Miliastra Wonderland」UGC 数据获取**的逆向工程。米游社 App（`com.mihoyo.hyperion` v2.115.0）**无法抓包**
（`network_security_config.xml` 的 `base-config` 用 38 张 Charles CA 覆盖了 trust anchors，且不含 `system`，Frida hook `Platform.checkServerTrusted` /
`TrustManagerImpl.checkServerTrusted` / `X509_verify_cert` 全部无效）。因此**唯一可用的 API 发现数据源就是本地这两个仓库的静态代码**。

现在用户要**平行插一个支线任务**：把「七圣召唤」（TCG 对战玩法）的接口也彻底摸清，作为 API 知识储备。

## 🔴 你要查的两个本地目录（都要查，一个都不能漏）

1. `D:\Agent\github\mihoyo-api-collect-main`（21 个文件的旧项目，README 已标注过时，但可能仍有干货）
2. `D:\Agent\github\mihoyo-api-sdk-main`（4266 文件，TypeSpec 源 + 5 语言生成客户端，**主要产出在这里**）

## 🔴 已知的预扫结果（省你时间，但**必须自己复核**）

我已用 `grep -rilE "invokation|invokationtcard|七圣|TCG|tcg"` 扫过，命中极少：

- `mihoyo-api-collect-main` → 只有 `hoyolab/article/article.md`（很可能是无关噪声）
- `mihoyo-api-sdk-main` → 只有 `package-lock.json`（依赖名噪声）

⇒ **结论倾向：这两个目录里七圣召唤接口极少，甚至可能完全没有。** 你的核心任务是**证实或推翻这一点**，
并给出**证据**（具体文件路径 + 行号 + 原文片段），不要只给结论。

**如果确实没有**，请务必：
1. 明确写出「已穷尽搜索的关键词列表」和「搜索方式」（grep/rg 命令原文）
2. 用**同义词/上位词**再扫几轮（见下）
3. 给出**间接线索**：TCG 用的游戏服务器 host、appid、biz 标识、salt 等

## 建议的搜索关键词矩阵（务必逐个试，不要只试第一批）

- 英文：`invokation`、`invokation_tc`、`InvokationTcg`、`tcg`、`TCG`、`card`、`deck`、`battle`、`match`、`arena`、`poker`、`mahjong`
- 中文：`七圣`、`七圣召唤`、`决胜幻想`、`TCG`、`卡牌`、`对战`、`牌组`、`天梯`、`赛季`
- 业务词：`talent`、`lineup`、`save_card`、`card_pool`、`draw_card`、`card_data`、`tcg_`、`/tcg/`、`ttc`、`team`、`squad`
- host / 域：`api-tc`、`hk4e-tc`、`tcg.mihoyo.com`、`ttc.mihoyo.com`、`poker`、`hsdk`（TCG 独立 server，很可能是 `hsdk.*` 或独立 biz）
- 标识符：`biz_key`、`app_id`、`game_biz`、`ttc_cn`、`tcg_cn`

**特别注意**：TCG 是**独立玩法**，很可能有**独立的 game_biz 和 host**（类似 UGC 的 `hk4eugc`）。
去 `other/id.md`、`other/launcher.md` 里找 `biz_key` / `app_id` 对照表里的 TCG 条目。

## 产出要求

**唯一交付物**：一份 Markdown 报告，写到
`C:\Users\oscur\WorkBuddy AI\2026-09-27-10-58-19\.agent_work\TCG_REPORT.md`

### 报告结构

```markdown
# 七圣召唤（TCG / Invokation）接口调查报告

## 0. 一句话结论
（例：「两个目录共发现 N 个 TCG 相关端点」/「零发现，附穷尽证据」）

## 1. 搜索方法与穷尽性证明
- 实际执行的 grep/rg 命令原文 + 命中数
- 关键词矩阵逐项结果表

## 2. 发现的接口（若有）
每个端点一张表，字段：
| 方法 | 完整 URL | host | game_biz | 鉴权方式(cookie/ds/stoken/authkey) | 请求参数 | 响应结构 | 证据(文件:行号) |

## 3. TCG 的标识符 / 凭证（若有）
app_id、biz_key、game_biz、salt、device_id 要求…

## 4. 与 UGC（千星奇域）的对比
说明两者在 host / biz / 鉴权上的异同 —— 这决定了 UGC 的逆向经验能否复用。

## 5. 结论与后续建议
- 这些接口能否脱离 App 直接调用？需要什么凭证？
- 若本地无数据，下一步该从哪找（具体方向，不要泛泛而谈）

## 6. 附：命中文件清单
```

## 🔴 硬性纪律

1. **证据必须可复核**：每条结论都要给 `文件相对路径:行号` + 原文摘录。禁止「据说」「可能包含」这种无据表述。
2. **零发现也是合格交付**，但必须附**穷尽搜索的证据**。不要为了凑内容而编造接口。
3. **区分「真接口」与「噪声」**：`package-lock.json` 里的 `tcg` 字样、`article.md` 里的无关中文，都要在报告里明确标为噪声并说明理由。
4. **只读不改**：这两个仓库**只读**，绝对不要修改其中任何文件。你的唯一写入目标是上面的报告文件。
5. **增量落盘**：每完成一个搜索方向，立刻往
   `C:\Users\oscur\WorkBuddy AI\2026-09-27-10-58-19\.task\progress\TCG.md` 追加一行进度
   （格式：`HH:MM 完成了什么 → 发现了什么`）。防止中途死亡丢进度。
6. **不要联网**：本任务限定本地两个目录。不要 WebSearch、不要 WebFetch。

## 预算

请高效执行，目标 15 分钟内完成。优先保证「证据链完整」而非「篇幅长」。
