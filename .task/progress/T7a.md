# T7a 探针

状态：done

## 步骤
- [x] 1. build.gradle.kts 加 WorkManager 依赖 → commit eaaf0c1
- [x] 2. 新建 keepalive 包（Runner + Worker + Schedule）→ commit b2e8143
- [x] 3. AppGate.kt 排程/取消 → commit 6681ff1
- [x] 4. Task D：AuthManager 死代码收尾 → commit eeced65
- [x] 5. 单测 KeepAliveRunnerTest（3 条）→ commit a44dbe0
- [x] 6. 验证：testDebugUnitTest 99 全绿 0 失败；assembleDebug BUILD SUCCESSFUL；git diff --stat 仅 7 个独占文件
