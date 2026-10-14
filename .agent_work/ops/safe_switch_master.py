# -*- coding: utf-8 -*-
"""安全切换回 master：把所有会被 master 覆盖的 untracked 副本处理掉。
规则：归一化（CRLF/LF）一致 ⇒ 直接删（master 树重建）；真有差异 ⇒ 备份到 /tmp/keep/ 再删。
执行最后的 git checkout master 由 shell 完成。
"""
import subprocess, hashlib, os, shutil

os.chdir(r"D:\AndroidStudioProjects\Arco")
KEEP = r"C:\Users\oscur\AppData\Local\Temp\keep"


def conflicts():
    r = subprocess.run(["git", "checkout", "master"], capture_output=True, text=True)
    err = (r.stderr or "") + (r.stdout or "")
    files, in_block = [], False
    for line in err.splitlines():
        if "untracked working tree files" in line:
            in_block = True
            continue
        if in_block:
            s = line.strip()
            if not s:
                if files:
                    break
                continue
            if s == "." or "Aborting" in s or s.startswith("error:") or s.startswith("Please"):
                if files:
                    break
                continue
            files.append(s)
    return files


seen = set()
while True:
    fl = conflicts()
    fl = [f for f in fl if f not in seen and os.path.isfile(f)]
    if not fl:
        break
    for p in fl:
        seen.add(p)
        show = subprocess.run(["git", "show", f"master:{p}"], capture_output=True)
        if show.returncode != 0:
            print("KEEP(master缺失，保留)", p)
            continue
        m, d = show.stdout, open(p, "rb").read()
        norm = lambda b: b.replace(b"\r\n", b"\n")
        if norm(d) == norm(m):
            os.remove(p)
        else:
            dst = os.path.join(KEEP, os.path.basename(p))
            os.makedirs(KEEP, exist_ok=True)
            shutil.copy2(p, dst)
            print(f"DIFF-BACKUP {p} -> {dst} (disk={len(d)}B master={len(m)}B)")
            os.remove(p)

print("已处理冲突副本总数:", len(seen))
