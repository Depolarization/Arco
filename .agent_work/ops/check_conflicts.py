# -*- coding: utf-8 -*-
"""对比 deploy 工作区 untracked 冲突文件与 master 树版本；全部一致则列出可安全删除集。"""
import subprocess, hashlib, sys, os

os.chdir(r"D:\AndroidStudioProjects\Arco")

r = subprocess.run(["git", "checkout", "master"], capture_output=True, text=True)
err = (r.stderr or "") + (r.stdout or "")
files = []
in_block = False
for line in err.splitlines():
    if line.startswith("error: The following untracked working tree files"):
        in_block = True
        continue
    if in_block:
        s = line.strip()
        if not s:
            if files:
                break
            continue
        if line.startswith("error:") or line.startswith("Please"):
            break
        files.append(s)

print("冲突文件数:", len(files))
diffs = []
missing_in_master = []
for p in files:
    show = subprocess.run(["git", "show", f"master:{p}"], capture_output=True)
    if show.returncode != 0:
        missing_in_master.append(p)
        continue
    blob_master = show.stdout
    blob_disk = open(p, "rb").read()
    if hashlib.sha1(blob_disk).hexdigest() != hashlib.sha1(blob_master).hexdigest():
        diffs.append((p, len(blob_disk), len(blob_master)))

print("与 master 内容一致:", len(files) - len(diffs) - len(missing_in_master))
print("与 master 有差异:", len(diffs))
for d in diffs[:15]:
    print("  DIFF", d)
print("master 中不存在:", len(missing_in_master))
for m in missing_in_master[:15]:
    print("  MISSING", m)
