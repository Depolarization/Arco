

---

## 追加块 12：真机米游社抓包链路搭建完成（2026-09-27 20:50）

### 用户新情报（第 5 轮，高价值）
米游社手机 App 独有这些功能，**网页版没有**：
- **已收藏的奇遇**（可查某个奇遇是否被收藏）← 这是「此前认为必须 authkey」的类别
- 奇遇的热玩推荐 / 新星推荐，点进可看奇遇详细信息，下方显示是否被收藏
- 专门页面查最近玩过 + 热门推荐
- 添加到我的关卡频道后，频道内可查：更新日志 / 开发者说 / 讨论区 / 玩法介绍
- **评论区入口在「玩法介绍」里**
- 用户判断：这些东西网页米游社抓不到，只有手机 App 有，游戏里只有一部分

### 🔴 已排除：网页版路线
抓 `bbs.mihoyo.com/ys/obc/channel/map/189/25` 等页面 + 13 个 JS（含 6.2MB 大 chunk），
全量提取 153 个 API 路径，UGC/收藏/频道相关仅 17 条，**全是原神攻略站的老接口**
（`/genshin/wapi/entry_page/favorite`、`/ys_strategy/v1/content/favorite_list` 等），
**零个 UGC 奇遇/收藏端点** ⇒ 证实用户判断正确，网页版无此能力。
`ugc-public` 只是路由名（`/news/ugc-public`），不是 API。
证据落盘 `.agent_work/bbs/`（12 个 JS，11.3 MB）。

### 创作者中心 appid 家族下也没有收藏端点
直测 29 个候选（`creator/stage/favorite/list`、`favorite/stage/list`、
`creator/stage/channel/list`、`creator/recommend/stage/list` 等）⇒ **存在端点 0 个，全 404**。
⇒ 收藏态**不在 kolugc_hch 家族**，必在米游社 App 原生 API（另一个 host/appid）。

### 🔴 真机环境（比模拟器好得多）
```
设备   : ac9bcc9a  Redmi_Note_7  Android 10 (API 29)  arm64-v8a  192.168.1.100
本机   : 192.168.1.104  (同网段 ✓)
root   : Magisk 28.1   su → uid=0(context=u:r:magisk:s0) ✓
模块   : /data/adb/modules/{acc, zygisk_lsposed}   ← 无 JustTrustMe！
米游社 : com.mihoyo.hyperion  2.115.0  targetSdk=32  已登录  进程 u0_a203
adb    : D:\AndroidSDK\platform-tools\adb.exe  (不在常规路径！之前找不到是因为只搜了
         Program Files / AppData\Local / D:\Android，实际在 D:\AndroidSDK)
```

### 用户模拟器失败的根因
**JustTrustMe 模块在这台真机上不存在**（`/data/adb/modules/` 只有 acc + zygisk_lsposed）。
用户说模拟器上"打开软件后不再请求任何接口"—— 那是 JustTrustMe hook 冲突/被检测。
真机方案完全不同：**直接改系统信任库，不需要任何 Xposed hook**。

### CA 注入（已执行，待重启生效）
`targetSdk=32` ⇒ **用户 CA 无效**（`/data/misc/user/0/cacerts-added` 为 0，
API 29 默认只信系统 CA）。走 Magisk overlay：
```
/data/adb/modules/mitm_ca_overlay/
├── module.prop
├── system/etc/security/cacerts/
│   ├── b6a9087cab14713989192bc4dc27dcce.0   ← 旧格式 DER
│   └── mitmproxy_ca.pem                       ← 新格式 PEM 兜底
└── post-fs-data.d/svc.sh
```
CA subject = `O=mitmproxy,CN=mitmproxy`，hash = `b6a9087cab14713989192bc4dc27dcce`（md5 of `O=mitmproxy,CN=mitmproxy`）。
**`/system` 是只读的**（`touch` 报 Read-only file system）⇒ 必须用 Magisk overlay，不能直写。
🔴 **装 CA 必须重启设备**（TrustedCertificateStore 只在开机扫 cacerts 目录）—— 这是当前唯一阻塞点。

### 已就绪的脚本（语法校验通过）
- `launch_mitm_phone.py` —— 必须 `--listen-host 0.0.0.0`（PC 抓包用 127.0.0.1 即可，
  **真机连不上**）；自动设设备代理 192.168.1.104:8080；CREATIONFLAGS = DETACHED|NEWPG|BREAKAWAY|NOWINDOW
- `stop_mitm_phone.py` —— 停 mitm + 清设备代理
- `.agent_work/analyze_mys.py` —— 五段式分析：端点清单 / 收藏语义端点 / **鉴权凭据矩阵** /
  **响应含收藏态字段的流** / 大响应体 Top30
- `.agent_work/install_mitm_ca.py` —— CA 注入（幂等可重跑）
- `.agent_work/scan_fav.py` —— 收藏端点直测 + bbs 前端提取
- `真机米游社抓包-操作手册.md` —— 交给用户的操作手册

### 🔴 判据（决定性，等抓包后验证）
如果收藏态接口用的是 **`Cookie` / `X-Rpc-Stoken` / `X-Rpc-Ltoken`**（而非 `X-Rpc-Ugc_hk4e_token`），
⇒ **存在一条不需要 authkey、不受 12h 限制的收藏态读取路径** ⇒ 改写上一轮"L4 必须靠 12h ugc_token"结论。
若出现新 token 头（`X-Rpc-Ugc_beyond_token` / `X-Rpc-Ugc_token`）⇒ 第三条凭据路线。

### 待办
1. 🔴 **等用户重启手机** → 验证 CA 生效 → 启动抓包 → 用户按手册操作 11 步
2. 对比「已收藏 / 未收藏」响应 diff，定位收藏标志字段
3. 评论分页参数（用户怀疑"固定 10 条"是 PC 端参数问题，App 端应能翻页 —— 待验证）
4. 若出现 authkey 相关头/参数 → 严查换取路径（包括重测 `genAuthKeyByCookieToken` 是否 App 传了不同 `game_biz`）
5. 抓包后跑 `.agent_work/analyze_mys.py` + 出报告 + 修正四层架构

### 收尾
```powershell
adb shell su -c "rm -rf /data/adb/modules/mitm_ca_overlay"   # 彻底还原
```
