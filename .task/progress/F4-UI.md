> status: done

- [x] 闸门 GATE=0；必读已读（BackupRepository 签名 / MyScreen / AboutScreen SnackbarHost / MatchEntity.playAt=epoch 秒）
- [x] androidx.core:core 1.15.0 在 debugCompileClasspath ⇒ FileProvider 可用，无需加依赖
- [x] strings.xml 追加 16 条（仅尾部插入，既有条目零改动）
- [x] file_paths.xml 新建 + Manifest 追加 FileProvider（provider 节点，既无节点未动）
- [x] MyScreen：LazyColumn 包进 Box + 底部 SnackbarHost；item(key="data") DataCard（两个 OutlinedButton 竖排 + labelSmall 说明）；CreateDocument/OpenDocument 流程、确认对话框、Snackbar 分享
- [x] 时间口径：MatchEntity.playAt = epoch 秒（domain/time/GameDay.kt 注释确认），formatBackupDay 内 ×1000 并写明
- [x] 验收：testDebugUnitTest + assembleRelease ⇒ BUILD SUCCESSFUL in 1m 6s（exit 0）
- 文件：MyScreen.kt / values/strings.xml / AndroidManifest.xml / res/xml/file_paths.xml
- 证据：build 输出尾部 BUILD SUCCESSFUL；git show --stat HEAD 只含四个独占文件
- summary: F4-c 数据管理 UI 接线完成，仓库层签名未改，云同步/DAO/其它 Screen 零改动
