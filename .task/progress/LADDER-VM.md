---
agent: LADDER-VM
status: done
updated: 2026-10-19 21:28:04
files:
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/ui/screens/ladder/LadderViewModel.kt
evidence:
  - "闸门：git diff --quiet -- LadderViewModel.kt ⇒ EXIT=0（改前干净）"
  - "grep refreshOnReentry|hasFetchedOnce ⇒ 0 处"
  - "grep 'val selfVisible: StateFlow<Boolean>' ⇒ 1 处；来源 settings.cloudBackupEnabled combine settings.ladderVisible，stateIn(Eagerly, true)"
  - "grep applySelfVisibility ⇒ 5 处（1 定义 + 4 写 _rows 路径：fetch 成功/失败、下降沿、补拉批次）"
  - "判沿手法：var last: Boolean? = null + selfVisible.distinctUntilChanged()；previous==null 跳过首帧；false→true 才 refresh()，true→false 仅 _rows.update 本地剔除"
  - "grep arco_profiles / '来自云端' / '云端已有昵称' ⇒ 0 处"
  - "注释：TTL 24 小时（用户 2026-10-19 选定「乙」）已写入头部与 resolveMissingProfiles"
summary: 方案B落地：删重入重拉；selfVisible 本地控自己那行；上升沿补拉、下降沿零请求；注释口径订正。
---

# LADDER-VM

## 结果
- [x] 删除 `refreshOnReentry` / `hasFetchedOnce`（全文 0 处）
- [x] 新增 `selfVisible: StateFlow<Boolean>` = `cloudBackupEnabled && ladderVisible`，`stateIn(Eagerly, true)`
- [x] 统一过滤函数 `applySelfVisibility(rows)`；所有写 `_rows` 路径均经过（首榜/失败清空/下拉刷新/切赛季共用 fetch，补拉批次，下降沿）
- [x] 上升沿 `refresh()` 补拉；下降沿仅本地剔除、零请求；首帧初值不触发（`var last: Boolean? = null` 手动判沿）
- [x] 注释订正为「本地 profiles 缓存 + creator/home_info 补拉」，标注 TTL 24h
- [x] 未跑 gradle（按要求由主代理统一编译）

## 提交
- `24cc6b9` feat(ladder): 可见性本地控制 + 重入不重拉（方案B）+ 资料 TTL 24h 口径
- 仅含 LadderViewModel.kt（1 file changed, 82 insertions, 36 deletions）
- 复核：LadderScreen.kt 已无 refreshOnReentry 调用点（UI 侧已同步删除）
