status: doing
started: 2026-10-13

- [x] 改前闸门 git diff --quiet → exit 0
diff exit: 0
- [x] R1: drawFrame 刻度统一骑线居中 labelTop = y - m.size.height/2f（删 isBottom 特例 + coerceAtLeast(0f)）
- [x] R3: edgeLabelInsets 整函数删除；BarChart/LineChart frame 直接 plotL=plotLpx、plotR=plotRpx（grep 无残留 inset）
- [x] R2: labelReserveDp=32.dp / plotTopReserveDp=10.dp internal 常量；两处 plotT 2dp→plotTopReserveDp
- [x] R4: xBucketCenter internal 纯函数；LineChart xAt 改桶心（n=1 亦成立 plotW/2）；BarChart 柱心/标签同函数
- [x] internal 化: sampleLabelIndices、ChartFrame（含 yOf）
- [note] baseline 虚线保持 plotL→plotR 全宽：与网格线同为轴级装饰（matplotlib axhline 契约），数据锚点（顶点/置信带/标签）才走桶心
- [x] 单测 ChartGeometryTest.kt 新建（7 @Test）：xBucketCenter 等距/首末半槽/单点退化、sampleLabelIndices 7全显+30均匀首末、常量下限、yOf 端点
- [x] 隔离验收：testDebugUnitTest --tests ChartGeometryTest → BUILD SUCCESSFUL；tests="7" failures="0" errors="0"（app/build/test-results/testDebugUnitTest/TEST-com.gimw.arco.ui.components.ChartGeometryTest.xml）
- [x] assembleRelease → BUILD SUCCESSFUL
- [!] 全量 testDebugUnitTest 组合命令当前非 0：5 个失败全部来自 data/transfer/BackupCodecTest（**未跟踪文件，HEAD 不存在，属并行 F3-BACKUP 子代理切片**，BadMagicException，与图表代码零交集，按独占纪律不碰）
- [x] commit 6d0562e：git show --stat 确认仅 2 个独占文件（120+/61-）；敏感自检输出为空

status: done
files:
  - app/src/main/java/com/gimw/arco/ui/components/ArcoCharts.kt
  - app/src/test/java/com/gimw/arco/ui/components/ChartGeometryTest.kt
evidence: app/build/test-results/testDebugUnitTest/TEST-com.gimw.arco.ui.components.ChartGeometryTest.xml
summary: R4 §3.1+§3.3 全量落地（R1 统一骑线 / R2 32dp+10dp 预留 / R3 零 inset / R4 桶心同构 / internal 纯函数+7 单测全绿 / release 构建绿）；全量套件红的 5 项为外部未跟踪 BackupCodecTest，待 F3-BACKUP 收敛后复跑。
