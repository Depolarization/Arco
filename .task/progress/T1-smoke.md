# T1-smoke · 只读冒烟探针（status: done）

设备：Redmi K30 5G / 2162f16c（1080x2400，已 root）；应用：com.gimw.arco。
截图目录：`.agent_work/smoke/`（12 张必查图 + 1 张额外状态图）。
方法：`adb shell screencap -p /sdcard/x.png` + `adb pull`（**未**使用 shell/PowerShell 重定向存二进制）。
自建 scratch 辅助脚本：`.agent_work/T1-smoke-shot.sh`（tap + sleep + 截图落盘；非源码）。
未修改任何源码、未执行任何 git 操作。收尾已 `cmd uimode night no`（回显 `Night mode: no`）。

## 环境坑（实测，建议主代理合并进 PITFALLS.md）

| 现象 | 根因 | 出处 | 本可如何避免 |
|---|---|---|---|
| `adb shell pm clear com.gimw.arco` → SecurityException CLEAR_APP_USER_DATA | MIUI shell 无清数据权限 | 本次派单第 12 行配方 | 派单直接写 `su -c 'pm clear …'` |
| `adb shell input tap` → SecurityException INJECT_EVENTS | MIUI 未开「USB 调试(安全设置)」 | 本次点击全程 | 派单写 `su -c 'input tap x y'` |
| `screencap -p /sdcard/x.png` 报 `C:/Users/.../Git/sdcard/x.png` | Git Bash MSYS 路径转换 | 本探针 | `export MSYS_NO_PATHCONV=1` |
| 截图底部出现「Shell 已被授予超级用户权限」toast | 每次 su 提权 MIUI 弹提示 | L3/L7/D1/D3 首版 | su 提权后等 ~3s 再截关键图 |
| `uiautomator dump` 打一大段 theme_compatibility.xml 栈 | MIUI 主题兼容表缺失（不影响 dump 成功） | 本探针 | 忽略 stderr，核对 dump 成功行即可 |

## 逐项核对（亮色，night no + pm clear + am start）

| # | 文件 | 结论 | 实际所见（一句事实） |
|---|---|---|---|
| 1 | L1_login.png | ✅ | 1.5s：标题「扫码登录」、品牌名 Arco、二维码 Card（白码清晰可见）、「刷新二维码」描边按钮、底部「请使用米哈游 App 扫码登录。仅限国服（官服）原神账号」；亮色近白底。 |
| 2 | — | ✅ | 等 7s 自动走完登录墙（实测约 6.1s 后落到主页，无卡死）。 |
| 3 | L2_home.png | ✅ | 顶部居中「游玩」；中部 QueryStats（折线+放大镜）紫色图标 + 下方「Arco」；底部两 tab，游玩带 pill 高亮=选中。 |
| 4 | L3_my.png | ✅ | 标题「我的」、「账号管理」分区、当前账号卡（占位头像 / 演示账号1 / UID 990000001 / 右侧「当前」徽标）、下方「添加账号」按钮。 |
| 5 | L4_add_overlay.png | ✅ | 不透明覆盖层（底部导航被完全遮住）：顶栏居中标题「添加账号」+ 左上返回箭头 + 二维码 Card + 刷新按钮 + 底部状态文案。 |
| 6 | L5_back_to_my.png | ⚠️ 符合但时序提前 | 点返回箭头后覆盖层消失、回到「我的」页 ✅；但覆盖层停留期间演示网关已自动登录完成，此图已是「两账号 / 当前=演示账号2」态。 |
| 7 | L6_two_accounts.png | ✅ | 为拿真实两账号态，`su -c pm clear` 重置后重跑：进覆盖层等 8s → **覆盖层自动关闭**并落到「我的」，当前=演示账号2（UID 990000002），演示账号1（UID 990000001）在下方列表且带三点图标。 |
| 8 | L7_menu.png | ✅ | 点账号1 行右侧三点（972,790）→ DropdownMenu 弹出，唯一项「登出」；mCurrentFocus 变为「弹出式窗口」。 |
| 9 | L8_logout_dialog.png | ✅ | 点「登出」→ 确认框：标题「登出账号」、正文「登出后本地战绩仍会保留，重新扫码登录即可继续使用」、按钮「取消」「登出」。 |
| 10 | L9_after_logout.png | ✅（附事实） | 点「登出」→ 对话框消失、回到「我的」；账号1 仍在列表、无「当前」徽标，当前仍是账号2 ✅。**事实**：登出前后账号1 那一行的外观无可辨识差异（仍是头像+名称+UID+三点），界面看不出「已登出」标记。 |

## 逐项核对（暗色，night yes + pm clear + am start）

| # | 文件 | 结论 | 实际所见 |
|---|---|---|---|
| 11 | D1_login.png | ✅ | 暗色扫码墙：深黑底、浅色标题「扫码登录」/Arco、深灰 Card 内白底二维码可见、紫色「刷新二维码」、底部国服文案。 |
| 11b | D1b_scanned_dark.png | ✅ 额外 | 4s 时同一堵墙已进入「已扫描 / 请在手机上确认登录」态：二维码被压暗 + 紫色对勾徽标，刷新按钮置灰，底部文案改为「已扫描，请在手机上确认。仅限国服（官服）原神账号」——状态机在暗色下同样生效。 |
| 12 | D2_home.png | ✅ | 暗色游玩页：顶部居中「游玩」、中部紫色 QueryStats + Arco、底部两 tab（游玩选中）。 |
| 13 | D3_my.png | ✅ | 暗色我的页：「账号管理」分区、当前账号卡（占位头像 / 演示账号1 / UID 990000001 / 「当前」）、「添加账号」按钮。 |

## 崩溃/黑屏/无响应
无。全程 mCurrentFocus 始终为 com.gimw.arco/MainActivity（菜单展开时为「弹出式窗口」），无 ANR 弹窗、无黑屏、无闪退。

## 派单外发现（只登记，未动手）
1. 添加账号覆盖层登录成功后会**自动关闭**并回到「我的」；派单步骤 6/7 的「点返回箭头」与「等 7 秒」存在竞态——停留 ≥6.1s 时 L5 与 L6 会合并成同一状态。建议派单把步骤 5 的等待压到 3s 内。
2. 登出后账号行无可辨识的「已登出」视觉标记（见第 10 项），产品上是否需要区分待主代理定。
3. 三点菜单 IconButton 无 content-desc（uiautomator 里 content-desc 全为空），自动化验收只能靠坐标，建议补 semantics 标签。
