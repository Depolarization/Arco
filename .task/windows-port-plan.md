# Windows 版移植 · 派单计划（主代理维护）

> 依据 `.trae/specs/windows-port/{spec,tasks}.md`（已入库）。**用户 2026-10-16 裁决：暂不移植已隐藏功能**
> （`data/heat`、`data/detail`、`data/gateway/{LevelHeatClient,CommentClient,StageDetailClient}`、
>  `ui/screens/detail/**`、`MyHeatCard`、`DetailEntryRow`、`ROUTE_DETAIL` —— 保留 `:app` 不入 `:shared`，死代码纪律：不得删除）。

## 依赖图与派单顺序

```
W1-SCAFFOLD（多模块脚手架，无 Room/KSP）
   └─> W2-DOMAIN（domain 入 jvmShared）
          └─> W3-DATA（data 入 jvmShared + Room 2.8.5/KSP + expect/actual + 平台契约）
                 └─> W5-UI（ui 入 jvmShared + CMP 资源 + navigation/lifecycle 换 org.jetbrains）
                        ├─> W6-APP-SHELL（:app 重组为壳）
                        └─> W7-DESKTOP（:desktop 壳 + DPAPI + 定时同步 + 导出对话框）
                               └─> W8-E2E（桌面全量走查 + 云 E2E）
                                      └─> W9-PACKAGE（绿色 ZIP + 收尾）
W4-RES（Compose 资源迁移）可并行于 W2/W3（依赖仅 W1）
```

## 各单验收门槛（写进派单，缺一即返工）

| 单 | 关键判据 |
|---|---|
| W1 | :shared 两目标编译、:desktop:compile、:app:assembleDebug、**356 测试无回归**、jvmSharedTest 占位测试两端都跑、commonMain 无 android import |
| W2 | domain 测试在 shared JVM 全绿、:app assembleDebug、用例数不减 |
| W3 | KSP 两目标成功、shared JVM ≥356、:app 356 + assembleRelease 可签名、共享层 grep android.* = 0 |
| W4 | strings 键数一致、drawable 全迁、两端编译无 R 类残留 |
| W5 | shared JVM ≥356、:app:lintDebug 0 error、共享层无 android import、ServiceLocator 自然度 ≥4 |
| W6 | :app 356 + lint 0 + assembleRelease、真机启动且登录态保留 |
| W7 | :desktop 测试+run、DPAPI 密文/跨用户解密失败/重启自动登录、导出产物可被 Android 导入 |
| W8 | 功能清单 100%、上云+恢复行数一致、AC-9 grep 四项为 0/仍在、UI 适配 ≥4 |
| W9 | ZIP ≤80MB 含运行时、干净环境启动、架构健康度 ≥4 |

## 收尾必做（W9 后）

1. 派 **WD-REVIEW**（静态审查单：只读，审 W1–W9 全部 diff，不采信自述）
2. 派 **WT-SMOKE**（Windows 冒烟单：用户将人工复测 ⇒ 需产出「人工复测清单 + 一键启动方式 + 预期结果」）
3. 出 **最终报告**（含全部取舍、遗留项、待用户人工复测项）

## W3 切分决策（主代理实测后定，2026-10-16）

W3 体量过大（81 文件 / 43 个含 android import），**切为 3 单顺序执行**（避免单次派单失败爆炸）：

| 单 | 范围 | 依据 |
|---|---|---|
| **W3a-DATA-LOCAL** | `data/local/**`（10 entity + 10 dao + ArcoDatabase + LocalRepository）+ Room KMP/KSP + expect/actual builder | 🔴 实测 `data/local` **只依赖 domain.ArcoConstants**（已入 shared）⇒ 自洽，是理想第一刀 |
| **W3b-DATA-PLATFORM** | auth + keepalive + settings + window + transfer + update + **平台契约**（PlatformEnv/CredentialStore/DeviceIdStore/BackupFileIo） | `AuthManager` 被 cloud/sync/ui 引用 ⇒ 须先于 W3c |
| **W3c-DATA-NET** | cloud + gateway(纯) + season + sync + peers + CloudResultStore | `SyncOrchestrator` 同时依赖 local(W3a)+auth(W3b)+cloud(W3c) ⇒ 必须最后 |

**已实测的依赖图事实**：
- `data/local/**` → 仅 `domain.ArcoConstants`（自洽）
- 多数「纯 JVM」data 文件**依赖 `data/local/entity/*`** ⇒ 不能先于 W3a 迁
- `AuthManager` ← `cloud/ArcoAuthClient`、`sync/SyncOrchestrator`、`ui/login/*`

**已实测可用的构建版本**（写死进派单，免试错）：KSP `2.1.20-1.0.32` · Room `2.8.5`（POM 的 androidx.sqlite=2.6.2）· `androidx.sqlite:sqlite-bundled:2.7.1`（稳定版封顶）

## 当前状态

- W1-SCAFFOLD：✅ 已验收（commit `11d45a2`；①–⑦ 全过，含 :desktop:run 真启动窗口；主代理修了子代理 3 处编译缺陷）
- W2-DOMAIN：🔄 已派发（探针 .task/progress/W2-DOMAIN.md；15 主文件 + 10 测试文件入 jvmShared；GameRecordsAcceptanceTest 留 :app 待 W3）
- 其余：pending

### 主代理验收纪律（本轮确立）
- 子代理探针停在 `doing` 但进程已退出 ⇒ **视为未完成**，主代理必须自己复跑编译/测试，不采信自述。
- qoder `-p` 模式日志**完成时才落盘**，0 字节 ≠ 卡住；判活用「监视器 + tasklist + activity.jsonl」三重确认。
