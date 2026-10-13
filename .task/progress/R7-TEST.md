# R7-TEST · 验收棒（只验证，不改产品代码）

status: done

## 环境自检（开工）
- adb: ~/AppData/Local/Android/Sdk/platform-tools/adb.exe，设备 2162f16c 在线
- `dumpsys package com.gimw.arco` → `versionName=0.0.9`，`versionCode=1` ✅（降版本构建在位，全程未重建、未改代码）
- 观测通道 = `uiautomator dump`（单次 1.38–1.50s，故下文所有耗时数字有 ±0.7s 采样偏移，按「上界」解读）
- 对照实验（铁律 6）：开工第一步冷启动即 dump 命中对话框 5 行文本 ⇒ 通道有效后才继续
- 未用截图作判据（铁律 5：su Toast 遮挡底部）

## 场景结果

### T1' 启动后自动检查 · 有新版 —— PASS
两轮独立冷启动，均自动弹出「发现新版本」对话框（未进关于页）：
- 轮 A（r7_T1.json）：`am start` 后首次 dump 即命中，**at=3.3s**
- 轮 B（r7_T6.json，stayon 无唤醒干扰）：**dt=1.7s 尚无 → dt=3.6s 已弹**
- 对话框全量文本（原样）：`["发现新版本", "版本 0.0.9 → 0.1.0", "基线版本", "稍后", "前往下载"]`
- 结论：启动自动检查在有新版时**主动弹窗**，符合用户要求。

### T2 关于页手动检查 · 有新版 —— PASS
路径：我的 → 滚动 → 关于 → 点「检查更新」行（bounds 44,491,225,557，tap 于 540,524）
- 点击→对话框：**2.7s**（poll 首次 dump 即命中，为上界）
- 文本（r7 T2 原样）：标题「发现新版本」/「版本 0.0.9 → 0.1.0」/release notes「基线版本」/按钮「稍后」「前往下载」
- 🔴 负向判据：`has 来源 = False`（40 次轮询内对话框仅上述 5 个文本节点，无任何「来源：」行）⇒ R8 移除生效
- 节点 bounds：发现新版本(221,951,551,1039) / 版本对比(221,1083,540,1138) / 基线版本(221,1160,378,1215) / 稍后(500,1320,577,1375) / 前往下载(673,1320,826,1375)

### T3 检查中反馈 + 零抖动 —— PASS（含方法说明）
自然态下检查往返 <1s（线上缓存/CDN 命中），1.4s 的 dump 分辨率抓不到 Checking 瞬态；
⇒ 用**不可达全局代理** `http_proxy=10.255.255.1:8080` 制造挂起网络拉长 Checking（测毕已 `settings delete global http_proxy`，复核为 null）。
证据（r7_T3d.json，后台线程连续 dump，t0 已确认 Idle 无 Checking 再点击）：

| dt(s) | 版本 0.0.9 bounds | 检查中… |
|---|---|---|
| -0.80 | (44,568,860,612) | 检查中… |
| 0.55 / 2.22 / 3.56 / 4.90 / 6.23 / 8.25 / 9.87 / 11.20 / 12.54 | (44,568,860,612) | 检查中… |
| 14.25 起 | 页面被模态框替换 | —（终态 Failed） |

- Checking 连续命中 **10 个采样、跨约 13s**，「检查中…」出现在「版本 0.0.9」同行右侧
- 「版本 0.0.9」节点 bounds：t0 / Checking 全程 / 关框后 post-terminal **三次以上完全一致**（集合仅 1 个元素 `(44,568,860,612)`）⇒ **零抖动成立**（AboutScreen.kt:123-145 空串占位槽生效）
- 附带发现（非判据）：Checking 期间该行不可点——一轮点击落在 Checking 中，25s 内无任何状态变化，符合 `clickable(enabled = state !is Checking)`（AboutScreen.kt:114）
- 备注：截图 3 张比对未执行，判据以 dump bounds 为准（任务书指定 bounds 更可靠）

### T4 断网 · 手动检查失败 —— PASS（数字见下，附一条保留意见）
`svc wifi disable; svc data disable` ⇒ `Active default network: none`；先静置 28s 证明**无自发弹窗**（r7_T4_idle.json，10 次采样 up/fail 全 False），再清场确认关于页无框后点击：
- **点击→「检查更新失败」对话框 ≤1.5s**（r7_T4v2.json：首条 dump 起于 -0.50s、止于 +1.47s 已见 fail；下界 0，即瞬断即败）
- 失败对话框文本（原样）：`["检查更新", "检查更新失败，请检查网络后重试", "确定"]`（走 update_result_* 弹窗，非 Snackbar）
- 判据 ≤30s：**满足**
- ⚠️ 保留意见：本场景**未**取得 callTimeout(30s) 的直接证据（无路由时 OkHttp 瞬败）；能体现挂起等待的是 T3 的代理实验——Checking 持续约 13s 后落 Failed（同样 <30s）。若需 30s 兜底实证，需构造「连接建立成功但不返回」的源，本轮未做。
- 网络已恢复：wifi=1 / data=1 / proxy=null / Active default network=102

### T5 对话框按钮行为 —— PASS
r7_T5.json，全部含 dump 文本 + mCurrentFocus：
1. 点「稍后」(538,1347) → `dialog=False, on_about=True`，focus 仍 `com.gimw.arco/MainActivity` ⇒ 关闭并停留关于页
2. 再点「检查更新」→ 对话框重新弹出（文本同 T2）⇒ 可重复触发
3. 点「前往下载」(749,1347) → `dialog=False, on_about=False`，focus 变为 **`com.android.browser/com.android.browser.BrowserActivity`**；`mResumedActivity: com.android.browser/.BrowserActivity`；浏览器地址栏文本 `https://github.com/Depolarization/Arco/releases`，页面标题 `Releases · Depolarization/Arco · GitHub`
4. 未出现「未找到可打开链接的浏览器」（设备有浏览器，走正常跳转分支）

### T6 自动检查静默性（补充）—— PASS
冷启动后不进关于页，31.5s 内 15 次 dump（r7_T6.json）：
- Snackbar 类文本命中：**空**（判据关键词「当前已是最新版本 / 检查更新失败 / 未找到可打开链接的浏览器 / 检查中」全部 0 命中）
- 唯一 UI 结果 = 3.6s 出现的「发现新版本」对话框，且**持续到观测结束（31.5s）不自散**
- ⇒ 自动检查只弹对话框，UpToDate/Failed 的 Snackbar 路径确已移除

## 收工
- 未改任何产品代码；`git status` 中 `app/build.gradle.kts` 的 1 行改动为主代理的降版本环境构造，非本棒所为
- 设备已复位：http_proxy=删除(null)、svc power stayon=false、wifi/data 均恢复开启
- 证据文件（**权威**）：r7_T1.json、r7_T3d.json、r7_T4_idle.json、r7_T4v2.json、r7_T4v2_dlgtexts.json、r7_T5.json、r7_T6.json
- 中间/作废轮次留档：r7_T3.json、r7_T3b.json、r7_T3c.json（dump 分辨率不足或点击落入 Checking 的探索轮，结论不作为判据）；驱动脚本 r7lib.py, r7_T3b/c/d.py, r7_T4a/b/v2.py, r7_T5.py, r7_T6.py

## 总结论
**T1' / T2 / T3 / T4 / T5 / T6 全 PASS。** 唯一疑义 1 条：T4 的 30s callTimeout 未在断网态取得直接证据（断网为瞬败 ≤1.5s），改由挂起网络实验间接体现 Checking≈13s 后失败；请主代理判断是否需要补一轮「源连接成功但不响应」的实验。
