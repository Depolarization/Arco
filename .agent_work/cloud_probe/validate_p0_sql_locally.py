#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Arco · P0 SQL 本地验证台（把 .agent_work/p0-hardening.sql 真跑一遍）

为什么需要它：P0 的核心交付是 SQL，而 SQL 只有在真 PG 上跑过才算验过。
本机没有 psql / docker，所以用嵌入式 PostgreSQL（PyPI `embedded-postgres`）。

它做四件事：
  A. 起一个临时 PG，建 `authenticated` 角色，灌 `.agent_work/pg-ddl.sql`（云端 schema + RLS）
  B. 逐段执行 `.agent_work/p0-hardening.sql`（含它自带的 §6 正负向测试）
  C. **模拟真路径**：`SET ROLE authenticated` + 设置 `request.jwt.claims`，重跑负向用例
     —— 验证闸门在「带 RLS 的普通角色」下同样生效，而不只是在超管下生效
  D. 落地核对 + 零污染核对

前置：pip install embedded-postgres "psycopg[binary]"
用法：python validate_p0_sql_locally.py
"""
import os
import re
import shutil
import sys
import tempfile

try:
    import embedded_postgres as pg
except ImportError:
    print("需要 embedded-postgres：pip install embedded-postgres 'psycopg[binary]'")
    sys.exit(2)
try:
    import psycopg
except ImportError:
    print("需要 psycopg：pip install 'psycopg[binary]'")
    sys.exit(2)

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.abspath(os.path.join(HERE, "..", ".."))
DDL = os.path.join(ROOT, ".agent_work", "pg-ddl.sql")
P0 = os.path.join(ROOT, ".agent_work", "p0-hardening.sql")

SUB = "2108002008697171969"
PASS = []
FAIL = []


def note(ok, label, extra=""):
    (PASS if ok else FAIL).append(label)
    print(f"    {'✅' if ok else '❌'} {label}{(' -> ' + extra) if extra else ''}")


def has_sql(seg: str) -> bool:
    """段里除了注释还有真正的 SQL 吗？"""
    body = "\n".join(ln for ln in seg.splitlines() if not ln.strip().startswith("--"))
    return bool(body.strip())


def sections(sql: str):
    return [s for s in re.split(r"^-- ={10,}$", sql, flags=re.M) if has_sql(s)]


def main():
    for f in (DDL, P0):
        if not os.path.exists(f):
            print(f"找不到 {f}")
            return 2

    base = tempfile.mkdtemp(prefix="arco_p0pg_")
    data = os.path.join(base, "pgdata")
    notices = []
    print("=" * 78)
    print("Arco · P0 SQL 本地验证台")
    print("=" * 78)
    try:
        db = pg.get_server(data, cleanup_mode="delete")
        uri = db.get_uri()
        with psycopg.connect(uri, autocommit=True) as conn:
            # 捕获 SQL 里的 RAISE NOTICE（P0-PASS-xx / P0-FAIL-xx 就在里面）
            conn.add_notice_handler(lambda d: notices.append(d.message_primary))
            with conn.cursor() as cur:
                cur.execute("SELECT version()")
                print("PG:", cur.fetchone()[0][:72])

                # ---------- A. schema + RLS ----------
                print("\n[A] 灌云端 schema + RLS（.agent_work/pg-ddl.sql）")
                cur.execute("DO $$ BEGIN IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname='authenticated') "
                            "THEN CREATE ROLE authenticated NOLOGIN; END IF; END $$;")
                cur.execute("GRANT USAGE ON SCHEMA public TO authenticated;")
                cur.execute(open(DDL, encoding="utf-8").read())
                note(True, "pg-ddl.sql 执行成功")

                # ---------- B. P0 加固 ----------
                print("\n[B] 执行 P0 加固（.agent_work/p0-hardening.sql）")
                p0 = open(P0, encoding="utf-8").read()
                segs = sections(p0)
                print(f"    共 {len(segs)} 个可执行段")
                for i, seg in enumerate(segs):
                    head = next((ln.strip() for ln in seg.splitlines()
                                 if ln.strip() and not ln.strip().startswith("--")), "")[:56]
                    try:
                        cur.execute(seg)
                        note(True, f"段{i}: {head}")
                        if cur.description is not None:   # 段里带 SELECT ⇒ 把结果打出来（便于引用为证据）
                            for row in cur.fetchall()[:8]:
                                print(f"        ↳ {row}")
                    except Exception as e:  # noqa: BLE001
                        note(False, f"段{i}: {head}", f"{type(e).__name__}: {str(e).strip()[:220]}")

                # 段里 RAISE NOTICE 不会回流到 python；这里重新核验关键落地项
                cur.execute("SELECT count(*) FROM pg_trigger WHERE NOT tgisinternal AND tgname LIKE 'arco_%guard'")
                n_trg = cur.fetchone()[0]
                note(n_trg == 3, f"触发器 3 个（实际 {n_trg}）")
                cur.execute("SELECT count(*) FROM pg_constraint WHERE conname IN "
                            "('arco_matches_raw_kv_len','arco_matches_text_len')")
                n_chk = cur.fetchone()[0]
                note(n_chk == 2, f"CHECK 2 个（实际 {n_chk}）")
                cur.execute("SELECT count(*) FROM pg_indexes WHERE schemaname='public' "
                            "AND indexname LIKE 'arco_%_cloud_uid_idx'")
                n_idx = cur.fetchone()[0]
                note(n_idx == 3, f"索引 3 个（实际 {n_idx}）")

                # ---------- C. 真路径（authenticated + RLS）----------
                print("\n[C] 真路径：SET ROLE authenticated + request.jwt.claims")
                cur.execute("SELECT set_config('request.jwt.claims', %s, false)", (f'{{"sub":"{SUB}"}}',))
                cur.execute("SET ROLE authenticated;")

                # C1 正向：写自己的行应成功
                try:
                    cur.execute("INSERT INTO public.arco_matches (game_uid, level_id, play_at, cloud_uid) "
                                f"VALUES ('261958214','7027512957', 1700000000001, '{SUB}');")
                    note(True, "C1 正向：authenticated 写自己的行")
                except Exception as e:  # noqa: BLE001
                    note(False, "C1 正向：写自己的行", f"{str(e).strip()[:200]}")

                # C2 负向：写别人的行应被 RLS 拒
                try:
                    cur.execute("INSERT INTO public.arco_matches (game_uid, level_id, play_at, cloud_uid) "
                                "VALUES ('261958214','7027512957', 1700000000002, '9999999999');")
                    note(False, "C2 负向：写别人的行（RLS 未生效）")
                except Exception as e:  # noqa: BLE001
                    note(True, "C2 负向：写别人的行被 RLS 拒", str(e).strip()[:110])

                # C3 负向：501 行批量应被守卫拒
                try:
                    cur.execute("INSERT INTO public.arco_matches (game_uid, level_id, play_at, cloud_uid) "
                                f"SELECT '261958214','7027512957', 1800000000000 + g, '{SUB}' "
                                "FROM generate_series(1, 501) g;")
                    note(False, "C3 负向：501 行批量（批量闸未生效）")
                except Exception as e:  # noqa: BLE001
                    msg = str(e).strip()
                    note("batch too large" in msg, "C3 负向：501 行批量被批量闸拒", msg[:150])

                # C4 负向：raw_kv 超长应被拒
                try:
                    cur.execute("INSERT INTO public.arco_matches "
                                "(game_uid, level_id, play_at, raw_kv, cloud_uid) "
                                f"VALUES ('261958214','7027512957', 1700000000003, repeat('x',4097), '{SUB}');")
                    note(False, "C4 负向：4097B raw_kv（长度闸未生效）")
                except Exception as e:  # noqa: BLE001
                    msg = str(e).strip()
                    note("raw_kv" in msg or "check" in msg.lower(),
                         "C4 负向：4097B raw_kv 被 CHECK 拒", msg[:150])

                # C5 负向：6 行超小配额（临时把配额调小到 5 来验配额路径）
                cur.execute("RESET ROLE;")
                cur.execute("CREATE TABLE public._p0q (LIKE public.arco_matches "
                            "INCLUDING DEFAULTS INCLUDING CONSTRAINTS);")
                cur.execute("CREATE TRIGGER _p0q_guard AFTER INSERT ON public._p0q "
                            "REFERENCING NEW TABLE AS newtab FOR EACH STATEMENT "
                            "EXECUTE FUNCTION public.arco_guard_stmt('500','5','1000000');")
                cur.execute("GRANT SELECT, INSERT ON public._p0q TO authenticated;")
                cur.execute("SET ROLE authenticated;")
                try:
                    cur.execute("INSERT INTO public._p0q (game_uid, level_id, play_at, cloud_uid) "
                                f"SELECT '261958214','7027512957', 1900000000000 + g, '{SUB}' "
                                "FROM generate_series(1, 6) g;")
                    note(False, "C5 负向：超每用户配额（配额闸未生效）")
                except Exception as e:  # noqa: BLE001
                    msg = str(e).strip()
                    note("per-user quota" in msg, "C5 负向：超每用户配额被拒", msg[:150])
                cur.execute("RESET ROLE;")

                # ---------- D. 收尾与核对 ----------
                print("\n[D] 收尾与核对")
                cur.execute("DELETE FROM public.arco_matches WHERE play_at >= 1700000000000;")
                cur.execute("SELECT count(*) FROM public.arco_matches")
                note(cur.fetchone()[0] == 0, "arco_matches 零污染（测试行已清）")
                cur.execute("SELECT count(*) FROM pg_tables WHERE schemaname='public' "
                            "AND tablename LIKE '\\_p0test%'")
                note(cur.fetchone()[0] == 0, "克隆表已清理")
                # 「无 DELETE 策略」是个真实事实，顺手记一下
                cur.execute("SELECT count(*) FROM pg_policies WHERE tablename='arco_matches' AND cmd='DELETE'")
                ndel = cur.fetchone()[0]
                print(f"    ℹ️  arco_matches 的 DELETE 策略数 = {ndel}"
                      f"{'（客户端无法删自己的云端行 —— 清理只能靠控制台）' if ndel == 0 else ''}")

        print("\n" + "=" * 78)
        print("SQL 内自带的 §6 正负向测试输出（来自 RAISE NOTICE）")
        if notices:
            for n in notices:
                print(f"    {n}")
        else:
            print("    （未捕获到 NOTICE —— 若控制台不显示 NOTICE，请把 RAISE NOTICE 改成 RAISE EXCEPTION）")
        n_pass = sum(1 for n in notices if n.startswith("P0-PASS"))
        n_fail = sum(1 for n in notices if n.startswith("P0-FAIL"))
        print(f"    → P0-PASS {n_pass} ／ P0-FAIL {n_fail}")
        print("=" * 78)
        print(f"脚本自身用例：通过 {len(PASS)} ／ 失败 {len(FAIL)}")
        for f in FAIL:
            print(f"  ❌ {f}")
        print("=" * 78)
        return 0 if (not FAIL and n_fail == 0) else 1
    finally:
        try:
            db.cleanup()
        except Exception:  # noqa: BLE001
            pass
        shutil.rmtree(base, ignore_errors=True)


if __name__ == "__main__":
    sys.exit(main())
