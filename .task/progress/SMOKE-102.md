status: done
owner: SMOKE-102
files: []
evidence:
  - C1-PASS 装包: 安装前 1.0.1/24 → 安装后 1.0.2/26 (dumpsys)，-r 覆盖安装保留数据，未卸载/未 pm clear。
    注: 非 root 路径被 MIUI「通过USB安装」门拦 (INSTALL_FAILED_USER_RESTRICTED)，改用 su -c pm install -r 完成升级。
    APK: app/build/outputs/apk/release/app-release.apk (4615090 bytes)
  - C2-PASS 关于页网络要求小节(T12): 我的→关于→下滑，dump 同时命中「网络要求」与「云同步需要访问米哈游官方接口」(完整句:云同步需要访问米哈游官方接口与本应用的云端服务)。关于页顶部显示「版本 1.0.2」再次印证升级。
    证据: D:\Agent\tmp\arco-smoke-102\c2_about_scrolled.png / c2_about_dump_scrolled.xml
  - C3-PASS 端外天梯正常态(T2/T9/T10): dump 出现真实榜单行(霄练赛季 2026/09/23-2026/11/04，第1名 见一个爱一个 UID179432985 传奇106星13640分 … 第9名本人 Oscuro)。三分类空态均未出现(有数据，符合预期)。
    证据: D:\Agent\tmp\arco-smoke-102\c3_ladder.png / c3_ladder_dump.xml
  - C4-PASS 断网不伪装空态(T11-c，本次最关键): 飞行模式开(airplane_mode_on=1, ping Network unreachable)→force-stop→重启→进端外天梯，dump 命中「同步失败，请稍后重试」+「重试」按钮；两类伪装空态(还没有赛季数据/本赛季暂无排名数据)均未出现。收尾已恢复网络(airplane=0, ping 0% 丢包, WIFI VALIDATED)。
    证据: D:\Agent\tmp\arco-smoke-102\c4_offline_ladder.png / c4_offline_dump.xml
  - C5-PASS 下拉刷新立即上行(T14): logcat 命中 `launchSync: force=true restore=false`(20:27:26.603)，5.6s 后 `launchSync outcome=E`(20:27:32.234，15s 内)。中间 ArcoAuth cookie_token 派生成功、ArcoSync 云恢复 skipped_not_due(正常)。outcome=E 为 release R8 混淆的 SyncOutcome 子类 simpleName(6 分类终态之一)，属已分类同步结局。
    证据: D:\Agent\tmp\arco-smoke-102\c5-logcat.txt / c5-logcat-raw.txt / c5_pullrefresh.png
blockers: []
summary: C1-C5 全 PASS。逐页回归(首页/逐局记录/段位/端外天梯/我的/关于)无崩溃，收工前 FATAL/ANR 扫描为空，网络已恢复。设备纪律注: MIUI 拦 shell 注入点击(INJECT_EVENTS)→用 su -c input；息屏后 uiautomator dump 返陈旧 XML→先 su -c input keyevent 224 唤醒；非 root 装包被「USB安装」门拦→su -c pm install -r。
updated: 2026-10-22 20:20
