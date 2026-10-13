# FIX-A — RecordsScreen 三处改动（Unknown 档口径 / 三态 / palette 无障碍语义）

status: done
updated: 2026-10-12 10:39

改动点行号（app/src/main/java/com/gimw/arco/ui/screens/records/RecordsScreen.kt）：

- 改动1 Unknown 按完成口径
  - :433-434 右色条映射 Finished,Unknown -> neutral / Unfinished -> alpha 0.5
  - :460-461 状态列五档全覆盖，else 分支已删
  - :404 单行材料横幅注释、:406 GameCardTone KDoc、:411 cardToneFor KDoc 同步措辞
- 改动2 三态
  - :138 调用点改 state = state
  - :242-266 RecordsBody(state, selectedDay, modifier, onOpenDetail) + when{!ready / days 空 / LazyColumn 原样}
  - :269-291 RecordsLoading（CircularProgressIndicator + home_loading_local）
  - :293-320 RecordsEmpty（Icons.Outlined.Inbox + home_empty_never_title/body，无操作按钮）
  - :28/:31 新增 material3.CircularProgressIndicator / icons.outlined.Inbox import；零新增 string
- 改动3 palette 选日行无障碍
  - :201-209 本地 val 改名 isSelected（避免遮蔽 semantics 的 selected 属性）+ .semantics { selected; role = Role.RadioButton }
  - :53-56 semantics 四个 import

未触碰：strings.xml、其他任何文件；无 git / gradle 操作。
