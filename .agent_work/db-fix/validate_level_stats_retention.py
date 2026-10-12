#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Arco · DB1 本地验证台：在**真 PG**（embedded-postgres）上跑通
.agent_work/db-fix/level_stats_retention.sql（migration 名 arco_level_stats_retention）

它验的是什么（每条一个 PASS/FAIL，最终报告 PASS n / FAIL m；任何 FAIL ⇒ 退出码非 0）：
  T1 正向裁剪   ：authenticated 给一个 (cloud_uid,game_uid) 插 185 行（captured_at 互不相同递增）
                 ⇒ 剩 180 行，删掉的正是最旧 5 行（min(captured_at) == 第 6 旧的输入值）。
  T2 保留量边界 ：另一配对只插 179 行 ⇒ 一行不删（闸没设过紧；coalesce(cutoff,0) 分支正确）。
  T3 空批放行   ：把 T1 用户现存的 180 行用 INSERT..SELECT + ON CONFLICT DO NOTHING 原样重插
                 ⇒ 不报错、行数仍 180（转换表为空 ⇒ 函数必须早退）。
  T4 多配对隔离 ：**一条** INSERT 同时写两个 game_uid 各 185 行 ⇒ 各自裁到 180、互不影响。
  T5 与 guard 共存：正常量插入应成功；501 行批量应仍被 arco_guard_stmt 拒（batch too large），
                 证明两条 AFTER INSERT 语句级触发器互不打扰、都还在役。
  T6 RLS 真路径 ：以 authenticated 身份插 3 行 ⇒ 仍被裁回 180（SECURITY DEFINER 的 DELETE 生效）；
                 反向对照：同一上下文里 authenticated 直接 DELETE 既有行 ROW_COUNT=0 且行仍在
                 （四张表没有 DELETE policy ⇒ INVOKER 权限的触发器会空转，这就是必须 DEFINER 的原因）。
  T7 零污染     ：只动 arco_level_stats；收尾核对 arco_matches / arco_accounts / arco_seasons
                 行数与灌入 pg-ddl.sql 后一致。
  T8 ACL        ：pg_proc.proacl 实测 anon 无 EXECUTE、PUBLIC 无 EXECUTE、authenticated 有 EXECUTE。
前置（不计入 8 条，但任何一条不过即退出码非 0）：
  · 灌 .agent_work/pg-ddl.sql（云端 schema + RLS 基线）
  · 执行本迁移 SQL **第一遍**
  · 灌 .agent_work/p0-hardening.sql（只读引用，为了 T5 的既有 guard 共存）
  · 执行本迁移 SQL **第二遍** ⇒ 幂等证明（报错即 FATAL）

前置依赖：venv 里已装 embedded-postgres + psycopg（勿新建环境）
用法（必须用该 venv 的解释器）：
  C:/Users/oscur/.workbuddy-ai/binaries/python/envs/default/Scripts/python.exe \
      .agent_work/db-fix/validate_level_stats_retention.py
