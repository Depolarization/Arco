# MY-PAGE-V4 · 我的页云同步文案 / 分割线

status: doing
started: 2026-10-19

## 改前闸门
`git diff --quiet -- MyScreen.kt SyncContract.kt` = exit 0 ✅（两文件未被他人改动）

## 基线计数
`HorizontalDivider` in MyScreen.kt = TBD

## 任务
- A. 旧失败重弹守卫（CloudFailureBanner.Show 加 atMs + MyScreen 记忆态 + 新单测）
- B. 失败态改为卡片内常驻状态行（不新增 strings.xml 字符串）
- C. 删除云端同步卡片标题下的 HorizontalDivider

## 进度
- A: pending
- B: pending
- C: pending