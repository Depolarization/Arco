#!/usr/bin/env python3
# -*- coding: utf-8 -*-
r"""A · 从「Windows 桌面版本地库」读周报需要的昵称（唯一主数据源）。

为什么不用真机：真机未必在线、可能被别的 agent 占用，而周报是无人值守任务。
桌面版与安卓版共用同一套 Room schema，`profiles` 表里有 `nickname` + 千星头像字段；
用户会保持桌面版打开，本地库随之更新 ⇒ 覆盖周报需要的绝大多数玩家。

用法：
    python profiles_from_desktop.py <输出.json> [--need <需要的uid.json>]

`--need`：JSON 数组（本期周报需要的 game_uid 全集 = 周榜玩家 ∪ 天梯榜玩家）。
给了就额外算一遍覆盖率，**把缺口 uid 打进日志** —— 缺口靠「让桌面版自己补」闭环（见 SKILL.md §3-C），
不需要另存任何凭据。

数据源（按优先级）：
    1. 环境变量 ARCO_DESKTOP_DB  显式指定 arco.db（测试用）
    2. %APPDATA%\Arco\arco.db    （桌面版数据目录，登录态/战绩/资料都在这里）

🔴 只读：先**复制**到临时目录再开库，避免桌面版正在写时拿到半写状态 / WAL 锁。
🔴 日志纪律：只打印条数，**绝不打印昵称**（属用户数据，不进日志、不进异常消息）。
"""
from __future__ import annotations

import json
import os
import shutil
import sqlite3
import sys
import tempfile

SQL = (
    "SELECT gameUid, nickname, avatarType, avatarFullKey, avatarThumbKey "
    "FROM profiles "
    "WHERE nickname IS NOT NULL AND TRIM(nickname) <> ''"
)


def default_db_path() -> str:
    appdata = os.environ.get("APPDATA")
    if appdata:
        return os.path.join(appdata, "Arco", "arco.db")
    return os.path.join(os.path.expanduser("~"), ".arco", "arco.db")


def read_profiles(db_path: str) -> list[dict]:
    tmpdir = tempfile.mkdtemp(prefix="arco-weekly-")
    snapshot = os.path.join(tmpdir, "arco.db")
    try:
        # WAL 模式下必须把 -wal/-shm 一起带走，否则快照会丢最近提交
        shutil.copy2(db_path, snapshot)
        for suffix in ("-wal", "-shm"):
            side = db_path + suffix
            if os.path.exists(side):
                shutil.copy2(side, snapshot + suffix)
        conn = sqlite3.connect("file:%s?mode=ro" % snapshot.replace("\\", "/"), uri=True)
        try:
            rows = conn.execute(SQL).fetchall()
        finally:
            conn.close()
    finally:
        shutil.rmtree(tmpdir, ignore_errors=True)

    out = []
    for game_uid, nickname, avatar_type, avatar_full, avatar_thumb in rows:
        out.append(
            {
                "gameUid": str(game_uid),
                "nickname": nickname.strip(),
                "avatarType": avatar_type,
                "avatarFullKey": avatar_full,
                "avatarThumbKey": avatar_thumb,
            }
        )
    return out


def main() -> int:
    args = [a for a in sys.argv[1:]]
    out_path = args[0] if args else "profiles.json"
    need_path = None
    if "--need" in args:
        i = args.index("--need")
        if i + 1 < len(args):
            need_path = args[i + 1]

    db_path = os.environ.get("ARCO_DESKTOP_DB") or default_db_path()

    if not os.path.exists(db_path):
        # 缺库不是错误：调用方按「无昵称」降级即可，绝不抛异常打断出图
        with open(out_path, "w", encoding="utf-8") as fh:
            json.dump({"source": None, "profiles": []}, fh, ensure_ascii=False)
        print("[profiles] 桌面库不存在: %s → 输出空表，交调用方降级" % db_path)
        return 0

    try:
        profiles = read_profiles(db_path)
    except Exception as exc:  # 半写/锁/损坏都算取不到，不把栈打进日志
        with open(out_path, "w", encoding="utf-8") as fh:
            json.dump({"source": None, "profiles": []}, fh, ensure_ascii=False)
        print("[profiles] 读取失败(%s) → 输出空表，交调用方降级" % type(exc).__name__)
        return 0

    payload = {
        "source": "desktop_db",
        "dbPath": db_path,
        "profiles": profiles,
    }

    gap_uids: list[str] = []
    if need_path:
        try:
            with open(need_path, encoding="utf-8") as fh:
                need = json.load(fh)
            need_set = {str(u) for u in need} if isinstance(need, list) else {
                str(u) for u in need.get("uids", [])
            }
        except Exception as exc:
            print("[profiles] --need 文件读不出(%s) → 跳过覆盖率统计" % type(exc).__name__)
            need_set = set()
        if need_set:
            have = {p["gameUid"] for p in profiles}
            gap_uids = sorted(need_set - have)
            payload["needCount"] = len(need_set)
            payload["hitCount"] = len(need_set & have)
            payload["gapUids"] = gap_uids
            print(
                "[profiles] need=%d hit=%d gap=%d gaps=%s"
                % (len(need_set), len(need_set & have), len(gap_uids), ",".join(gap_uids))
            )

    with open(out_path, "w", encoding="utf-8") as fh:
        json.dump(payload, fh, ensure_ascii=False)
    print("[profiles] source=desktop_db profiles=%d → %s" % (len(profiles), out_path))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
