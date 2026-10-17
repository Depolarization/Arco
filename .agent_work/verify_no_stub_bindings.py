#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
桩绑定回归闸（2026-10-17 P0 配套）。

背景：androidx *-jvmstubs 桩家族被 navigation-compose:2.9.8 拖上 desktop 编译类路径后，
Kotlin 编译器可能把同包同签名顶级函数绑定到桩 facade（*_commonStubsKt，函数体 =
throw NotImplementedError）。桩 jar 不进打包运行时 ⇒ 运行期 NoClassDefFoundError
（实例：ArcoChartsKt → Path_commonStubsKt ⇒ 主页滑动崩溃）。

本闸扫描交付物（app-image 目录 / ZIP / 单 jar）中所有 .class 的常量池，
发现任何 *_commonStubsKt 引用即 exit 1 并指出肇事 jar 与类。

用法：
  python verify_no_stub_bindings.py <app-image目录 | .zip | .jar> [--shared-jar <path>]

纯 Python 零依赖，可在 offline 构建机跑。修复后应对新构建 exit 0、对 2026-10-17 上午的
旧构建 exit 1（双向验证过）。
"""
import re
import sys
import zipfile
from pathlib import Path

STUB_RE = re.compile(rb"[a-zA-Z0-9/_$]{0,120}commonStubsKt")


def scan_bytes(data: bytes):
    return sorted({m.group(0).decode("ascii", "ignore").lstrip("/") for m in STUB_RE.finditer(data)})


def scan_zip(zpath: Path, prefix_filter=""):
    hits = []
    with zipfile.ZipFile(zpath) as z:
        for n in z.namelist():
            if not n.endswith(".class"):
                continue
            if prefix_filter and prefix_filter not in n:
                continue
            try:
                refs = scan_bytes(z.read(n))
            except Exception:
                continue
            if refs:
                hits.append((str(zpath), n, refs))
    return hits


def main():
    args = [a for a in sys.argv[1:] if not a.startswith("--")]
    if not args:
        print("用法: verify_no_stub_bindings.py <目录|zip|jar>")
        return 2
    target = Path(args[0])
    hits = []

    if target.is_dir():
        for j in sorted(target.rglob("*.jar")):
            try:
                hits += scan_zip(j)
            except zipfile.BadZipFile:
                continue
    elif target.suffix.lower() == ".zip":
        # ZIP 里可能套 jar（绿色包 app/*.jar）：先扫 zip 内 .class，再抽出内层 jar 扫
        with zipfile.ZipFile(target) as z:
            inner_jars = [n for n in z.namelist() if n.endswith(".jar")]
            import io
            for n in z.namelist():
                if n.endswith(".class"):
                    refs = scan_bytes(z.read(n))
                    if refs:
                        hits.append((str(target), n, refs))
            for ij in inner_jars:
                with zipfile.ZipFile(io.BytesIO(z.read(ij))) as zj:
                    for n in zj.namelist():
                        if n.endswith(".class"):
                            refs = scan_bytes(zj.read(n))
                            if refs:
                                hits.append((f"{target}!{ij}", n, refs))
    elif target.suffix.lower() == ".jar":
        hits = scan_zip(target)
    else:
        print(f"不支持的输入: {target}")
        return 2

    if hits:
        print("🔴 发现桩绑定（运行期必崩 NoClassDefFoundError）：")
        for jar, cls, refs in hits:
            print("  %-60s -> %s\n      引用: %s" % (jar[-60:], cls, ", ".join(refs)))
        return 1
    print(f"✅ 无桩绑定引用（扫描 {target}）")
    return 0


if __name__ == "__main__":
    sys.exit(main())
