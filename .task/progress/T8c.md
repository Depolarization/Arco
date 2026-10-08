# T8c 探针

状态：done

## 步骤
- [x] 1. AutostartPreference + Contract + Routing
- [x] 2. MyScreen 通用卡（开机自启开关）
- [x] 3. UpdateContract + UpdateDialogs
- [x] 4. AboutScreen 重写（作者/检查更新）
- [x] 5. AppGate 接线（启动检查+全局弹窗宿主）
- [x] 6. strings 删旧增新
- [x] 7. assembleDebug + testDebugUnitTest 通过

## 验证
- assembleDebug: BUILD SUCCESSFUL
- testDebugUnitTest: 113 tests, 0 failures（基线持平）

## 修复的编译问题
- RELEASES_URL 在 object UpdateMirror 内，需用 UpdateMirror.RELEASES_URL
- CompositionLocal.current 不能在 clickable lambda 内调用（非 @Composable 上下文），需提取到外部 val

## Commit
1. 7c79f21 — T8: 我的页新增开机自启开关（DataStore 持久化 + 厂商授权页跳转）
2. ed7e4fb — T8: 关于页精简为作者/检查更新，启动自动检查与多链接弹窗（系统浏览器打开）
