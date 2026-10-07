

---

## 追加块 11：创作者中心 API 全量测绘（2026-09-27 22:10）

### 核心结论
**创作者中心不是此前判定的「4 端点 / 1 份数据」，而是 54 端点 / 23 个直接可用 / 6 类数据，全部只需米游社 cookie。**

### 方法论突破：从前端 JS 提取端点，替代盲扫
- 抓 `https://act.mihoyo.com/miliastra_wonderland/developer` 的 17 个 JS（共 2.7 MB）到 `.agent_work/bundle/`
- 正则提取全部 API 路径 + HTTP 方法（前端 `(0,g.Ay)("/path", {params,data}, "get"|"post")` 形式）
- 命中率从盲扫的 4/18 提升到 **54/54 全部存在**
- `.agent_work/extract_apis.py` 是可复用脚本

### 🔥 根因：game_biz 必须是 `hk4e_cn`（不是 `hk4e`）
CDP 实抓的真实参数模板：
```
lang=zh-cn & game_biz=hk4e_cn & uid=261958214 & region=cn_gf01
```
加上后命中率 **6/40 → 21/40**。UGC 业务线的 game_biz 与普通原神业务线同名（都叫 hk4e_cn），易踩。

### 🔥 passport cookie 换 authkey：端点存在但对 UGC 关闭（用户第 4 轮质疑的最终答案）
前端 `js_02_main.js` @571428 明文：
```js
getAuthKey: POST /account/binding/api/genAuthKeyByCookieToken
            body {game_biz, region, auth_appid, game_uid}
getWebTokensByAuthKey: POST /account/ma-cn-session/web/getWebTokensByAuthKey
            body {game_biz, authkey, authkey_ver}
```
baseURL 解析：`Gr["production"]="https://passport-api.mihoyo.com"`，`wr()` 在 act.mihoyo.com 上返回 "mihoyo.com"。

实测：**192 种 body 组合 + 5 类 header + 6 类 body 变体全部 `retcode=1002`**（连空 body 都 1002 = 前置拒绝）；GET 返 405。
对照组 `getUserAccountInfoByCookieToken` 返 `retcode:0` + 真实账号信息 ⇒ **cookie 有效，是该能力对千星奇域关闭**（只对官方白名单 game_biz 开放，服务其它游戏网页组件）。

### 全新数据面（此前断言"官方从未提供"的两项）
1. **单关卡 30 天逐日曲线**：`data/get_stage_detail`（21662 B）
   - 5 项 today 指标 + 4 项 30 天 trend（含 `daily_info[30]` + `daily_stats[30]`）
   - 指标：`STAGE_HOT_SCORE` / `AVG_TIME`(秒) / `GOOD_RATE`(万分比) / `REVIEW_TOTAL` / `ACTIVE_SCORE` / `LAST_VERSION_ACTIVE_SCORE`
   - 3 个 `metric_groups`：PLAY / ACTIVE / INTERACTION
2. **玩家评论全文**：`comment_module_info.comment_list`
   - 字段：comment_id / stage_id / uid / nickname / avatar / is_recommend / content / is_owner / comment_unix / floor / like_num / reply_num
   - ⚠️ `like_num` `reply_num` 是**字符串**
   - 实测 total=11 但固定只返 **10 条**（服务端硬上限，5 种分页参数无效）
3. **26 种玩法类型字典** `config_stage_play_type_list`（20001 动作冒险 … 20026 休闲益智）⇒ L1 标签归一化权威字典
4. **奇匠等级权益** `creator_level/get_level_detail`：🟢 **`freedom_chip` = 「局内存档功能」，4 级解锁** ⇒ 直接回答"局内存档"的产品侧答案

### 未能攻克的（诚实记录）
- `data/get_stage_list`：51 种参数组合全 `10010001`；header 维度（去 referer / 改 referer / 加 app_id）无效
- 16 个端点需真实业务上下文（训练营 12 个 + 写操作 4 个）
- `srm/get_binding_detail` → `10010002 数据不存在`（需真实 bind_sn）
- `incentive/get_award_anncounce` → `12070002`（当期未公示）

### 产物
- `千星奇域-创作者中心API全量测绘.md`（主交付，10 节）
- `.agent_work/bundle/` 2.7 MB 前端 JS
- `.agent_work/dump/*.json` 10 份完整响应
- `.agent_work/breach_stagelist.py`、`extract_apis.py`、`test_authkey_gen.py`、`scan_full_param.py`、`cdp_capture.py`

### 环境坑
- CDP WebSocket 连 9222 报 **403 Forbidden** ⇒ 必须 `create_connection(url, suppress_origin=True)`（Chrome 未开 `--remote-allow-origins`）
- `mio.FlowReader` **不支持 with 上下文管理器** ⇒ 用 `fr = FlowReader(f)` 后直接 `.stream()`
- grep/Grep 工具对 2.7 MB 单行 minified JS 会输出 `[Omitted long matching line]` ⇒ 必须写脚本按 `find(kw, start)` 取定长上下文窗口
