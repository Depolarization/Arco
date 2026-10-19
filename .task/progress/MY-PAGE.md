# MY-PAGE 探针

status: done

## 任务
修复切号时「我的」页设置开关抖动：CloudSyncCard 两条条件状态行合并为一条、移至卡片最底部并预留固定最小高度；卡片顶部加警示注释。

## 闸门
- `git diff --quiet -- .../my/MyScreen.kt` => exit 0（干净，可开工）

## 改动
- [x] 1) 合并两条状态行为一条（`sync_failed_retry` 渲染仅 1 处）
- [x] 2) 状态行移至最后一个开关行之后 + `heightIn(min = 28.dp)` 占位（无状态也占 28dp 空白）
- [x] 3) SectionCard 内最外层加警示注释（MyScreen.kt:289-290）

## 实现要点
- `syncFailed = syncState is SyncUiState.Failed`，`cloudFailed = cloudBanner is CloudFailureBanner.Show`；
  `if (syncFailed || cloudFailed)` 只渲染一条 `Text`。
- 保留原语义：`syncState Failed` 且 `cloudBanner` 非 Show 时仍显示。
- `cloudBanner.message` 非空时沿用原括号拼接 `（message #code）`；未新增任何字符串资源。
- 颜色：本机同步失败用 `error`（沿用原①），仅云端失败用 `onSurfaceVariant`（沿用原②）。
- 无状态时 Box 仍有 `heightIn(min=28.dp)` 最小高度 ⇒ 状态出现/消失不产生布局位移。
- 状态行左右内边距沿用 `ArcoSpacing.lg`。

## 验收自查
1. `CloudSyncCard` 内 `Res.string.sync_failed_retry` 渲染处数：**1 处**（MyScreen.kt:387；另 369 行仅为注释提及）。
2. 状态行在所有开关行之后：状态行 `Box` @ **376-380**（Text @388），最后一个开关行 `Switch(checked = ladderEffective…)` @ **365** ⇒ 已在其后。
3. 最小高度约束：`Modifier.heightIn(min = 28.dp)` @ **379**（min 而非固定 height，允许换行增高）。
4. 警示注释：@ **289-290**，「本卡片的高度必须稳定…」已加在 `SectionCard { }` 最外层。
5. 卡片外代码增删：0 处行为改动；`git diff` 仅两处卡片外内容——新增 1 行必需 import `heightIn`（MyScreen.kt:11），以及卡片内注释/状态区改动。MyScreen.kt 其余 Composable（账号列表 / 关于 / 导出导入区）零改动。
   - diff stat：1 file changed, 39 insertions(+), 34 deletions(-)（其中 import 1 行）。

## 结论
- files: shared/src/jvmSharedMain/kotlin/com/gimw/arco/ui/screens/my/MyScreen.kt
- evidence: 闸门 exit 0；`sync_failed_retry` 渲染 1 处(387)；状态区 376-380 位于开关行(365)之后；`heightIn(min=28.dp)`@379；警示注释@289-290；未跑 gradle；未改其它文件。
- commit: afd0b1e
- summary: CloudSyncCard 两条条件失败行合并为单行并移至卡片底部，`heightIn(min=28.dp)` 常驻占位；切号同步 Running→Failed 不再顶动上方开关。
- updated: 2026-10-19 21:24:58
