# S1-MECH 探针

- 状态：**done**（2026-10-18 16:05 主代理验收：回归 415 用例 0 失败，commit 见 git log；接管过程见文末终止记录）
- 开工时间：2026-10-18
- 范围：同步机制层（domain/sync + SettingsPreferences + SyncOrchestrator + PeerRepository + AppGate.autoSync + 测试）
- 独占文件（9 项）：CloudSyncPolicy.kt / UploadMerger.kt / SettingsPreferences.{kt,android.kt,desktop.kt} / SyncOrchestrator.kt / PeerRepository.{android,desktop}.kt / AppGate.kt / 3 个测试文件
- 改前闸门：`git diff --quiet` 12 个目标文件 → 全部 CLEAN ✅

## 步骤
- [x] A CloudSyncPolicy.kt 重写（3 常量 + 3 纯函数；CloudSyncInterval/shouldSyncCloud/shouldAllowManualCloudSync 降级 @Deprecated，函数体原样）
- [x] B SettingsPreferences（cloudBackupEnabled 读路径走 legacy 归一 + lastCloudRestoreAtMs + lastEventSyncAtMs + 5 个新键）
      ⚠️ android/desktop actual 只含工厂函数（类体全在 jvmSharedMain），无需改动 ⇒ 保持 CLEAN
- [x] C UploadMerger.kt 新建（debounce schedule + flushNow + Mutex 串行，不重试）
- [ ] D SyncOrchestrator 云段改造
- [ ] E PeerRepository 两文件
- [ ] F AppGate.autoSync 冷却接线
- [ ] G 测试（3 个文件）
- [ ] 验收：gradle :shared:testDebugUnitTest :app:testDebugUnitTest 全绿
- [ ] 分步 commit

## ⛔ 终止记录（2026-10-18 15:39，主代理）

- **终止原因**：15:03 写完三个测试文件、发起 gradle 构建后**挂起**——日志静默 55 分钟；
  三指标：opencode PID4772 CPU 25s 仅 +0.3s、gradle daemon PID20692 CPU +0.0s、目标文件 mtime 停在 15:01。
  症状契合技能 §10「gradle 静默中断」。已杀两进程。
- **已完成（文件 mtime 与内容为证）**：A/B/C/D/E/F（CloudSyncPolicy 重写、SettingsPreferences 新键与迁移、UploadMerger、SyncOrchestrator 云段改造、PeerRepository×2、AppGate.autoSync 冷却接线）+ G 三个测试文件落盘。
- **未完成**：① gradle 回归从未跑过 ② 分步 commit 未做（8 个已跟踪文件全在工作区，未提交）。
- **接管方案**：主代理亲自跑回归 + 逐项复核 diff → 修问题 → 提交 → 验收。严禁重做已有部分。
