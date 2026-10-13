#!/usr/bin/env python3
"""List class members (methods + fields) of obfuscated classes inside an APK's dex files.

Usage:
  python dex_members.py <apk-path> <ClassName> [--super l4/i]

Finds every dex in the APK that defines <ClassName> and prints its methods
(name / proto) and fields, so cross-dex R8 mismatches can be checked without
guessing.  Also prints the class's superclass (as obfuscated type id).
"""
import io
import struct
import sys
import zipfile


def u2(b, o):
    return struct.unpack_from("<H", b, o)[0]


def u4(b, o):
    return struct.unpack_from("<I", b, o)[0]


def sleb(b, o):
    return struct.unpack_from("<i", b, o)[0]


def _noop(b, o):
    return None, o


def _idx_str(b, o):
    return u4(b, o), o + 4


def _idx_type(b, o):
    return u2(b, o), o + 2


def _idx_field(b, o):
    return u2(b, o), o + 2


def _idx_method(b, o):
    return u2(b, o), o + 2


def _type_idx_desc(b, o):
    return u4(b, o), o + 4


def _s4(b, o):
    return struct.unpack_from("<i", b, o)[0], o + 4


def _s8(b, o):
    return struct.unpack_from("<q", b, o)[0], o + 8


def _u1(b, o):
    return b[o], o + 1


def _ub(b, o):
    """unsigned LEB128"""
    r = 0
    s = 0
    while True:
        x = b[o]
        o += 1
        r |= (x & 0x7F) << s
        if not (x & 0x80):
            return r, o
        s += 7


def _sb(b, o):
    """signed LEB128"""
    r = 0
    s = 0
    while True:
        x = b[o]
        o += 1
        r |= (x & 0x7F) << s
        s += 7
        if not (x & 0x80):
            if x & 0x40:
                r |= -(1 << s)
            return r, o


TYPE_READERS = {
    0x00: _noop,           # TYPE_HEADER_ITEM
    0x01: _noop,           # TYPE_STRING_ID_ITEM
    0x02: u4,              # TYPE_TYPE_ID_ITEM
    0x03: u2,              # TYPE_PROTO_ID_ITEM
    0x04: u4,              # TYPE_FIELD_ID_ITEM
    0x05: u4,              # TYPE_METHOD_ID_ITEM
    0x06: u4,              # TYPE_CLASS_DEF_ITEM
    0x07: _noop,           # TYPE_CALL_SITE_ID_ITEM
    0x08: _noop,           # TYPE_METHOD_HANDLE_ITEM
    0x09: _noop,           # TYPE_MAP_LIST (skip, we only need member offsets)
    0x0A: u4,              # TYPE_TYPE_LIST
    0x0B: _noop, 0x0C: _noop, 0x0D: _noop, 0x0E: _noop,
    0x0F: _noop, 0x10: _noop, 0x11: _noop, 0x12: _noop,
    0x13: u4,              # TYPE_ANNOTATIONS_DIRECTORY_ITEM
    0x14: _noop, 0x15: _noop, 0x16: _noop, 0x17: _noop, 0x18: _noop,
    0x19: _noop, 0x1A: _noop, 0x1B: _noop, 0x1C: _noop,
    0x1D: _noop, 0x1E: _noop, 0x1F: _noop, 0x20: _noop, 0x21: _noop,
    0x1000: _noop, 0x1001: _noop, 0x1002: _noop, 0x1003: _noop,
    0x2000: _noop, 0x2001: _noop, 0x2002: _noop, 0x2003: _noop,
    0x2004: _noop, 0x2005: _noop,
    0xF000: _noop, 0xF001: _noop, 0xF002: _noop,
}


