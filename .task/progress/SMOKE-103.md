status: done
owner: SMOKE-103
files: [D:/Agent/tmp/s103-*.png, D:/Agent/tmp/s103-*.jpg, D:/Agent/tmp/s103-*.xml, D:/Agent/tmp/s103-*.txt, D:/AndroidStudioProjects/Arco/.task/progress/SMOKE-103-REPORT.md]
evidence:
  - "步骤0 | adb devices => 2162f16c device（仅此一台，符合独占）"
  - "步骤0 | 前置事实由主代理提供：versionName=1.0.2 / versionCode=5；shared_prefs/arco_credentials.xml 1812B；gameUid=261958214；seasons 7.0 whole=[1786485600,1790118000] 7.1 whole=[1790118000,1793743200]"
  - "步骤0 | 不重复验证前置事实，直接进入 A 项：端外天梯页"
  - "步骤0 | dumpsys power => mWakefulness=Awake / Display Power: state=ON；mCurrentFocus=com.gimw.arco/.MainActivity（当前在「游玩」页，赛季卡已显示 2026/09/23 - 2026/11/04）"
  - "步骤0 | 截图 D:/Agent/tmp/s103-00-current.png，dump D:/Agent/tmp/s103-00.xml（解析稿 s103-00.txt）"
  - "步骤1 | adb shell input tap 761 2112 => SecurityException: Injecting to another application requires INJECT_EVENTS permission（MIUI 限制）；改用 su -c \"input tap ...\" 成功（设备有 Magisk root）"
  - "步骤1 | 进入「端外天梯」页（D:/Agent/tmp/s103-a1.png / s103-a1.xml）：赛季卡「霄练赛季 2026/09/23 - 2026/11/04」，赛季切换 chip「幻演赛季（已结束）」「霄练赛季」，榜首 1 = 183375975 / 10280"
  - "步骤1 | A 项计数：写 D:/Agent/tmp/rankcount2.ps1，逐屏 uiautomator dump + swipe 1000px，按 rank 节点(x1=88) 与 uid 节点(x1=220) 的 y 邻近(<40px)配对，跨屏以名次号为 key 去重；最终 s103V-0..8.xml"
  - "步骤1 | A 项结果：rank 1..26 连续无缺口，MAX RANK=26，DISTINCT UIDS=26，0 冲突 ⇒ 行数 26 PASS"
  - "步骤1 | A 项榜首 rank1 = 183375975 / 10280 ⇒ 与期望一致 PASS"
  - "步骤1 | A 项本人 261958214 出现在 rank 13，分数 5740，行内带「我」标识 ⇒ 与期望一致 PASS"
  - "步骤2 | A 项证据截图 D:/Agent/tmp/s103-a-top.png（7.1 榜首屏）、s103-a1.png（进入天梯页首屏）、s103-b0.png（B 项榜首屏）"
  - "步骤3 | 切到 7.0：su -c input tap 240 595（chip「幻演赛季（已结束）」center）=> dump D:/Agent/tmp/s103-b0.xml：赛季卡切为「幻演赛季（已结束）2026/08/12 - 2026/09/23」，榜首 1 = 135140080 / 2840"
  - "步骤3 | B 项计数：rankcount2.ps1 -Prefix s103B -SwipeDist 1000，逐屏累计 rank1..15 连续无缺口，MAX RANK=15，DISTINCT UIDS=15，0 冲突 ⇒ 行数 15 PASS"
  - "步骤3 | B 项榜首 rank1 = 135140080 / 2840 ⇒ 与期望一致 PASS"
  - "步骤4 | C 项：天梯页赛季区间卡片实测 7.1=「2026/09/23 - 2026/11/04」、7.0=「2026/08/12 - 2026/09/23」，与 whole 口径期望完全一致，未退化为 play 口径（play 口径会是 09/24 - 11/03）⇒ PASS"
  - "步骤4 | C 项旁证：游玩页赛季卡同样显示 2026/09/23 - 2026/11/04（s103-00.xml）"
  - "步骤5 | D 项：tap 我的 tab(981,2112) => dump s103-d0.xml：标题「参与端外天梯」[88,1747]、副标题「关闭后你的段位分数不会出现在端外天梯」[88,1813]，与期望文案逐字一致；截图 s103-d0-small.jpg 读到开关初始为 ON（紫色滑块在右）⇒ 初始开启 PASS"
  - "步骤5 | D 项关闭操作：logcat -c 后 su -c input tap 918 1333（开关中心 1080x2175 坐标），等 6s => 截图 s103-d1-off-small.jpg 开关已变 OFF（灰色滑块在左）；logcat -d 存 s103-d-off-logcat.txt（203480B），搜 setLadderVisibility / PGRST / 42883 / could not find the function / ladder 全部零命中"
  - "步骤5 | D 项功能级复核（关闭态）：切到端外天梯 7.1，逐屏累计 s103OFF-0..6.xml ⇒ rank1..25 连续、MAX RANK=25、261958214 整行消失，原第14名 308971656 上移为第13名 ⇒ 开关确实下云生效 PASS"
  - "步骤5 | D 项还原操作：logcat -c 后回「我的」再 tap 918 1333，等 6s => 截图 s103-d2-on-small.jpg 开关回到 ON；logcat 存 s103-d-on-logcat.txt，搜 setLadderVisibility / PGRST / 42883 / ladder 零命中"
  - "步骤5 | D 项还原复核：回端外天梯 7.1 逐屏累计 s103ON2-0..6.xml ⇒ rank1..26 连续、MAX RANK=26、261958214 回到第13名/5740（s103ON 首轮采到 25 行是列表保留滚动位置+未刷新完的旧快照，滚回顶部重采后确认 26 行）⇒ 开关已还原为开启 PASS"
  - "步骤6 | logcat -b crash -d > D:/Agent/tmp/s103-crash.txt => 0 字节，全程无崩溃；设备临时文件已清（rm -f /sdcard/s103*.xml）"
  - "步骤6 | 收尾 su -c ls -l /data/data/com.gimw.arco/shared_prefs/ => arco_credentials.xml 1812B mtime 21:25（早于本次作业），登录态完好；全程未执行 uninstall / pm clear，未删该目录下任何文件"
blockers: []
summary: A/B/C/D 四项全部 PASS；D 项开关已确认还原为开启（榜单回到 26 行且本人第13名/5740）。无 FAIL、无未取到项。
updated: 2026-10-18 22:25:00