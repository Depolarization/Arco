# 千星奇域游玩记录工具 — Android 技术路径与同类现状调研

> 调研日期：2026-09-27 | 只读调研，未修改工程代码

---

## 1. 同类工具现状盘点

### A. 千星奇域 / UGC 专属工具

| 项目 | 链接 | 技术栈 | Stars | 最近更新 | 做游玩记录？ |
|------|------|--------|-------|----------|-------------|
| **Miliastra-toolbox** | [1475505/Miliastra-toolbox](https://github.com/1475505/Miliastra-toolbox) | Python，MCP+Skill | 62 | 2026-09-27 | 否，千星沙箱知识库问答 |
| **genshin-ts** | [josStorer/genshin-ts](https://github.com/josStorer/genshin-ts) | TypeScript | 342 | 2026-09-26 | 否，UGC 开发框架（编译器/TS SDK） |
| **Octavia** | [kj415j45/octavia](https://github.com/kj415j45/octavia) | HTML + CF Workers + D1 | 13 | 2026-09-25 | 否，关卡数据工具，有 openapi.json |

**结论：目前没有任何第三方工具做"千星奇域游玩记录查询"，这是空白市场。**

### B. 通用米哈游 Android 工具

| 项目 | 链接 | 技术栈 | Stars | 登录方式 | 维护 |
|------|------|--------|-------|----------|------|
| **PaimonsNotebook** | [QooLianyi/PaimonsNotebook](https://github.com/QooLianyi/PaimonsNotebook) | Kotlin + Jetpack Compose | 45 | Cookie 手动输入 | 2026-09 仍活跃 |
| **PaimonsNotebook-Revived** | [hlzlzlz/PaimonsNotebook-Revived](https://github.com/hlzlzlz/PaimonsNotebook-Revived) | Kotlin | 0 | 扫码登录（移植胡桃） | 2026-09 刚启动 |
| **TravelerNote** | [having5548/TravelerNote](https://github.com/having5548/TravelerNote) | Kotlin | 1 | 米游社登录 + 签到 | 2026-09 活跃 |

### C. 通用米哈游 PC/Web 工具（参考登录与 API 模式）

| 项目 | 链接 | 技术栈 | Stars | 说明 |
|------|------|--------|-------|------|
| **Snap.Hutao.Remastered** | [SnapHutaoRemasteringProject](https://github.com/SnapHutaoRemasteringProject/Snap.Hutao.Remastered) | C# / WinUI3 | 856 | Windows 专属，扫码登录 + SToken |
| **genshin-wish-export** | [biuuu/genshin-wish-export](https://github.com/biuuu/genshin-wish-export) | JavaScript / Electron | 3830 | 抽卡记录导出，最接近"游玩记录"概念 |
| **KeqingNiuza** | [xunkong/KeqingNiuza](https://github.com/xunkong/KeqingNiuza) | C# / WinUI3 | 491 | Windows 原神工具 |
| **mihoyo-api-collect** | [UIGF-org/mihoyo-api-collect](https://github.com/UIGF-org/mihoyo-api-collect) | 文档 | 484 | 米哈游 API 逆向收集，含 authentication.md |

### 登录方式总结（已证实）
- **手动填 Cookie**：PaimonsNotebook 采用，用户从浏览器 DevTools 复制 `cookie_osv2`/`ltoken`/`ltuid`
- **扫码登录**：Snap.Hutao / PaimonsNotebook-Revived 采用，通过展示 QR 码让用户用米游社 App 扫码，获取 `login_ticket` → 换取 STOKEN
- **无 Android 原生工具使用 WebView 内嵌登录**（推断：可能因 SameSite / 跨域复杂度）

---

## 2. Android 端获取米游社登录态的技术路径

### 路径 A：App 内 WebView 登录 + CookieManager 提取（可行但坑多）

**机制**：WebView 加载 `www.miyoushe.com` 让用户登录 → `CookieManager.getInstance().getCookie("https://www.miyoushe.com")` 读取全部 Cookie → 注入到 OkHttp/Retrofit 请求头。

**已证实的关键坑**：
1. **Cookie 域隔离**：mihoyo.com 与 miyoushe.com 是两个独立注册域。创作者中心 API 在 `api-micreator.mihoyo.com`，米游社 API 在 `bbs-api.miyoushe.com`，需要分别提取两个域的 Cookie 并分别注入。
2. **SameSite 策略**：Chrome 80+ 默认 `SameSite=Lax`。WebView 内首方上下文正常，但通过 OkHttp 带 Cookie 请求不同域时，需手动设置 `Cookie` header 而非依赖自动管理。
3. **第三方 Cookie**：`CookieManager.setAcceptThirdPartyCookie(webView, true)` 必须调用，否则跨域 iframe 中的登录态 Cookie 会被丢弃。
4. **Secure Cookie**：`__Host-` 前缀的 Cookie 只能 HTTPS 设置；WebView 需确保 URL 为 https。
5. **Cookie 持久化**：`CookieManager.flush()` 异步写磁盘，App 被杀前需确保 flush 完成。

### 路径 B：扫码登录（推荐参考）

Snap.Hutao 的成熟方案：展示 `https://user.miyoushe.com/login-platform/qr` 生成的二维码 → 用户用米游社 App 扫码确认 → 轮询 `qr/status` 接口获取 `login_ticket` → 用 `login_ticket` 换取 `stoken`/`ltoken`/`cookie_token`。

**优势**：不需要 WebView，不需要处理 Cookie 域隔离，安全性更高（用户不暴露原始密码）。
**劣势**：需要逆向扫码流程接口（mihoyo-api-collect 的 authentication.md 有文档）。

### 路径 C：用户手动粘贴 Cookie

最简单但体验最差。PaimonsNotebook 采用。适合 MVP 验证。

### 成熟库/参考
- **mihoyo-api-collect**（484 stars）：最完整的米哈游 API 逆向文档，含鉴权流程
- **genshin.py**（Python，已迁移至新仓库）：Cookie/SToken 鉴权封装，可参考其 auth 模块逻辑
- **无 Android 原生专用登录库**（未找到）

---

## 3. 本地数据采集路径

### 3.1 AccessibilityService 读取游戏 UI

**技术可行**：Android 无障碍服务可以读取当前屏幕的 View 节点树（`AccessibilityNodeInfo`），获取文本内容。理论上可以在用户打开「收藏 → 关卡管理」时抓取关卡名、游玩次数等文本。

**已证实的风险**：
- Google Play 对 AccessibilityService 权限审查极严，2024 年起要求提交声明表单，非辅助功能类 App 大概率被拒
- 国内应用市场审查较松，但米哈游可能主动举报
- 游戏使用 Unity 渲染，UI 节点可能不可访问（取决于游戏是否开启 accessibility 支持）

### 3.2 通知栏监听

**可行但有限**：`NotificationListenerService` 可捕获游戏推送的通知内容。但游戏内游玩结束通常不推送通知，只能捕获系统级消息。

### 3.3 截图 + OCR

**技术可行**：`MediaProjection` API 截屏 → Tesseract / ML Kit OCR 识别文字。
**体验差**：需要用户手动截图或授权录屏，识别精度受分辨率/字体影响。

### 3.4 "游玩记录自动记账" 类 App

**未找到**针对千星奇域或任何米哈游游戏的游玩记录自动采集 App。最接近的是抽卡记录导出工具（genshin-wish-export，3830 stars），它通过拦截本地日志文件中的祈愿 URL 来获取数据——这个思路对千星奇域不适用，因为官方不提供逐局记录。

---

## 4. 技术选型建议

| 维度 | Jetpack Compose 原生 | Flutter | WebView 套壳 |
|------|---------------------|---------|-------------|
| WebView/Cookie 集成 | 原生 `CookieManager`，零适配成本 | 需 Platform Channel 桥接 | 天然支持 |
| AccessibilityService | 原生支持 | 需 Platform Channel | 不可用 |
| 性能 | 最优 | 良好 | 差 |
| 开发速度 | 中等 | 快（若需双端） | 最快 |
| Google Play 审核 | 无风险 | 无风险 | 纯套壳可能被拒 |
| 生态参考 | PaimonsNotebook 已验证可行 | 无先例 | 无先例 |

**推荐：Jetpack Compose 原生**

理由：
1. 登录态获取深度依赖 Android WebView + CookieManager，原生零摩擦
2. PaimonsNotebook 已验证 Kotlin + Compose + 米游社 API 的完整链路
3. 未来若需旁路采集（AccessibilityService），原生是唯一可行路线
4. 登录模块建议采用**扫码登录**为主、手动 Cookie 为辅的双模式

---

## 对产品设计的净影响

**千星奇域游玩记录工具在 Android 端无竞品，是明确的市场空白。技术路径上，推荐 Jetpack Compose 原生 + 扫码登录（参考 Snap.Hutao 流程），优先对接创作者中心 API 获取作者侧聚合指标；玩家侧逐局记录因官方不提供数据，短期内只能通过「收藏 → 关卡管理」的 AccessibilityService 旁路采集做 MVP 验证，但需评估 Google Play 合规风险。建议 MVP 先做作者侧数据看板（API 已确认可用），再迭代玩家侧采集。**
