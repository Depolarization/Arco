# T2e 探针

状态：done

## 进度
- [x] Step 1: ProfileDao.getAll + LocalRepository.listProfiles — 6544455
- [x] Step 2: ui/sync/SyncContract.kt — 30c3b00
- [x] Step 3: LoginViewModel 真实扫码重写 — 933fad8
- [x] Step 4: LoginScreen Failed 取词改动 — 1b8a196
- [x] Step 5: AppGate 重写（账号推导+同步触发+叠加层保留） — 9628a38
- [x] Step 6: MyScreen 同步分区 — aa71de9
- [x] Step 7: strings.xml 加键 — f5fd85e
- [x] Step 8: 删除 DemoLoginGateway + 编译修复 — df811e8, 2cf5730

## 自验
- assembleDebug: BUILD SUCCESSFUL
- Demo 残留 grep (app/src/main): 0 匹配
- UI 硬编码中文 grep: 仅注释，无 UI 文案
