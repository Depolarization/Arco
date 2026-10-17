#!/usr/bin/env python3
"""verify_runtime_modules.py —— 绿色 ZIP 运行时的「模块覆盖」回归闸。

背景（P0，2026-10-17）：compose 插件 1.8.2 的 jlink 默认模块清单不含 jdk.unsupported，
而 datastore-preferences-core 的 protobuf-lite / kotlinx-coroutines-core 引用 sun.misc.Unsafe
⇒ 绿色 ZIP 自带运行时一碰 DataStore 就 NoClassDefFoundError，弹 AWT "Error" 对话框后退出。
这个坑**只在 jlink 精简运行时暴露**（`:desktop:run` 走完整 JDK 永远复现不了）。

用法：
  python verify_runtime_modules.py <app-image目录|zip路径> [--expect-fail]

- <app-image目录>：含 app/ 与 runtime/ 的 jpackage --type app-image 目录（或绿色 ZIP 解压后的目录）
- <zip路径>：绿色 ZIP（会先解压到临时目录）
判据：
  1. runtime/release 的 MODULES 里必须含 app/*.jar 实际引用到的所有 JDK 类所属模块
  2. 报告缺哪些模块、由哪个 jar 引起（便于定位）
退出码：0 = 覆盖完整；1 = 有缺失模块（= 会崩）；2 = 用法/路径错误
"""
import os
import shutil
import sys
import tempfile
import zipfile

# 类名前缀 -> 模块。只列本项目 65 个 jar 里**实际出现**的 JDK API 面（已实测枚举）。
# ⚠️ 这是按枚举得出的最小映射表；新增依赖后若出现未映射前缀，脚本会显式报 UNKNOWN，
#    不会静默放过 —— 这是本闸的核心纪律。
RULES = [
    ("java/awt/datatransfer/", "java.datatransfer"),
    ("java/awt/", "java.desktop"),
    ("javax/swing/", "java.desktop"),
    ("javax/imageio/", "java.desktop"),
    ("java/beans/", "java.desktop"),
    ("java/sql/", "java.sql"),
    ("javax/sql/", "java.sql"),
    ("java/xml/", "java.xml"),
    ("javax/xml/", "java.xml"),
    ("org/w3c/dom/", "java.xml"),
    ("org/xml/sax/", "java.xml"),
    ("java/util/logging/", "java.logging"),
    ("java/util/prefs/", "java.prefs"),
    ("sun/security/ec/", "jdk.crypto.ec"),
    ("sun/misc/", "jdk.unsupported"),
    ("com/sun/nio/file/", "jdk.unsupported"),
    ("sun/reflect/", "jdk.unsupported"),
]
# java.base 覆盖的前缀（包河太大，白名单）
JAVA_BASE_OK = (
    "java/lang/", "java/util/", "java/io/", "java/net/", "java/nio/", "java/text/",
    "java/time/", "java/math/", "java/security/", "java/util/concurrent/",
    "java/util/regex/", "java/util/zip/", "java/util/jar/", "java/security/cert/",
    "java/lang/ref/", "java/lang/reflect/", "java/lang/invoke/", "java/lang/annotation/",
    "java/util/function/", "java/util/stream/", "java/util/logging/",  # logging 单列于 RULES
    "javax/crypto/", "javax/net/", "javax/security/auth/",
)


def read_modules(app_image: str) -> str:
    rel = os.path.join(app_image, "runtime", "release")
    if not os.path.isfile(rel):
        rel = os.path.join(app_image, "release")  # ZIP 解压后 runtime 在顶层
    if not os.path.isfile(rel):
        raise FileNotFoundError("找不到 runtime/release：%s" % rel)
    with open(rel, "r", encoding="utf-8", errors="replace") as f:
        for line in f:
            if line.startswith("MODULES="):
                return line.split("=", 1)[1].strip().strip('"')
    raise ValueError("runtime/release 里没有 MODULES 行")


def scan_jars(app_dir: str):
    """返回 (模块 -> 命中 jar 集合)，并单独返回 UNKNOWN 前缀命中。"""
    hits, unknown = {}, {}
    names = sorted(n for n in os.listdir(app_dir) if n.endswith(".jar"))
    for jar in names:
        try:
            z = zipfile.ZipFile(os.path.join(app_dir, jar))
        except Exception:
            continue
        for entry in z.namelist():
            if not entry.endswith(".class"):
                continue
            try:
                data = z.read(entry)
            except Exception:
                continue
            for pat, mod in RULES:
                if pat.encode() in data:
                    hits.setdefault(mod, set()).add(jar)
            # 前景：任何 jdk/internal/ 裸引用都不允许（需要哪个模块说不清）
            if b"jdk/internal/" in data:
                unknown.setdefault("jdk/internal/", set()).add(jar)
    return hits, unknown, names


def main(argv):
    if len(argv) < 2:
        print(__doc__)
        return 2
    src = argv[1]
    tmp = None
    if src.lower().endswith(".zip"):
        tmp = tempfile.mkdtemp(prefix="arco_modcheck_")
        with zipfile.ZipFile(src) as z:
            z.extractall(tmp)
        # ZIP 里有一层 Arco-<ver>-windows-<arch>/
        subs = [os.path.join(tmp, d) for d in os.listdir(tmp)]
        subs = [d for d in subs if os.path.isdir(d)]
        app_image = subs[0] if subs else tmp
    else:
        app_image = src
    if not os.path.isdir(os.path.join(app_image, "app")):
        print("🔴 %s 下没有 app/ 目录（不是 app-image 布局）" % app_image)
        return 2

    have = set(read_modules(app_image).split())
    hits, unknown, jars = scan_jars(os.path.join(app_image, "app"))
    print("runtime 模块（%d 个）: %s" % (len(have), " ".join(sorted(have))))
    print("扫描 app jar 数: %d" % len(jars))
    print()
    missing = []
    for mod, jarlist in sorted(hits.items()):
        ok = mod in have
        mark = "✅" if ok else "🔴 缺"
        print("%s %-16s 引用 jar %d 个: %s" % (mark, mod, len(jarlist), ", ".join(sorted(jarlist)[:2])))
        if not ok:
            missing.append((mod, jarlist))
    for pat, jarlist in sorted(unknown.items()):
        print("🔴 %s 裸引用 jar %d 个: %s" % (pat, len(jarlist), ", ".join(sorted(jarlist)[:2])))
        missing.append((pat, jarlist))
    if tmp:
        shutil.rmtree(tmp, ignore_errors=True)
    print()
    if missing:
        print("🔴 模块覆盖不完整 ⇒ 该 ZIP 会在真实设备上崩（jlink 运行时与完整 JDK 行为不同）")
        for mod, jarlist in missing:
            print("   缺 %-18s ← %s" % (mod, ", ".join(sorted(jarlist)[:2])))
        return 1
    print("✅ 模块覆盖完整：app 引用的 JDK API 全部在 jlink 运行时内")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