def parse(b):
    """Return (string_pool, type_pool, proto_pool, class_defs, method_ids, field_ids).

    class_defs / method_ids / field_ids are lists of raw 8/8/8-byte tuples (offsets into pools).
    """
    magic = b[:8]
    if magic[:4] != b"dex\n":
        raise ValueError("not a dex")
    checksum_off = 8
    sha_off = 12
    file_size = u4(b, 32 + 12)  # actually header.size at 0x20+? use known offsets below
    # standard dex header layout
    string_ids_size = u4(b, 0x38)
    string_ids_off = u4(b, 0x3C)
    type_ids_size = u4(b, 0x40)
    type_ids_off = u4(b, 0x44)
    proto_ids_size = u4(b, 0x48)
    proto_ids_off = u4(b, 0x4C)
    field_ids_size = u4(b, 0x50)
    field_ids_off = u4(b, 0x54)
    method_ids_size = u4(b, 0x58)
    method_ids_off = u4(b, 0x5C)
    class_defs_size = u4(b, 0x60)
    class_defs_off = u4(b, 0x64)

    strs = []
    for i in range(string_ids_size):
        off = u4(b, string_ids_off + i * 4)
        _, end = _ub(b, off)
        # utf16_size leb, then MUTF-8 bytes NUL-terminated
        n = b.index(b"\x00", end)
        strs.append(b[end:n].decode("utf-8", "replace"))

    types = []
    for i in range(type_ids_size):
        di = u4(b, type_ids_off + i * 4)
        types.append(strs[di])

    protos = []
    for i in range(proto_ids_size):
        o = proto_ids_off + i * 12
        shorty = strs[u4(b, o)]
        ret = types[u4(b, o + 4)]
        params_off = u4(b, o + 8)
        params = []
        if params_off:
            cnt = u4(b, params_off)
            for j in range(cnt):
                params.append(types[u2(b, params_off + 4 + j * 2)])
        protos.append((shorty, ret, params))

    fields = []
    for i in range(field_ids_size):
        o = field_ids_off + i * 8
        fields.append((u2(b, o), u2(b, o + 2), u4(b, o + 4)))
    methods = []
    for i in range(method_ids_size):
        o = method_ids_off + i * 8
        methods.append((u2(b, o), u2(b, o + 2), u4(b, o + 4)))

    class_defs = []
    for i in range(class_defs_size):
        o = class_defs_off + i * 32
        si = u4(b, o + 16)
        class_defs.append({
            "cls": u4(b, o),
            "access": u4(b, o + 4),
            "super": u4(b, o + 8),
            "ifaces_off": u4(b, o + 12),
            "source": strs[si] if (si != 0xFFFFFFFF and si < len(strs)) else None,
            "annots_off": u4(b, o + 20),
            "class_data_off": u4(b, o + 24),
            "static_values_off": u4(b, o + 28),
        })
    return strs, types, protos, fields, methods, class_defs


def read_class_data(b, o):
    """Parse encoded_class_data -> (static_fields, instance_fields, direct_methods, virtual_methods).

    Each entry: (name_idx, access, code_off)
    """
    SF, IF, DM, VM = _ub(b, o), _ub(b, o), 0, 0
    o = o  # placeholder
    # actually need sequential read
    raise NotImplementedError


def parse_arrays(b, o):
    """Sequential ub128 reads with 0-indexed running deltas (member indices are 0-based)."""
    static_fields_size, o = _ub(b, o)
    instance_fields_size, o = _ub(b, o)
    direct_methods_size, o = _ub(b, o)
    virtual_methods_size, o = _ub(b, o)

    def read_fields(n, o):
        idx = 0
        out = []
        for _ in range(n):
            d, o = _ub(b, o)
            idx += d
            acc, o = _ub(b, o)
            out.append((idx, acc))
        return out, o

    static, o = read_fields(static_fields_size, o)
    instance, o = read_fields(instance_fields_size, o)

    def read_methods(n, o):
        idx = 0
        acc = 0
        code = 0
        out = []
        for _ in range(n):
            d, o = _ub(b, o)
            idx += d
            da, o = _ub(b, o)
            acc += da
            dc, o = _ub(b, o)
            code += dc
            out.append((idx, acc, code))
        return out, o

    direct, o = read_methods(direct_methods_size, o)
    virtual, o = read_methods(virtual_methods_size, o)
    return static, instance, direct, virtual


def main():
    apk_path = sys.argv[1]
    want = sys.argv[2]
    zf = zipfile.ZipFile(apk_path)
    dex_names = sorted(n for n in zf.namelist() if n.endswith(".dex"))
    hit = False
    for name in dex_names:
        b = zf.read(name)
        strs, types, protos, fields, methods, class_defs = parse(b)
        by_cls = {d["cls"]: d for d in class_defs}
        for d in class_defs:
            if not (types[d["cls"]] == want or types[d["cls"]].startswith(want + ";")):
                continue
            hit = True
            print(f"=== {name} :: {types[d['cls']]}  (access=0x{d['access']:x} super={types[d['super']]})")
            if not d["class_data_off"]:
                print("    (no class_data)")
                continue
            sf, instf, dm, vm = parse_arrays(b, d["class_data_off"])

            def mname(idx):
                c, n, p = methods[idx]
                cn = types[c]
                nn = strs[n]
                _, ret, params = protos[p]
                return f"{cn}->{nn}({','.join(params)}){ret}"

            def fname(idx):
                c, n, t = fields[idx]
                return f"{types[c]}->{strs[n]}:{types[t]}"

            if sf:
                print("  static fields:")
                for idx, acc in sf:
                    print(f"    [0x{acc:x}] {fname(idx)}")
            if instf:
                print("  instance fields:")
                for idx, acc in instf:
                    print(f"    [0x{acc:x}] {fname(idx)}")
            if dm:
                print("  direct methods:")
                for idx, acc, code in dm:
                    print(f"    [0x{acc:x}] {mname(idx)}  code_off={code}")
            if vm:
                print("  virtual methods:")
                for idx, acc, code in vm:
                    print(f"    [0x{acc:x}] {mname(idx)}  code_off={code}")
    if not hit:
        print(f"NO CLASS '{want}' in any dex of {apk_path}")


if __name__ == "__main__":
    main()
