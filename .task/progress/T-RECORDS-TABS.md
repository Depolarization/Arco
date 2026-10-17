status: done
owner: T-RECORDS-TABS
files:
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/ui/screens/records/RecordsContract.kt
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/ui/screens/records/RecordsViewModel.kt
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/ui/screens/records/RecordsScreen.kt
  - shared/src/jvmSharedTest/kotlin/com/gimw/arco/ui/screens/records/RankMatchesTest.kt
  - shared/src/jvmSharedTest/kotlin/com/gimw/arco/ui/screens/records/RecordsColumnMetricsTest.kt
commits: [001e2ff, 88f22c7, fcfa155, f7a1c3f]
evidence:
  - "改前闸门 git diff --quiet -- <5 files> ⇒ EXIT=0"
  - "① grep -c 'userScrollEnabled = false' RecordsScreen.kt ⇒ 1"
  - "② 5 键齐:records_tab_time/records_tab_rank/records_rank_col_result/result_win_short/result_lose_short;与 strings.xml 逐字一致(按时间/排行榜/胜负/胜/负)"
  - "③ grep -c 'kdaValueCell|RankedRows|missingCount|records_rank_missing_note|ViewSwitchButton' 5 文件 ⇒ 0"
  - "④ grep 'expand()|partialExpand|animateTo' RecordsScreen.kt ⇒ 仅命中第 3 行红线注释本身,实际调用 0 处"
  - "⑤ grep -c '@Test' RankMatchesTest.kt ⇒ 18(要求 ≥12)"
  - "⑥ 排行榜表头 RecordsScreen.kt:519 用 records_rank_col_result(胜负);时间页 :759 用 records_col_result(状态) ⇒ 未混用"
  - "⑦ API 落地前实测核验:javap foundation-desktop-1.8.2 ⇒ HorizontalPager 非 experimental 且有 userScrollEnabled;PagerState.animateScrollToPage(int) 存在;material3-desktop-1.8.2 ⇒ TabRow 方法体无 ExperimentalMaterial3Api(仅 Primary/Secondary*);ArrowDropUp/Down 在 material-icons-core 1.7.3 内"
  - "⑧ 排序口径**已真编译真运行**核验:用工程自带 kotlin-compiler-embeddable 2.1.20 把 RecordsContract 的 comparatorFor/metricValue/directedMetric/rankMatches 原样抽出编译运行,12 条断言全 PASS(K↓ 三实例 / D↑ / A↓ / 续排不翻转 / playAt tie-break / 无值行整行排除 / 空输入 / rank 连续 / KDA 口径)。产物为临时目录,已删除,不入库。"
blockers:
  - "[已解除·非我所为] ReportContract.kt:106 曾因 rankMatches 改签名而必编译失败(`.rows` 不存在)。该文件不在我独占清单 ⇒ 我只登记未动。
     收工前发现工作区里它已被**另一个代理**改成 `rankMatches(rows, metric, direction).take(n)`(与我的登记建议逐字一致),
     且该改动**未提交**、不是我做的、我没有 add/commit 它。主代理提交时请注意把它一并纳入,否则 :shared 编译不过。"
summary: |
  TabRow 两页签 + 不可滑 Pager 落地;BottomSheetScaffold 整体搬进第 0 页(内容逐字保留,仅去掉 viewMode 分支);
  排行榜改为「范围行 + 44dp 可点排序表头(纵向双三角 flag) + K/D/A 三列 34dp」,KDA 列/缺值脚注/指标与方向设置组删。
  排序口径按裁决逐字实现:只排有胜负局;主指标(用户方向) → K→D→A 其余两项各按自己默认方向 → playAt 新→旧。
  派单外的两个观察(登记,未动手):
  (a) userScrollEnabled=false 下 Pager 只组当前页 ⇒ 切到排行榜时第 0 页的 sheetState 被回收,回到「按时间」dock 会退回收起档;
      若要保持档位需把 dockState 上提到 RecordsContent,与本任务「scaffold 整体搬进第 0 页」的写法冲突,留主代理裁决。
  (b) strings.xml 里 records_rank_title / records_rank_settings_title / records_sort_metric_* / records_sort_dir_* /
      records_view_switch / records_view_rank / records_view_time / records_rank_col_kda_triple /
      records_rank_col_kda_value / records_rank_missing_note 现为零引用(未删,遵禁令)。
updated: 2026-10-17 20:05
