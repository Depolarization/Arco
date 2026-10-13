#!/usr/bin/env python3
"""反解测试 dex 的类引用，列出全部 kotlin/kotlinx 原始类名并核对 app dex 是否定义。

背景：release androidTest 走 applymapping，test dex 里的引用已被改名成 app 侧短名
（如 LC4/a; = kotlin.text.Charsets）。要判断「测试代码引用的标准库类在 app dex 里是否
有定义」，必须用 app mapping 把短名反解回原始名，再查 app dex 的 class_defs。

用法:
    python dex_stdlib_refs.py <app_mapping.txt> <app.apk> <test.apk> [--pkg kotlin kotlinx]
"""
import re
import sys
import zipfile


def u4(b, o):
    return b[o] | (b[o + 1] << 8) | (b[o + 2] << 16) | (b[o + 3] << 24)


def uleb(b, o):
    r = 0
    s = 0
    while True:
        x = b[o]
        o += 1
        r |= (x & 0x7F) << s
        if not (x & 0x80):
            return r, o
        s += 7


def dex_strings(b):
    assert b[:4] == b"dex\n"
    size = u4(b, 0x38)
    off = u4(b, 0x3C)
    out = []
    for i in range(size):
        d = off + i * 4
        _, d2 = uleb(b, u4(b, d))
        chunks = []
        o = d2
        while b[o] != 0:
            chunks.append(b[o])
            o += 1
        try:
            out.append(bytes(chunks).decode("utf-8"))
        except UnicodeDecodeError:
            out.append(None)
    return out


def dex_defs(b):
    type_ids_size = u4(b, 0x40)
    type_ids_off = u4(b, 0x44)
    class_defs_size = u4(b, 0x60)
    class_defs_off = u4(b, 0x64)
    strings = dex_strings(b)
    types = [strings[u4(b, type_ids_off + i * 4)] for i in range(type_ids_size)]
    return {types[u4(b, class_defs_off + i * 32)] for i in range(class_defs_size)}


def load_mapping(path):
    """返回 混淆名(jvm形式 C4/a) -> 原始名(kotlin.text.Charsets)。"""
    m = {}
    with open(path, encoding="utf-8") as f:
        for line in f:
            mm = re.match(r"^(\S+) -> (\S+):$", line)
            if mm:
                orig, obf = mm.group(1), mm.group(2)
                m[obf.replace(".", "/")] = orig
    return m


def main():
    if len(sys.argv) < 4:
        print(__doc__)
        return 2
    mapping_path, app_apk, test_apk = sys.argv[1], sys.argv[2], sys.argv[3]
    pkgs = ["kotlin", "kotlinx"]
    if "--pkg" in sys.argv:
        i = sys.argv.index("--pkg") + 1
        pkgs = []
        while i < len(sys.argv) and not sys.argv[i].startswith("--"):
            pkgs.append(sys.argv[i])
            i += 1

    obf2orig = load_mapping(mapping_path)

    app_z = zipfile.ZipFile(app_apk)
    app_defs = set()
    for n in app_z.namelist():
        if n.endswith(".dex"):
            app_defs |= dex_defs(app_z.read(n))
    app_defs_jvm = {d[1:-1] for d in app_defs if d.startswith("L") and d.endswith(";")}

    test_z = zipfile.ZipFile(test_apk)
    test_refs = set()
    for n in test_z.namelist():
        if not n.endswith(".dex"):
            continue
        for s in dex_strings(test_z.read(n)):
            if s and s.startswith("L") and s.endswith(";"):
                test_refs.add(s[1:-1])

    hits = {}
    for ref in sorted(test_refs):
        orig = obf2orig.get(ref)
        if orig and any(orig == p or orig.startswith(p + ".") for p in pkgs):
            hits[orig] = ref

    print(f"test dex 引用的 {pkgs} 原始类 {len(hits)} 个：\n")
    missing = []
    for orig in sorted(hits):
        defined = hits[orig] in app_defs_jvm
        flag = "OK " if defined else "MISSING-IN-APP-DEX"
        if not defined:
            missing.append(orig)
        print(f"  {flag}  {orig:60s} -> {hits[orig]}")
    print(f"\n合计缺失 {len(missing)} 个" + ("：" + ", ".join(missing) if missing else ""))
    return 0


if __name__ == "__main__":
    sys.exit(main())
