# T1c · 导航骨架 + 头像组件 + home/my 两页

状态：done

## 前置确认（已读）
- SUBAGENT_HANDBOOK.md / PITFALLS.md：已读，全部。
- 契约（逐字为准，未修改）：`ui/login/AccountContract.kt`、`domain/ArcoConstants.kt`（AVATAR_CDN）。
- 参照：GIGI `ui/navigation/GigiNavHost.kt`（V39-C 教训 / TabMemory / navigateToTab）。
- 规格：§8.0.2/§8.0.3（页面 16dp、卡片间 12dp、Card 12dp 圆角、分区标题 titleMedium）、§8.1、§8.4/§8.4.0/§8.4.1、§9。
- strings.xml 所需键全部已存在，未新增、未硬编码中文。

## 逐文件产出
1. `ui/navigation/ArcoNavHost.kt`（新）：destinations 2 项（home/QueryStats/nav_home，my/Person/nav_my）；
   `key(currentUid)`（currentUid = LocalAccounts 里 isCurrent 的 gameUid）内部 rememberNavController；
   TabMemory 为**普通类非 State**，起点 = `remember { tabMemory.route }` 快照 ⇒ 图起点恒定（V39-C 原样保留，含顶部注释教训）；
   LaunchedEffect(baseRoute) 记账；BoxWithConstraints maxWidth≥840dp 走 NavigationRail（rail+NavHost 同一 Row + HorizontalDivider），
   否则 Scaffold.bottomBar 走 NavigationBar；item selected/onClick=navigateToTab/icon/label（maxLines=1 Ellipsis）齐，
   `semantics { role=Role.Tab; selected=… }`；topBar = CenterAlignedTopAppBar（§8.1 居中标题），无 navigationIcon、无 actions；
   NavHost 只注册 home/my；private NavHostController.navigateToTab（popUpTo(findStartDestination){saveState} / launchSingleTop / restoreState）。
2. `ui/components/ArcoAvatar.kt`（新）：Box size+clip(CircleShape)+border(1dp outlineVariant)；
   thumbKey≠null → AsyncImage（`${ArcoConstants.AVATAR_CDN}/$key`，crossfade，diskCacheKey=key，Crop，matchParentSize，
   placeholder/error=default）并**忽略 avatarType**；thumbKey==null → 按 f1 选内置图（900001 male / 900002 female / 其余含 null default）。
3. `ui/screens/home/HomeScreen.kt`（新）：诚实占位（Column Center，Icon QueryStats 48dp primary + Spacer 12 + login_title titleLarge），无假数字。
4. `ui/screens/my/MyScreen.kt`（新）：只做分区①；单条 LazyColumn（contentPadding 16dp / spacedBy 12dp）；
   标题 item；当前账号卡（Card 12dp、内 padding 16dp、ArcoAvatar 56dp、昵称缺失不渲染 W-24、UID bodySmall onSurfaceVariant、右侧「当前」labelMedium primary）；
   其余账号逐项（含 loggedIn=false，整行点击 switchAccount；ArcoAvatar 40dp；MoreVert → DropdownMenu 唯一项「登出」→ logoutTarget）；
   OutlinedButton 添加账号（PersonAdd + account_add）；AlertDialog 二次确认（logout_confirm_title/message/ok + action_cancel），
   确认后 actions.logout(gameUid)。未做②–⑤、未做「删除账号数据」入口（后续里程碑）。

## 验证
- 命令：`JAVA_HOME=C:/Users/oscur/.jdks/ms-21.0.12.1 ANDROID_HOME=D:/AndroidSDK ./gradlew :app:assembleDebug` ⇒ **BUILD SUCCESSFUL**。
- ⚠️ 环境记录（非我改的文件）：本会话第一次构建报 `SDK location not found`（工程根无 local.properties）；
  改为导出 `ANDROID_HOME=D:/AndroidSDK` 后通过。T1a 探针未记这一条，后续代理会再踩 ⇒ 建议主代理把该 export 写进手册 §4。

## 边界 / 保留
- 只改独占 4 文件；只读区未触碰。真机未取证（派单判据只要求 assembleDebug）。
