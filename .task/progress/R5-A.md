# R5-A · 数据管理按钮横排（导出｜导入）

状态：done

## 步骤
- [x] 改前闸门：git diff --quiet 两独占文件 → exit 0（HEAD 干净）
- [x] MyScreen.kt DataCard：Column → Row(fillMaxWidth + padding lg/12dp, horizontalArrangement spacedBy(sm))；
      左=导出(my_export_action, onClick 逻辑原封不动)、右=导入(my_import_action, onClick=importLauncher.launch(arrayOf(BACKUP_MIME,"*/*")))；均 Modifier.weight(1f)；删除两行说明 Text
- [x] strings.xml：新增 my_export_action=导出 / my_import_action=导入（F4-c 注释块内）；删 my_export_title/my_export_desc/my_import_title/my_import_desc
- [x] grep 4 条零引用：No matches found；新 2 条各 1 定义 + 1 引用
- [x] 编译闸门：testDebugUnitTest assembleRelease → BUILD SUCCESSFUL in 1m 43s（退出码 0）
- [x] 敏感自检：git diff --cached --name-only | grep -Ei … → 空（secret_exit=1）
- [x] 提交：仅两独占文件

## 证据
- 闸门：gate_exit=0
- grep（删）：my_export_title|my_export_desc|my_import_title|my_import_desc → No matches found
- grep（增）：strings.xml:208/209 定义 + MyScreen.kt:487/491 引用
- 编译：BUILD SUCCESSFUL in 1m 43s / 81 actionable tasks
- 提交：9b4f3df "R5-a: 数据管理按钮改横排短文本（导出｜导入，删说明文本）" 2 files changed, 8 insertions(+), 20 deletions(-)
- 未使用 import 检查：Column / Arrangement / Row / OutlinedButton / weight 均仍被工程其它处或本块使用，无新增/删除 import

## 总结
DataCard 由纵向「两按钮 + 两行说明」改为单横排「导出 ｜ 导入」两短文本按钮（各 weight(1f)，间距 ArcoSpacing.sm）。
顺序依据用户裁决（Material3 空间顺序遵循时间顺序 ⇒ 导出在前）。onClick / exportLauncher / importLauncher /
pendingImport 对话框 / copyToCacheForShare / shareBackup / Snackbar 文案全部一字未动。
strings.xml 净 -2 条（删 4 增 2）。编译 + 单测退出码 0，提交仅含两独占文件。