"""
import os
import re
import shutil
import sys
import tempfile

try:
    import embedded_postgres as pg
except ImportError:
    print("需要 embedded-postgres：在指定 venv 里 pip install embedded-postgres")
    sys.exit(2)
try:
    import psycopg
except ImportError:
    print("需要 psycopg：在指定 venv 里 pip install 'psycopg[binary]'")
    sys.exit(2)

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.abspath(os.path.join(HERE, "..", ".."))
DDL = os.path.join(ROOT, ".agent_work", "pg-ddl.sql")
GUARD = os.path.join(ROOT, ".agent_work", "p0-hardening.sql")   # 只读引用（T5 共存）
MINE = os.path.join(HERE, "level_stats_retention.sql")

SUB = "2108002008697171969"          # cloud_uid（JWT claims.sub）
LEVEL = "7027512957"
G1, G2, G3, G4 = "277195128", "261958214", "3330000001", "3330000002"
B1, B2, B34 = 1700000000000, 1710000000000, 1750000000000
KEEP = 180

PASS, FAIL, SETUP = [], [], []


def record(tid, conds):
    """一条用例 = 一个 PASS/FAIL；conds 里每个元组是 (是否通过, 展示文本)。"""
    ok = all(c[0] for c in conds)
    detail = " | ".join(c[1] for c in conds)
    (PASS if ok else FAIL).append(tid)
    print(f"    {'✅' if ok else '❌'} {tid} :: {detail}")


def setup_ok(ok, label, extra=""):
    SETUP.append((ok, label))
    print(f"    {'✅' if ok else '❌'} {label}{(' -> ' + extra) if extra else ''}")


def has_sql(seg: str) -> bool:
    body = "\n".join(ln for ln in seg.splitlines() if not ln.strip().startswith("--"))
    return bool(body.strip())


def sections(sql: str):
    return [s for s in re.split(r"^-- ={10,}$", sql, flags=re.M) if has_sql(s)]


def one(cur, sql, *args):
    cur.execute(sql, args)
    return cur.fetchone()


def stat(cur, game_uid):
    """该 (cloud_uid,game_uid) 配对的 (行数, min captured_at, max captured_at)。"""
    return one(cur, "SELECT count(*), coalesce(min(captured_at),-1), coalesce(max(captured_at),-1) "
                    "FROM public.arco_level_stats WHERE cloud_uid=%s AND game_uid=%s", SUB, game_uid)


def main():
    for f in (DDL, GUARD, MINE):
        if not os.path.exists(f):
            print(f"找不到 {f}")
            return 2
    sql_mine = open(MINE, encoding="utf-8").read()

    base = tempfile.mkdtemp(prefix="arco_retention_pg_")
    data = os.path.join(base, "pgdata")
    notices = []
    print("=" * 78)
    print("Arco · DB1 arco_level_stats 保留策略 本地验证台")
    print("=" * 78)
    try:
        db = pg.get_server(data, cleanup_mode="delete")
        uri = db.get_uri()
        with psycopg.connect(uri, autocommit=True) as conn:
            conn.add_notice_handler(lambda d: notices.append(d.message_primary))
            with conn.cursor() as cur:
                cur.execute("SELECT version()")
                print("PG:", cur.fetchone()[0][:72])

                # ---------------- 前置 1：角色 + 云端 schema ----------------
                print("\n[前置] 角色 + 云端 schema（.agent_work/pg-ddl.sql）")
                cur.execute(
                    "DO $$ BEGIN "
                    "IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname='authenticated') "
                    "THEN CREATE ROLE authenticated NOLOGIN; END IF; "
                    "IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname='anon') "
                    "THEN CREATE ROLE anon NOLOGIN; END IF; END $$;")
                cur.execute("GRANT USAGE ON SCHEMA public TO authenticated, anon;")
                cur.execute(open(DDL, encoding="utf-8").read())
                setup_ok(True, "pg-ddl.sql 执行成功（authenticated / anon 已备）")
                baseline = {t: one(cur, f"SELECT count(*) FROM public.{t}")[0]
                            for t in ("arco_matches", "arco_accounts", "arco_seasons")}
                print(f"        ↳ 其它表基线 {baseline}")

                # ---------------- 前置 2：第一遍执行本迁移 ----------------
                print("\n[前置] 执行迁移 SQL 第一遍（level_stats_retention.sql）")
                try:
                    cur.execute(sql_mine)
                    setup_ok(True, "第一遍执行成功")
                except Exception as e:  # noqa: BLE001
                    setup_ok(False, "第一遍执行失败", f"{type(e).__name__}: {str(e).strip()[:300]}")
                    return 1
                n_trg = one(cur, "SELECT count(*) FROM pg_trigger WHERE tgname='arco_level_stats_retention_trg'")[0]
                setup_ok(n_trg == 1, f"触发器落地（实际 {n_trg}）")

                # ---------------- 前置 3：既有 P0 guard（T5 共存用）----------------
                print("\n[前置] 灌既有 P0 加固（p0-hardening.sql，只读引用）")
                bad = 0
                for i, seg in enumerate(sections(open(GUARD, encoding="utf-8").read())):
                    try:
                        cur.execute(seg)
                    except Exception as e:  # noqa: BLE001
                        bad += 1
                        print(f"        ↳ guard 段{i} 失败：{str(e).strip()[:150]}")
                n_guard = one(cur, "SELECT count(*) FROM pg_trigger WHERE tgname='arco_level_stats_guard'")[0]
                setup_ok(n_guard == 1, f"arco_level_stats_guard 在役（实际 {n_guard}，段失败 {bad}）")

                # ---------------- 前置 4：第二遍 = 幂等证明 ----------------
                print("\n[前置] 执行迁移 SQL 第二遍（幂等）")
                try:
                    cur.execute(sql_mine)
                    setup_ok(True, "第二遍执行成功（幂等）")
                except Exception as e:  # noqa: BLE001
                    setup_ok(False, "第二遍执行失败（非幂等）", f"{type(e).__name__}: {str(e).strip()[:300]}")
                    return 1
                n_trg = one(cur, "SELECT count(*) FROM pg_trigger WHERE tgname='arco_level_stats_retention_trg'")[0]
                n_fn = one(cur, "SELECT count(*) FROM pg_proc WHERE proname='arco_level_stats_retention'")[0]
                setup_ok(n_trg == 1 and n_fn == 1, f"重复执行未产生副本（trg={n_trg} fn={n_fn}）")

                # ============ 真路径：authenticated + request.jwt.claims ============
                cur.execute("SELECT set_config('request.jwt.claims', %s, false)", (f'{{"sub":"{SUB}"}}',))
                cur.execute("SET ROLE authenticated;")
                print("\n[真路径] current_user =", one(cur, "SELECT current_user")[0],
                      "claims.sub =", one(cur, "SELECT current_setting('request.jwt.claims', true)::json->>'sub'")[0])

                # 插入全部走 SET ROLE authenticated + request.jwt.claims 的真路径；
                # captured_at 用 BASE + n（互不相同、严格递增，模拟每次同步 +1 行）

                # -------- T1 正向裁剪：185 → 180，删的正是最旧 5 行 --------
                print("\n[T1] 正向裁剪（185 行 ⇒ 保 180）")
                cur.execute(
                    "INSERT INTO public.arco_level_stats (game_uid, level_id, captured_at, cloud_uid) "
                    "SELECT %s, %s, %s + g, %s FROM generate_series(1, 185) g", (G1, LEVEL, B1, SUB))
                n, lo, hi = stat(cur, G1)
                record("T1 正向裁剪：插 185 剩 180、删最旧 5 行", [
                    (n == KEEP, f"剩 {n} 行（期望 {KEEP}）"),
                    (lo == B1 + 6, f"min={lo} 等于第 6 旧输入值 {B1 + 6}"),
                    (hi == B1 + 185, f"max={hi} 最新行未被删 {B1 + 185}"),
                    (one(cur, "SELECT count(*) FROM public.arco_level_stats "
                             "WHERE cloud_uid=%s AND game_uid=%s AND captured_at <= %s", SUB, G1, B1 + 5)[0] == 0,
                     "最旧 5 行已消失"),
                ])

                # -------- T2 保留量边界：179 行一行不删 --------
                print("\n[T2] 保留量边界（179 行不得裁）")
                cur.execute(
                    "INSERT INTO public.arco_level_stats (game_uid, level_id, captured_at, cloud_uid) "
                    "SELECT %s, %s, %s + g, %s FROM generate_series(1, 179) g", (G2, LEVEL, B2, SUB))
                n, lo, _ = stat(cur, G2)
                record("T2 保留量边界：179 行一行不删", [
                    (n == 179, f"剩 {n} 行（期望 179）"),
                    (lo == B2 + 1, f"min={lo} 最旧行未被裁 {B2 + 1}"),
                ])

                # -------- T3 空批放行：全落空重插 ⇒ 不报错、行数不变 --------
                print("\n[T3] 空批放行（ON CONFLICT DO NOTHING 全落空）")
                try:
                    cur.execute(
                        "INSERT INTO public.arco_level_stats (game_uid, level_id, captured_at, cloud_uid) "
                        "SELECT game_uid, level_id, captured_at, cloud_uid FROM public.arco_level_stats "
                        "WHERE cloud_uid=%s AND game_uid=%s ON CONFLICT DO NOTHING", (SUB, G1))
                    n, lo, hi = stat(cur, G1)
                    record("T3 空批放行：不报错、行数仍 180", [
                        (one(cur, "SELECT count(*) FROM public.arco_level_stats "
                                 "WHERE cloud_uid=%s AND game_uid=%s AND captured_at > %s", SUB, G1, B1 + 185)[0] == 0,
                         "未插入任何新行"),
                        (n == KEEP, f"剩 {n} 行（期望 {KEEP}）"),
                        ((lo, hi) == (B1 + 6, B1 + 185), f"min/max 未变 {lo}..{hi}"),
                    ])
                except Exception as e:  # noqa: BLE001
                    record("T3 空批放行：不报错、行数仍 180",
                           [(False, f"空批竟然报错：{str(e).strip()[:200]}")])

                # -------- T4 多配对隔离：一条 INSERT 写两个 game_uid 各 185 --------
                print("\n[T4] 多配对隔离（一条批量 2 个 game_uid × 185 行）")
                cur.execute(
                    "INSERT INTO public.arco_level_stats (game_uid, level_id, captured_at, cloud_uid) "
                    "SELECT g.game_uid, %s, %s + s.n, %s "
                    "FROM (VALUES (%s), (%s)) AS g(game_uid), generate_series(1, 185) AS s(n)",
                    (LEVEL, B34, SUB, G3, G4))
                a = stat(cur, G3)
                b = stat(cur, G4)
                record("T4 多配对隔离：两个配对各自裁到 180", [
                    (one(cur, "SELECT count(*) FROM public.arco_level_stats WHERE cloud_uid=%s", SUB)[0]
                     == KEEP + 179 + KEEP + KEEP,
                     f"该 cloud_uid 总行数应为 {KEEP + 179 + KEEP + KEEP}"),
                    (a[0] == KEEP, f"{G3} 剩 {a[0]} 行（期望 {KEEP}）"),
                    (b[0] == KEEP, f"{G4} 剩 {b[0]} 行（期望 {KEEP}）"),
                    (a[1] == B34 + 6 and b[1] == B34 + 6, f"两者 min 均为第 6 旧 {a[1]} / {b[1]}"),
                ])

                # -------- T5 与既有 guard 共存 --------
                print("\n[T5] 与 arco_guard_stmt 共存")
                coex = []
                try:
                    cur.execute("INSERT INTO public.arco_level_stats (game_uid, level_id, captured_at, cloud_uid) "
                                "VALUES (%s, %s, %s, %s)", (G1, LEVEL, B1 + 100000, SUB))
                    n, _, _ = stat(cur, G1)
                    coex.append((True, f"正常量插入成功且仍 {n} 行（guard 放行 + 保留裁回 180）"))
                except Exception as e:  # noqa: BLE001
                    coex.append((False, f"正常量插入被拒：{str(e).strip()[:160]}"))
                try:
                    cur.execute("INSERT INTO public.arco_level_stats (game_uid, level_id, captured_at, cloud_uid) "
                                "SELECT %s, %s, %s + g, %s FROM generate_series(1, 501) g", (G2, LEVEL, B2 + 100000, SUB))
                    coex.append((False, "501 行批量竟然被接受（guard 的批量闸失效）"))
                except Exception as e:  # noqa: BLE001
                    msg = str(e).strip()
                    coex.append(("batch too large" in msg, f"501 行仍被 guard 拒：{msg[:110]}"))
                both = one(cur, "SELECT count(*) FROM pg_trigger t JOIN pg_proc p ON p.oid=t.tgfoid "
                                "WHERE t.tgname IN ('arco_level_stats_guard','arco_level_stats_retention_trg') "
                                "AND NOT t.tgisinternal")[0]
                coex.append((both == 2, f"两条触发器同时在役（实际 {both}）"))
                n2 = stat(cur, G2)[0]
                coex.append((n2 == 179, f"被拒的批量未留残行，G2 仍 {n2} 行"))
                record("T5 与既有 guard 互不干扰", coex)

                # -------- T6 RLS 真路径（DEFINER 生效 + INVOKER 会空转的反向对照）--------
                print("\n[T6] RLS 真路径")
                cu = one(cur, "SELECT current_user")[0]
                cur.execute("INSERT INTO public.arco_level_stats (game_uid, level_id, captured_at, cloud_uid) "
                            "SELECT %s, %s, x, %s FROM (VALUES (%s+1),(%s+2),(%s+3)) v(x)",
                            (G1, LEVEL, SUB, B1 + 200000, B1 + 200000, B1 + 200000))
                n, _, _ = stat(cur, G1)
                mn = one(cur, "SELECT min(captured_at) FROM public.arco_level_stats "
                              "WHERE cloud_uid=%s AND game_uid=%s", SUB, G1)[0]
                cur.execute("DELETE FROM public.arco_level_stats WHERE cloud_uid=%s AND game_uid=%s "
                            "AND captured_at=%s", (SUB, G1, mn))
                rc = cur.rowcount
                still = one(cur, "SELECT count(*) FROM public.arco_level_stats "
                                 "WHERE cloud_uid=%s AND game_uid=%s AND captured_at=%s", SUB, G1, mn)[0]
                record("T6 RLS 真路径：DEFINER 能裁 / INVOKER 会空转", [
                    (cu == "authenticated", f"调用者 current_user={cu}"),
                    (n == KEEP, f"authenticated 插 3 行后被裁回 {n} 行（SECURITY DEFINER 的 DELETE 生效）"),
                    (rc == 0, f"同一上下文直接 DELETE 的 ROW_COUNT={rc}（表无 DELETE policy）"),
                    (still == 1, f"目标行仍在（still={still}）⇒ 非 DEFINER 触发器必然空转"),
                ])

                # -------- T7 零污染 --------
                print("\n[T7] 零污染（其它表不受影响）")
                now = {t: one(cur, f"SELECT count(*) FROM public.{t}")[0]
                       for t in ("arco_matches", "arco_accounts", "arco_seasons")}
                cur.execute("RESET ROLE;")
                ls_total = one(cur, "SELECT count(*) FROM public.arco_level_stats")[0]
                record("T7 零污染：只动 arco_level_stats", [
                    (now == baseline, f"其它表 {now} == 基线 {baseline}"),
                    (one(cur, "SELECT count(*) FROM public.arco_matches")[0] == 0, "arco_matches 无测试行"),
                    (ls_total > 0, f"arco_level_stats 有 {ls_total} 行（测试确实写进去了）"),
                ])

                # -------- T8 ACL --------
                print("\n[T8] ACL 实测（pg_proc.proacl）")
                acl = one(cur, "SELECT coalesce(proacl::text,'{}') FROM pg_proc "
                               "WHERE proname='arco_level_stats_retention'")[0]
                definer = one(cur, "SELECT prosecdef FROM pg_proc "
                                   "WHERE proname='arco_level_stats_retention'")[0]
                entries = [e.strip() for e in acl.strip("{}").split(",") if e.strip()]

                def grants_of(entry):
                    """'grantee=X/postgres' → (grantee, 权限串)；裸 '=X/owner' 的 grantee 为 '' 即 PUBLIC。"""
                    grantee, _, privs = entry.split("/")[0].partition("=")
                    return grantee, privs

                perms = dict(grants_of(e) for e in entries)
                record("T8 ACL：anon/public 无 EXECUTE、authenticated 有 EXECUTE", [
                    (definer is True, "prosecdef = true（SECURITY DEFINER）"),
                    ("X" in perms.get("authenticated", ""), f"authenticated 有 EXECUTE：{acl}"),
                    ("X" not in perms.get("anon", ""), f"anon 无 EXECUTE：{acl}"),
                    ("X" not in perms.get("", ""), f"PUBLIC（裸 =X 条目）已撤：{acl}"),
                ])

        print("\n" + "=" * 78)
        print("SQL 内 RAISE NOTICE（来自 p0-hardening 自带测试，仅参考）")
        for n in [x for x in notices if x.startswith(("P0-PASS", "P0-FAIL"))][:12]:
            print(f"    {n}")
        print("=" * 78)
        print(f"前置检查：{sum(1 for o, _ in SETUP if o)} / {len(SETUP)} 通过")
        for o, lb in SETUP:
            if not o:
                print(f"  ❌ 前置未过：{lb}")
        print(f"用例：PASS {len(PASS)} / FAIL {len(FAIL)}")
        for t in FAIL:
            print(f"  ❌ {t}")
        print("=" * 78)
        all_ok = (not FAIL) and all(o for o, _ in SETUP)
        print(f"结论：{'全部通过' if all_ok else '存在失败'}（退出码 {0 if all_ok else 1}）")
        return 0 if all_ok else 1
    finally:
        try:
            db.cleanup()
        except Exception:  # noqa: BLE001
            pass
        shutil.rmtree(base, ignore_errors=True)


if __name__ == "__main__":
    sys.exit(main())
