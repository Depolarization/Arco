#!/usr/bin/env python3
"""最小 DEX 类定义清单（产物级判据，不依赖 apkanalyzer/dexdump）。

用法: python dex_classes.py <apk> [--pattern substr]
输出: 每个 dex 的 class_defs 列表（原始类名），可按 --pattern 过滤。

适用场景：
  - 验证混淆是否生效（目标类是否真改短名 / 原类名字符串是否真消失）；
  - 验证 R8 是否误裁了运行期按名引用的类（如 instrumentation 修 NoClassDefFoundError）。
"""
import sys
import zipfile


def u2(b, o):
    return b[o] | (b[o + 1] << 8)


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


def parse_dex(b):
    assert b[:4] == b"dex\n", "not a dex"
    string_ids_size = u4(b, 0x38)
    string_ids_off = u4(b, 0x3C)
    type_ids_size = u4(b, 0x40)
    type_ids_off = u4(b, 0x44)
    class_defs_size = u4(b, 0x60)
    class_defs_off = u4(b, 0x64)

    # string_data: id -> str
    strings = []
    for i in range(string_ids_size):
        d = u4(b, string_ids_off + i * 4)
        n, d2 = uleb(b, d)
        chunks = []
        o = d2
        while b[o] != 0:
            chunks.append(b[o])
            o += 1
        try:
            s = bytes(chunks).decode("utf-8")
        except UnicodeDecodeError:
            s = repr(bytes(chunks))
        strings.append(s)

    types = []
    for i in range(type_ids_size):
        types.append(strings[u4(b, type_ids_off + i * 4)])

    classes = []
    supers = {}
    for i in range(class_defs_size):
        base = class_defs_off + i * 32
        ci = u4(b, base)
        si = u4(b, base + 8)
        name = types[ci]
        classes.append(name)
        supers[name] = types[si]
    return classes, supers


def main():
    if len(sys.argv) < 2:
        print(__doc__)
        return 2
    apk = sys.argv[1]
    pattern = None
    if "--pattern" in sys.argv:
        pattern = sys.argv[sys.argv.index("--pattern") + 1]

    z = zipfile.ZipFile(apk)
    names = [n for n in z.namelist() if n.endswith(".dex")]
    names.sort(key=lambda s: (len(s), s))
    total = 0
    super_of = None
    if "--superclass-of" in sys.argv:
        super_of = sys.argv[sys.argv.index("--superclass-of") + 1]
    for n in names:
        classes, supers = parse_dex(z.read(n))
        total += len(classes)
        if super_of:
            hits = [c for c in classes if super_of in c]
            print(f"{n}: {len(classes)} classes defined, {len(hits)} match '{super_of}'")
            for h in hits[:60]:
                print(f"    {h}\n        extends {supers[h]}")
        elif pattern:
            hits = [c for c in classes if pattern in c]
            print(f"{n}: {len(classes)} classes defined, {len(hits)} match '{pattern}'")
            for h in hits[:60]:
                print("   ", h)
        else:
            print(f"{n}: {len(classes)} classes defined")
    print(f"TOTAL dex class definitions: {total}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
