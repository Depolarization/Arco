# DB1-LSRET · arco_level_stats 每用户保留最新 180 行

状态：**done**（2026-10-12 · 验证台 PASS 8 / FAIL 0 · 本文件与两个交付文件同批提交）

## 独占文件
- `.agent_work/db-fix/level_stats_retention.sql`（新建）
- `.agent_work/db-fix/validate_level_stats_retention.py`（新建）

## 开工闸门
- `.agent_work/db-fix/` 目录存在但为空 ⇒ 无覆盖风险，允许开工。
- `.task/progress/DB1-LSRET.md` 原本不存在 ⇒ 本文件即新建。
- 只读参考：`p0-hardening.sql` / `pg-ddl.sql` / `cloud_probe/validate_p0_sql_locally.py`。

## 规格核对中发现的一处偏差（已按「测试期望」修正）
主代理给的算法写的是：cutoff = 第 v_keep 新的 captured_at（`OFFSET v_keep-1`），删 `captured_at <= cutoff`。
这两条组合起来会**多删一行**：插 185 行时 cutoff=第6旧，`<=` 删掉 6 行 ⇒ 剩 179 行、min=第7旧，
与 T1 自己声明的期望（剩 180 行、被删的正是最旧 5 行、min=第6旧）矛盾。
⇒ 实现取 **`captured_at < cutoff`**（cutoff 公式照规格保留 `OFFSET v_keep-1`）：
- 185 行 ⇒ 删最旧 5 行 ⇒ 剩 180、min=第6旧 ✓（与 T1 一致）
- 恰好 180 行 ⇒ 180 那行不删 ✓
- 不足 180 行 ⇒ subquery 空 ⇒ `coalesce(cutoff,0)`，captured_at 恒正 ⇒ 0 行不删 ✓
- 同用户 captured_at 并列时，`<` 只会**多留不会多删**（数据保守，符合「禁止删掉不足量用户数据」的原意）

## 进度
- [x] 开工闸门 + 规格核对（本条）
- [x] SQL 落盘（`.agent_work/db-fix/level_stats_retention.sql`，§1 函数 / §2 触发器 / §3 ACL+核对 / §4 测试说明 / §5 回滚）
- [x] 验证脚本落盘（`.agent_work/db-fix/validate_level_stats_retention.py`，照 validate_p0_sql_locally.py 骨架）
- [x] 跑第一遍 —— 一遍即全 PASS，无需返工
- [x] 幂等：脚本内整体执行第二遍成功、trg=1 fn=1（未产生副本）
- [x] 自读两个文件确认
- [x] commit（本批三文件同提交）

## 验证结果（2026-10-12，embedded-postgres 真 PG）
命令：`C:/Users/oscur/.workbuddy-ai/binaries/python/envs/default/Scripts/python.exe .agent_work/db-fix/validate_level_stats_retention.py`
- 前置检查 6/6 通过（pg-ddl 灌入 / 迁移第一遍 / 触发器落地 / p0 guard 在役 / 迁移第二遍幂等 / 无对象副本）
- 用例 **PASS 8 / FAIL 0**，退出码 0
  - T1 插 185 ⇒ 剩 180、min=1700000000006（第 6 旧）、max=…185、最旧 5 行消失
  - T2 插 179 ⇒ 一行不删
  - T3 全落空重插（ON CONFLICT DO NOTHING）⇒ 不报错、仍 180
  - T4 一条 INSERT 两个 game_uid 各 185 ⇒ 各自 180，min 均为各自第 6 旧
  - T5 共存：正常量插入成功、501 行仍被 arco_guard_stmt 拒（batch too large）、两条触发器同在役、被拒批量无残行
  - T6 authenticated 插 3 行被裁回 180（DEFINER 生效）；反向对照 authenticated 直接 DELETE ⇒ ROW_COUNT=0 且行仍在
  - T7 其它三表 0 行不变（零污染），arco_level_stats 719 行
  - T8 proacl = `{postgres=X/postgres,authenticated=X/postgres}` ⇒ anon 无、PUBLIC 裸条目已撤、authenticated 有；prosecdef=true
- 本机嵌入式是 **PG 18.6**，云端是 17.11；用到的特性（转换表 ≥10、CTE 引用 newtab、SECURITY DEFINER + SET search_path）两者都支持。

## 给主代理的上线注意（不在我的独占范围，未执行任何线上操作）
1. 🔴 规格偏差已按「T1 期望」实现为 `<` 而非 `<=`（详见上文），语义 = 精确保 180、并列少裁不多删。
2. 必须以**表属主**身份在控制台执行（否则 DEFINER 也看不到该删的行）；与 p0-hardening §0 判读同源。
3. 存量死数据：触发器只在 INSERT 后裁自己那批的配对 ⇒ 现网存量超限行会在该配对**下一次同步**时被裁掉，无需额外清理脚本。
4. 回滚 = §5 两行注释（DROP TRIGGER + DROP FUNCTION），已裁掉的行不追回。
